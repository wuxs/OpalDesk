package io.github.lengsukq.opaldesk.external

/** Bounded pending MOVE/HOVER slots; click/release/cancel edges are never replaced. */
internal class AirMouseWindowQueue(private val execute: (Runnable) -> Unit) {
    private class Slot(val key: Any?, var send: () -> Unit, var discarded: Boolean = false)
    private var tail: Slot? = null
    private val pendingMoves = mutableSetOf<Slot>()

    @Synchronized
    fun submit(key: Any?, send: () -> Unit) {
        if (key != null && tail?.key == key) {
            tail?.send = send
            return
        }
        if (key != null && pendingMoves.size >= 4) return
        val slot = Slot(key,send)
        tail = if (key != null) slot else null
        if (key != null) pendingMoves.add(slot)
        execute(Runnable {
            val task = synchronized(this) {
                if (tail === slot) tail = null
                pendingMoves.remove(slot)
                slot.send.takeUnless { slot.discarded }
            }
            task?.invoke()
        })
    }

    @Synchronized
    fun breakBatch() { tail = null }

    @Synchronized
    fun discardPendingMoves() {
        pendingMoves.forEach { it.discarded = true }
        // Keep slots counted until their scheduled runnables drain.
        tail = null
    }
}
