package io.github.lengsukq.opaldesk.external

import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal object WiredRotationPolicy {
    val degrees = listOf(0, 90, 180, 270)
    fun sanitize(value: Int): Int = io.github.lengsukq.opaldesk.input.DisplayGeometryCore.sanitizeRotationDegrees(value)
    fun rotationIndex(degrees: Int): Int = sanitize(degrees) / 90
    fun target(session: ExternalDesktopSession, externalHost: Boolean): Int? =
        session.displayId.takeIf { externalHost && session.isPhysicalActive && !session.isRemoteCastDisplay && !session.isWirelessDisplay && it > 0 }
}

private val rotationMutex = Mutex()

@Composable
internal fun WiredDisplayRotationEffect(isExternalMonitor: Boolean, session: ExternalDesktopSession, daemonConnected: Boolean) {
    val ctx = LocalContext.current
    val degrees by AppPrefs.externalRotationDegreesFlow.collectAsState()
    val ownership by ExternalTrackpadBridge.ownershipFlow.collectAsState()
    val target = WiredRotationPolicy.target(ownership.session, isExternalMonitor)
    val epoch = ownership.epoch
    LaunchedEffect(target, degrees, daemonConnected, epoch) {
        if (target == null || !daemonConnected) return@LaunchedEffect
        delay(160L)
        val applied = withContext(Dispatchers.IO) {
            rotationMutex.withLock {
                // The queued request may belong to a display that was unplugged or
                // replaced while waiting for the prior rotation IPC to complete.
                val current = ExternalTrackpadBridge.ownershipFlow.value
                if (current.epoch != epoch || WiredRotationPolicy.target(current.session, isExternalMonitor) != target) {
                    return@withLock false
                }
                val bridge = BridgeClient
                val binder = bridge.getService() ?: return@withLock false
                bridge.transact(binder, BridgeProtocol.Tx.SET_WIRED_DISPLAY_ROTATION, oneway = false,
                    writeArgs = { it.writeInt(target); it.writeInt(WiredRotationPolicy.rotationIndex(degrees)) }
                ) { it.readInt() != 0 } ?: false
            }
        }
        val current = ExternalTrackpadBridge.ownershipFlow.value
        if (current.epoch != epoch || WiredRotationPolicy.target(current.session, isExternalMonitor) != target) return@LaunchedEffect
        if (applied) {
            io.github.lengsukq.opaldesk.BridgeService.requestExternalDisplayRescan(0L)
            io.github.lengsukq.opaldesk.BridgeService.requestExternalDisplayRescan(350L)
        } else if (degrees != 0) {
            Toast.makeText(ctx, ctx.getString(R.string.display_wired_rotation_failed), Toast.LENGTH_LONG).show()
        }
    }
}
