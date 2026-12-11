package io.github.lengsukq.opaldesk.compositor

import kotlin.math.roundToInt

/** Relative travel keeps the pill reachable after expansion, collapse and display resize. */
internal object FullscreenPillPosition {
    fun offset(fraction: Float, viewport: Int, child: Int): Int =
        (fraction.coerceIn(0f, 1f) * travel(viewport, child)).roundToInt()

    fun move(fraction: Float, delta: Float, viewport: Int, child: Int): Float {
        val range = travel(viewport, child)
        return if (range == 0 || !delta.isFinite()) fraction.coerceIn(0f, 1f)
        else (fraction + delta / range).coerceIn(0f, 1f)
    }

    private fun travel(viewport: Int, child: Int) = (viewport - child.coerceAtLeast(0)).coerceAtLeast(0)
}
