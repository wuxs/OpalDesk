package io.github.lengsukq.opaldesk.ui

import org.junit.Assert.*
import org.junit.Test

class SliderEditSessionTest {
    @Test fun hundredsOfSamplesOnlyYieldFinalCommit() {
        val edit = SliderEditSession(1f)
        repeat(1000) { edit.update(it / 100f) }
        assertEquals(9.99f, edit.finish()!!, .0001f)
        assertNull(edit.finish())
    }

    @Test fun cancelNeverCommitsEvenAfterManySamples() {
        val edit = SliderEditSession(1f)
        repeat(100) { edit.update(it / 10f) }
        edit.cancel()
        assertNull(edit.finish())
        edit.update(5f)
        assertNull(edit.finish())
    }

    @Test fun returningToInitialValueDoesNotWriteSettings() {
        val edit = SliderEditSession(1f)
        edit.update(2f)
        edit.update(1f)
        assertNull(edit.finish())
    }

    @Test fun tapCanCommitWithoutDragging() {
        val edit = SliderEditSession(1f)
        edit.update(1.25f)
        assertEquals(1.25f, edit.finish()!!, .0001f)
    }

    @Test fun nonFiniteSamplesCannotCorruptPendingValue() {
        val edit = SliderEditSession(1f)
        edit.update(2f)
        edit.update(Float.NaN)
        edit.update(Float.POSITIVE_INFINITY)
        assertEquals(2f, edit.finish()!!, .0001f)
    }

    @Test fun closedSessionCannotEmitAgain() {
        val edit = SliderEditSession(1f)
        edit.update(2f)
        assertEquals(2f, edit.finish()!!, .0001f)
        edit.update(3f)
        edit.cancel()
        assertNull(edit.finish())
    }
}
