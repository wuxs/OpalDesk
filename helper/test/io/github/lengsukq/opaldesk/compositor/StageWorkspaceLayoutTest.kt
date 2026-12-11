package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.protocol.WindowRect
import org.junit.Assert.*
import org.junit.Test

class StageWorkspaceLayoutTest {
    @Test fun portraitRailMovesToTopAndFullWidthWindowCanReachLeftEdge() {
        assertTrue(StageWorkspaceLayout.usesTopRail(1080, 2400))
        assertFalse(StageWorkspaceLayout.usesTopRail(1920, 1080))
        assertFalse(StageWorkspaceLayout.usesOverlayRail(1080, 2400, false, 3f))
        assertTrue(StageWorkspaceLayout.usesOverlayRail(1080, 2400, true, 3f))
        assertTrue(StageWorkspaceLayout.usesOverlayRail(300, 500, false, 3f))
        assertFalse(StageWorkspaceLayout.usesOverlayRail(1920, 1080, false))
        assertTrue(StageWorkspaceLayout.usesOverlayRail(1920, 1080, true))
        val area = StageWorkspaceLayout.workArea(1080, 2400, 3f, 0f, false, 0f, 0f, 0f, 70f)!!
        assertEquals(0, area.left)
        assertEquals(1080, area.right)
        val base = WindowRect(160, area.top, area.right, area.bottom)
        val resized = StageWorkspaceLayout.resize(base, area, io.github.lengsukq.opaldesk.protocol.ResizeEdge.W, -1000, 0, 3f)
        assertEquals(0, resized.left)
        assertEquals(area.right, resized.right)
        val dock = StageWorkspaceLayout.workArea(1080, 2400, 3f, 0f, false, 64f, 0f, 0f, 70f)!!
        assertEquals(192, dock.left)
        val reserved = StageWorkspaceLayout.workArea(1080, 2400, 3f, StageWorkspaceLayout.TOP_RAIL_HEIGHT_DP, false, 0f, 0f, 28f, 70f)!!
        assertEquals(0, reserved.left)
        assertEquals(1080, reserved.right)
        assertEquals(396, reserved.top)
        val rotated = StageWorkspaceLayout.workArea(2400, 1080, 3f, 84f, false, 0f, 0f, 28f, 70f)!!
        assertEquals(288, rotated.left)
        assertEquals(114, rotated.top)
    }
    @Test fun snapTargetsRespectRailAndWorkArea() {
        val area = WindowRect(150, 50, 1150, 750)
        val targets = listOf(
            Triple(650f, 400f, "MAXIMIZED"),
            Triple(650f, 55f, "MAXIMIZED"),
            Triple(155f, 350f, "SNAP_LEFT"),
            Triple(1145f, 350f, "SNAP_RIGHT"),
            Triple(155f, 55f, "SNAP_TL"),
            Triple(1145f, 55f, "SNAP_TR"),
            Triple(155f, 745f, "SNAP_BL"),
            Triple(1145f, 745f, "SNAP_BR")
        )
        targets.forEach { (x, y, expected) -> assertEquals(expected, StageWorkspaceLayout.detectSnap(area, x, y, 1f)) }
        assertNull(StageWorkspaceLayout.detectSnap(area, 50f, 400f, 1f))
        assertNull(StageWorkspaceLayout.detectSnap(area, 500f, 250f, 1f))
        assertNull(StageWorkspaceLayout.detectSnap(WindowRect(150, 50, 500, 750), 155f, 350f, 1f))
    }
    @Test fun stageSideZonesTakePriorityOverTopMaximizeOutsideCorners() {
        val area = WindowRect(150, 50, 1150, 750)
        assertEquals("SNAP_LEFT", StageWorkspaceLayout.detectSnap(area, 350f, 55f, 1f, 1200, 800))
        assertEquals("SNAP_RIGHT", StageWorkspaceLayout.detectSnap(area, 950f, 55f, 1f, 1200, 800))
        assertEquals("SNAP_LEFT", StageWorkspaceLayout.detectSnap(area, 350f, 350f, 1f, 1200, 800))
        assertEquals("SNAP_RIGHT", StageWorkspaceLayout.detectSnap(area, 1199f, 350f, 1f, 1200, 800))
        assertEquals("MAXIMIZED", StageWorkspaceLayout.detectSnap(area, 650f, 15f, 1f, 1200, 800))
        assertEquals("SNAP_TL", StageWorkspaceLayout.detectSnap(area, 155f, 55f, 1f, 1200, 800))
    }
    @Test fun firstVisitFillsEntireWorkArea() {
        val area = WindowRect(150, 50, 1150, 750)
        assertEquals(mapOf(1 to area), StageWorkspaceLayout.defaultFrames(listOf(1), area, 8))
    }

