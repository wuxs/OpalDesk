package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.prefs.StageBarVisibility
import io.github.lengsukq.opaldesk.prefs.StageModeConfig
import org.junit.Assert.*
import org.junit.Test

class WorkspaceModePolicyTest {
    @Test fun desktopIgnoresStageOverrides() {
        val config = StageModeConfig(StageBarVisibility.HIDE, StageBarVisibility.AUTO_HIDE, true)
        assertTrue(config.topVisible(false, true))
        assertFalse(config.dockVisible(false, false))
        assertFalse(config.dockAutoHide(false, false))
    }

    @Test fun stageVisibilityDoesNotDependOnDesktopWhenExplicitlyConfigured() {
        val config = StageModeConfig(StageBarVisibility.HIDE, StageBarVisibility.AUTO_HIDE)
        assertFalse(config.topVisible(true, true))
        assertTrue(config.dockVisible(true, false))
        assertTrue(config.dockAutoHide(true, false))
        val hidden = config.copy(dock = StageBarVisibility.HIDE)
        assertTrue(hidden.dockVisible(true, true))
        assertTrue(hidden.dockAutoHide(true, false))
    }

    @Test fun stageDefaultsToRealAutoHideDockAndPreservesDesktopPreferences() {
        val config = StageModeConfig()
        for (normal in listOf(true, false)) {
            assertEquals(normal, config.topVisible(true, normal))
            assertTrue(config.dockVisible(true, normal))
            assertTrue(config.dockAutoHide(true, normal))
            assertFalse(config.dockOrbMode(true, normal))
            assertEquals(normal, config.dockOrbMode(false, normal))
        }
        assertFalse(config.copy(dock = StageBarVisibility.SHOW).dockAutoHide(true, true))
    }

    @Test fun quickGridHasExactlyOneContextualSlotForEveryDisplayType() {
        assertEquals(QuickControlSlot.OVERVIEW, QuickControlSlot.resolve(false, false))
        assertEquals(QuickControlSlot.EXTERNAL_IME, QuickControlSlot.resolve(false, true))
        assertEquals(QuickControlSlot.TRACKPAD, QuickControlSlot.resolve(true, false))
        assertEquals(QuickControlSlot.TRACKPAD, QuickControlSlot.resolve(true, true))
    }
}
