package io.github.lengsukq.opaldesk.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopChromeGlassTest {
    @Test fun suspendedBackdropAlwaysProducesAnOpaqueFilm() {
        for (dark in listOf(false, true)) for (plane in DesktopGlassPlane.entries) {
            val tint = Color(0x6240607E)
            assertEquals(tint.copy(alpha = 1f), desktopGlassTint(tint, plane, dark, active = false))
        }
    }

    @Test fun materialHasVisibleRangeWithoutExtraBlur() {
        for (dark in listOf(false, true)) {
            val tint = defaultOpalColors(dark).glassMenuBarBottom
            val opaque = desktopGlassTint(tint, DesktopGlassPlane.BAR, dark, true, 0)
            val glass = desktopGlassTint(tint, DesktopGlassPlane.BAR, dark, true, 125)
            assertTrue(opaque.alpha - glass.alpha >= .07f)
        }
    }

    @Test fun contrastSurvivesOppositeWallpaperAtBothGradientStops() {
        for (dark in listOf(false, true)) {
            val c = defaultOpalColors(dark)
            val backdrop = if (dark) Color.White else Color.Black
            for (plane in DesktopGlassPlane.entries) {
                val top = if (plane == DesktopGlassPlane.BAR) c.glassMenuBarTop else c.glassPopoverTop
                val bottom = if (plane == DesktopGlassPlane.BAR) c.glassMenuBarBottom else c.glassPopoverBottom
                for (strength in 0..125 step 5) for (tint in listOf(top, bottom)) {
                    var painted = desktopGlassTint(tint, plane, dark, active = true, transparency = strength).compositeOver(backdrop)
                    // Worst upper-left overlap of both white specular passes in liquidGlassSurface.
                    if (strength != 0 && plane != DesktopGlassPlane.BAR && dark) {
                        val highlights = desktopGlassHighlights(dark, strength)
                        painted = c.glassSpecularTop.copy(alpha = c.glassSpecularTop.alpha * highlights).compositeOver(painted)
                        painted = Color.White.copy(alpha = 0.10f * highlights).compositeOver(painted)
                    }
                    for (ink in listOf(c.textPrimary, c.textSecondary)) {
                        val a = painted.luminance()
                        val b = ink.luminance()
                        val contrast = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
                        assertTrue("dark=$dark plane=$plane strength=$strength contrast=$contrast", contrast >= 4.5f)
                    }
                }
            }
        }
    }

    @Test fun zeroIsOpaqueAndIncreasingStrengthNeverReversesTransparency() {
        val tint = Color(0x6640607E)
        for (dark in listOf(false, true)) for (plane in DesktopGlassPlane.entries) {
            assertEquals(tint.copy(alpha = 1f), desktopGlassTint(tint, plane, dark, true, 0))
            var previous = 1f
            for (strength in 0..125 step 5) {
                val film = desktopGlassTint(tint, plane, dark, true, strength)
                assertTrue(film.alpha <= previous)
                previous = film.alpha
            }
        }
    }

    @Test fun windowMenusHaveMoreCoverThanDesktopMenusWithoutChangingThePaletteHue() {
        val tint = defaultOpalColors(false).glassPopoverBottom
        val menu = desktopGlassTint(tint, DesktopGlassPlane.MENU, false, true)
        val window = desktopGlassTint(tint, DesktopGlassPlane.WINDOW_MENU, false, true)
        assertTrue(window.alpha > menu.alpha)
        assertEquals(tint.copy(alpha = window.alpha), window)
        assertEquals(Color.White, desktopGlassTint(Color.White, DesktopGlassPlane.BAR, false, true))
        // A dark custom tint in a light theme cannot achieve the contrast
        // target by making it more transparent over black. Stay opaque.
        assertEquals(1f, desktopGlassTint(Color(0x6640607E), DesktopGlassPlane.MENU, false, true).alpha)
    }
}
