package io.github.lengsukq.opaldesk.prefs

/** UI scale is independent of application DPI and output resolution. */
object DesktopScalePolicy {
    const val MIN_SCALE = .5f
    const val MAX_LOCAL_SCALE = 2.5f
    const val MAX_EXTERNAL_SCALE = 3f
    const val LOCAL_DEFAULT = 1f
    const val EXTERNAL_DEFAULT = 1.25f
    val localRange = MIN_SCALE..MAX_LOCAL_SCALE
    val externalRange = MIN_SCALE..MAX_EXTERNAL_SCALE

    fun sanitize(raw: Float, external: Boolean): Float =
        if (raw.isFinite()) raw.coerceIn(if (external) externalRange else localRange)
        else if (external) EXTERNAL_DEFAULT else LOCAL_DEFAULT

    /** Keep the requested preference independent of the effective viewport density. */
    fun density(base: Float, scale: Float, external: Boolean): Float =
        (base.takeIf { it.isFinite() && it > 0f } ?: 1f) * sanitize(scale, external)

    /** Leave enough logical room for recovery controls even on a narrow phone. */
    fun fitViewport(requestedDensity: Float, widthPx: Int, heightPx: Int): Float {
        if (widthPx <= 0 || heightPx <= 0) return requestedDensity
        val limit = minOf(widthPx / 280f, heightPx / 200f).coerceAtLeast(.25f)
        return requestedDensity.coerceAtMost(limit)
    }
}
