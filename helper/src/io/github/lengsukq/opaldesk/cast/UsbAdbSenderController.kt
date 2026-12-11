package io.github.lengsukq.opaldesk.cast

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.Looper
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.closeUsbReverse
import io.github.lengsukq.opaldesk.openUsbReverse
import io.github.lengsukq.opaldesk.usbReverseState
import io.github.lengsukq.opaldesk.net.UsbAdbConnection
import io.github.lengsukq.opaldesk.net.UsbAdbIdentity
import io.github.lengsukq.opaldesk.net.UsbAdbReceiverLauncher
import io.github.lengsukq.opaldesk.net.UsbAdbReverseRoute
import io.github.lengsukq.opaldesk.net.UsbAdbTransport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.UUID

/** Foreground-service-owned, opt-in USB sender. A failed/disconnected session never auto-launches
 * again until the cable is removed or the user explicitly toggles the feature. */
internal object UsbAdbSenderController {
    enum class Phase { OFF, WAITING, MULTIPLE, PERMISSION, AUTHORIZING, OPENING, RECEIVING, CONNECTED, NO_RECEIVER, LAUNCH_FAILED, ERROR }
    data class State(val enabled: Boolean = false, val phase: Phase = Phase.OFF, val mirror: Boolean = false)
    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()
    private val main = Handler(Looper.getMainLooper())
    private const val ACTION_PERMISSION = "io.github.lengsukq.opaldesk.USB_ADB_PERMISSION"
    private const val PREF = "opal_usb_adb"
    private var ctx: Context? = null
    private var manager: UsbManager? = null
    private var registered = false
    private var pendingDevice: String? = null
    private var pendingIntent: PendingIntent? = null
    private var permissionNonce: String? = null
    private var permissionDeadline = 0L
    private var blockedDevice: String? = null
    private var active: Attempt? = null
    private var nextRequest = 0
    private var generation = 0

    private class Attempt(val device: String, val generation: Int, val mirror: Boolean) {
        val canceled = AtomicBoolean(false)
        val owner = Binder()
        @Volatile var adb: UsbAdbConnection? = null
        @Volatile var started = false
        @Volatile var finished = false
        @Volatile var detached = false
        fun cancel() {
            if (canceled.compareAndSet(false, true)) {
                // Never wait on the main thread for a kernel USB read or a close handshake.
                Thread({ adb?.close() }, "OpalUsbCancel").apply { isDaemon = true; start() }
            }
        }
    }

