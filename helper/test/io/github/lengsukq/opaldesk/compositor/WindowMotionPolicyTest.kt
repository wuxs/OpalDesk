package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.prefs.DockPosition
import io.github.lengsukq.opaldesk.protocol.WindowRect
import org.junit.Assert.assertEquals
import org.junit.Test

class WindowMotionPolicyTest {
    @Test fun fallbackFollowsEachDockEdge() {
        val expected = mapOf(
            DockPosition.BOTTOM to (600f to 768f),
            DockPosition.TOP to (600f to 32f),
            DockPosition.LEFT to (32f to 400f),
            DockPosition.RIGHT to (1168f to 400f),
        )
        for ((position, point) in expected) {
            val target = WindowMotionPolicy.dockFallback(position, 1200f, 800f, 32f)
            assertEquals(point.first, target.x, 0.001f)
            assertEquals(point.second, target.y, 0.001f)
        }
    }

    @Test fun thumbnailFitsBothAxesAndKeepsAspectRatio() {
        val landscape = WindowRect(100, 100, 900, 500)
        val portrait = WindowRect(100, 100, 500, 900)
        assertEquals(.1f, WindowMotionPolicy.thumbnailScale(landscape, 80f, 80f), .001f)
        assertEquals(.1f, WindowMotionPolicy.thumbnailScale(portrait, 80f, 80f), .001f)
        assertEquals(.05f, WindowMotionPolicy.thumbnailScale(landscape, 80f, 20f), .001f)
    }

    @Test fun thumbnailScaleIsBoundedForExtremeSizes() {
        val frame = WindowRect(0, 0, 800, 400)
        assertEquals(.04f, WindowMotionPolicy.thumbnailScale(frame, 1f, 1f), .001f)
        assertEquals(.45f, WindowMotionPolicy.thumbnailScale(frame, 1000f, 1000f), .001f)
    }

    @Test fun customFloatingShrinkHasNoOvershoot() {
        assertEquals(1f, WindowMotionPolicy.floatingCloseScale(1f, 0), .001f)
        assertEquals(.97f, WindowMotionPolicy.floatingCloseScale(.5f, 6), .001f)
        assertEquals(.94f, WindowMotionPolicy.floatingCloseScale(2f, 250), .001f)
    }

    @Test fun floatingCloseOnlyShrinksByTwoPercent() {
        assertEquals(1f, WindowMotionPolicy.floatingCloseScale(-1f), .001f)
        assertEquals(.99f, WindowMotionPolicy.floatingCloseScale(.5f), .001f)
        assertEquals(.98f, WindowMotionPolicy.floatingCloseScale(2f), .001f)
    }
}
