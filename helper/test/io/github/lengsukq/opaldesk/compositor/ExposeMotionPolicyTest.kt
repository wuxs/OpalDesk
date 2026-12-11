package io.github.lengsukq.opaldesk.compositor

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

class ExposeMotionPolicyTest {
    @Test fun fitPreservesPortraitAndLandscapeAspectRatio() {
        val bounds = Rect(10f, 20f, 210f, 220f)
        assertEquals(Rect(10f, 70f, 210f, 170f), ExposeMotionPolicy.fit(bounds, 400, 200))
        assertEquals(Rect(60f, 20f, 160f, 220f), ExposeMotionPolicy.fit(bounds, 200, 400))
        assertEquals(Rect.Zero, ExposeMotionPolicy.fit(bounds, 0, 400))
    }

    @Test fun transitionEndpointsAndInterruptionAreContinuous() {
        val from = Rect(0f, 0f, 400f, 200f)
        val to = Rect(100f, 100f, 300f, 200f)
        val mid = ExposeMotionPolicy.interpolate(from, to, .5f)
        assertEquals(Rect(50f, 50f, 350f, 200f), mid)
        assertEquals(from, ExposeMotionPolicy.interpolate(from, to, -1f))
        assertEquals(to, ExposeMotionPolicy.interpolate(from, to, 2f))
        assertEquals(mid, ExposeMotionPolicy.interpolate(mid, from, 0f))
    }
}
