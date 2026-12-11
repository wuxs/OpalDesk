package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.prefs.*
import io.github.lengsukq.opaldesk.protocol.*
import org.junit.Assert.*
import org.junit.Test

class StageSlotPolicyTest {
    private val area = WindowRect(100, 100, 1700, 900)
    private val first = SavedLayoutWindow(pkg = "example.first", activityClass = ".Main", leftRatio = 0f,
        topRatio = 0f, rightRatio = .5f, bottomRatio = 1f)
    private val second = first.copy(pkg = "example.second", leftRatio = .5f, rightRatio = 1f)
    private val third = first.copy(pkg = "example.third", userId = 999, rightRatio = 1f)
    private val config = StageModeConfig(StageBarVisibility.HIDE, StageBarVisibility.SHOW, true)
    private val snapshot = SavedStageWorkspace(true, config,
        listOf(SavedStageGroup(7, "开发", listOf(first, second), StageSlotPolicy.key(second)),
            SavedStageGroup(2, "娱乐", listOf(third), StageSlotPolicy.key(third))), 7)

    private fun window(id: Int, entry: SavedLayoutWindow, rect: WindowRect = area, minimized: Boolean = false) =
        CompositorWindow(windowId = id, displayId = id, taskId = id, pkg = entry.pkg,
            activityClass = entry.activityClass, title = entry.pkg,
            presentation = BridgeProtocol.Presentation.FLOATING,
            state = if (minimized) BridgeProtocol.WinState.MINIMIZED else BridgeProtocol.WinState.LIVE,
            focused = false, zOrder = id, frame = rect, contentWidth = rect.width, contentHeight = rect.height,
            contentDpi = 240, snapshotVersion = 0L, hasSnapshot = false, userId = entry.userId)

    @Test fun fiveSlotsHaveIndependentStageSnapshotsAndOrdinaryLayouts() {
        val base = ProfileConfigStore.defaultSlots().toMutableList()
        base[1] = base[1].copy(stageWorkspace = snapshot, savedLayout = listOf(first))
        val other = snapshot.copy(enabled = false, config = StageModeConfig(), groups = listOf(SavedStageGroup(8,"Office",listOf(second))), activeGroupId = 8)
        base[3] = base[3].copy(stageWorkspace = other)
        val decoded = ProfileConfigStore.fromJson(ProfileConfigStore.toJson(ProfileStoreState(activeSlotId=1,slots=base,workingConfig=base[1])))!!
        assertEquals(snapshot, decoded.slots[1].stageWorkspace)
        assertEquals(other, decoded.slots[3].stageWorkspace)
        assertEquals(listOf(first), decoded.slots[1].savedLayout)
        assertNull(decoded.slots[0].stageWorkspace)
    }

    @Test fun legacyV2WithoutStageRemainsOrdinaryDesktop() {
        val parsed = ProfileConfigStore.fromJson("""{"version":2,"activeProfileId":1,"profiles":[{"id":1,"name":"Legacy","globalCustomDpi":220}]}""")!!
        assertNull(parsed.activeSavedSlot.stageWorkspace)
        assertEquals(220, parsed.activeSavedSlot.globalCustomDpi)
    }

    @Test fun configOnlySaveKeepsTargetGroupsRatherThanCopyingSource() {
        val target = snapshot.copy(groups=listOf(SavedStageGroup(9,"Target",listOf(third))),activeGroupId=9)
        val result = StageWorkspaceCodec.forSave(snapshot, target, false)!!
        assertEquals(target.groups,result.groups)
        assertEquals(9,result.activeGroupId)
        assertEquals(config,result.config)
        assertEquals(snapshot,StageWorkspaceCodec.forSave(snapshot,target,true))
    }

    @Test fun restartMapsNewWindowIdsAndLeavesMissingGroupsDeferred() {
        val plan = StageSlotPolicy.prepare(snapshot, CompositorScene(windows=listOf(window(91,first),window(92,second, minimized=true))), area,null) { "Group $it" }
        assertEquals(listOf(7,2), plan.groups.groups.map { it.id })
        assertEquals(setOf(91,92),plan.groups.active.windows)
        assertEquals(listOf(third),plan.groups.groups.last().deferred)
        assertEquals(92,plan.layouts[7]?.focusId)
        assertEquals(setOf(92),plan.groups.transition(7,setOf(91))!!.restore)
    }

