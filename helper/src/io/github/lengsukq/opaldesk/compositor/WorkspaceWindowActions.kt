package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.protocol.WindowRect
import io.github.lengsukq.opaldesk.protocol.WindowTilingLayout
import io.github.lengsukq.opaldesk.protocol.CompositorGeometry

internal data class StageGroupSwitchRequest(val groupId: Int, val focusId: Int? = null)
internal data class StageSnapRequest(val windowId: Int, val presentation: String)
internal data class StageSnapPlan(val frames: Map<Int, WindowRect>, val assist: StageSplitAssist? = null)

/** Shared policy for UI entry points. Stage layout remains owned by StageManagerHost. */
internal object WorkspaceWindowActions {
    fun scopedWindows(scene: CompositorScene, ui: WorkspaceUiState): List<CompositorWindow> =
        if (!ui.stageRequested) scene.windows else scene.windows.filter { it.windowId in ui.stage.groups?.active?.windows.orEmpty() }

    fun tilingWindowCount(scene: CompositorScene, ui: WorkspaceUiState): Int =
        if (!ui.stageRequested) scene.windows.size else scopedWindows(scene, ui).count { !it.isMinimized && !it.isFullscreen }

    fun closeAll(scene: CompositorScene, ui: WorkspaceUiState, removeTasks: Boolean) {
        if (!ui.stageRequested) BridgeClient.closeAllWindowsAsync(removeTasks = removeTasks)
        else if (!ui.stage.busy) scopedWindows(scene, ui).forEach {
            BridgeClient.sendWindowActionAsync(it.windowId, BridgeProtocol.WinAction.CLOSE)
        }
    }

    fun minimizeAll(scene: CompositorScene, ui: WorkspaceUiState) {
        if (!ui.stageRequested) minimizeAllVisibleWindows(scene)
        else if (!ui.stage.busy) scopedWindows(scene, ui).filterNot { it.isMinimized }.forEach {
            BridgeClient.sendWindowActionAsync(it.windowId, BridgeProtocol.WinAction.MINIMIZE)
        }
    }

    /** Returns true when stage owns the action, even if temporarily busy. Never fall through to desktop IPC. */
    fun requestSnap(ui: WorkspaceUiState, windowId: Int, presentation: String): Boolean {
        if (!ui.stageRequested) return false
        if (!ui.stage.busy && ui.stage.groups?.groups?.any { windowId in it.windows } == true) {
            ui.stage.snapRequest = StageSnapRequest(windowId, presentation)
        }
        return true
    }

    fun requestTiling(ui: WorkspaceUiState, layout: WindowTilingLayout): Boolean {
        if (!ui.stageRequested) return false
        if (!ui.stage.busy && ui.stage.groups != null) ui.stage.tilingRequest = layout
        return true
    }

    fun focus(ui: WorkspaceUiState, window: CompositorWindow) {
        if (ui.stageRequested) {
            if (ui.stage.busy) return
            val groups = ui.stage.groups
            val owner = groups?.groups?.firstOrNull { window.windowId in it.windows }
            if (owner != null && owner.id != groups.activeId) {
                ui.stage.switchRequest = StageGroupSwitchRequest(owner.id, window.windowId)
                return
            }
        }
        BridgeClient.sendWindowActionAsync(window.windowId, BridgeProtocol.WinAction.FOCUS)
    }

    fun selectSplitCompanion(ui: WorkspaceUiState, appKey: String, scene: CompositorScene, target: WindowRect? = null): Boolean {
        if (!ui.stageRequested || ui.stage.busy) return false
        val assist = ui.stage.splitAssist ?: return false
        val existing = scene.windows.firstOrNull { it.windowId in assist.occupied && it.appKey == appKey }
        if (existing != null) {
            focus(ui, existing)
            return true
        }
        if (target != null && target !in assist.vacancies) return false
        if (ui.stage.groups?.activeId != assist.groupId) return false
        ui.dismissAllPopovers()
        ui.stage.splitSelection = StageSplitSelection(assist, appKey, target?.takeIf { it in assist.vacancies } ?: assist.vacant)
        return true
    }

