package io.github.lengsukq.opaldesk.compositor

import org.junit.Assert.*
import org.junit.Test

class StageDrawerOverlayTest {
    @Test fun drawerRemainsAnOverlayForOrdinaryDesktopButCanCoexistWithStageRail() {
        val ui = WorkspaceUiState(0L)
        ui.showAppDrawer = true
        assertTrue(ui.hasAnyOpenOverlay())
        assertFalse(ui.hasAnyOpenOverlay(ignoreAppDrawer = true))
        ui.showAppDrawer = false
        assertFalse(ui.hasAnyOpenOverlay())
    }

    @Test fun ignoringDrawerDoesNotIgnoreOtherBlockingOverlays() {
        val ui = WorkspaceUiState(0L)
        ui.showAppDrawer = true
        ui.showSpotlight = true
        assertTrue(ui.hasAnyOpenOverlay(ignoreAppDrawer = true))
        ui.showSpotlight = false
        ui.showControlCenter = true
        assertTrue(ui.hasAnyOpenOverlay(ignoreAppDrawer = true))
        ui.showControlCenter = false
        assertFalse(ui.hasAnyOpenOverlay(ignoreAppDrawer = true))
    }

    @Test fun sharedRailWidthAccountsForDockAndCompactViewport() {
        assertEquals(112f, StageWorkspaceLayout.railWidthDp(1920, 1f, false, 0f, 0f), .01f)
        assertEquals(84f, StageWorkspaceLayout.railWidthDp(1920, 1f, true, 0f, 0f), .01f)
        assertEquals(76f, StageWorkspaceLayout.railWidthDp(500, 2f, true, 20f, 0f), .01f)
        assertEquals(48f, StageWorkspaceLayout.railWidthDp(280, 2f, true, 0f, 0f), .01f)
    }
}