    @Test fun coldRestoreCreatesLightweightGroupsWithoutWindows() {
        val plan = StageSlotPolicy.prepare(snapshot,CompositorScene(),area,null) { "Group $it" }
        assertTrue(plan.groups.groups.all { it.windows.isEmpty() })
        assertEquals(listOf(first,second),plan.groups.active.deferred)
        val (reconciled,_) = plan.groups.reconcileDesktop(emptySet(),emptySet(),null) { "Group $it" }
        assertEquals(2,reconciled.groups.size)
        assertEquals(1,reconciled.groups.last().deferred.size)
    }

    @Test fun disabledAutoRestoreNeverQueuesMissingApps() {
        val filtered = StageSlotPolicy.runningOnly(snapshot, setOf(StageSlotPolicy.key(second)))
        val plan = StageSlotPolicy.prepare(filtered,CompositorScene(windows=listOf(window(5,second))),area,null) { "Group $it" }
        assertTrue(plan.groups.groups.all { it.deferred.isEmpty() })
        assertEquals(setOf(5),plan.groups.active.windows)
    }

    @Test fun extraRunningAppsAreRetainedInSeparateGroups() {
        val extra = third.copy(pkg="extra.app",userId=0)
        val plan = StageSlotPolicy.prepare(snapshot,CompositorScene(windows=listOf(window(11,first),window(12,extra))),area,null) { "Group $it" }
        assertEquals(setOf(11,12),plan.groups.groups.flatMap { it.windows }.toSet())
        assertEquals(3,plan.groups.groups.size)
        assertEquals(7,plan.groups.activeId)
    }

    @Test fun captureKeepsDormantGroupsAndRemapsBoundsToNewResolution() {
        val rect = StageSlotPolicy.frame(first,area)
        val live = window(88,first,rect)
        val groups = StageTaskGroups(listOf(StageTaskGroup(7,"开发",setOf(88)),StageTaskGroup(2,"娱乐",emptySet(),listOf(third))),7)
        val saved = StageSlotPolicy.capture(groups,CompositorScene(windows=listOf(live)),area,emptyMap(),config)
        assertEquals(listOf(7,2),saved.groups.map { it.id })
        assertEquals(listOf(third),saved.groups.last().windows)
        val larger = WindowRect(200,200,3400,1800)
        assertEquals(WindowRect(200,200,1800,1800),StageSlotPolicy.frame(saved.groups.first().windows.first(),larger))
    }

    @Test fun invalidEntriesAndDuplicateAppIdentityAreRejectedButClonesRemainDistinct() {
        val duplicate = first.copy(activityClass=".Other")
        val invalid = first.copy(pkg="bad",leftRatio=.9f,rightRatio=.1f)
        val clone = first.copy(userId=999)
        val sanitized = StageWorkspaceCodec.sanitize(snapshot.copy(groups=listOf(
            SavedStageGroup(7,"One",listOf(first,invalid)),SavedStageGroup(2,"Two",listOf(duplicate,clone)))))
        assertEquals(listOf(first,duplicate,clone),sanitized.groups.flatMap { it.windows })
    }

    @Test fun closingLastLiveAppCanSelectDormantGroup() {
        val groups = StageTaskGroups(listOf(StageTaskGroup(7,"Work",setOf(88)),StageTaskGroup(2,"Later",emptySet(),listOf(third))),7)
        val (next,target) = groups.reconcileDesktop(emptySet(),emptySet(),null) { "Group $it" }
        assertEquals(2,target)
        assertTrue(next.groups.any { it.id == 2 && it.hasMembers })
    }
    @Test fun launchConfirmationRejectsProvisionalOrSharedTaskAndDisplay() {
        val one = window(11, first)
        val two = window(12, second)
        val key = one.appKey
        assertTrue(StageLaunchController.confirmed(CompositorScene(windows=listOf(one,two)),11,key))
        assertFalse(StageLaunchController.confirmed(CompositorScene(windows=listOf(one.copy(taskId=-1))),11,key))
        assertFalse(StageLaunchController.confirmed(CompositorScene(windows=listOf(one,two.copy(taskId=one.taskId))),11,key))
        assertFalse(StageLaunchController.confirmed(CompositorScene(windows=listOf(one,two.copy(displayId=one.displayId))),11,key))
        assertFalse(StageLaunchController.confirmed(CompositorScene(windows=listOf(one)),11,two.appKey))
    }
}
