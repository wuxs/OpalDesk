package io.github.lengsukq.opaldesk.compositor

import android.content.Context
import androidx.compose.runtime.*
import io.github.lengsukq.opaldesk.prefs.*
import io.github.lengsukq.opaldesk.protocol.CompositorScene

/** The load revision distinguishes explicit slot loads from saving into a different slot. */
@Composable
internal fun StageSlotCoordinator(ui: WorkspaceUiState, profile: ProfileStoreState,
    connected: Boolean, scene: CompositorScene, ctx: Context) {
    val revision = profile.loadRevision
    LaunchedEffect(revision, connected, ui.stage.busy) {
        if (!connected) {
            ui.stage.slotRevision = null
            ui.stage.slotRestore = null
            return@LaunchedEffect
        }
        if (revision == 0L || ui.stage.busy || ui.stage.slotRevision == revision) return@LaunchedEffect
        val latest = ProfileConfigStore.stateFlow.value
        if (latest.loadRevision != revision) return@LaunchedEffect
        val force = latest.stageRestoreRequested || latest.pendingStageTemplate != null
        val snapshot = latest.pendingStageTemplate ?: if (force) latest.activeSavedSlot.stageWorkspace else latest.workingConfig.stageWorkspace
        val enable = force || snapshot?.enabled == true
        ui.stage.failedSlotRevision = null
        ui.stage.failedRestoreGroup = null
        ui.stage.slotRevision = revision
        val launchSaved = force || latest.workingConfig.autoRestoreLayout
        // With auto-restore disabled, keep currently running apps and apply their
        // matching saved groups, but do not launch any absent app.
        ui.stage.slotRestore = if (enable && snapshot != null) {
            if (launchSaved) snapshot else StageSlotPolicy.runningOnly(snapshot, scene.windows.map { it.appKey })
        } else null
        ui.stageRequested = enable
        ProfileConfigStore.consumeStageRestore(revision)
    }
    LaunchedEffect(revision, connected, ui.stageRequested, ui.stage.groups,
        ui.stage.busy, ui.stage.slotRestore, ui.stage.workArea, scene.windows, profile.workingConfig.stageWorkspace?.config) {
        if (!connected || ui.stage.busy || ui.stage.slotRestore != null || profile.pendingStageTemplate != null || ui.stage.slotRevision != revision || ui.stage.failedSlotRevision == revision) return@LaunchedEffect
        val current = ProfileConfigStore.workingConfig.stageWorkspace
        if (!ui.stageRequested && ui.stage.groups != null) return@LaunchedEffect
        if (!ui.stageRequested && current == null) return@LaunchedEffect
        val captured = captureStageSlot(ui, scene, ctx) ?: return@LaunchedEffect
        ProfileConfigStore.updateWorkingStageWorkspace(revision, captured)
    }
}

internal fun captureStageSlot(ui: WorkspaceUiState, scene: CompositorScene, ctx: Context): SavedStageWorkspace? {
    val current = ProfileConfigStore.workingConfig.stageWorkspace
    val config = StageModePrefs.current(ctx)
    if (ui.stage.busy || ui.stage.slotRestore != null) return current
    if (!ui.stageRequested) return if (ui.stage.groups == null) (current ?: SavedStageWorkspace()).copy(enabled = false, config = config) else current
    val groups = ui.stage.groups ?: return current
    val area = ui.stage.workArea ?: return current
    if (area.width < 260 || area.height < 260) return current
    val captured = StageSlotPolicy.capture(groups, scene, area, ui.stage.savedLayouts, config)
    // Match the ordinary slot behavior: saving an empty desktop keeps the last
    // saved layout unless the user explicitly replaces it with a populated one.
    return if (captured.groups.isEmpty() && current != null && current.groups.isNotEmpty())
        current.copy(enabled = true, config = config) else captured
}
