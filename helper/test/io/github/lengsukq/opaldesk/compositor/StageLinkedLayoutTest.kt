package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.protocol.WindowRect
import org.junit.Assert.*
import org.junit.Test

class StageLinkedLayoutTest {
    @Test fun linkedRequestRejectsStaleGeometryAndMembership() {
        val area = WindowRect(0, 0, 1200, 900)
        val before = mapOf(1 to WindowRect(0, 0, 596, 900), 2 to WindowRect(604, 0, 1200, 900))
        val request = StageLinkedFrameRequest(5, 7L, area, before.keys, before,
            StageLinkedLayout.boundaries(area, before, 24).single().preview(100))
        assertTrue(request.matches(5, 7L, area, before.keys, before))
        assertFalse(request.matches(5, 8L, area, before.keys, before))
        assertFalse(request.matches(5, 7L, area, setOf(1), before.filterKeys { it == 1 }))
        assertFalse(request.matches(5, 7L, area, before.keys, request.desired))
    }
    private val area = WindowRect(0, 0, 1200, 900)
    private fun boundaries(frames: Map<Int, WindowRect>) = StageLinkedLayout.boundaries(area, frames, 24)
    @Test fun pairKeepsGapAndMinimumSize() {
        val frames = mapOf(1 to WindowRect(0, 0, 596, 900), 2 to WindowRect(604, 0, 1200, 900))
        val b = boundaries(frames).single()
        assertEquals(StageLinkedLayout.Axis.X, b.axis)
        val result = b.preview(10000)
        assertEquals(260, result.getValue(2).width)
        assertEquals(8, result.getValue(2).left - result.getValue(1).right)
        assertEquals(frames, b.preview(0))
        assertEquals(0, b.offset(1))
    }
    @Test fun mainAndTwoStackedCompanionsResizeTogether() {
        val frames = mapOf(1 to WindowRect(0, 0, 596, 900),
            2 to WindowRect(604, 0, 1200, 446), 3 to WindowRect(604, 454, 1200, 900))
        val b = boundaries(frames).single { it.axis == StageLinkedLayout.Axis.X }
        val result = b.preview(100)
        assertEquals(696, result.getValue(1).right)
        assertEquals(704, result.getValue(2).left)
        assertEquals(704, result.getValue(3).left)
        assertEquals(1, boundaries(frames).count { it.axis == StageLinkedLayout.Axis.Y })
    }
    @Test fun gridHasLinkedColumnsAndRows() {
        val frames = StageWorkspaceLayout.defaultFrames(listOf(1, 2, 3, 4), area, 8)
        val b = boundaries(frames)
        assertEquals(1, b.count { it.axis == StageLinkedLayout.Axis.X })
        assertEquals(4, b.single { it.axis == StageLinkedLayout.Axis.X }.preview(50).size)
        val y = b.single { it.axis == StageLinkedLayout.Axis.Y }
        assertEquals(4, y.preview(50).size)
        assertTrue(StageVacancyPolicy.disjoint(y.preview(50).values))
    }
    @Test fun overlappingOrUnmatchedFreeWindowsAreNotLinked() {
        assertTrue(boundaries(mapOf(1 to WindowRect(0, 0, 600, 600),
            2 to WindowRect(500, 0, 1100, 600))).isEmpty())
        assertTrue(boundaries(mapOf(1 to WindowRect(0, 0, 600, 900),
            2 to WindowRect(608, 0, 1200, 400))).isEmpty())
    }
}
