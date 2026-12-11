package io.github.lengsukq.opaldesk.compositor

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.protocol.WindowRect

internal data class WindowExitMotion(
    val id: Int,
    val appKey: String,
    val frame: WindowRect,
    val bitmap: Bitmap,
    val minimized: Boolean,
    val timestamp: Long,
)

/** A bounded, expiring store that owns callbacks only for the lifetime of their entries. */
internal class PendingWindowMotions<T>(
    private val capacity: Int,
    private val timeoutMs: Long,
    private val now: () -> Long,
    private val schedule: (Long, () -> Unit) -> (() -> Unit),
) {
    private class Entry<T>(val value: T, val timestamp: Long, val generation: Long, var cancel: () -> Unit = {})
    private val pending = LinkedHashMap<Int, Entry<T>>()
    private var generation = 0L

    init { require(capacity > 0 && timeoutMs > 0) }

    fun peek(id: Int): T? = pending[id]?.takeIf { now() - it.timestamp < timeoutMs }?.value

    fun put(id: Int, value: T) {
        remove(id)
        while (pending.size >= capacity) remove(pending.keys.first())
        val entry = Entry(value, now(), ++generation)
        pending[id] = entry
        // The scheduled closure holds only the key and generation, not the bitmap.
        val token = entry.generation
        entry.cancel = schedule(timeoutMs) {
            if (pending[id]?.generation == token) remove(id)
        }
    }

    fun take(id: Int): T? {
        val value = peek(id)
        remove(id)
        return value
    }

    private fun remove(id: Int) { pending.remove(id)?.cancel?.invoke() }
    fun clear() { pending.keys.toList().forEach(::remove) }

}

/** One store per desktop composition; no cross-display consumption of an exit snapshot. */
internal class WindowExitMotionStore(private val geometry: WindowVisualGeometryRegistry) {
    private val handler = Handler(Looper.getMainLooper())
    private val pending = PendingWindowMotions<WindowExitMotion>(6, 2500L, SystemClock::uptimeMillis) { delay, expire ->
        val task = Runnable { expire() }
        handler.postDelayed(task, delay)
        val cancel: () -> Unit = { handler.removeCallbacks(task) }
        cancel
    }

    var visibleIds: Set<Int> = emptySet()
    fun accepts(window: CompositorWindow, minimized: Boolean, now: Long): Boolean {
        if (window.windowId !in visibleIds) return false
        val prior = pending.peek(window.windowId)
        return prior == null || prior.minimized != minimized || now - prior.timestamp >= 250L
    }

    fun capture(window: CompositorWindow, bitmap: Bitmap, minimized: Boolean, now: Long) {
        val frame = geometry.frameOrLogical(window)
        pending.put(window.windowId, WindowExitMotion(window.windowId, window.appKey, frame, bitmap, minimized, now))
    }

    fun take(id: Int): WindowExitMotion? = pending.take(id)?.takeUnless { it.bitmap.isRecycled }
    fun clear() { pending.clear(); visibleIds = emptySet() }
}

/** The bridge publishes an intent; only currently mounted desktop sessions receive it. Main thread only. */
internal object WindowExitMotionRegistry {
    private val sessions = LinkedHashSet<WindowExitMotionStore>()
    fun canAnimateClose(id: Int): Boolean = sessions.any { id in it.visibleIds }
    fun register(store: WindowExitMotionStore) { sessions.add(store) }
    fun unregister(store: WindowExitMotionStore) { sessions.remove(store); store.clear() }

    fun capture(window: CompositorWindow, action: Int) {
        if (action != BridgeProtocol.WinAction.MINIMIZE) return
        val now = SystemClock.uptimeMillis()
        val minimized = true
        val targets = sessions.filter { it.accepts(window, minimized, now) }
        if (targets.isEmpty()) return
        // Preserve the normal thumbnail for minimized windows, without touching the resize frame.
        val bitmap = LiveWindowPreviewRegistry.captureLivePreview(window.windowId)
        if (bitmap == null || bitmap.isRecycled) return
        targets.forEach { it.capture(window, bitmap, minimized, now) }
    }
}
