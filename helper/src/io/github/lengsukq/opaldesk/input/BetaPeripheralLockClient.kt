package io.github.lengsukq.opaldesk.input

import android.os.IBinder
import android.os.SystemClock
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors

/** Session-only experiment, independent of the legacy IME IPC ordering. */
internal object BetaPeripheralLockClient {
    data class State(
        val enabled: Boolean = false,
        val pending: Boolean = false,
        val failed: Boolean = false,
        val bound: Int = 0,
        val transitioning: Int = 0,
        val unsupported: Int = 0,
        val recovery: Int = 0,
        val penExternal: Boolean = true,
        val touchExternal: Boolean = true,
        val diagnostics: String = "",
    )

    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()
    private val executor by lazy { Executors.newSingleThreadExecutor { r -> Thread(r, "OpalBetaLock").apply { isDaemon = true } } }
    private var epoch = 0L
    private var generation = 0L
    private var desired = false
    private var lastActive = false
    private var polling = false
    private var penExternal = true
    private var touchExternal = true

    @Synchronized
    fun reset() {
        epoch++
        desired = false
        lastActive = false
        polling = false
        penExternal = true
        touchExternal = true
        mutableState.value = State()
    }

    private fun readConfiguration(parcel: android.os.Parcel, parsed: State?): State? {
        if (parsed == null || parcel.dataAvail() != 8) return null
        return parsed.copy(penExternal = parcel.readInt() != 0, touchExternal = parcel.readInt() != 0)
    }

    @Synchronized
    fun setEnabled(enabled: Boolean) {
        if (mutableState.value.pending || (desired == enabled && !mutableState.value.failed)) return
        val service = BridgeClient.getService() ?: return
        desired = enabled
        lastActive = BridgeClient.activeDexSessionTags.isNotEmpty()
        send(service, enabled, lastActive)
    }

    @Synchronized
    fun setRouting(pen: Boolean, touch: Boolean) {
        if (mutableState.value.pending || !desired) return
        val service = BridgeClient.getService() ?: return
        penExternal = pen
        touchExternal = touch
        lastActive = BridgeClient.activeDexSessionTags.isNotEmpty()
        send(service, desired, lastActive)
    }

    @Synchronized
    fun onSessionChanged() {
        if (!desired) return
        val active = BridgeClient.activeDexSessionTags.isNotEmpty()
        if (active == lastActive) return
        val service = BridgeClient.getService() ?: return
        lastActive = active
        send(service, desired, active)
    }

    private fun send(service: IBinder, enabled: Boolean, active: Boolean) {
        val connection = epoch
        generation = maxOf(generation + 1L, SystemClock.elapsedRealtimeNanos())
        val sequence = generation
        val pen = penExternal
        val touch = touchExternal
        mutableState.value = mutableState.value.copy(pending = true, failed = false)
        executor.execute {
            synchronized(this) {
                if (connection != epoch || BridgeClient.getService() !== service) return@execute
            }
            val result = BridgeClient.transact(
                service, BridgeProtocol.Tx.SET_BETA_PERIPHERAL_LOCK, oneway = false,
                writeArgs = {
                    it.writeInt(if (enabled) 1 else 0)
                    it.writeInt(if (active) 1 else 0)
                    it.writeLong(sequence)
                    it.writeInt(if (pen) 1 else 0)
                    it.writeInt(if (touch) 1 else 0)
                },
            ) {
                val ok = it.readInt() != 0
                ok to readConfiguration(it, parse(it.readString()))
            }
            synchronized(this) {
                if (connection == epoch && sequence == generation && BridgeClient.getService() === service) {
                    val actual = result?.second
                    mutableState.value = (actual ?: mutableState.value).copy(pending = false,
                        failed = result?.first != true || actual == null,
                        penExternal = actual?.penExternal ?: mutableState.value.penExternal,
                        touchExternal = actual?.touchExternal ?: mutableState.value.touchExternal,
                        diagnostics = mutableState.value.diagnostics)
                    desired = actual?.enabled ?: enabled
                    penExternal = mutableState.value.penExternal
                    touchExternal = mutableState.value.touchExternal
                }
            }
        }
    }

    @Synchronized
    fun refreshStatus(includeDiagnostics: Boolean = false) {
        if (polling || mutableState.value.pending) return
        val service = BridgeClient.getService() ?: return
        val connection = epoch
        val sequence = generation
        polling = true
        executor.execute {
            val actual = BridgeClient.transact(service, BridgeProtocol.Tx.GET_BETA_PERIPHERAL_STATE,
                oneway = false, writeArgs = { it.writeInt(if (includeDiagnostics) 1 else 0) }) {
                val parsed = parse(it.readString())
                val diagnostics = if (it.dataAvail() > 0) it.readString().orEmpty() else ""
                readConfiguration(it, parsed)?.copy(diagnostics = diagnostics)
            }
            synchronized(this) {
                if (connection == epoch) {
                    polling = false
                    if (sequence == generation && BridgeClient.getService() === service && actual != null) {
                        mutableState.value = actual.copy(failed = mutableState.value.failed,
                            diagnostics = if (includeDiagnostics) actual.diagnostics else mutableState.value.diagnostics)
                        desired = actual.enabled
                        penExternal = actual.penExternal
                        touchExternal = actual.touchExternal
                    }
                }
            }
        }
    }

    private fun parse(value: String?): State? {
        val parts = value?.split(",") ?: return null
        if (parts.size != 5) return null
        val numbers = parts.map { it.toIntOrNull() ?: return null }
        return State(enabled = numbers[0] == 1, bound = numbers[1],
            transitioning = numbers[2], unsupported = numbers[3], recovery = numbers[4])
    }
}
