package io.github.lengsukq.opaldesk.bar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CenteredMenuBarLayoutTest {
    @Test fun clockStaysOnScreenMidpointAsStatusAndTitlesChange() {
        for ((start, end) in listOf(18 to 250, 250 to 18, 0 to 0, 110 to 180)) {
            assertEquals(460, menuBarCenterStart(1000, start, end, 80))
        }
    }

    @Test fun longCenterMovesOnlyAsFarAsNeededToPreserveEdgeActions() {
        assertEquals(130, menuBarCenterStart(320, 130, 30, 100))
        assertEquals(90, menuBarCenterStart(320, 30, 130, 100))
        assertEquals(40, menuBarCenterStart(320, 40, 200, 80))
    }

    @Test fun oddNarrowAndFullyOccupiedWidthsNeverOverlap() {
        for (width in 0..65) for (start in 0..width) for (end in 0..width - start) {
            val free = width - start - end
            for (center in listOf(0, free / 2, free)) {
                val x = menuBarCenterStart(width, start, end, center)
                assertTrue(x >= start && x + center <= width - end)
                val ideal = (width - center) / 2
                if (ideal in start..(width - end - center)) assertEquals(ideal, x)
            }
        }
    }
}
