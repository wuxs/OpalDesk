package io.github.lengsukq.opaldesk.external

import android.os.IBinder
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol

/** Opt-in finger gesture: ordered edges, bounded move backlog and captured transport identity. */
internal class RemoteTrackpadSwipe private constructor(
    private val binder: IBinder, private val displayId: Int, private val validSession: () -> Boolean,
) {
    private val token = SystemClock.elapsedRealtimeNanos().coerceAtLeast(1)
    private val queue = AirMouseWindowQueue { BridgeClient.inputExec.execute(it) }
    @Volatile private var failed = false
    private fun transportCurrent() = BridgeClient.isCurrentBinderFast(binder) && validSession()
    fun isCurrent() = !failed && transportCurrent()
    fun send(action: Int, pos: Offset) {
        if (action == MotionEvent.ACTION_CANCEL) queue.discardPendingMoves()
        queue.submit(if (action == MotionEvent.ACTION_MOVE) token else null) {
            if (transportCurrent() && (!failed || action == MotionEvent.ACTION_CANCEL)) {
                val ok = dispatch(action, pos)
                if (!ok && (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE)) {
                    failed = true
                    queue.discardPendingMoves()
                    // A partially delivered DOWN must be released against this exact token.
                    if (transportCurrent()) dispatch(MotionEvent.ACTION_CANCEL, pos)
                }
            }
        }
    }
    private fun dispatch(action: Int, pos: Offset): Boolean =
        BridgeClient.transact(binder, BridgeProtocol.Tx.INJECT_REMOTE_TRACKPAD,
            oneway = false, writeArgs = {
                it.writeInt(action); it.writeFloat(pos.x); it.writeFloat(pos.y)
                it.writeFloat(0f); it.writeFloat(0f)
                it.writeInt(BridgeProtocol.TRACKPAD_TOUCH_SWIPE)
                it.writeInt(displayId); it.writeLong(token)
            }) { it.readInt() != 0 } == true
    companion object {
        fun create(): RemoteTrackpadSwipe? {
            if (BridgeClient.statusFlow.value.versionState != io.github.lengsukq.opaldesk.protocol.DaemonVersionState.MATCH) return null
            val remote = BridgeClient.remoteStatusFlow.value
            val binder = BridgeClient.currentBinderFast() ?: return null
            if (!remote.hasActiveDesktopCast || remote.desktopDisplayId <= 0) return null
            return RemoteTrackpadSwipe(binder, remote.desktopDisplayId) {
                val current = BridgeClient.remoteStatusFlow.value
                current.hasActiveDesktopCast && current.desktopDisplayId == remote.desktopDisplayId &&
                    current.peerName == remote.peerName && current.sinkType == remote.sinkType
            }
        }
    }
}
