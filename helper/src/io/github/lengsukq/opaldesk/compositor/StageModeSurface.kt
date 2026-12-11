package io.github.lengsukq.opaldesk.compositor

import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.WindowRect

/** Owns stage presentation and its lifecycle; shared window surfaces remain in WorkspaceWindowLayer. */
@Composable
internal fun StageModeSurface(ui: WorkspaceUiState, scene: CompositorScene, connected: Boolean, fullscreen: Boolean,
    canvasW: Int, canvasH: Int, stageWorkArea: WindowRect?, stageRailWidthDp: Float,
    topInset: Float, dockEdgeInsets: DockEdgeInsetsDp, autoHideRail: Boolean) {
    StageTransitionGhostLayer(ui, false, canvasW, canvasH,
        Modifier.zIndex(10_004f))
    val policy = StageOverlayPolicy.from(ui, connected, fullscreen)
    if (stageWorkArea != null && policy.visible) {
        StageWorkspaceOverlays(ui, scene, stageWorkArea, Modifier.zIndex(10_003.5f), interactive = policy.interactive)
    }
    StageManagerHost(
        ui = ui,
        scene = scene,
        connected = connected,
        // The app catalog is a drag source, not an exclusive overlay: keep the
        // rail mounted so its drop targets exist before a gesture starts.
        showPanel = policy.visible,
        railWidthDp = stageRailWidthDp,
        towardRight = false,
        canvasW = canvasW,
        canvasH = canvasH,
        stageWorkArea = stageWorkArea,
        railTopInsetDp = topInset,
        railBottomInsetDp = dockEdgeInsets.bottom,
        railSideInsetDp = dockEdgeInsets.left,
        railRightInsetDp = dockEdgeInsets.right,
        autoHideRail = autoHideRail,
        modifier = Modifier
            .fillMaxSize()
            .zIndex(10_005f),
    )

}
