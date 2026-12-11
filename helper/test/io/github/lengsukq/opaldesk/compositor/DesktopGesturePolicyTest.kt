package io.github.lengsukq.opaldesk.compositor

import org.junit.Assert.*
import org.junit.Test

class DesktopGesturePolicyTest {
    @Test fun directionalGesturesRequireDominantAxisAndThreshold() {
        assertEquals(DesktopGesture.OVERVIEW, DesktopGesturePolicy.classify(12f,-75f,1f))
        assertEquals(DesktopGesture.PREVIOUS_GROUP, DesktopGesturePolicy.classify(80f,8f,1f))
        assertEquals(DesktopGesture.NEXT_GROUP, DesktopGesturePolicy.classify(-80f,8f,1f))
        assertNull(DesktopGesturePolicy.classify(65f,65f,1f))
        assertNull(DesktopGesturePolicy.classify(12f,12f,1f))
        assertNull(DesktopGesturePolicy.classify(Float.NaN,0f,1f))
    }
    @Test fun pinchDoesNotOverrideSwipe() {
        assertEquals(DesktopGesture.SHOW_DESKTOP, DesktopGesturePolicy.classify(5f,5f,.6f))
        assertEquals(DesktopGesture.NEXT_GROUP, DesktopGesturePolicy.classify(-90f,2f,.6f))
        assertNull(DesktopGesturePolicy.classify(5f,5f,.8f))
    }
}
