package io.github.lengsukq.opaldesk.compositor

import kotlin.math.abs

/** Bounded magnification inside fixed Dock slots: no remeasurement or moving hit targets. */
internal object DockMotionPolicy {
    fun magnification(index: Int, hoveredIndex: Int, tileDp: Float, iconDp: Float): Float {
        if (hoveredIndex < 0 || iconDp <= 0f) return 1f
        val desired = when (abs(index - hoveredIndex)) {
            0 -> 1.18f
            1 -> 1.09f
            2 -> 1.035f
            else -> 1f
        }
        return desired.coerceAtMost((tileDp / iconDp).coerceAtLeast(1f))
    }
}
