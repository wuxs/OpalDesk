package io.github.lengsukq.opalcast.net

/** Carried across endpoints for one logical device's outage; never shared across devices. */
internal class BackgroundRouteRetry {
    private var attempts = 0
    private val failed = linkedSetOf<String>() // oldest failure first

    fun nextDelayMillis(): Long? {
        if (attempts >= 5) return null
        return 5_000L shl (attempts++).coerceAtMost(3)
    }

    fun nextRoute(current: String, eligible: Set<String>): String? {
        failed.remove(current)
        failed.add(current)
        return eligible.firstOrNull { it !in failed } ?: failed.firstOrNull { it in eligible }
    }

    fun reset() {
        attempts = 0
        failed.clear()
    }
}
