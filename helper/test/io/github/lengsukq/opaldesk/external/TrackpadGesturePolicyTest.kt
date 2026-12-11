package io.github.lengsukq.opaldesk.external

import org.junit.Assert.*
import org.junit.Test

class TrackpadGesturePolicyTest {
    @Test fun secondTapRequiresRealPreviousTap() {
        assertFalse(TrackpadGesturePolicy.isSecondTap(0, 100, 300))
        assertTrue(TrackpadGesturePolicy.isSecondTap(1000, 1200, 300))
        assertFalse(TrackpadGesturePolicy.isSecondTap(1000, 1400, 300))
        assertFalse(TrackpadGesturePolicy.isSecondTap(1000, 999, 300))
    }
    @Test fun stationaryEdgeTapClicksWithoutWaitingButScrollingNeverClicks() {
        assertTrue(TrackpadGesturePolicy.edgeScroll(370f, 400, 40f, true))
        assertTrue(TrackpadGesturePolicy.shouldClick(120, 3f, 300, 8f, false))
        assertFalse(TrackpadGesturePolicy.shouldClick(120, 3f, 300, 8f, true))
        assertFalse(TrackpadGesturePolicy.shouldClick(120, 10f, 300, 8f, false))
    }
    @Test fun stationaryJitterDoesNotInvalidateTapOrHoldButRealMotionDoes() {
        var peak = 0f
        repeat(30) { i ->
            peak = TrackpadGesturePolicy.peakDisplacement(peak, 100f, 100f, 100f + if (i % 2 == 0) 3f else -3f, 100f)
        }
        assertTrue(TrackpadGesturePolicy.isTap(150, peak, 300, 8f))
        peak = TrackpadGesturePolicy.peakDisplacement(peak, 100f, 100f, 110f, 100f)
        peak = TrackpadGesturePolicy.peakDisplacement(peak, 100f, 100f, 100f, 100f)
        assertFalse(TrackpadGesturePolicy.isTap(150, peak, 300, 8f))
    }
    @Test fun tapRespectsDistanceAndTime() {
        assertTrue(TrackpadGesturePolicy.isTap(150, 5f, 300, 8f))
        assertFalse(TrackpadGesturePolicy.isTap(150, 9f, 300, 8f))
        assertFalse(TrackpadGesturePolicy.isTap(400, 0f, 300, 8f))
    }
    @Test fun optionalEdgeDoesNotStealNarrowOrDisabledTouchpad() {
        // Existing edge gesture behavior is independent of tap displacement.
        assertTrue(TrackpadGesturePolicy.edgeScroll(370f, 400, 40f, true))
        assertFalse(TrackpadGesturePolicy.edgeScroll(370f, 400, 40f, false))
        assertFalse(TrackpadGesturePolicy.edgeScroll(100f, 110, 40f, true))
        assertFalse(TrackpadGesturePolicy.edgeScroll(300f, 400, 40f, true))
    }
    @Test fun touchSwipeCannotRestartAfterFingerLiftOrStealEdgeWheel() {
        assertTrue(TrackpadGesturePolicy.shouldBeginTouchSwipe(false, 2, 2, false))
        assertFalse(TrackpadGesturePolicy.shouldBeginTouchSwipe(true, 2, 2, false))
        assertFalse(TrackpadGesturePolicy.shouldBeginTouchSwipe(false, 2, 3, false))
        assertFalse(TrackpadGesturePolicy.shouldBeginTouchSwipe(false, 1, 2, false))
        assertFalse(TrackpadGesturePolicy.shouldBeginTouchSwipe(false, 2, 2, true))
    }
}
