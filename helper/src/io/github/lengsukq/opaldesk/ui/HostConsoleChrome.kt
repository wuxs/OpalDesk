package io.github.lengsukq.opaldesk.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Scope the phone materials to the console. A card reused inside DeX keeps its original renderer.
private val LocalPhoneConsole = staticCompositionLocalOf { false }

@Composable
internal fun HostConsoleBackdrop(wallpaperPreset: Int, content: @Composable BoxScope.() -> Unit) {
    val glass = LocalDesktopChromeAppearance.current.glass
    CompositionLocalProvider(LocalPhoneConsole provides true) {
        OpalAmbientBackdrop(
            modifier = Modifier.fillMaxSize(),
            wallpaperPreset = wallpaperPreset,
            suspendBackdrop = glass <= 0,
            consoleScrim = true,
            content = content,
        )
    }
}

internal enum class HostSurface { SESSION, GROUP, NAVIGATION }

internal fun hostSurfaceAlpha(plane: HostSurface, glass: Int): Float {
    val openness = when (plane) {
        HostSurface.SESSION -> .10f
        HostSurface.GROUP -> .15f
        HostSurface.NAVIGATION -> .08f
    }
    return 1f - openness * glass.coerceIn(0, 125) / 100f
}

// Use the 1.0.34 glass materials. Keep the solid fallback when glass is disabled.
@Composable
internal fun Modifier.hostSurface(shape: Shape, plane: HostSurface, accent: Color? = null): Modifier {
    val c = LocalOpalColors.current
    val glass = LocalDesktopChromeAppearance.current.glass
    val base = if (c.isDark) c.bgElevated else Color.White
    val rim = if (accent != null && plane == HostSurface.GROUP) accent.copy(alpha = .30f) else c.borderHairline
    if (glass <= 0) return clip(shape).background(base).border(1.dp, rim, shape)
    val fill = if (plane == HostSurface.SESSION) OpalPalette.LiquidPopoverFill else OpalPalette.LiquidDockFill
    val glassRim = when {
        plane == HostSurface.SESSION -> OpalPalette.LiquidGlassRim
        accent != null -> Brush.verticalGradient(listOf(accent.copy(alpha = .62f), accent.copy(alpha = .18f)))
        else -> OpalPalette.LiquidGlassRim
    }
    return liquidGlassSurface(shape = shape, fill = fill, rim = glassRim,
        elevation = if (c.isDark) 12.dp else 9.dp)
}

@Composable
internal fun Modifier.consoleGroupSurface(
    shape: Shape, accent: Color? = null, fill: Brush, rim: Brush, elevation: Dp,
): Modifier = if (LocalPhoneConsole.current && LocalDesktopChromeAppearance.current.glass <= 0)
    hostSurface(shape, HostSurface.GROUP, accent)
    else liquidGlassSurface(shape = shape, fill = fill, rim = rim, elevation = elevation)

/** Keep the chosen hue; adjust only its local tone until small type clears 4.5:1. */
internal fun hostReadableAccent(accent: Color, background: Color): Color {
    val bg = background.luminance()
    fun contrast(color: Color): Float {
        val fg = color.luminance()
        return (maxOf(fg, bg) + .05f) / (minOf(fg, bg) + .05f)
    }
    if (contrast(accent) >= 4.55f) return accent
    val anchor = if (bg > .179f) Color.Black else Color.White
    var lo = 0f
    var hi = 1f
    repeat(9) {
        val mid = (lo + hi) / 2
        if (contrast(lerp(accent, anchor, mid)) < 4.55f) lo = mid else hi = mid
    }
    return lerp(accent, anchor, hi)
}

/** One bottom edge for the window, rather than a pill floating inside the system safe area. */
@Composable
internal fun Modifier.hostNavigationShelf(): Modifier {
    val c = LocalOpalColors.current
    val alpha = hostSurfaceAlpha(HostSurface.NAVIGATION, LocalDesktopChromeAppearance.current.glass)
    val film = c.bgElevated.copy(alpha = alpha)
    val hairline = c.borderSubtle
    return background(film).drawWithCache {
        onDrawBehind {
            drawLine(hairline, Offset(0f, .5f), Offset(size.width, .5f), strokeWidth = 1f)
        }
    }
}

/** Primary action follows the capsule controls from 1.0.34. */
@Composable
internal fun HostSessionLauncher(label: String, glyph: ChromeGlyph, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val accent = OpalPalette.AccentBlue
    val fill = remember(accent) { hostReadableAccent(accent, Color.White) }
    val shape = OpalShapes.capsule
    Row(modifier.widthIn(max = 340.dp).clip(shape).background(fill)
        .border(.8.dp, Color.White.copy(alpha = .24f), shape)
        .clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp)
        .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OpalGlyphIcon(glyph, tint = Color.White, size = 19.dp)
        OpalText(label, color = Color.White, fontSize = 13.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun HostSessionAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
) {
    val shape = OpalShapes.capsule
    val fill = OpalPalette.ChipFill
    Box(
        modifier = modifier.clip(shape).background(fill).border(.8.dp, OpalPalette.BorderSubtle, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        OpalText(
            text = label,
            color = if (destructive) OpalPalette.AccentDanger else OpalPalette.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
    }
}
