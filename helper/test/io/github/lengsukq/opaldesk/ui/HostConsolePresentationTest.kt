package io.github.lengsukq.opaldesk.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.github.lengsukq.opaldesk.prefs.DesktopAccent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HostConsolePresentationTest {
    @Test fun staleSessionFlagsCannotBypassActivation() {
        assertEquals(HostSessionStage.OFFLINE, hostSessionStage(false, true, true, true, true))
    }

    @Test fun activeSessionsKeepTheirControlsWhenReactivationIsPending() {
        assertEquals(HostSessionStage.REMOTE_DESKTOP, hostSessionStage(true, true, true, true, true))
        assertEquals(HostSessionStage.REMOTE_APP, hostSessionStage(true, true, false, false, true))
        assertEquals(HostSessionStage.EXTERNAL, hostSessionStage(true, false, false, true, true))
        assertEquals(HostSessionStage.REACTIVATE, hostSessionStage(true, false, false, false, true))
        assertEquals(HostSessionStage.READY, hostSessionStage(true, false, false, false, false))
    }

    @Test fun glassIsOpaqueAtZeroAndBoundedUnderTextEvenAtMaximum() {
        HostSurface.entries.forEach { plane ->
            assertEquals(1f, hostSurfaceAlpha(plane, -1), 0f)
            assertEquals(1f, hostSurfaceAlpha(plane, 0), 0f)
            assertTrue(hostSurfaceAlpha(plane, 50) > hostSurfaceAlpha(plane, 100))
            assertTrue(hostSurfaceAlpha(plane, 125) >= .81f)
            assertEquals(hostSurfaceAlpha(plane, 125), hostSurfaceAlpha(plane, 180), 0f)
        }
    }

    @Test fun actionAndNavigationAccentsRetainReadableForegroundInAllThemes() {
        for (accent in DesktopAccent.entries) for (dark in listOf(false, true)) {
            val tint = accent.color(dark, 0)
            val shelf = defaultOpalColors(dark).bgElevated
            for (against in listOf(Color.White, shelf)) {
                val base = against.luminance()
                val ink = hostReadableAccent(tint, against).luminance()
                val contrast = (maxOf(ink, base) + .05f) / (minOf(ink, base) + .05f)
                assertTrue("contrast for $accent, dark=$dark: $contrast", contrast >= 4.5f)
            }
        }
    }

    @Test fun tabletUsesInlineLaunchAndLabelsButSplitViewAndLargeTypeStack() {
        assertTrue(hostHeroSideBySide(620f, 1f))
        assertFalse(hostHeroSideBySide(350f, 1f))
        assertFalse(hostHeroSideBySide(700f, 1.6f))
        assertTrue(hostNavInline(660f, 1f))
        assertFalse(hostNavInline(510f, 1f))
        assertFalse(hostNavInline(680f, 1.6f))
    }

    @Test fun navUsesScrollableLabelsRatherThanSqueezingOnNarrowOrLargeText() {
        assertFalse(hostNavOverflows(340f, 1f))
        assertTrue(hostNavOverflows(270f, 1f))
        assertTrue(hostNavOverflows(340f, 1.8f))
    }
}
