package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.WindowRect
import io.github.lengsukq.opaldesk.protocol.WindowTilingLayout
import org.junit.Assert.*
import org.junit.Test

class StageQuickLayoutPolicyTest {
    private val area = WindowRect(120, 100, 1720, 1000)

    @Test fun singleAppCanStartTwoWaySplit() {
        assertTrue(StageQuickLayoutPolicy.canApplyPreset(WindowTilingLayout.SPLIT_2_COLS, 1))
        assertTrue(StageQuickLayoutPolicy.canApplyPreset(WindowTilingLayout.SPLIT_2_MAIN_SIDE, 1))
        assertTrue(StageQuickLayoutPolicy.canApplyPreset(WindowTilingLayout.SPLIT_4_GRID, 1))
        assertFalse(StageQuickLayoutPolicy.canApplyPreset(WindowTilingLayout.SPLIT_2_COLS, 0))
    }

    @Test fun presetCannotLeaveExtraGroupWindowsUnarranged() {
        assertFalse(StageQuickLayoutPolicy.canApplyPreset(WindowTilingLayout.SPLIT_2_COLS, 3))
        assertTrue(StageQuickLayoutPolicy.canApplyPreset(WindowTilingLayout.SPLIT_4_GRID, 3))
    }

    @Test fun rightSnapCreatesOppositeVacancyInSameGroup() {
        val plan = StageQuickLayoutPolicy.snap(7, listOf(3), StageSnapRequest(3, BridgeProtocol.Presentation.SNAP_RIGHT), area, 8)!!
        val assist = plan.assist!!
        assertEquals(7, assist.groupId)
        assertEquals(3, assist.anchorId)
        assertEquals(area.right, assist.anchor.right)
        assertEquals(area.left, assist.vacant.left)
        assertTrue(assist.vacant.right < assist.anchor.left)
        assertEquals(mapOf(3 to assist.anchor), plan.frames)
    }

    @Test fun twoAppsUseComplementaryFrames() {
        val plan = StageQuickLayoutPolicy.snap(7, listOf(3, 4), StageSnapRequest(4, BridgeProtocol.Presentation.SNAP_LEFT), area, 8)!!
        assertNull(plan.assist)
        assertEquals(setOf(3, 4), plan.frames.keys)
        assertEquals(area.left, plan.frames.getValue(4).left)
        assertTrue(plan.frames.getValue(4).right < plan.frames.getValue(3).left)
        assertEquals(area.right, plan.frames.getValue(3).right)
    }

    @Test fun unknownWindowCannotChangeActiveGroupGeometry() {
        assertNull(StageQuickLayoutPolicy.snap(7, listOf(3), StageSnapRequest(9, BridgeProtocol.Presentation.SNAP_LEFT), area, 8))
    }

    @Test fun narrowPortraitDoesNotCreateImpossibleSplit() {
        val narrow = WindowRect(0, 100, 480, 1400)
        val plan = StageQuickLayoutPolicy.snap(1, listOf(3), StageSnapRequest(3, BridgeProtocol.Presentation.SNAP_LEFT), narrow, 8)!!
        assertNull(plan.assist)
        assertEquals(narrow, plan.frames[3])
    }
}