    private val permissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != ACTION_PERMISSION) return
            @Suppress("DEPRECATION")
            val device = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE) ?: return
            if (device.deviceName != pendingDevice ||
                permissionNonce == null || intent.getStringExtra("nonce") != permissionNonce) return
            clearPermission()
            if (!intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) ||
                manager?.hasPermission(device) != true) {
                blockedDevice = device.deviceName
                publish(Phase.ERROR)
            }
            scan()
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (ctx == null || !_state.value.enabled) return
            scan()
            main.postDelayed(this, 1200L)
        }
    }

    fun start(context: Context) {
        if (ctx != null) return
        val app = context.applicationContext
        ctx = app
        manager = app.getSystemService(UsbManager::class.java)
        val prefs = app.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val enabled = prefs.getBoolean("enabled", false)
        _state.value = State(enabled, if (enabled) Phase.WAITING else Phase.OFF, prefs.getBoolean("mirror", false))
        if (enabled) activate()
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        val app = context.applicationContext
        app.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean("enabled", enabled).apply()
        if (ctx == null) return
        if (_state.value.enabled == enabled) return
        generation++
        blockedDevice = null
        _state.value = _state.value.copy(enabled = enabled, phase = if (enabled) Phase.WAITING else Phase.OFF)
        if (enabled) activate() else deactivate()
    }

    fun setMirror(context: Context, mirror: Boolean) {
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putBoolean("mirror", mirror).apply()
        _state.value = _state.value.copy(mirror = mirror)
    }

    private fun activate() {
        val app = ctx ?: return
        if (!registered) {
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    app.registerReceiver(permissionReceiver, IntentFilter(ACTION_PERMISSION), Context.RECEIVER_NOT_EXPORTED)
                } else {
                    // Sender must still possess USB permission and the unguessable per-request
                    // PendingIntent is package-scoped; a spoofed denial cannot authorize access.
                    @Suppress("DEPRECATION")
                    app.registerReceiver(permissionReceiver, IntentFilter(ACTION_PERMISSION))
                }
                registered = true
            } catch (_: Exception) {
                publish(Phase.ERROR)
                return
            }
        }
        main.removeCallbacks(tick)
        main.post(tick)
    }

    private fun clearPermission() {
        pendingIntent?.cancel()
        pendingIntent = null
        pendingDevice = null
        permissionNonce = null
        permissionDeadline = 0L
    }

    private fun deactivate() {
        main.removeCallbacks(tick)
        clearPermission()
        active?.cancel()
        if (registered) runCatching { ctx?.unregisterReceiver(permissionReceiver) }
        registered = false
    }

    fun stop() {
        generation++
        deactivate()
        ctx = null
        manager = null
        blockedDevice = null
        _state.value = State()
    }

    private fun publish(phase: Phase) {
        if (_state.value.enabled) _state.value = _state.value.copy(phase = phase)
    }

    private fun scan() {
        val app = ctx ?: return
        val usb = manager ?: run { publish(Phase.ERROR); return }
        if (!_state.value.enabled) return
        val candidates = runCatching {
            usb.deviceList.values.filter { UsbAdbTransport.findAdbInterface(it) != null }
        }.getOrElse { publish(Phase.ERROR); return }
        val names = candidates.map { it.deviceName }.toSet()
        if (blockedDevice !in names) blockedDevice = null
        active?.let { attempt ->
            if (attempt.device !in names) {
                attempt.detached = true
                attempt.cancel()
                blockedDevice = null
                publish(Phase.WAITING)
            }
            if (attempt.finished) active = null else return
        }
        if (pendingDevice != null) {
            if (pendingDevice !in names) clearPermission()
            else if (candidates.any { it.deviceName == pendingDevice && usb.hasPermission(it) }) clearPermission()
            else if (android.os.SystemClock.elapsedRealtime() >= permissionDeadline) {
                blockedDevice = pendingDevice
                clearPermission()
                publish(Phase.ERROR)
            } else return
        }
        if (candidates.size != 1) {
            publish(if (candidates.isEmpty()) Phase.WAITING else Phase.MULTIPLE)
            return
        }
        val device = candidates.single()
        if (blockedDevice == device.deviceName) return
        if (io.github.lengsukq.opaldesk.net.UsbAdbForwardRoutes.hasRoutes() || !BridgeClient.statusFlow.value.connected ||
            OpalPeerCastMutex.roleFlow.value.isReceiving ||
            BridgeClient.remoteStatusFlow.value.blocksPeerReceiving) {
            publish(Phase.WAITING)
            return
        }
        if (!usb.hasPermission(device)) {
            pendingDevice = device.deviceName
            permissionDeadline = android.os.SystemClock.elapsedRealtime() + 90_000L
            val request = ++nextRequest
            val nonce = UUID.randomUUID().toString()
            permissionNonce = nonce
            val intent = Intent(ACTION_PERMISSION).setPackage(app.packageName).putExtra("nonce", nonce)
            val pi = PendingIntent.getBroadcast(app, request, intent, PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_MUTABLE)
            pendingIntent = pi
            publish(Phase.PERMISSION)
            try { usb.requestPermission(device, pi) }
            catch (_: Exception) {
                blockedDevice = device.deviceName
                clearPermission()
                publish(Phase.ERROR)
            }
            return
        }
        val attempt = Attempt(device.deviceName, generation, _state.value.mirror)
        if (!OpalPeerCastMutex.tryReserveUsbSender(attempt)) {
            publish(Phase.WAITING)
            return
        }
        active = attempt
        publish(Phase.AUTHORIZING)
        Thread({ runAttempt(app, usb, device, attempt) }, "OpalUsbSender").apply { isDaemon = true; start() }
        main.postDelayed({
            if (active === attempt && !attempt.started && !attempt.finished) {
                blockedDevice = attempt.device
                attempt.cancel()
                publish(Phase.ERROR)
            }
        }, 90_000L)
    }

    private fun update(attempt: Attempt, phase: Phase) {
        main.post {
            if (active === attempt && attempt.generation == generation && !attempt.canceled.get()) publish(phase)
        }
    }

    private fun requireActive(attempt: Attempt) {
        if (attempt.canceled.get()) throw IOException("USB session canceled")
        if (OpalPeerCastMutex.roleFlow.value.isReceiving) throw IOException("Currently receiving a cast")
    }

    private fun runAttempt(app: Context, usb: UsbManager, device: UsbDevice, attempt: Attempt) {
        var endpoint: io.github.lengsukq.opaldesk.UsbReverseEndpoint? = null
        var route: UsbAdbReverseRoute? = null
        var finalPhase = Phase.ERROR
        try {
            requireActive(attempt)
            val adb = UsbAdbConnection(UsbAdbTransport.open(usb, device))
            attempt.adb = adb
            requireActive(attempt)
            adb.connect(UsbAdbIdentity.load(app))
            requireActive(attempt)
            update(attempt, Phase.OPENING)
            endpoint = BridgeClient.openUsbReverse(attempt.owner) ?: throw IOException("USB sender unavailable")
            requireActive(attempt)
            route = UsbAdbReverseRoute.open(adb, endpoint.port)
            requireActive(attempt)
            UsbAdbReceiverLauncher(adb).launch(route, attempt.mirror, endpoint.fingerprint, endpoint.secret)
            attempt.started = true
            update(attempt, Phase.RECEIVING)
            val deadline = android.os.SystemClock.elapsedRealtime() + 90_000L
            var seen = false
            while (!attempt.canceled.get() && adb.isConnected() && route.isReady) {
                val routeState = BridgeClient.usbReverseState(endpoint.secret)
                if (routeState < 0) break
                val connected = routeState == 1
                if (connected && !seen) {
                    seen = true
                    update(attempt, Phase.CONNECTED)
                } else if (seen && !connected) {
                    finalPhase = Phase.WAITING
                    break
                } else if (!seen && android.os.SystemClock.elapsedRealtime() >= deadline) {
                    break
                }
                Thread.sleep(1000L)
            }
        } catch (_: UsbAdbReceiverLauncher.NoReceiverException) {
            finalPhase = Phase.NO_RECEIVER
        } catch (_: UsbAdbReceiverLauncher.ReceiverLaunchException) {
            finalPhase = Phase.LAUNCH_FAILED
        } catch (_: Exception) {
            // Never log remote commands or the ephemeral USB route secret.
        } finally {
            runCatching { route?.close() }
            runCatching { attempt.adb?.close() }
            endpoint?.let { runCatching { BridgeClient.closeUsbReverse(it.secret) } }
            OpalPeerCastMutex.releaseUsbSender(attempt)
            attempt.finished = true
            main.post {
                if (active === attempt) {
                    active = null
                    if (attempt.generation == generation && _state.value.enabled) {
                        blockedDevice = if (attempt.detached) null else attempt.device
                        publish(if (attempt.detached) Phase.WAITING else finalPhase)
                    }
                    if (_state.value.enabled) scan()
                }
            }
        }
    }
}
