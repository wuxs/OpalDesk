package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.protocol.BridgeProtocol.Presentation
import io.github.lengsukq.opaldesk.protocol.WindowRect
import org.junit.Assert.*
import org.junit.Test

class StageVacancyPolicyTest {
    private val area = WindowRect(120, 100, 1720, 1000)
    private val gap = 8
    private val corners = listOf(Presentation.SNAP_TL, Presentation.SNAP_TR, Presentation.SNAP_BL, Presentation.SNAP_BR)
    private fun frame(p: String) = StageWorkspaceLayout.snap(area, p, gap)

    @Test fun allFourCornersOfferThreeVacancies() {
        for (corner in corners) {
            val plan = StageQuickLayoutPolicy.snap(1, listOf(10), StageSnapRequest(10, corner), area, gap)!!
            val assist = plan.assist!!
            assertEquals(frame(corner), assist.anchor)
            assertEquals(3, assist.vacancies.size)
            assertEquals(corners.filterNot { it == corner }.map(::frame).toSet(), assist.vacancies.toSet())
        }
    }

    @Test fun halfToQuarterPreservesOtherHalfForEveryCorner() {
        for (corner in corners) {
            val left = corner == Presentation.SNAP_TL || corner == Presentation.SNAP_BL
            val anchorHalf = frame(if (left) Presentation.SNAP_LEFT else Presentation.SNAP_RIGHT)
            val otherHalf = frame(if (left) Presentation.SNAP_RIGHT else Presentation.SNAP_LEFT)
            val expected = when(corner) {
                Presentation.SNAP_TL -> Presentation.SNAP_BL
                Presentation.SNAP_BL -> Presentation.SNAP_TL
                Presentation.SNAP_TR -> Presentation.SNAP_BR
                else -> Presentation.SNAP_TR
            }
            val plan = StageQuickLayoutPolicy.snap(1, listOf(10, 20), StageSnapRequest(10, corner), area, gap,
                mapOf(10 to anchorHalf, 20 to otherHalf))!!
            assertEquals(otherHalf, plan.frames[20])
            assertEquals(frame(corner), plan.frames[10])
            assertEquals(listOf(frame(expected)), plan.assist!!.vacancies)
            val fill = StageVacancyPolicy.fill(StageSplitSelection(plan.assist, "app3"), 30, setOf(10,20,30), area)!!
            assertEquals(otherHalf, fill[20])
            assertEquals(frame(expected), fill[30])
            assertNull(StageVacancyPolicy.remaining(StageSplitSelection(plan.assist, "app3"), fill))
        }
    }

    @Test fun sequentialFillsKeepOtherSlotsAndAllExistingFrames() {
        var assist = StageQuickLayoutPolicy.snap(1, listOf(10), StageSnapRequest(10, Presentation.SNAP_TL), area, gap)!!.assist!!
        val first = StageSplitSelection(assist, "app2", assist.vacancies.last())
        val frames2 = StageVacancyPolicy.fill(first, 20, setOf(10,20), area)!!
        assertEquals(first.target, frames2[20])
        assist = StageVacancyPolicy.remaining(first, frames2)!!
        assertEquals(2, assist.vacancies.size)
        val second = StageSplitSelection(assist, "app3")
        val frames3 = StageVacancyPolicy.fill(second, 30, setOf(10,20,30), area)!!
        assertEquals(frames2, frames3.filterKeys { it in frames2 })
        assist = StageVacancyPolicy.remaining(second, frames3)!!
        assertEquals(1, assist.vacancies.size)
        val third = StageSplitSelection(assist, "app4")
        val frames4 = StageVacancyPolicy.fill(third, 40, setOf(10,20,30,40), area)!!
        assertEquals(frames3, frames4.filterKeys { it in frames3 })
        assertNull(StageVacancyPolicy.remaining(third, frames4))
        assertEquals(4, frames4.values.toSet().size)
    }

    @Test fun gridPresetSupportsIncompleteGroups() {
        for (count in 1..4) {
            val plan = StageQuickLayoutPolicy.grid(1, (1..count).toList(), area, gap)!!
            assertEquals(count, plan.frames.size)
            assertEquals(4-count, plan.assist?.vacancies?.size ?: 0)
        }
    }

    @Test fun tooNarrowForQuartersDoesNotShowInvalidSlots() {
        val narrow = WindowRect(0,0,480,1200)
        assertTrue(StageVacancyPolicy.quarters(narrow, gap).isEmpty())
        assertNull(StageQuickLayoutPolicy.grid(1,listOf(1),narrow,gap))
        val plan = StageQuickLayoutPolicy.snap(1,listOf(1),StageSnapRequest(1,Presentation.SNAP_TL),narrow,gap)!!
        assertNull(plan.assist)
    }

    @Test fun staleSelectionCannotOverwriteChangedMembershipOrArea() {
        val assist = StageQuickLayoutPolicy.grid(1,listOf(1),area,gap)!!.assist!!
        val selection = StageSplitSelection(assist,"app2")
        assertNull(StageVacancyPolicy.fill(selection,2,setOf(1,2,3),area))
        assertNull(StageVacancyPolicy.fill(selection,2,setOf(1,2),area.copy(right=1600)))
        assertNull(StageVacancyPolicy.fill(selection,1,setOf(1),area))
        assertFalse(StageVacancyPolicy.matches(assist,2,area,assist.occupied))
        assertFalse(StageVacancyPolicy.matches(assist,1,area,mapOf(1 to area)))
    }

    @Test fun overlapDisplacesOnlyConflictingWindows() {
        val plan = StageQuickLayoutPolicy.snap(1,listOf(1,2,3),StageSnapRequest(1,Presentation.SNAP_TL),area,gap,
            mapOf(1 to frame(Presentation.SNAP_LEFT), 2 to frame(Presentation.SNAP_TL), 3 to frame(Presentation.SNAP_RIGHT)))!!
        assertEquals(frame(Presentation.SNAP_RIGHT),plan.frames[3])
        assertEquals(frame(Presentation.SNAP_BL),plan.frames[2])
        assertNull(plan.assist)
    }
}