    @Test fun twoWindowsFillLeftAndRightWithoutOverlap() {
        val area = WindowRect(150, 50, 1150, 750)
        val result = StageWorkspaceLayout.defaultFrames(listOf(1, 2), area, 8)
        assertEquals(WindowRect(150, 50, 646, 750), result[1])
        assertEquals(WindowRect(654, 50, 1150, 750), result[2])
    }

    @Test fun threeWindowsDistributeAcrossRowsAndSmallAreaFallsBack() {
        val area = WindowRect(150, 50, 1150, 750)
        val result = StageWorkspaceLayout.defaultFrames(listOf(1, 2, 3), area, 8)
        assertEquals(WindowRect(150, 404, 1150, 750), result[3])
        val small = WindowRect(100, 20, 440, 500)
        val cascade = StageWorkspaceLayout.defaultFrames(listOf(1, 2), small, 8)
        assertEquals(setOf(1, 2), cascade.keys)
        assertTrue(cascade.getValue(1).top < cascade.getValue(2).top)
        assertTrue(cascade.values.all { it.left >= small.left && it.right <= small.right && it.top >= small.top && it.bottom <= small.bottom && it.width >= 260 && it.height >= 260 })
    }

    @Test fun rememberedCustomFramesSurviveScreenChanges() {
        val old = WindowRect(150, 50, 1150, 750)
        val resized = WindowRect(180, 40, 1380, 880)
        val frame = WindowRect(250, 150, 750, 550)
        val saved = StageSavedLayout(old, mapOf(1 to frame), 1, true)
        assertEquals(WindowRect(300, 160, 900, 640), StageWorkspaceLayout.planRemembered(listOf(1), resized, 8, saved)[1])
        assertEquals(frame, StageWorkspaceLayout.planRemembered(listOf(1, 2), old, 8, saved)[1])
    }

    @Test fun firstCompanionGetsSpaceBesidePreviouslyFilledWindow() {
        val area = WindowRect(150, 50, 1150, 750)
        val saved = StageSavedLayout(area, mapOf(1 to area), 1, false)
        val plan = StageWorkspaceLayout.planRemembered(listOf(1, 2), area, 8, saved)
        assertEquals(StageWorkspaceLayout.defaultFrames(listOf(1, 2), area, 8), plan)
    }

    @Test fun linkedDividerPreservesBothWindowMinimumsAndGap() {
        val area = WindowRect(150, 50, 1150, 750)
        val (left, right) = StageWorkspaceLayout.splitPair(area, 800, 8)!!
        assertEquals(WindowRect(150, 50, 796, 750), left)
        assertEquals(WindowRect(804, 50, 1150, 750), right)
        val extreme = StageWorkspaceLayout.splitPair(area, 5000, 8)!!
        assertTrue(extreme.second.width >= 260)
        assertTrue(extreme.first.right < extreme.second.left)
        assertNull(StageWorkspaceLayout.splitPair(WindowRect(0, 0, 400, 400), 200, 8))
    }

    @Test fun everyTilingPresetRespectsStageBounds() {
        val area = WindowRect(180, 50, 1780, 950)
        io.github.lengsukq.opaldesk.protocol.WindowTilingLayout.entries.forEach { layout ->
            val result = StageWorkspaceLayout.tiling(layout, (1..layout.maxSlots).toList(), area, 1f)
            assertFalse(layout.name, result.isEmpty())
            assertTrue(layout.name, result.values.all { it.left >= area.left && it.right <= area.right && it.top >= area.top && it.bottom <= area.bottom })
        }
    }

