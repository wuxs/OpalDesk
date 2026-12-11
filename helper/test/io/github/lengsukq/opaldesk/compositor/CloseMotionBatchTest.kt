package io.github.lengsukq.opaldesk.compositor

import org.junit.Assert.*
import org.junit.Test

class CloseMotionBatchTest {
    @Test fun singleWindowDispatchesOnceAfterFade() {
        val batch = CloseMotionBatch(setOf(1))
        assertTrue(batch.ready(1))
        assertFalse(batch.ready(1))
        assertFalse(batch.finish())
    }

    @Test fun batchWaitsForEveryWindow() {
        val batch = CloseMotionBatch(setOf(1, 2, 3))
        assertFalse(batch.ready(1))
        assertFalse(batch.ready(1))
        assertFalse(batch.ready(2))
        assertTrue(batch.ready(3))
        assertFalse(batch.finish())
    }

    @Test fun fallbackDispatchesOnceWithoutLiveHost() {
        val batch = CloseMotionBatch(setOf(1, 2))
        assertFalse(batch.ready(1))
        assertTrue(batch.finish())
        assertFalse(batch.ready(2))
        assertFalse(batch.finish())
    }
}
