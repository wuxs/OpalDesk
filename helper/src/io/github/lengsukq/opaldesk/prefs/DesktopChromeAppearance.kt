package io.github.lengsukq.opaldesk.prefs

import kotlin.math.roundToInt

/** Values are percentages of the default finish, except shrink, which is a percentage of window size. */
data class DesktopChromeAppearance(
    val speed: Int = 100,
    val shrink: Int = 2,
    val glass: Int = 100,
) {
    fun normalized() = DesktopChromeAppearance(
        speed = ((speed.coerceIn(0, 200) + 12) / 25) * 25,
        shrink = shrink.coerceIn(0, 6),
        glass = ((glass.coerceIn(0, 125) + 2) / 5) * 5,
    )

    /** Compose applies the system animator scale itself; only the user's speed belongs in the tween. */
    internal fun duration(baseMs: Int): Int =
        if (speed <= 0) 0 else (baseMs.coerceAtLeast(0) * 100f / speed).roundToInt()

    /** Leave time for two presented frames before WindowCloseMotion's independent 500 ms watchdog.
     * Only use the system multiplier to bound the deadline, not to apply it again. */
    internal fun closeDuration(baseMs: Int, systemScale: Float): Int {
        if (systemScale == 0f) return 0
        val scale = systemScale.takeIf { it.isFinite() && it > 0f } ?: 1f
        val ceiling = (300f / scale).coerceIn(0f, Int.MAX_VALUE.toFloat()).toInt()
        return minOf(duration(baseMs), ceiling)
    }
}
