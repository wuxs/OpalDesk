package io.github.lengsukq.opaldesk.external

import org.junit.Assert.*
import org.junit.Test

class PrecisionPointerPolicyTest {
    @Test fun fractionalGainRetainsSubpixelPrecision() {
        val p = PrecisionPointerPolicy.move(100f, 100f, 1f, -1f, 1920, 1080, .37f, false, 8)
        assertEquals(100.37f, p.first, .001f)
        assertEquals(99.63f, p.second, .001f)
    }

    @Test fun linearMotionIndependentOfEventInterval() {
        val a = PrecisionPointerPolicy.move(100f, 100f, 12f, -6f, 1920, 1080, 1.2f, false, 1)
        val b = PrecisionPointerPolicy.move(100f, 100f, 12f, -6f, 1920, 1080, 1.2f, false, 50)
        assertEquals(a, b)
    }

    @Test fun optionalAccelerationIncreasesFastMovement() {
        val slow = PrecisionPointerPolicy.move(100f, 100f, 10f, 0f, 1920, 1080, 1f, true, 50)
        val fast = PrecisionPointerPolicy.move(100f, 100f, 10f, 0f, 1920, 1080, 1f, true, 1)
        assertTrue(fast.first > slow.first)
    }

    @Test fun clampEveryEdgeAndDiscardOvershoot() {
        val p = PrecisionPointerPolicy.move(500f, 500f, 10000f, -10000f, 1920, 1080, 5f, false, 8)
        assertEquals(1919f to 0f, p)
        val q = PrecisionPointerPolicy.move(p.first, p.second, -1f, 1f, 1920, 1080, 1f, false, 8)
        assertEquals(1918f to 1f, q)
    }

    @Test fun handlesSinglePixelAndInvalidDimensions() {
        assertEquals(0f to 0f, PrecisionPointerPolicy.move(30f, 20f, 1f, 1f, 1, 0, 1f, false, 8))
    }

    @Test fun invalidMotionDoesNotPoisonCursor() {
        assertEquals(100f to 100f, PrecisionPointerPolicy.move(100f, 100f, Float.NaN, Float.POSITIVE_INFINITY, 1920, 1080, Float.NaN, false, 8))
    }

    @Test fun veryLargeRelativeMotionStaysBounded() {
        val p = PrecisionPointerPolicy.move(10f, 10f, Float.MAX_VALUE, -Float.MAX_VALUE, 1920, 1080, 5f, true, 8)
        assertEquals(1919f to 0f, p)
    }
}
