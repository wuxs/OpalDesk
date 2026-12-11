package io.github.lengsukq.opaldesk.compositor

/** One policy for the rail, split assist and app-catalog drag targets. */
internal data class StageOverlayPolicy(val visible: Boolean, val interactive: Boolean, val catalogDrag: Boolean) {
    companion object {
        fun resolve(stage: Boolean, connected: Boolean, fullscreen: Boolean, blocking: Boolean,
            drawer: Boolean, busy: Boolean, editor: Boolean): StageOverlayPolicy {
            val visible = stage && connected && !fullscreen && !blocking
            return StageOverlayPolicy(visible, visible && !busy && !editor && !drawer,
                visible && drawer && !busy && !editor)
        }
        fun from(ui: WorkspaceUiState, connected: Boolean, fullscreen: Boolean) =
            resolve(ui.stageRequested, connected, fullscreen, ui.hasAnyOpenOverlay(ignoreAppDrawer = true),
                ui.showAppDrawer, ui.stage.busy, ui.stage.menuGroupId != null)
    }
}
