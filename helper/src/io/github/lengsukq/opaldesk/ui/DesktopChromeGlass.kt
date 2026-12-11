package io.github.lengsukq.opaldesk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Static films for small text over arbitrary wallpaper. No live app sampling or new blur pass. */
internal enum class DesktopGlassPlane { BAR, MENU, WINDOW_MENU }

internal fun desktopGlassHighlights(dark: Boolean, transparency: Int): Float =
    (if (dark) .12f else .52f) * transparency.coerceIn(0, 125) / 125f

internal fun desktopGlassTint(tint: Color, plane: DesktopGlassPlane, dark: Boolean, active: Boolean, transparency: Int = 100): Color {
    if (!active || transparency <= 0) return tint.copy(alpha = 1f)
    val colors = defaultOpalColors(dark)
    val backdrop = if (dark) Color.White else Color.Black
    val primary = colors.textPrimary.luminance()
    val secondary = colors.textSecondary.luminance()
    // Determine the safe minimum once per material/slider change, not per
    // rendered frame. Include worst-case specular overlap over bright wallpaper.
    fun readable(alpha: Float): Boolean {
        var painted = tint.copy(alpha = alpha).compositeOver(backdrop)
        if (dark && plane != DesktopGlassPlane.BAR) {
            val highlights = desktopGlassHighlights(dark, 125)
            painted = colors.glassSpecularTop.copy(alpha = colors.glassSpecularTop.alpha * highlights).compositeOver(painted)
            painted = Color.White.copy(alpha = .10f * highlights).compositeOver(painted)
        }
        val background = painted.luminance()
        fun contrast(foreground: Float) =
            (maxOf(background, foreground) + .05f) / (minOf(background, foreground) + .05f)
        return contrast(primary) >= 4.55f && contrast(secondary) >= 4.55f
    }
    var lower = maxOf(tint.alpha, when (plane) {
        DesktopGlassPlane.BAR -> .72f
        DesktopGlassPlane.MENU -> .76f
        DesktopGlassPlane.WINDOW_MENU -> .82f
    })
    var upper = 1f
    if (readable(lower)) upper = lower
    else repeat(12) {
        val middle = (lower + upper) / 2f
        if (readable(middle)) upper = middle else lower = middle
    }
    val floor = if (plane == DesktopGlassPlane.WINDOW_MENU) (upper + .025f).coerceAtMost(1f) else upper
    val strength = transparency.coerceIn(0, 125) / 125f
    return tint.copy(alpha = 1f - (1f - floor) * strength)
}

@Composable
private fun desktopGlassFilm(plane: DesktopGlassPlane): Brush {
    val c = LocalOpalColors.current
    val transparency = LocalDesktopChromeAppearance.current.glass
    val active = LocalOpalGlassBackdrop.current.active && transparency > 0
    val isBar = plane == DesktopGlassPlane.BAR
    val top = if (isBar) c.glassMenuBarTop else c.glassPopoverTop
    val bottom = if (isBar) c.glassMenuBarBottom else c.glassPopoverBottom
    return remember(top, bottom, c.isDark, active, plane, transparency) {
        Brush.verticalGradient(listOf(
            desktopGlassTint(top, plane, c.isDark, active, transparency),
            desktopGlassTint(bottom, plane, c.isDark, active, transparency),
        ))
    }
}

@Composable
internal fun Modifier.desktopMenuBarFilm(): Modifier = background(desktopGlassFilm(DesktopGlassPlane.BAR))

@Composable
internal fun Modifier.desktopMenuGlass(shape: Shape, elevation: Dp, overWindow: Boolean = false): Modifier {
    val c = LocalOpalColors.current
    val fill = desktopGlassFilm(if (overWindow) DesktopGlassPlane.WINDOW_MENU else DesktopGlassPlane.MENU)
    if (!LocalOpalGlassBackdrop.current.active || LocalDesktopChromeAppearance.current.glass == 0) {
        return clip(shape).background(fill).border(0.75.dp, c.borderSubtle, shape)
    }
    // The original surface already samples the cached backdrop. Keep its edge but temper
    // the two white highlights so the first row doesn't wash out in dark mode.
    return liquidGlassSurface(
        shape = shape, fill = fill, elevation = elevation,
        effectAlphaScale = desktopGlassHighlights(c.isDark, LocalDesktopChromeAppearance.current.glass),
    )
}

@Composable
internal fun Modifier.desktopTitleBarFilm(base: Color): Modifier {
    val transparency = LocalDesktopChromeAppearance.current.glass
    if (!LocalOpalGlassBackdrop.current.active || transparency == 0) return background(base)
    val c = LocalOpalColors.current
    val tint = c.glassSpecularTop
    // The focused header color animates independently. Cache the material
    // alpha against the theme, not that animated color, to avoid recalculating
    // contrast on every focus-transition frame.
    val filmAlpha = remember(c.isDark, c.glassPopoverTop, c.glassPopoverBottom, transparency) {
        maxOf(
            desktopGlassTint(c.glassPopoverTop, DesktopGlassPlane.WINDOW_MENU, c.isDark, true, transparency).alpha,
            desktopGlassTint(c.glassPopoverBottom, DesktopGlassPlane.WINDOW_MENU, c.isDark, true, transparency).alpha,
        )
    }
    val sheen = remember(tint, c.isDark, transparency) {
        Brush.verticalGradient(0f to tint.copy(alpha = tint.alpha * desktopGlassHighlights(c.isDark, transparency)), 0.6f to Color.Transparent)
    }
    return background(base.copy(alpha = filmAlpha)).background(sheen)
}
