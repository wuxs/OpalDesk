package io.github.lengsukq.opaldesk.compositor

import org.junit.Assert.*
import org.junit.Test

class WindowContactSequenceTest {
    private val first = WindowContactSequence.Target(10, "display-a", 42)

    @Test fun firstLiveClickAndDragKeepTheirSequence() {
        val state = WindowContactSequence()
        state.begin(100L, first)
        assertTrue(state.accepts(100L, first))
        assertTrue(state.accepts(100L, first))
        state.finish()
        assertFalse(state.accepts(100L, first))
        state.begin(200L, first)
        assertTrue(state.accepts(200L, first))
    }

    @Test fun restoreNeverReceivesOrphanRelease() {
        val state = WindowContactSequence()
        state.begin(100L, null)
        assertFalse(state.accepts(100L, first))
        state.begin(200L, first)
        assertTrue(state.accepts(200L, first))
    }

    @Test fun staleOrReplacedContactCannotCrossDisplayOrTask() {
        val state = WindowContactSequence()
        state.begin(100L, first)
        assertFalse(state.accepts(101L, first))
        assertFalse(state.accepts(100L, first.copy(displayId = 11)))
        assertFalse(state.accepts(100L, first.copy(uniqueId = "display-b")))
        assertFalse(state.accepts(100L, first.copy(taskId = 43)))
        assertFalse(state.accepts(100L, null))
    }
}
