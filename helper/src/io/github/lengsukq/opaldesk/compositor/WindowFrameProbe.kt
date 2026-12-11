package io.github.lengsukq.opaldesk.compositor

import android.view.Choreographer
import io.github.lengsukq.opaldesk.diagnostics.OpalLogStore
import kotlin.math.ceil

internal class FrameIntervalStats(refreshRate: Float, private val limit: Int = 600) {
    private val budgetNs = 1_000_000_000.0 / refreshRate.takeIf { it.isFinite() && it in 24f..360f }.let { it ?: 60f }
    private val samples = LongArray(limit.coerceAtLeast(1))
    private var previous = -1L
    private var size = 0
    val full: Boolean get() = size >= samples.size

    fun frame(nanos: Long) {
        if (previous >= 0 && nanos > previous && !full) samples[size++] = nanos - previous
        previous = nanos
    }

    data class Summary(val count: Int, val averageMs: Double, val p50Ms: Double, val p95Ms: Double,
        val maxMs: Double, val overBudget: Int)

    fun summary(): Summary? {
        if (size == 0) return null
        val sorted = samples.copyOf(size).apply { sort() }
        fun percentile(p: Double) = sorted[(ceil(size * p).toInt() - 1).coerceIn(0, size - 1)] / 1_000_000.0
        return Summary(size, sorted.average() / 1_000_000.0, percentile(.5), percentile(.95),
            sorted.last() / 1_000_000.0, sorted.count { it > budgetNs * 1.5 })
    }
}

/** Bounded, gesture-scoped callback timing. This is a UI frame cadence proxy, not scanout latency. */
internal class WindowFrameProbe(private val operation: String, private val windowId: Int, refreshRate: Float) {
    private val stats = FrameIntervalStats(refreshRate)
    private val choreographer = Choreographer.getInstance()
    private var running = true
    private val callback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            stats.frame(frameTimeNanos)
            if (!stats.full) choreographer.postFrameCallback(this)
        }
    }

    init { choreographer.postFrameCallback(callback) }

    fun finish(committed: Boolean) {
        if (!running) return
        running = false
        choreographer.removeFrameCallback(callback)
        val s = stats.summary() ?: return
        OpalLogStore.i("WindowMotion", "op=$operation wid=$windowId committed=$committed truncated=${stats.full} " +
            "samples=${s.count} avgMs=${s.averageMs.toInt()} p50Ms=${s.p50Ms.toInt()} " +
            "p95Ms=${s.p95Ms.toInt()} maxMs=${s.maxMs.toInt()} missedBudget=${s.overBudget}")
    }
}
