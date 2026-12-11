package io.github.lengsukq.opaldesk.external

import org.junit.Assert.*
import org.junit.Test

class ExternalNavigationPolicyTest {
    private val p = ExternalNavigationPolicy

    @Test fun defaultOffLeavesOriginalOverscanUnchanged() {
        assertEquals(0, p.insetPx(1080, 1.5f, false))
        assertEquals(0 to 0, externalNavigationInsets(1920, 1080, 1.5f, 0 to 0, false))
        assertEquals(30 to 24, externalNavigationInsets(1920, 1080, 1.5f, 30 to 24, true))
        assertEquals(12 to 12, externalNavigationInsets(1920, 1080, 1.5f, 0 to 0, true))
        assertEquals(6 to 6, externalNavigationInsets(1920, 1080, 1.5f, 0 to 0, true, 4))
        assertEquals(36 to 36, externalNavigationInsets(1920, 1080, 1.5f, 0 to 0, true, 24))
        assertEquals(0 to 0, externalNavigationInsets(1920, 1080, 1.5f, 0 to 0, false, 24))
        assertEquals(10, p.insetPx(200, 4f, true, 24))
    }
    @Test fun fourFingersMustAllMoveDownNotPinchOrDragSideways() {
        assertTrue(p.fourFingerDownward(floatArrayOf(1f, 5f, -3f, 0f), floatArrayOf(64f, 80f, 70f, 65f), 64f))
        assertFalse(p.fourFingerDownward(FloatArray(3), FloatArray(3) { 80f }, 64f))
        assertFalse(p.fourFingerDownward(FloatArray(5), FloatArray(5) { 80f }, 64f))
        assertFalse(p.fourFingerDownward(FloatArray(4), floatArrayOf(80f, 70f, 20f, 80f), 64f))
        assertFalse(p.fourFingerDownward(floatArrayOf(100f, 0f, 0f, 0f), FloatArray(4) { 80f }, 64f))
        assertFalse(p.fourFingerDownward(FloatArray(4), FloatArray(4) { -80f }, 64f))
    }

    @Test fun edgesOnlyOwnReservedSpaceAndNeverCornersOrDockContent() {
        assertEquals(ExternalNavigationPolicy.Edge.LEFT, p.startEdge(4f, 400f, 1920, 1080, 20, 20))
        assertEquals(ExternalNavigationPolicy.Edge.RIGHT, p.startEdge(1918f, 400f, 1920, 1080, 20, 20))
        assertEquals(ExternalNavigationPolicy.Edge.BOTTOM, p.startEdge(960f, 1070f, 1920, 1080, 20, 20))
        assertNull(p.startEdge(20f, 400f, 1920, 1080, 20, 20))
        assertNull(p.startEdge(1899f, 400f, 1920, 1080, 20, 20))
        assertNull(p.startEdge(960f, 1040f, 1920, 1080, 20, 20))
        assertNull(p.startEdge(5f, 1070f, 1920, 1080, 20, 20))
        assertNull(p.startEdge(960f, 2f, 1920, 1080, 20, 20))
        assertNull(p.startEdge(2f, 400f, 1920, 1080, 0, 0))
    }

    @Test fun directionalThresholdRejectsTapsDiagonalAndOutwardSwipes() {
        assertEquals(ExternalNavigationAction.BACK, p.direction(ExternalNavigationPolicy.Edge.LEFT, 60f, 5f, 48f))
        assertEquals(ExternalNavigationAction.BACK, p.direction(ExternalNavigationPolicy.Edge.RIGHT, -60f, 5f, 48f))
        assertEquals(ExternalNavigationAction.HOME, p.direction(ExternalNavigationPolicy.Edge.BOTTOM, 5f, -60f, 48f))
        assertEquals(ExternalNavigationAction.NEXT, p.direction(ExternalNavigationPolicy.Edge.BOTTOM, -60f, 5f, 48f))
        assertEquals(ExternalNavigationAction.PREVIOUS, p.direction(ExternalNavigationPolicy.Edge.BOTTOM, 60f, 5f, 48f))
        assertNull(p.direction(ExternalNavigationPolicy.Edge.LEFT, 10f, 0f, 48f))
        assertNull(p.direction(ExternalNavigationPolicy.Edge.LEFT, -100f, 0f, 48f))
        assertNull(p.direction(ExternalNavigationPolicy.Edge.BOTTOM, 60f, -60f, 48f))
        assertNull(p.direction(ExternalNavigationPolicy.Edge.BOTTOM, 0f, 100f, 48f))
        assertNull(p.direction(ExternalNavigationPolicy.Edge.BOTTOM, Float.NaN, 0f, 48f))
    }

    @Test fun overviewRequiresStationaryHoldAfterUpwardSwipe() {
        assertEquals(ExternalNavigationAction.HOME, p.finish(ExternalNavigationAction.HOME, 319L))
        assertEquals(ExternalNavigationAction.OVERVIEW, p.finish(ExternalNavigationAction.HOME, 320L))
        assertEquals(ExternalNavigationAction.NEXT, p.finish(ExternalNavigationAction.NEXT, 1000L))
        assertNull(p.finish(null, 1000L))
    }
}
