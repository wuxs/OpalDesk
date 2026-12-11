package io.github.lengsukq.opaldesk.compositor

import androidx.compose.ui.geometry.Offset
import io.github.lengsukq.opaldesk.bar.BarComponentRegistry
import io.github.lengsukq.opaldesk.bar.BarKind
import io.github.lengsukq.opaldesk.bar.BarRegion
import org.junit.Assert.*
import org.junit.Test

class WindowHeaderMenuTest {
    @Test fun configuredMoreAndVisibleActionsRespectWindowWidth() {
        val layout = BarComponentRegistry.default(BarKind.WINDOW).move("more", BarRegion.LEFT, 0)
        val available = WindowHeaderCommand.entries.toSet()
        val wide = WindowHeaderPolicy.resolve(layout, 400f, true, true)
        assertEquals("more", wide.layout.visibleItems(BarRegion.LEFT).first())
        assertTrue(wide.overflowCommands(available).isEmpty())
        val narrow = WindowHeaderPolicy.resolve(layout, 100f, true, true)
        assertEquals(1, narrow.layout.visibleItems().count { it == "more" })
        assertTrue(narrow.overflowCommands(available).contains(WindowHeaderCommand.DPI))
        assertTrue(narrow.overflowCommands(available).all { it.id !in narrow.layout.visibleItems() })
        val missing = WindowHeaderPolicy.resolve(layout.remove("more"), 400f, false, true)
        assertEquals("more", missing.layout.visibleItems(BarRegion.RIGHT).last())
        assertFalse("dpi" in missing.layout.visibleItems())
        assertFalse(WindowHeaderCommand.DPI in missing.overflowCommands(available - WindowHeaderCommand.DPI))
    }

    @Test fun narrowWindowsMoveDpiIntoMenu() {
        assertFalse(WindowHeaderPolicy.showInlineDpi(299f))
        assertTrue(WindowHeaderPolicy.showInlineDpi(300f))
        assertTrue(WindowHeaderPolicy.showInlineDpi(540f))
        assertFalse(WindowHeaderPolicy.showTitle(249f))
        assertTrue(WindowHeaderPolicy.showTitle(250f))
    }

    @Test fun dismissingHeaderMenuPreservesSettingsWindow() {
        val ui = WorkspaceUiState(0L)
        ui.showDexSettings = true
        ui.windowHeaderMenu = WindowHeaderMenuRequest(1, Offset.Zero, emptyList())
        assertTrue(ui.localOverlayNeedsFocus(false))
        assertTrue(ui.dismissAnyOpenOverlay())
        assertNull(ui.windowHeaderMenu)
        assertTrue(ui.showDexSettings)
    }

    @Test fun dismissingAppDpiOnlyClosesItsOwnEditor() {
        val ui = WorkspaceUiState(0L)
        ui.showDexSettings = true
        ui.editingAppDpiTarget = "example.app" to "Example"
        assertTrue(ui.dismissAnyOpenOverlay())
        assertNull(ui.editingAppDpiTarget)
        assertTrue(ui.showDexSettings)
    }

    @Test fun escapeClosesOneOverlayAtATimeAndKeepsSettings() {
        val ui = WorkspaceUiState(0L)
        ui.showDexSettings = true
        ui.dexSettingsFocused = true
        ui.showControlCenter = true
        ui.showWidgetStore = true
        assertTrue(ui.dismissAnyOpenOverlay())
        assertFalse(ui.showWidgetStore)
        assertTrue(ui.showControlCenter)
        assertTrue(ui.showDexSettings)
        assertTrue(ui.dismissAnyOpenOverlay())
        assertFalse(ui.showControlCenter)
        assertTrue(ui.showDexSettings)
        assertTrue(ui.dismissAnyOpenOverlay())
        assertFalse(ui.showDexSettings)
    }

    @Test fun cropPreviewIsScopedToTargetAndClearedOnDismissal() {
        val ui = WorkspaceUiState(0L)
        ui.editingAppDpiTarget = "example.app" to "Example"
        ui.previewAppTopCrop("example.app", 28)
        assertEquals(28, ui.appTopCropPreviewFor("example.app"))
        assertNull(ui.appTopCropPreviewFor("other.app"))
        ui.previewAppTopCrop("other.app", 16)
        assertEquals(28, ui.appTopCropPreviewFor("example.app"))
        ui.previewAppTopCrop("example.app", 999)
        assertEquals(48, ui.appTopCropPreviewFor("example.app"))
        assertTrue(ui.dismissAnyOpenOverlay())
        assertNull(ui.appTopCropPreviewFor("example.app"))
        ui.editingAppDpiTarget = "example.app" to "Example"
        assertNull(ui.appTopCropPreviewFor("example.app"))
    }
}
