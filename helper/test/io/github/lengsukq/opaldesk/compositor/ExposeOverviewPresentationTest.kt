package io.github.lengsukq.opaldesk.compositor

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.MotionDurationScale
import io.github.lengsukq.opaldesk.prefs.DesktopChromeAppearance
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExposeOverviewPresentationTest {
    @Test fun firstOpenAndRapidRetargetKeepOneContinuousFraction() {
        val frames = BroadcastFrameClock()
        val prefs = DesktopChromeAppearance()
        runBlocking(frames) {
            val clock = ExposeOverviewProgress()
            val open = ExposeOverviewPresentation(clock, true, true, prefs.shrink)
            val close = ExposeOverviewPresentation(clock, false, true, prefs.shrink)
            assertEquals(0f, open.progress, 0f)
            assertTrue(open.hasChrome(true))
            assertFalse(close.hasChrome(false))
            val entering = launch(start = CoroutineStart.UNDISPATCHED) { clock.settle(true, prefs, true) }
            frames.sendFrame(1_000_000); yield()
            frames.sendFrame(61_000_000); yield()
            val midEnter = open.progress
            assertTrue(midEnter > 0f && midEnter < 1f)
            entering.cancelAndJoin()
            val leaving = launch(start = CoroutineStart.UNDISPATCHED) { clock.settle(false, prefs, true) }
            assertEquals(midEnter, close.progress, 0f)
            assertTrue(close.hasChrome(false))
            frames.sendFrame(65_000_000); yield()
            frames.sendFrame(100_000_000); yield()
            val midExit = close.progress
            assertTrue(midExit > 0f && midExit < midEnter)
            leaving.cancelAndJoin()
            val reopened = launch(start = CoroutineStart.UNDISPATCHED) { clock.settle(true, prefs, true) }
            assertEquals(midExit, open.progress, 0f)
            frames.sendFrame(104_000_000); yield()
            frames.sendFrame(320_000_000); yield()
            assertTrue(reopened.isCompleted)
            assertEquals(1f, open.progress, 0f)
            val closed = launch(start = CoroutineStart.UNDISPATCHED) { clock.settle(false, prefs, true) }
            frames.sendFrame(325_000_000); yield()
            frames.sendFrame(500_000_000); yield()
            assertTrue(closed.isCompleted)
            assertFalse(close.hasChrome(false))
        }
    }

    @Test fun disabledDesktopOrSystemMotionHasNoVisualTail() {
        val frames = BroadcastFrameClock()
        val noSystemMotion = object : MotionDurationScale { override val scaleFactor = 0f }
        runBlocking(frames + noSystemMotion) {
            val clock = ExposeOverviewProgress()
            val prefs = DesktopChromeAppearance(speed = 0)
            val open = ExposeOverviewPresentation(clock, true, false, prefs.shrink)
            assertEquals(1f, open.progress, 0f) // correct even before the first animation frame
            clock.settle(true, prefs, true)
            assertEquals(1f, clock.value, 0f)
            val close = ExposeOverviewPresentation(clock, false, false, prefs.shrink)
            assertFalse(close.hasChrome(false))
            assertEquals(0f, close.progress, 0f)
            clock.settle(false, DesktopChromeAppearance(), false)
            assertEquals(0f, clock.value, 0f)
        }
    }
}
