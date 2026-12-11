package io.github.lengsukq.opaldesk.compositor

import org.junit.Assert.*
import org.junit.Test

class FullscreenPillPositionTest {
    @Test fun startsCenteredAtTopAndClampsDrag() {
        assertEquals(300, FullscreenPillPosition.offset(.5f, 1000, 400))
        assertEquals(0, FullscreenPillPosition.offset(0f, 800, 50))
        assertEquals(1f, FullscreenPillPosition.move(.5f, 900f, 1000, 400), .001f)
        assertEquals(0f, FullscreenPillPosition.move(.5f, -900f, 1000, 400), .001f)
    }
    @Test fun resizeAndCollapseRemainWithinViewport() {
        assertEquals(600, FullscreenPillPosition.offset(1f, 1000, 400))
        assertEquals(896, FullscreenPillPosition.offset(1f, 1000, 104))
        assertEquals(0, FullscreenPillPosition.offset(1f, 200, 400))
        assertEquals(.5f, FullscreenPillPosition.move(.5f, 100f, 200, 400), .001f)
    }
    @Test fun deltaUsesAvailableTravel() {
        assertEquals(.5f, FullscreenPillPosition.move(.25f, 150f, 1000, 400), .001f)
        assertEquals(.25f, FullscreenPillPosition.move(.25f, Float.NaN, 1000, 400), .001f)
    }
}
