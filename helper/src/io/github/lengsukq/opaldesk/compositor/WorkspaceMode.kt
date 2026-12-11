package io.github.lengsukq.opaldesk.compositor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.ui.onTapOrContextAction

internal enum class WorkspaceMode { DESKTOP, STAGE }

/** Shared input surface, with explicit mode-owned commands. */
@Composable
internal fun WorkspaceModeBackdrop(ui: WorkspaceUiState, stage: Boolean, fullscreen: Boolean) {
    val ctx = LocalContext.current
    val theme by remember(ctx) { io.github.lengsukq.opaldesk.prefs.DesktopThemePrefs.observe(ctx) }.collectAsState()
    Box(Modifier.fillMaxSize()
        .desktopTouchGestures(theme.desktopGestures && !ui.isWidgetEditMode && !ui.hasAnyOpenOverlay() && !fullscreen) { gesture ->
            when (gesture) {
                DesktopGesture.OVERVIEW -> ui.openExposeOverview()
                DesktopGesture.SHOW_DESKTOP -> if (stage) ui.openExposeOverview() else minimizeAllVisibleWindows(BridgeClient.sceneFlow.value)
                DesktopGesture.PREVIOUS_GROUP, DesktopGesture.NEXT_GROUP -> if (stage) {
                    val groups = ui.stage.groups
                    if (groups != null && groups.groups.size > 1) {
                        val current = groups.groups.indexOfFirst { it.id == groups.activeId }
                        val delta = if (gesture == DesktopGesture.NEXT_GROUP) 1 else -1
                        ui.stage.switchRequest = StageGroupSwitchRequest(groups.groups[(current + delta + groups.groups.size) % groups.groups.size].id)
                    }
                }
            }
        }
        .onTapOrContextAction(stage, fullscreen, ui.showSpotlight, ui.showAppDrawer, ui.showExposeOverview, ui.showControlCenter,
            ui.showDpiPopover, ui.showResolutionModal, ui.showShortcutsPopover, ui.showFeatureGuide, ui.showDexSettings,
            ui.showFaqModal, ui.contextMenuTarget, ui.guideIconMenuPos, ui.wallpaperMenuPos,
            onPrimaryTap = { ui.dexSettingsFocused = false; ui.dismissAllPopovers() },
            onContextAction = { pos ->
                ui.dismissAllPopovers()
                if (stage) {
                    ui.controlCenterAnchor = PopoverAnchorSource.TOP_BAR
                    ui.controlCenterInitialTab = 0
                    ui.showControlCenter = true
                } else ui.wallpaperMenuPos = pos
            }))
}
