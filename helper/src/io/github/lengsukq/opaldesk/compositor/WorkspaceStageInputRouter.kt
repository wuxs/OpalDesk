package io.github.lengsukq.opaldesk.compositor

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.input.InputBindingAction
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.WindowTilingLayout

/** Local input bridge. A registered workspace consumes stage actions, including while busy. */
internal object WorkspaceStageInputRouter {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var active: WorkspaceUiState? = null

    fun attach(ui: WorkspaceUiState) { active = ui }
    fun detach(ui: WorkspaceUiState) {
        if (active === ui) active = null
        main.removeCallbacksAndMessages(ui)
    }

    private fun dispatch(block: (WorkspaceUiState) -> Unit): Boolean {
        val owner = active ?: return false
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (owner.stageRequested) block(owner)
        } else main.postAtTime({ if (active === owner && owner.stageRequested) block(owner) }, owner, SystemClock.uptimeMillis())
        return true
    }

    fun tile(layout: WindowTilingLayout): Boolean = dispatch { WorkspaceWindowActions.requestTiling(it, layout) }

    fun handle(action: InputBindingAction, windowId: Int?): Boolean = when (action) {
        InputBindingAction.TILE_2_SPLIT -> tile(WindowTilingLayout.SPLIT_2_COLS)
        InputBindingAction.SNAP_LEFT, InputBindingAction.SNAP_RIGHT, InputBindingAction.TOGGLE_MAXIMIZE ->
            dispatch { ui ->
                if (windowId != null) WorkspaceWindowActions.requestSnap(ui, windowId, when (action) {
                    InputBindingAction.SNAP_LEFT -> BridgeProtocol.Presentation.SNAP_LEFT
                    InputBindingAction.SNAP_RIGHT -> BridgeProtocol.Presentation.SNAP_RIGHT
                    else -> BridgeProtocol.Presentation.MAXIMIZED
                })
            }
        InputBindingAction.MINIMIZE_WINDOW -> dispatch { ui ->
            if (!ui.stage.busy && windowId != null && windowId in ui.stage.groups?.active?.windows.orEmpty())
                ui.stage.moveRequest = windowId to StageTaskGroups.NEW_GROUP_TARGET
        }
        InputBindingAction.SWITCH_WINDOW -> dispatch { ui ->
            val windows = WorkspaceWindowActions.scopedWindows(BridgeClient.sceneFlow.value, ui).filterNot { it.isMinimized }
            if (windows.size > 1 && !ui.stage.busy) {
                val next = windows[(windows.indexOfFirst { it.focused } + 1) % windows.size]
                WorkspaceWindowActions.focus(ui, next)
            }
        }
        else -> false
    }
}
