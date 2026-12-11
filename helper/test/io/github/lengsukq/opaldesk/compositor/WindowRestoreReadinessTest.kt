package io.github.lengsukq.opaldesk.compositor

import org.junit.Assert.assertEquals
import org.junit.Test

class WindowRestoreReadinessTest {
    @Test
    fun requiresDisplayTaskAndFrameBeforeConfirmedRestore() {
        assertEquals(WindowRestoreReadiness.WAITING_DISPLAY, WindowRestoreReadiness.evaluate(-1, 10, false, false))
        assertEquals(WindowRestoreReadiness.WAITING_TASK, WindowRestoreReadiness.evaluate(8, -1, true, false))
        assertEquals(WindowRestoreReadiness.WAITING_FRAME, WindowRestoreReadiness.evaluate(8, 10, false, false))
        assertEquals(WindowRestoreReadiness.READY, WindowRestoreReadiness.evaluate(8, 10, true, false))
        assertEquals(WindowRestoreReadiness.FRAME_UNVERIFIED, WindowRestoreReadiness.evaluate(8, -1, true, true))
        assertEquals(WindowRestoreReadiness.TIMED_OUT, WindowRestoreReadiness.evaluate(8, 10, false, true))
    }
}
