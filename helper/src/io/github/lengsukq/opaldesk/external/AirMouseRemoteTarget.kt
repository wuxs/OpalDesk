package io.github.lengsukq.opaldesk.external

import android.os.IBinder
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol

internal data class AirMousePacket(val action: Int, val x: Float, val y: Float,
    val h: Float = 0f, val v: Float = 0f, val buttons: Int = 0)

/** Latest positions can replace each other; button edges are ordered barriers. */
internal class AirMousePacketQueue {
    private val items = ArrayDeque<AirMousePacket>()
    fun offer(packet: AirMousePacket): Boolean {
        val last = items.lastOrNull()
        if (last != null && last.action == packet.action && last.buttons == packet.buttons) {
            if (packet.action == MotionEvent.ACTION_MOVE || packet.action == MotionEvent.ACTION_HOVER_MOVE) {
                items.removeLast()
            } else if (packet.action == MotionEvent.ACTION_SCROLL) {
                items.removeLast()
                items.addLast(packet.copy(h = (last.h+packet.h).coerceIn(-12f,12f),
                    v = (last.v+packet.v).coerceIn(-12f,12f)))
                return true
            }
        }
        if (items.size >= 32) return false
        items.addLast(packet)
        return true
    }
    fun poll(): AirMousePacket? = items.removeFirstOrNull()
    fun isEmpty(): Boolean = items.isEmpty()
    fun cancel(packet: AirMousePacket) {
        items.clear()
        items.addLast(packet.copy(action = MotionEvent.ACTION_CANCEL, h = 0f, v = 0f, buttons = 0))
    }
}

/** Air-only bounded IPC queue. Synchronous acknowledgements enforce downstream backpressure. */
internal class AirMouseRemoteTarget(
    private val displayId: Int,
    private val service: IBinder?,
    private val validSession: () -> Boolean,
    private val bounds: () -> Pair<Int,Int>,
    private val cursor: () -> Offset,
    private val updateCursor: (Offset) -> Unit,
) : AirMouseTarget {
    private val queue = AirMousePacketQueue()
    private val ownerToken = SystemClock.elapsedRealtimeNanos().coerceAtLeast(1L)
    private var draining = false
    private var generation = 0L
    private var submitted = false
    private var primary = false
    @Volatile private var healthy = true
    private fun isCurrent() = BridgeClient.isCurrentBinderFast(service) && validSession()
    override fun isAvailable() = healthy && isCurrent()

    override fun move(dx: Float, dy: Float) {
        if (!isAvailable()) return
        val (w,h) = bounds()
        val current = cursor()
        val (x,y) = ExternalTrackpadPolicy.clampCursorPosition(current.x+dx,current.y+dy,w,h)
        updateCursor(Offset(x,y))
        enqueue(AirMousePacket(if (primary) MotionEvent.ACTION_MOVE else MotionEvent.ACTION_HOVER_MOVE,
            x,y,buttons = if (primary) MotionEvent.BUTTON_PRIMARY else 0))
    }

    override fun primary(down: Boolean) {
        if (!isAvailable() || primary == down) return
        primary = down
        val p = cursor()
        enqueue(AirMousePacket(if (down) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_UP,p.x,p.y,
            buttons = if (down) MotionEvent.BUTTON_PRIMARY else 0))
    }

    override fun secondary() {
        if (!isAvailable() || primary) return
        val p = cursor()
        enqueue(AirMousePacket(MotionEvent.ACTION_DOWN,p.x,p.y,buttons = MotionEvent.BUTTON_SECONDARY))
        enqueue(AirMousePacket(MotionEvent.ACTION_UP,p.x,p.y))
    }

    override fun scroll(h: Float, v: Float) {
        if (!isAvailable() || primary) return
        val p = cursor()
        enqueue(AirMousePacket(MotionEvent.ACTION_SCROLL,p.x,p.y,h,v))
    }

    override fun cancel() {
        primary = false
        val p = cursor()
        synchronized(this) {
            if (!submitted) return
            submitted = false
            generation++
            draining = false
            queue.cancel(AirMousePacket(MotionEvent.ACTION_CANCEL,p.x,p.y))
            scheduleLocked()
        }
    }

    private fun enqueue(packet: AirMousePacket) = synchronized(this) {
        if (!healthy) return@synchronized
        submitted = true
        if (!queue.offer(packet)) {
            healthy = false
            queue.cancel(packet)
        }
        scheduleLocked()
    }

    private fun scheduleLocked() {
        if (draining) return
        draining = true
        val epoch = generation
        BridgeClient.inputExec.execute {
            val packet = synchronized(this) {
                if (epoch != generation) return@execute
                queue.poll() ?: run { draining = false; return@execute }
            }
            val binder = service
            val ok = binder != null && isCurrent() && BridgeClient.transact(binder, BridgeProtocol.Tx.INJECT_REMOTE_TRACKPAD,
                    oneway = false, writeArgs = {
                        it.writeInt(packet.action)
                        it.writeFloat(packet.x); it.writeFloat(packet.y)
                        it.writeFloat(packet.h); it.writeFloat(packet.v)
                        it.writeInt(packet.buttons)
                        it.writeInt(displayId)
                        it.writeLong(ownerToken)
                    }) { it.readInt() != 0 } == true
            synchronized(this) {
                if (epoch != generation) return@synchronized
                draining = false
                // Rejected hover/cancel can be normal while another input owner is active.
                if (!ok && (packet.action == MotionEvent.ACTION_DOWN || packet.action == MotionEvent.ACTION_UP ||
                        packet.action == MotionEvent.ACTION_MOVE)) {
                    healthy = false
                    queue.cancel(packet)
                }
                // Yield to already queued non-air input work between packets.
                if (!queue.isEmpty()) scheduleLocked()
            }
        }
    }
}
