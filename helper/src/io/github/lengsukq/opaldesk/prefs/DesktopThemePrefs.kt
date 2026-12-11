package io.github.lengsukq.opaldesk.prefs

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class DesktopAccent(val light: Long, val dark: Long) {
    DEFAULT(0xFF007AFF, 0xFF0A84FF),
    VIOLET(0xFF7048C9, 0xFFB699FF),
    TEAL(0xFF007E73, 0xFF58D6C4),
    ROSE(0xFFBC386C, 0xFFFF98BC),
    AMBER(0xFF976000, 0xFFFFCB70),
    GRAPHITE(0xFF526075, 0xFFB5C2D3),
    WALLPAPER(0xFF007AFF, 0xFF0A84FF);

    fun color(isDark: Boolean, wallpaperPreset: Int): Color {
        val choice = if (this == WALLPAPER) when (wallpaperPreset) {
            1 -> ROSE
            2 -> TEAL
            3 -> GRAPHITE
            else -> DEFAULT
        } else this
        return Color(if (isDark) choice.dark else choice.light)
    }

    companion object {
        /** Choose a legible curated hue from a bounded wallpaper sample. */
        fun fromWallpaper(path: String): DesktopAccent? {
            if (path.isBlank()) return null
            val bitmap = WallpaperStorage.loadCachedWallpaper(path)?.asAndroidBitmap() ?: return null
            if (bitmap.width < 1 || bitmap.height < 1 || bitmap.isRecycled) return null
            val bins = FloatArray(6)
            val hsv = FloatArray(3)
            var total = 0f
            for (y in 0 until 16) for (x in 0 until 16) {
                val px = bitmap.getPixel(x * (bitmap.width - 1) / 15, y * (bitmap.height - 1) / 15)
                android.graphics.Color.colorToHSV(px, hsv)
                val weight = hsv[1] * hsv[2]
                if (hsv[1] < .20f || hsv[2] < .15f) continue
                val index = when (hsv[0]) {
                    in 25f..80f -> 4
                    in 80f..190f -> 2
                    in 190f..255f -> 0
                    in 255f..300f -> 1
                    else -> 3
                }
                bins[index] += weight
                total += weight
            }
            return if (total < 5f) GRAPHITE else entries[bins.indices.maxByOrNull { bins[it] } ?: 0]
        }
    }

}

enum class DesktopIconStyle { NATIVE, ROUNDED, MONOCHROME }

data class DesktopThemeConfig(
    val accent: DesktopAccent = DesktopAccent.DEFAULT,
    val iconStyle: DesktopIconStyle = DesktopIconStyle.NATIVE,
    val localUiScale: Float = 1f,
    val desktopGestures: Boolean = false,
    val externalNavigationGestures: Boolean = false,
    val externalNavigationEdgeDp: Int = 8,
    val externalFourFingerExit: Boolean = false,
    val chrome: DesktopChromeAppearance = DesktopChromeAppearance(),
)

object DesktopThemePrefs {
    fun sanitizeNavigationEdge(dp: Int): Int = dp.coerceIn(4, 24)
    fun sanitizeScale(raw: Float): Float = DesktopScalePolicy.sanitize(raw, external = false)
    private val lock = Any()
    private var hydrated = false
    private val state = MutableStateFlow(DesktopThemeConfig())
    private val chromePreview = MutableStateFlow<DesktopChromeAppearance?>(null)
    internal val chromePreviewFlow = chromePreview.asStateFlow()

    // Preview is deliberately separate from persisted settings so a running slider
    // gesture keeps its original committed value and does not cancel itself.
    internal fun previewChrome(transform: ((DesktopChromeAppearance) -> DesktopChromeAppearance)?) {
        chromePreview.value = transform?.invoke(state.value.chrome)?.normalized()
    }
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("desktop_theme_v1", Context.MODE_PRIVATE)

    fun observe(ctx: Context): kotlinx.coroutines.flow.StateFlow<DesktopThemeConfig> {
        synchronized(lock) {
            if (!hydrated) {
                val p = prefs(ctx)
                state.value = DesktopThemeConfig(
                    accent = DesktopAccent.entries.firstOrNull { it.name == p.getString("accent", "") } ?: DesktopAccent.DEFAULT,
                    iconStyle = DesktopIconStyle.entries.firstOrNull { it.name == p.getString("iconStyle", "") } ?: DesktopIconStyle.NATIVE,
                    localUiScale = sanitizeScale(p.getFloat("localUiScale", 1f)),
                    desktopGestures = p.getBoolean("desktopGestures", false),
                    externalNavigationGestures = p.getBoolean("externalNavigationGestures", false),
                    externalNavigationEdgeDp = sanitizeNavigationEdge(p.getInt("externalNavigationEdgeDp", 8)),
                    externalFourFingerExit = p.getBoolean("externalFourFingerExit", false),
                    chrome = DesktopChromeAppearance(p.getInt("windowMotionSpeed", 100),
                        p.getInt("floatingCloseShrink", 2), p.getInt("chromeGlass", 100)).normalized(),
                )
                hydrated = true
            }
        }
        return state.asStateFlow()
    }

    fun update(ctx: Context, transform: (DesktopThemeConfig) -> DesktopThemeConfig) {
        observe(ctx)
        synchronized(lock) {
            val proposed = transform(state.value)
            val next = proposed.copy(chrome = proposed.chrome.normalized(), localUiScale = sanitizeScale(proposed.localUiScale),
                externalNavigationEdgeDp = sanitizeNavigationEdge(proposed.externalNavigationEdgeDp))
            if (next == state.value) return
            prefs(ctx).edit().putString("accent", next.accent.name).putString("iconStyle", next.iconStyle.name)
                .putFloat("localUiScale", next.localUiScale).putBoolean("desktopGestures", next.desktopGestures)
                .putBoolean("externalNavigationGestures", next.externalNavigationGestures)
                .putInt("externalNavigationEdgeDp", next.externalNavigationEdgeDp)
                .putBoolean("externalFourFingerExit", next.externalFourFingerExit)
                .putInt("windowMotionSpeed", next.chrome.speed).putInt("floatingCloseShrink", next.chrome.shrink)
                .putInt("chromeGlass", next.chrome.glass).apply()
            state.value = next
        }
    }
}
