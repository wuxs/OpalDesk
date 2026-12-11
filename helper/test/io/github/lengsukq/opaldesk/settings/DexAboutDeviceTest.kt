package io.github.lengsukq.opaldesk.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DexAboutDeviceTest {
    @Test fun hidesMissingDeviceFieldsWithoutReplacingTheOemModelName() {
        listOf(null, "", "  ", " UnKnOwN ").forEach { assertNull(aboutReportedValue(it)) }
        assertEquals("SM-S9380", aboutReportedValue(" SM-S9380 "))
    }

    @Test fun onlyReportsFullSizeOnTheSameNonPrimaryDisplay() {
        assertNull(verifiedAboutDesktopPixels(0, 0, 1080, 2400, 1080, 2400))
        assertNull(verifiedAboutDesktopPixels(2, 0, 1920, 1080, 1920, 1080))
        assertNull(verifiedAboutDesktopPixels(2, 2, 1280, 720, 1920, 1080))
        assertNull(verifiedAboutDesktopPixels(2, 2, 1920, 1056, 1920, 1080))
        assertNull(verifiedAboutDesktopPixels(2, 2, 0, 0, 0, 0))
        assertEquals(AboutDisplayPixels(1920, 1080), verifiedAboutDesktopPixels(2, 2, 1920, 1080, 1920, 1080))
        assertEquals(AboutDisplayPixels(1080, 1920), verifiedAboutDesktopPixels(2, 2, 1080, 1920, 1080, 1920))
    }
}
