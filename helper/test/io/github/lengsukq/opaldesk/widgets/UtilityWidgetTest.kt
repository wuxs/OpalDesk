package io.github.lengsukq.opaldesk.widgets

import org.junit.Assert.*
import org.junit.Test

class UtilityWidgetTest {
    @Test fun tallyStopsAtBoundsAndHandlesRapidBatchChanges() {
        assertEquals(5, TallyCounter.changed(0, 5))
        assertEquals(0, TallyCounter.changed(2, -5))
        assertEquals(9999, TallyCounter.changed(9998, 5))
        assertEquals(0, TallyCounter.changed(835, -TallyCounter.MAX))
        assertEquals(9999, TallyCounter.changed(10, Int.MAX_VALUE))
    }

    @Test fun tallyOwnsItsButtonsAndNeverRequestsTelemetry() {
        assertEquals(DockWidgetType.TALLY, DockWidgetType.fromId("dock_tally"))
        assertTrue(DockWidgetType.TALLY.hasOwnTapActions)
        assertFalse(DockWidgetType.TALLY.needsTelemetry)
        assertTrue(DockWidgetType.NET_FPS.needsTelemetry)
        assertTrue(DockWidgetType.resolveActive(emptyList()).isEmpty())
        assertEquals(listOf(DockWidgetType.TALLY), DockWidgetType.resolveActive(listOf("dock_tally", "dock_tally")))
    }

    @Test fun displaySummaryUsesReportedValuesAndOmitsUnavailableFields() {
        val info = DesktopDisplayInfo("Desk", 1440, 2560, 59.94f, 240)
        assertEquals("Desk · 1440 × 2560 · 59.94 Hz · 240 dpi", info.summary(false))
        assertEquals("60 Hz", info.copy(refreshHz = 60f).refresh)
        val missing = DesktopDisplayInfo("", 0, 0, Float.NaN, -1)
        assertNull(missing.resolution); assertNull(missing.refresh); assertNull(missing.density)
        assertEquals("当前显示器", missing.summary(true))
        assertEquals("Current display", missing.summary(false))
    }
}