    @Test fun stageResizeAndSnapStayInsideWorkspace() {
        val area = WindowRect(150, 50, 1150, 750)
        val smaller = StageWorkspaceLayout.resize(area, area, io.github.lengsukq.opaldesk.protocol.ResizeEdge.SE, -300, -200, 1f)
        assertTrue(smaller.width < area.width && smaller.height < area.height)
        assertTrue(smaller.left >= area.left && smaller.top >= area.top)
        val larger = StageWorkspaceLayout.resize(smaller, area, io.github.lengsukq.opaldesk.protocol.ResizeEdge.SE, 3000, 3000, 1f)
        assertTrue(larger.right <= area.right && larger.bottom <= area.bottom)
        val snap = StageWorkspaceLayout.snap(area, io.github.lengsukq.opaldesk.protocol.BridgeProtocol.Presentation.SNAP_LEFT, 8)
        assertEquals(WindowRect(150, 50, 646, 750), snap)
    }
    @Test fun railAndDockAreReservedOnBothSides() {
        val left = StageWorkspaceLayout.workArea(1920, 1080, 2f, 112f, false, 0f, 0f, 28f, 70f)!!
        assertEquals(WindowRect(248, 76, 1896, 920), left)
        val right = StageWorkspaceLayout.workArea(1920, 1080, 2f, 112f, true, 64f, 0f, 28f, 0f)!!
        assertEquals(WindowRect(152, 76, 1672, 1060), right)
    }

    @Test fun narrowCanvasDoesNotForceAnUnusableWorkArea() {
        // The old left rail consumed too much of a narrow portrait canvas.
        // A top rail now leaves the entire width available.
        assertEquals(WindowRect(0, 122, 360, 560),
            StageWorkspaceLayout.workArea(360, 640, 1f, 112f, false, 0f, 0f, 0f, 70f))
        assertNull(StageWorkspaceLayout.workArea(240, 640, 1f, 112f, false, 0f, 0f, 0f, 70f))
        assertNull(StageWorkspaceLayout.workArea(0, 0, 1f, 112f, false, 0f, 0f, 0f, 0f))
    }

    @Test fun singleWindowCentersWithoutUnnecessaryResize() {
        val frame = WindowRect(5, 20, 605, 420)
        val area = WindowRect(150, 50, 1150, 750)
        assertEquals(WindowRect(350, 200, 950, 600), StageWorkspaceLayout.fit(frame, area, true))
    }

    @Test fun multipleWindowsKeepTheirGeometryWhereItFits() {
        val area = WindowRect(150, 50, 1150, 750)
        val frame = WindowRect(250, 100, 850, 500)
        assertEquals(frame, StageWorkspaceLayout.fit(frame, area, false))
        assertEquals(WindowRect(150, 50, 750, 450), StageWorkspaceLayout.fit(WindowRect(0, 0, 600, 400), area, false))
    }

    @Test fun oversizedWindowsShrinkProportionallyAndStayInsideArea() {
        val area = WindowRect(100, 50, 900, 650)
        val fitted = StageWorkspaceLayout.fit(WindowRect(0, 0, 1600, 900), area, true)
        assertEquals(800, fitted.width)
        assertEquals(450, fitted.height)
        assertTrue(fitted.left >= area.left && fitted.right <= area.right)
        assertTrue(fitted.top >= area.top && fitted.bottom <= area.bottom)
    }

    @Test fun exitDoesNotOverwriteUserEditedGeometry() {
        val original = WindowRect(0, 0, 500, 400)
        val applied = WindowRect(150, 50, 650, 450)
        val adjustment = StageFrameAdjustment(original, applied)
        assertEquals(original, adjustment.restoreIfUnedited(applied))
        assertNull(adjustment.restoreIfUnedited(WindowRect(170, 50, 670, 450)))
    }
}
