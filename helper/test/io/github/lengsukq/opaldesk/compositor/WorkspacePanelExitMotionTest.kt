package io.github.lengsukq.opaldesk.compositor

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspacePanelExitMotionTest {
    @Test fun closeCanReverseWithoutRestartingEntranceOrJumpingToOpaque() {
        val clock = BroadcastFrameClock()
        runBlocking(clock) {
            val motion = WorkspacePanelExitMotion()
            motion.settle(true)
            assertEquals(1f, motion.opacity, 0f)
            val closing = launch(start = CoroutineStart.UNDISPATCHED) { motion.settle(false) }
            clock.sendFrame(1_000_000L); yield()
            clock.sendFrame(51_000_000L); yield()
            val mid = motion.opacity
            assertTrue(mid > 0f && mid < 1f)
            closing.cancelAndJoin()
            val opening = launch(start = CoroutineStart.UNDISPATCHED) { motion.settle(true) }
            assertEquals(mid, motion.opacity, 0f)
            clock.sendFrame(55_000_000L); yield()
            clock.sendFrame(250_000_000L); yield()
            assertTrue(opening.isCompleted)
            assertEquals(1f, motion.opacity, 0f)
        }
    }

    @Test fun disabledSystemAnimationsFinishAtFirstFrame() {
        val clock = BroadcastFrameClock()
        val noMotion = object : MotionDurationScale { override val scaleFactor = 0f }
        runBlocking(clock + noMotion) {
            val motion = WorkspacePanelExitMotion()
            val closing = launch(start = CoroutineStart.UNDISPATCHED) { motion.settle(false) }
            clock.sendFrame(1_000_000L); yield()
            assertTrue(closing.isCompleted)
            assertEquals(0f, motion.opacity, 0f)
        }
    }
}