    fun snap(ui: WorkspaceUiState, window: CompositorWindow, presentation: String,
        canvasW: Int, canvasH: Int, density: Float, dockInsetDp: Float, topBarDp: Float) {
        if (requestSnap(ui, window.windowId, presentation)) return
        if (presentation == BridgeProtocol.Presentation.MAXIMIZED) {
            BridgeClient.sendWindowActionAsync(window.windowId, BridgeProtocol.WinAction.TOGGLE_MAXIMIZE)
            return
        }
        val insets = ui.windowDockInsets
        val r = CompositorGeometry.computeSnapPreviewRect(presentation, canvasW, canvasH, density,
            insets.bottom, ui.windowTopInsetDp, insets.left, insets.right)
        BridgeClient.updateWindowFrameAsync(window.windowId, r.left, r.top, r.right, r.bottom, presentation)
    }
}

internal object StageQuickLayoutPolicy {
    fun canApplyPreset(layout: WindowTilingLayout, count: Int): Boolean =
        count > 0 && (layout == WindowTilingLayout.CASCADE || count <= layout.maxSlots) &&
            (count > 1 || layout == WindowTilingLayout.SPLIT_2_COLS ||
                layout == WindowTilingLayout.SPLIT_2_MAIN_SIDE || layout == WindowTilingLayout.SPLIT_4_GRID)

    fun grid(groupId: Int, ids: List<Int>, area: WindowRect, gap: Int): StageSnapPlan? {
        val slots = StageVacancyPolicy.quarters(area, gap)
        if (slots.size != 4 || ids.isEmpty() || ids.size > slots.size) return null
        val frames = ids.zip(slots).toMap()
        return StageSnapPlan(frames, StageVacancyPolicy.assist(groupId, ids.first(), area, frames, slots))
    }

    fun snap(groupId: Int, ids: List<Int>, request: StageSnapRequest, area: WindowRect, gap: Int,
        currentFrames: Map<Int, WindowRect> = emptyMap()): StageSnapPlan? {
        if (request.windowId !in ids) return null
        val anchor = StageWorkspaceLayout.snap(area, request.presentation, gap)
        val otherIds = ids.filterNot { it == request.windowId }
        if (anchor == area) return StageSnapPlan(mapOf(request.windowId to anchor))
        val quarter = StageVacancyPolicy.isQuarter(request.presentation)
        val opposite = when (request.presentation) {
            BridgeProtocol.Presentation.SNAP_LEFT -> BridgeProtocol.Presentation.SNAP_RIGHT
            BridgeProtocol.Presentation.SNAP_RIGHT -> BridgeProtocol.Presentation.SNAP_LEFT
            else -> null
        }
        if (!quarter && opposite == null) return StageSnapPlan(mapOf(request.windowId to anchor))
        val candidates = if (quarter) StageVacancyPolicy.quarters(area, gap)
            else listOf(StageWorkspaceLayout.snap(area, opposite!!, gap))
        val frames = linkedMapOf(request.windowId to anchor)
        // Keep all unaffected windows in their existing positions. Only move windows
        // intersecting the newly snapped anchor (or each other).
        val displaced = mutableListOf<Int>()
        for (id in otherIds) {
            val frame = currentFrames[id]
            if (frame != null && StageWorkspaceLayout.clamp(frame, area) == frame &&
                frames.values.none { StageVacancyPolicy.overlaps(it, frame) }) frames[id] = frame
            else displaced.add(id)
        }
        val remaining = StageVacancyPolicy.freeSlots(candidates, frames.values)
        if (displaced.isNotEmpty()) {
            if (!quarter && frames.size == 1 && remaining.size == 1) {
                frames.putAll(StageWorkspaceLayout.defaultFrames(displaced, remaining.single(), gap))
            } else {
                if (remaining.size < displaced.size) return null
                frames.putAll(displaced.zip(remaining))
            }
        }
        // A partly occupied half may still have a free quarter.
        val available = if (!quarter && StageVacancyPolicy.freeSlots(candidates, frames.values).isEmpty())
            StageVacancyPolicy.quarters(area, gap) else candidates
        return StageSnapPlan(frames, StageVacancyPolicy.assist(groupId, request.windowId, area, frames, available))
    }
}
