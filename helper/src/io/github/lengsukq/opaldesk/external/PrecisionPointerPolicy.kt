package io.github.lengsukq.opaldesk.external

import io.github.lengsukq.opaldesk.input.RectInputMatrix
import kotlin.math.hypot

/** No Android event classes, independently testable relative-to-absolute transform. */
internal object PrecisionPointerPolicy {
    fun move(x: Float, y: Float, dx: Float, dy: Float, width: Int, height: Int,
        gain: Float, acceleration: Boolean, elapsedMs: Long): Pair<Float, Float> {
        val safeGain = gain.takeIf { it.isFinite() }?.coerceIn(.1f, 5f) ?: 1f
        val sx = dx.takeIf { it.isFinite() } ?: 0f
        val sy = dy.takeIf { it.isFinite() } ?: 0f
        val velocity = hypot(sx, sy) / elapsedMs.coerceIn(1L, 50L)
        val multiplier = safeGain * if (acceleration) 1f + (velocity / 4f).coerceIn(0f, 1.5f) else 1f
        fun axis(position: Float, delta: Float, size: Int): Float {
            val bounded = RectInputMatrix.clampCursorAxis(position, size)
            // Double arithmetic avoids overflow from malformed relative input.
            return (bounded.toDouble() + delta.toDouble() * multiplier)
                .coerceIn(0.0, (size.toLong() - 1L).coerceAtLeast(0L).toDouble()).toFloat()
        }
        return axis(x, sx, width) to axis(y, sy, height)
    }
}
