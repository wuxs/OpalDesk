package io.github.lengsukq.opaldesk.compositor

import org.junit.Assert.*
import org.junit.Test

class RegionScreenshotGeometryTest {
    private val fit = RegionScreenshotGeometry.fit(1920, 1080, 960, 640)!!
    @Test fun fitAndReverseDragInLetterbox() {
        assertEquals(50.0, fit.top, 0.0)
        val a = fit.point(150.0, 150.0, false)!!
        val b = fit.point(25.0, 60.0, true)!!
        assertEquals(CropBox(50, 20, 300, 200), fit.box(a,b))
        assertEquals(fit.box(a,b), fit.box(b,a))
    }
    @Test fun ignoreOutsideStartAndClampOutsideFinish() {
        assertNull(fit.point(100.0,49.0,false))
        val start = fit.point(0.0, 50.0, false)!!
        val end = fit.point(1800.0,1900.0,true)!!
        assertEquals(CropBox(0,0,1920,1080), fit.box(start,end))
    }
    @Test fun preserveEdgesOnPortraitAndFractionalScale() {
        val portrait = RegionScreenshotGeometry.fit(101, 301, 400, 200)!!
        assertNull(portrait.point(0.0,100.0,false))
        val a = portrait.point(portrait.left, portrait.top, false)!!
        val b = portrait.point(portrait.right, portrait.bottom, true)!!
        assertEquals(CropBox(0,0,101,301), portrait.box(a,b))
        assertEquals(CropBox(1,2,5,8), portrait.box(CropPoint(1.1,2.9),CropPoint(4.1,7.2)))
    }
    @Test fun screenshotRunsOnlyAfterClosingAndOnlyOnce() {
        val shot = PendingDesktopShot()
        var count = 0
        shot.arm { count++ }
        assertEquals(0, count)
        shot.consume(open = false)?.invoke()
        shot.consume(open = false)?.invoke()
        assertEquals(1, count)
    }
    @Test fun reversedExitAndDisposalWhileOpenDoNotCapture() {
        val shot = PendingDesktopShot()
        shot.arm { fail("stale screenshot after reopen") }
        shot.visibleAgain()
        assertNull(shot.consume(open = false))
        shot.arm { fail("tab/host disposal while open") }
        assertNull(shot.consume(open = true))
        assertNull(shot.consume(open = false))
    }
    @Test fun emptySelectionDoesNotProduceBitmapBounds() {
        val a = CropPoint(2.3,3.7)
        assertNull(fit.box(a, a))
        assertNull(fit.box(a, CropPoint(2.3,108.0)))
        assertNull(fit.box(a, CropPoint(55.0,3.7)))
        assertNull(fit.point(Double.NaN, 12.0, true))
        assertNull(RegionScreenshotGeometry.fit(0, 1080, 1, 1))
        assertNull(RegionScreenshotGeometry.fit(1920, 1080, 0, 640))
    }
}
