package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.protocol.WindowRect
import org.junit.Assert.*
import org.junit.Test

class StageR15RegressionTest {
    @Test fun railPickerTargetsNewGroupAndNormalPickerTargetsActiveGroup() {
        val ui = WorkspaceUiState(0L)
        ui.stageRequested = true
        ui.stage.groups = StageTaskGroups.start("A", setOf(1))
        ui.openStageAppPicker(newGroup = true)
        assertTrue(ui.showAppDrawer)
        assertEquals(StageTaskGroups.NEW_GROUP_TARGET, ui.stage.pickerTargetGroupId())
        assertEquals(1, ui.stage.groups!!.groups.size)
        ui.showAppDrawer = false
        assertFalse(ui.stage.newGroupPicker)
        ui.openStageAppPicker()
        assertEquals(1, ui.stage.pickerTargetGroupId())
        ui.dismissAllPopovers()
        assertFalse(ui.stage.newGroupPicker)
    }

    @Test fun overlayPolicyKeepsRailAndVacanciesForCatalogOnly() {
        val normal = StageOverlayPolicy.resolve(true,true,false,false,false,false,false)
        assertTrue(normal.visible && normal.interactive && !normal.catalogDrag)
        val drawer = StageOverlayPolicy.resolve(true,true,false,false,true,false,false)
        assertTrue(drawer.visible && !drawer.interactive && drawer.catalogDrag)
        assertFalse(StageOverlayPolicy.resolve(true,true,false,true,true,false,false).visible)
        assertFalse(StageOverlayPolicy.resolve(true,true,true,false,true,false,false).visible)
        assertFalse(StageOverlayPolicy.resolve(true,false,false,false,true,false,false).visible)
        assertFalse(StageOverlayPolicy.resolve(true,true,false,false,true,true,false).catalogDrag)
        assertFalse(StageOverlayPolicy.resolve(true,true,false,false,true,false,true).catalogDrag)
    }

    @Test fun drawerCancelRestoresSplitButExplicitDismissClearsIt() {
        val ui = WorkspaceUiState(0L)
        ui.stageRequested = true
        ui.stage.groups = StageTaskGroups.start("A",setOf(1))
        val area = WindowRect(0,0,1200,800)
        val left = WindowRect(0,0,596,800)
        val right = WindowRect(604,0,1200,800)
        val assist = StageSplitAssist(1,1,mapOf(1 to left),listOf(right),area)
        ui.stage.splitAssist = assist
        ui.openStageAppPicker()
        assertEquals(assist,ui.stage.pickerSplitAssist)
        ui.showAppDrawer = false
        assertEquals(assist,ui.stage.splitAssist)
        ui.openStageAppPicker()
        ui.dismissAllPopovers()
        assertNull(ui.stage.splitAssist)
    }

    @Test fun partialCustomLayoutFillsArbitraryVacancyWithoutOverlap() {
        val area = WindowRect(150,50,1150,750)
        val existing = WindowRect(250,150,750,550)
        val saved = StageSavedLayout(area,mapOf(1 to existing),1,true)
        val result = StageWorkspaceLayout.planRemembered(listOf(1,2),area,8,saved)
        assertEquals(existing,result[1])
        assertTrue(StageVacancyPolicy.disjoint(result.values))
        assertTrue(result.values.all { it.width >= 260 && it.height >= 260 })
    }

    @Test fun noFreeRectangleReflowsRatherThanOverlapsOnLargeDisplay() {
        val area = WindowRect(0,0,1600,1000)
        val saved = StageSavedLayout(area,mapOf(1 to WindowRect(0,0,1400,1000)),1,true)
        val plan = StageWorkspaceLayout.planRemembered(listOf(1,2),area,8,saved)
        assertTrue(StageVacancyPolicy.disjoint(plan.values))
    }

    @Test fun fullRailFindsNonDuplicateGroupOrRetainsUnassignedWindow() {
        val full = StageTaskGroups((1..16).map { StageTaskGroup(it,"G",setOf(it)) },1)
        val keys = (1..17).associateWith { if(it == 16) "other" else "same" }
        val result = full.reconcileDesktop((1..17).toSet(),setOf(1,17),17,keys) { "G" }.first
        assertEquals(setOf(16,17),result.groups.last().windows)
        val allSame = (1..17).associateWith { "same" }
        val rejected = full.reconcileDesktop((1..17).toSet(),setOf(1,17),17,allSame) { "G" }.first
        assertTrue(rejected.groups.none { 17 in it.windows })
        assertTrue(rejected.groups.all { it.windows.size == 1 })
    }
}
