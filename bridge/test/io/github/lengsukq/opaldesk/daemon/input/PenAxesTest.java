package io.github.lengsukq.opaldesk.daemon.input;

import org.junit.Test;
import static org.junit.Assert.*;

public class PenAxesTest {
    @Test public void boundedHistoryRejectsInvalidTimeAndPayload() {
        assertTrue(PenAxes.validHistory(new long[]{101, 103}, new float[12], 1, 100, 105));
        assertFalse(PenAxes.validHistory(new long[]{103, 101}, new float[12], 1, 100, 105));
        assertFalse(PenAxes.validHistory(new long[]{99}, new float[6], 1, 100, 105));
        assertFalse(PenAxes.validHistory(new long[]{105}, new float[6], 1, 100, 105));
        assertFalse(PenAxes.validHistory(new long[]{101}, new float[5], 1, 100, 105));
        assertFalse(PenAxes.validHistory(new long[17], new float[102], 1, 100, 105));
    }

    @Test public void axisSanitizationPreservesFiniteNativeValues() {
        assertEquals(0.8f, PenAxes.sanitize(0.8f, 0f, 1.6f), 0f);
        assertEquals(-0.8f, PenAxes.sanitize(-0.8f, -3.2f, 3.2f), 0f);
        assertEquals(0f, PenAxes.sanitize(Float.NaN, -3.2f, 3.2f), 0f);
        assertEquals(1.6f, PenAxes.sanitize(2f, 0f, 1.6f), 0f);
    }
}
