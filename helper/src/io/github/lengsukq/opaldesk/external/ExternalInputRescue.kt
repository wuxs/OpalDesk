package io.github.lengsukq.opaldesk.external

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.DesktopRenderGrant
import io.github.lengsukq.opaldesk.DesktopSessionCoordinator
import io.github.lengsukq.opaldesk.DesktopSessionPolicy
import io.github.lengsukq.opaldesk.DesktopSessionCapability
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Temporary physical peripheral routing. Does not alter the user's saved target. */
internal object ExternalInputRescue {
    private const val TIMEOUT_MS = 120_000L
    enum class Phase { SWITCHING, ACTIVE, RESTORING }
    internal data class Session(
        val displayId: Int, val epoch: Long, val requestId: Long,
        val deadline: Long, val phase: Phase, val remainingSeconds: Int,
        val grant: DesktopRenderGrant,
    )
    private val handler = Handler(Looper.getMainLooper())
    private val mutableSession = MutableStateFlow<Session?>(null)
    val session = mutableSession.asStateFlow()
    private var timeout: Runnable? = null
    private var sequence = 0L

    fun owns(displayId: Int): Boolean = mutableSession.value?.let {
        it.displayId == displayId && it.epoch == ExternalTrackpadBridge.currentSessionEpoch() &&
            BridgeClient.statusFlow.value.connected && DesktopSessionCoordinator.isCurrent(it.grant)
    } == true

    fun toggle(context: Context) {
        val ctx = context.applicationContext
        val current = mutableSession.value
        if (current != null && owns(current.displayId)) {
            restore(ctx)
            return
        }
        clear()
        val ext = ExternalTrackpadBridge.sessionFlow.value
        if (!ext.isPhysicalActive || !BridgeClient.statusFlow.value.connected) return
        if (!DesktopSessionPolicy.allows(DesktopSessionCoordinator.current(), DesktopSessionCapability.EXTERNAL_INPUT_RESCUE)) return
        val grant = DesktopSessionCoordinator.commandGrant()?.takeIf { DesktopSessionCoordinator.isCurrent(it) } ?: return
        io.github.lengsukq.opaldesk.ui.WorkstationKeyDispatcher.clearKeyOwners()
        BridgeClient.releaseLocalInputAsync()
        val active = Session(ext.displayId, ExternalTrackpadBridge.currentSessionEpoch(), ++sequence,
            SystemClock.elapsedRealtime() + TIMEOUT_MS, Phase.SWITCHING, (TIMEOUT_MS / 1000).toInt(), grant)
        mutableSession.value = active
        if (BridgeClient.statusFlow.value.hostScreenOff) BridgeClient.setHostScreenPowerAsync(true)
        BridgeClient.setTemporaryMouseTargetAsync(AppPrefs.MOUSE_TARGET_LOCAL, active.displayId) {
            if (mutableSession.value?.requestId != active.requestId ||
                mutableSession.value?.phase != Phase.SWITCHING) return@setTemporaryMouseTargetAsync
            val status = BridgeClient.statusFlow.value
            if (owns(active.displayId) && status.mouseTargetMode == AppPrefs.MOUSE_TARGET_LOCAL &&
                status.boundMouseCount == 0) {
                mutableSession.value = active.copy(phase = Phase.ACTIVE)
            } else {
                Toast.makeText(ctx, R.string.input_rescue_unavailable, Toast.LENGTH_SHORT).show()
                restore(ctx, notify = false)
            }
        }
        val task = object : Runnable {
            override fun run() {
                val current = mutableSession.value ?: return
                if (current.requestId != active.requestId) return
                if (!owns(current.displayId)) { clear(); return }
                if (current.phase == Phase.RESTORING) return
                val remaining = current.deadline - SystemClock.elapsedRealtime()
                if (remaining <= 0) { restore(ctx); return }
                mutableSession.value = current.copy(remainingSeconds = ((remaining + 999) / 1000).toInt())
                handler.postDelayed(this, 1000)
            }
        }
        timeout = task
        handler.postDelayed(task, 1000)
    }

    fun restore(context: Context, notify: Boolean = true) {
        val active = mutableSession.value ?: return
        if (active.phase == Phase.RESTORING) return
        if (!owns(active.displayId)) { clear(); return }
        timeout?.let(handler::removeCallbacks)
        mutableSession.value = active.copy(phase = Phase.RESTORING)
        val saved = AppPrefs.getMouseTarget(context)
        BridgeClient.setMouseTargetAsync(saved, active.displayId) {
            if (mutableSession.value?.requestId != active.requestId) return@setMouseTargetAsync
            val confirmed = owns(active.displayId) && BridgeClient.statusFlow.value.mouseTargetMode == saved
            clear()
            if (notify) Toast.makeText(context.applicationContext,
                if (confirmed) R.string.input_rescue_restored else R.string.input_rescue_unavailable,
                Toast.LENGTH_SHORT).show()
        }
    }

    fun clear() {
        timeout?.let(handler::removeCallbacks)
        timeout = null
        mutableSession.value = null
    }
}
