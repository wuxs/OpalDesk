package io.github.lengsukq.opaldesk.compositor

import org.junit.Assert.*
import org.junit.Test

class FrameIntervalStatsTest {
    @Test fun percentileAndRefreshBudget() {
        val stats = FrameIntervalStats(120f)
        listOf(0L, 8_000_000L, 16_000_000L, 32_000_000L).forEach(stats::frame)
        val summary = stats.summary()!!
        assertEquals(3, summary.count)
        assertEquals(8.0, summary.p50Ms, .001)
        assertEquals(16.0, summary.p95Ms, .001)
        assertEquals(1, summary.overBudget)
    }

    @Test fun emptyAndBounded() {
        val stats = FrameIntervalStats(60f, limit = 2)
        assertNull(stats.summary())
        listOf(0L, 16_000_000L, 32_000_000L, 80_000_000L).forEach(stats::frame)
        assertTrue(stats.full)
        assertEquals(2, stats.summary()!!.count)
    }
}
