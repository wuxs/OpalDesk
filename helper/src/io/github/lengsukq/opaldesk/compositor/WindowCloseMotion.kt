package io.github.lengsukq.opaldesk.compositor

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateMapOf

/** Each batch dispatches exactly once, whether the live fade finishes or the host disappears. */
internal class CloseMotionBatch(ids: Set<Int>) {
    private val waiting = ids.toMutableSet()
    var dispatched = false
        private set
    fun ready(id: Int): Boolean {
        waiting.remove(id)
        return waiting.isEmpty() && finish()
    }
    fun finish(): Boolean {
        if (dispatched) return false
        dispatched = true
        return true
    }
}

/**
 * Main-thread close intents own only IDs and bounded callbacks, never a View or bitmap.
 * The actual window stays mounted until its entire chrome and Surface have faded.
 */
internal object WindowCloseMotion {
    private const val ANIMATION_FALLBACK_MS = 500L
    private const val ACK_TIMEOUT_MS = 2500L
    private val handler = Handler(Looper.getMainLooper())
    private val tokens = mutableStateMapOf<Int, Long>()
    private var generation = 0L

    private class Request(val ids: Set<Int>, val batch: CloseMotionBatch, val submit: (() -> Unit) -> Unit) {
        lateinit var fallback: Runnable
        lateinit var expiry: Runnable
    }
    private val requests = mutableMapOf<Long, Request>()

    fun token(id: Int): Long? = tokens[id]

    /** Returns false when no mounted live window can animate; caller dispatches immediately. */
    fun begin(ids: Set<Int>, closeAll: Boolean = false, submit: (() -> Unit) -> Unit): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) return false
        val visible = ids.filterTo(linkedSetOf()) { WindowExitMotionRegistry.canAnimateClose(it) }
        if (visible.isEmpty()) return false
        val fresh = visible.filterTo(linkedSetOf()) { it !in tokens }
        // Duplicate single-window close gestures must not enqueue duplicate IPC.
        if (fresh.isEmpty() && !closeAll && ids.size == 1) return true
        if (fresh.isEmpty()) return false
        val token = ++generation
        val req = Request(fresh, CloseMotionBatch(fresh), submit)
        req.fallback = Runnable { if (req.batch.finish()) dispatch(token, req) }
        req.expiry = Runnable { clear(token) }
        requests[token] = req
        fresh.forEach { tokens[it] = token }
        handler.postDelayed(req.fallback, ANIMATION_FALLBACK_MS)
        return true
    }

    fun ready(id: Int, token: Long) {
        val req = requests[token] ?: return
        if (tokens[id] == token && req.batch.ready(id)) dispatch(token, req)
    }

    private fun dispatch(token: Long, req: Request) {
        handler.removeCallbacks(req.fallback)
        handler.postDelayed(req.expiry, ACK_TIMEOUT_MS)
        // Failure callback can arrive from the Bridge IO executor.
        req.submit { handler.post { clear(token) } }
    }

    /** Release hidden windows on rejection or bounded acknowledgement timeout. */
    private fun clear(token: Long) {
        val req = requests.remove(token) ?: return
        handler.removeCallbacks(req.fallback)
        handler.removeCallbacks(req.expiry)
        req.ids.forEach { if (tokens[it] == token) tokens.remove(it) }
    }

    fun reconcile(knownIds: Set<Int>, connected: Boolean) {
        if (!connected) {
            requests.keys.toList().forEach(::clear)
            return
        }
        requests.toMap().forEach { (token, req) ->
            if (req.ids.none { it in knownIds } && req.batch.dispatched) clear(token)
        }
    }
}
