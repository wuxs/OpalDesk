package io.github.lengsukq.opaldesk.compositor

import org.junit.Assert.*
import org.junit.Test

class StageTaskGroupsTest {
    @Test fun closingLastActiveWindowSelectsStageHiddenGroup() {
        val start = StageTaskGroups.startDesktop(listOf(1, 2, 3), 1, setOf(1, 2)) { "Group $it" }
            .applied(1, setOf(2), emptySet())
        val (next, target) = start.reconcileDesktop(setOf(2, 3), emptySet(), null) { "Group $it" }
        assertEquals(2, target)
        assertEquals(setOf(2), next.transition(target, emptySet())!!.restore)
    }
    @Test fun desktopStartupPreservesManualMinimizeAndSeparatesApps() {
        val start = StageTaskGroups.startDesktop(listOf(1, 2, 3), 2, setOf(1, 2)) { "Group $it" }
        assertEquals(setOf(2), start.active.windows)
        assertEquals(setOf(1), start.transition(1, setOf(1, 2))!!.minimize)
        assertTrue(start.hiddenByStage.isEmpty())
        assertEquals(setOf(1, 2, 3), start.groups.flatMap { it.windows }.toSet())
    }

    @Test fun focusingAnExistingAppSelectsItsGroupWithoutStealingMembership() {
        val start = StageTaskGroups.startDesktop(listOf(1, 2), 1, setOf(1, 2)) { "Group $it" }
            .applied(1, setOf(2), emptySet())
        val (next, target) = start.reconcileDesktop(setOf(1, 2), setOf(1, 2), 2) { "Group $it" }
        assertEquals(2, target)
        assertEquals(setOf(2), next.groups.last().windows)
        assertEquals(setOf(1), next.transition(target, setOf(1, 2))!!.minimize)
    }

    @Test fun newAppCreatesGroupAndClosingItPrunesEmptyGroup() {
        val start = StageTaskGroups.start("One", setOf(1))
        val (next, target) = start.reconcileDesktop(setOf(1, 2), setOf(1, 2), 2) { "Group $it" }
        assertEquals(2, target)
        assertEquals(setOf(2), next.groups.last().windows)
        val (closed, _) = next.reconcileDesktop(setOf(1), setOf(1), 1) { "Group $it" }
        assertEquals(1, closed.groups.size)
    }

    @Test fun draggingWindowOutAndReorderingDoesNotDuplicateMembership() {
        val start = StageTaskGroups.start("One", setOf(1, 2, 3))
        val split = start.splitWindow(2, "Two").splitWindow(3, "Three").reorderTo(3, 2)
        assertEquals(listOf(1, 3, 2), split.groups.map { it.id })
        assertEquals(listOf(1, 3, 2), split.groups.flatMap { it.windows })
        assertEquals(setOf(1, 3), split.mergeIntoActive(3).active.windows)
    }

    @Test fun groupLimitNeverDropsExistingWindows() {
        val ids = (1..24).toList()
        val start = StageTaskGroups.startDesktop(ids, 1, ids.toSet()) { "Group $it" }
        assertEquals(16, start.groups.size)
        assertEquals(ids.toSet(), start.groups.flatMap { it.windows }.toSet())
        assertEquals(start, start.splitWindow(1, "Too many"))
    }
    @Test fun switchingPreservesManuallyMinimizedWindows() {
        val initial = StageTaskGroups.start("Work", setOf(1, 2, 3)).create("Other")
        val change = initial.transition(2, setOf(1, 2))!!
        assertEquals(setOf(1, 2), change.minimize)
        assertTrue(change.restore.isEmpty())
        val switched = initial.applied(2, change.minimize, change.restore)
        val back = switched.transition(1, emptySet())!!
        assertEquals(setOf(1, 2), back.restore)
        assertFalse(3 in back.restore)
    }

    @Test fun movingWindowAndReconcilePreserveExclusiveMembership() {
        val start = StageTaskGroups.start("Work", setOf(1, 2)).create("Other")
        val moved = start.moveWindow(2, 2)
        val change = moved.transition(1, setOf(1, 2))!!
        assertEquals(setOf(2), change.minimize)
        val applied = moved.applied(1, change.minimize, emptySet()).reconcile(setOf(1, 2, 4), setOf(1, 4))
        assertEquals(setOf(1, 4), applied.active.windows)
        assertEquals(setOf(2), applied.groups.last().windows)
        assertEquals(setOf(2), applied.hiddenByStage)
    }

    @Test fun openingAnExistingAppAdoptsItAndClosingPrunesIt() {
        val state = StageTaskGroups.start("Work", setOf(1)).create("Other")
            .applied(2, setOf(1), emptySet())
        val opened = state.reconcile(setOf(1, 5), setOf(1, 5))
        assertEquals(setOf(1, 5), opened.active.windows)
        assertTrue(opened.groups.first().windows.isEmpty())
        assertTrue(opened.hiddenByStage.isEmpty())
        assertEquals(setOf(5), opened.reconcile(setOf(5), setOf(5)).active.windows)
    }

    @Test fun renameReorderAndMergeKeepActiveIdentity() {
        val state = StageTaskGroups.start("Work", setOf(1, 2)).create("Other")
            .moveWindow(2, 2).rename(2, "  Media  ").reorder(2, -1)
        assertEquals(2, state.groups.first().id)
        assertEquals("Media", state.groups.first().name)
        val merged = state.mergeIntoActive(2)
        assertEquals(1, merged.groups.size)
        assertEquals(setOf(1, 2), merged.active.windows)
    }
}
