package io.github.lengsukq.opaldesk.compositor

import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import io.github.lengsukq.opaldesk.prefs.DockPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DockRunningMarkerTest {
    @Test fun eachDockUsesItsOutsideEdgeWithoutShiftingTheIcon() {
        for (edge in DockPosition.entries) {
            val marker = dockRunningMarker(edge, 1f)
            val w = marker.width.value.toInt()
            val h = marker.height.value.toInt()
            val point = marker.edge.align(IntSize(w, h), IntSize(50, 50), LayoutDirection.Ltr)
            val expectedX = when (edge) {
                DockPosition.LEFT -> 0
                DockPosition.RIGHT -> 50 - w
                else -> (50 - w) / 2
            }
            val expectedY = when (edge) {
                DockPosition.TOP -> 0
                DockPosition.BOTTOM -> 50 - h
                else -> (50 - h) / 2
            }
            assertEquals(expectedX, point.x)
            assertEquals(expectedY, point.y)
            assertEquals(edge.isVertical, h > w)
        }
    }

    @Test fun runningMarkerFitsBeyondCenteredAppIconAcrossDockSizes() {
        for (compact in listOf(false, true)) for (step in 10..40) {
            val scale = step / 20f
            val metrics = DockAppearancePolicy.computeMetrics(scale, compact)
            val marker = dockRunningMarker(DockPosition.BOTTOM, scale)
            assertTrue(metrics.appIconDp + marker.hoverClearance.value <= metrics.appTileDp)
        }
    }
}
