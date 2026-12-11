package io.github.lengsukq.opaldesk.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopChromeAppearanceTest {
    @Test fun defaultsAndBoundariesAreStable() {
        val defaults = DesktopChromeAppearance()
        assertEquals(100, defaults.speed)
        assertEquals(2, defaults.shrink)
        assertEquals(100, defaults.glass)
        assertEquals(defaults, defaults.normalized())
        assertEquals(DesktopChromeAppearance(125, 6, 125), DesktopChromeAppearance(121, 90, 150).normalized())
        assertEquals(DesktopChromeAppearance(0, 0, 0), DesktopChromeAppearance(-9, -2, -44).normalized())
    }

    @Test fun fasterMeansShorterAndOffIsImmediate() {
        assertEquals(240, DesktopChromeAppearance().duration(240))
        assertEquals(480, DesktopChromeAppearance(speed = 50).duration(240))
        assertEquals(120, DesktopChromeAppearance(speed = 200).duration(240))
        assertEquals(0, DesktopChromeAppearance(speed = 0).duration(240))
        assertEquals(0, DesktopChromeAppearance().closeDuration(160, 0f))
    }

    @Test fun closingLeavesRenderFenceHeadroomRegardlessOfSystemScale() {
        assertEquals(160, DesktopChromeAppearance().closeDuration(160, 1f))
        assertEquals(80, DesktopChromeAppearance(speed = 200).closeDuration(160, 1.5f))
        for (speed in 0..200 step 25) for (scale in listOf(.5f, 1f, 1.5f, 2f, 5f, 10f)) {
            val millis = DesktopChromeAppearance(speed = speed).closeDuration(160, scale)
            assertTrue(millis >= 0 && millis * scale <= 300f)
        }
    }
}
