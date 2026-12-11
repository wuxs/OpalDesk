package io.github.lengsukq.opaldesk.compositor

import org.junit.Assert.assertEquals
import org.junit.Test

class DockMotionPolicyTest {
    @Test fun magnificationDecaysByDistance() {
        assertEquals(1.18f, DockMotionPolicy.magnification(3, 3, 60f, 40f), .001f)
        assertEquals(1.09f, DockMotionPolicy.magnification(2, 3, 60f, 40f), .001f)
        assertEquals(1.09f, DockMotionPolicy.magnification(4, 3, 60f, 40f), .001f)
        assertEquals(1.035f, DockMotionPolicy.magnification(5, 3, 60f, 40f), .001f)
        assertEquals(1f, DockMotionPolicy.magnification(6, 3, 60f, 40f), .001f)
    }

    @Test fun compactSlotsAndNoHoverStaySafe() {
        assertEquals(1.05f, DockMotionPolicy.magnification(1, 1, 42f, 40f), .001f)
        assertEquals(1f, DockMotionPolicy.magnification(1, -1, 42f, 40f), .001f)
        assertEquals(1f, DockMotionPolicy.magnification(1, 1, 0f, 40f), .001f)
        assertEquals(1f, DockMotionPolicy.magnification(1, 1, 42f, 0f), .001f)
    }
}
