package io.github.lengsukq.opaldesk.automation

import android.content.Context
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.KeyEvent
import android.view.KeyCharacterMap
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.DesktopRenderGrant
import io.github.lengsukq.opaldesk.DesktopSessionCoordinator
import io.github.lengsukq.opaldesk.writeDesktopGrant
import io.github.lengsukq.opaldesk.compositor.LiveWindowPreviewRegistry
import io.github.lengsukq.opaldesk.compositor.WorkspaceUiState
import io.github.lengsukq.opaldesk.compositor.WorkspaceWindowActions
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.protocol.DaemonVersionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean

internal data class McpGrants(val windows: Boolean = false, val capture: Boolean = false, val input: Boolean = false)

/** Main-thread registry; ambiguous workspace ownership fails closed. No polling or render hooks. */
internal object McpWorkspaceRegistry {
    private data class Entry(val context: Context, val grant: DesktopRenderGrant?)
    private val owners = LinkedHashMap<WorkspaceUiState, Entry>()
    fun attach(ui: WorkspaceUiState, context: Context, grant: DesktopRenderGrant?) {
        owners[ui] = Entry(context.applicationContext, grant)
    }
    fun detach(ui: WorkspaceUiState) { owners.remove(ui) }
    fun currentGrant(): DesktopRenderGrant? = owners.entries.singleOrNull()?.value?.grant
        ?.takeIf { DesktopSessionCoordinator.isCurrent(it) }
    fun single(): Pair<WorkspaceUiState, Context>? = owners.entries.singleOrNull()?.let { entry ->
        val grant = entry.value.grant ?: return@let null
        if (DesktopSessionCoordinator.isCurrent(grant)) entry.key to entry.value.context else null
    }
}

/** Per-listener capabilities are immutable; revocation prevents new dispatches. */
internal class McpDesktopSession(val grants: McpGrants = McpGrants()) {
    private val active = AtomicBoolean(true)
    private val capturing = AtomicBoolean(false)
    fun revoke() { active.set(false) }
    private fun result(outcome: String) = JSONObject().put("outcome", outcome)
    private fun available() = active.get() && BridgeClient.statusFlow.value.connected
    private fun target(args: JSONObject): CompositorWindow? {
        val seq = args.opt("sequence") as? Number ?: return null
        val id = args.opt("windowId") as? Number ?: return null
        val scene = BridgeClient.sceneFlow.value
        if (seq.toDouble() != seq.toLong().toDouble() || seq.toLong() != scene.seq ||
            id.toDouble() != id.toInt().toDouble() || id.toInt() <= 0) return null
        return scene.windows.firstOrNull { it.windowId == id.toInt() }
    }

    suspend fun captureDisplay(args: JSONObject): JSONObject {
        if (!grants.capture || !available()) return result("denied")
        val display = args.opt("displayId") as? Number ?: return result("invalid_arguments")
        val sequence = args.opt("sequence") as? Number ?: return result("invalid_arguments")
        if (args.length() != 2 || display.toInt() <= 0 || display.toDouble() != display.toInt().toDouble() ||
            sequence.toDouble() != sequence.toLong().toDouble()) return result("invalid_arguments")
        val scene = BridgeClient.sceneFlow.value
        if (scene.seq != sequence.toLong()) return result("stale_scene")
        val window = scene.windows.singleOrNull { it.isLive && it.displayId == display.toInt() }
            ?: return result("unsupported_display")
        return capture(JSONObject().put("windowId", window.windowId).put("sequence", sequence.toLong()))
    }

    suspend fun windowState(args: JSONObject): JSONObject = withContext(Dispatchers.Main.immediate) {
        if (!available()) return@withContext result("denied")
        if (args.length() != 2) return@withContext result("invalid_arguments")
        val window = target(args) ?: return@withContext result("stale_or_missing_window")
        result("ok").put("windowId", window.windowId).put("displayId", window.displayId)
            .put("taskId", window.taskId).put("taskVerified", window.taskVerified)
            .put("state", window.state).put("presentation", window.presentation)
            .put("focused", window.focused).put("firstFrameReady", LiveWindowPreviewRegistry.hasRenderedSurface(window.windowId))
            .put("contentWidth", window.contentWidth).put("contentHeight", window.contentHeight)
            .put("contentDpi", window.contentDpi).apply {
                if (grants.windows) {
                    put("package", window.pkg)
                    put("userId", window.userId)
                }
            }
    }
    private fun accepted() = result("dispatched").put("completionVerified", false)

    suspend fun apps(): JSONObject = withContext(Dispatchers.Main.immediate) {
        if (!grants.windows || !available()) return@withContext result("denied")
        val (ui, _) = McpWorkspaceRegistry.single() ?: return@withContext result("workspace_unavailable")
        result("ok").put("apps", JSONArray().apply {
            ui.allApps.take(2000).forEach { app ->
                put(JSONObject().put("package", app.pkg).put("activity", app.activityClass).put("userId", app.userId))
            }
        })
    }

    suspend fun launch(args: JSONObject): JSONObject = withContext(Dispatchers.Main.immediate) {
        if (!grants.windows || !available()) return@withContext result("denied")
        val (ui, ctx) = McpWorkspaceRegistry.single() ?: return@withContext result("workspace_unavailable")
        val grant = McpWorkspaceRegistry.currentGrant() ?: return@withContext result("workspace_unavailable")
        if (ui.stageRequested) return@withContext result("stage_mode_unsupported")
        val pkg = args.opt("package") as? String ?: return@withContext result("invalid_arguments")
        val activity = args.opt("activity") as? String ?: return@withContext result("invalid_arguments")
        val user = args.opt("userId") as? Number ?: return@withContext result("invalid_arguments")
        if (args.length() != 3 || user.toDouble() != user.toInt().toDouble()) return@withContext result("invalid_arguments")
        val app = ui.allApps.firstOrNull { it.pkg == pkg && it.activityClass == activity && it.userId == user.toInt() }
            ?: return@withContext result("app_not_in_catalog")
        val existing = BridgeClient.sceneFlow.value.windows.firstOrNull { it.pkg == pkg && it.userId == app.userId }
        if (existing != null) {
            WorkspaceWindowActions.focus(ui, existing)
            return@withContext accepted().put("windowId", existing.windowId)
        }
        withContext(Dispatchers.IO + DesktopSessionCoordinator.commandContext(grant)) {
            if (!available() || !DesktopSessionCoordinator.isCurrent(grant)) return@withContext result("stale_or_revoked")
            AppPrefs.recordAppLaunch(ctx, app.pkg)
            val id = BridgeClient.openWindow(app.pkg, app.activityClass, userId = app.userId)
            if (id > 0) accepted().put("windowId", id) else result("rejected")
        }
    }

    suspend fun windowAction(args: JSONObject): JSONObject = withContext(Dispatchers.Main.immediate) {
        if (!grants.windows || !available()) return@withContext result("denied")
        val (ui, _) = McpWorkspaceRegistry.single() ?: return@withContext result("workspace_unavailable")
        val window = target(args) ?: return@withContext result("stale_or_missing_window")
        if (args.length() != 3) return@withContext result("invalid_arguments")
        val action = args.optString("action")
        if (action == "snap_left" || action == "snap_right") {
            val presentation = if (action == "snap_left") BridgeProtocol.Presentation.SNAP_LEFT else BridgeProtocol.Presentation.SNAP_RIGHT
            if (ui.stageRequested) {
                if (ui.stage.busy || ui.stage.groups?.groups?.none { window.windowId in it.windows } != false)
                    return@withContext result("workspace_busy_or_window_unavailable")
                WorkspaceWindowActions.requestSnap(ui, window.windowId, presentation)
                return@withContext accepted()
            }
            val scene = BridgeClient.sceneFlow.value
            if (scene.canvasWidth <= 0 || scene.canvasHeight <= 0 || scene.canvasDpi <= 0)
                return@withContext result("canvas_unavailable")
            val density = scene.canvasDpi / 160f
            LiveWindowPreviewRegistry.armResizeBridgeSync(window.windowId)
            WorkspaceWindowActions.snap(ui, window, presentation, scene.canvasWidth, scene.canvasHeight,
                density, ui.windowDockInsets.bottom, ui.windowTopInsetDp)
            return@withContext accepted()
        }
        if (ui.stageRequested) {
            if (ui.stage.busy) return@withContext result("workspace_busy")
            if (action == "focus") { WorkspaceWindowActions.focus(ui, window); return@withContext accepted() }
            return@withContext result("stage_mode_unsupported")
        }
        val code = when (action) {
            "focus" -> BridgeProtocol.WinAction.FOCUS
            "close" -> BridgeProtocol.WinAction.CLOSE
            "minimize" -> if (window.isMinimized) return@withContext result("already_satisfied") else BridgeProtocol.WinAction.MINIMIZE
            "maximize" -> if (window.isMaximized) return@withContext result("already_satisfied") else BridgeProtocol.WinAction.TOGGLE_MAXIMIZE
            "fullscreen" -> if (window.isFullscreen) return@withContext result("already_satisfied") else BridgeProtocol.WinAction.TOGGLE_FULLSCREEN
            "restore" -> when {
                window.isMinimized -> BridgeProtocol.WinAction.FOCUS
                window.isFullscreen -> BridgeProtocol.WinAction.TOGGLE_FULLSCREEN
                window.isMaximized -> BridgeProtocol.WinAction.TOGGLE_MAXIMIZE
                else -> return@withContext result("unsupported_presentation")
            }
            else -> return@withContext result("invalid_arguments")
        }
        if (code == BridgeProtocol.WinAction.TOGGLE_MAXIMIZE || code == BridgeProtocol.WinAction.TOGGLE_FULLSCREEN) {
            if (window.isMaximized || window.isFullscreen) LiveWindowPreviewRegistry.armResizeBridgeSync(window.windowId)
        }
        BridgeClient.sendWindowActionAsync(window.windowId, code)
        accepted()
    }

    /** Coordinates are content pixels from window.list, not physical screen or screenshot pixels. */
    suspend fun tap(args: JSONObject): JSONObject = withContext(Dispatchers.Main.immediate) {
        if (!grants.input || !available()) return@withContext result("denied")
        val grant = McpWorkspaceRegistry.currentGrant() ?: return@withContext result("workspace_unavailable")
        val window = target(args) ?: return@withContext result("stale_or_missing_window")
        if (!window.isLive || !window.focused || !window.taskVerified ||
            window.displayUniqueId.isBlank() || !LiveWindowPreviewRegistry.hasRenderedSurface(window.windowId)) {
            return@withContext result("window_not_ready")
        }
        if (BridgeClient.statusFlow.value.versionState != DaemonVersionState.MATCH)
            return@withContext result("matching_daemon_required")
        val x = (args.opt("x") as? Number)?.toFloat() ?: return@withContext result("invalid_arguments")
        val y = (args.opt("y") as? Number)?.toFloat() ?: return@withContext result("invalid_arguments")
        if (args.length() != 4 || !x.isFinite() || !y.isFinite() ||
            x < 0 || y < 0 || x >= window.contentWidth || y >= window.contentHeight)
            return@withContext result("invalid_coordinates")
        val binder = BridgeClient.currentBinderIdentity() ?: return@withContext result("disconnected")
        withContext(Dispatchers.IO) {
            if (!available() || !DesktopSessionCoordinator.isCurrent(grant) || BridgeClient.currentBinderIdentity() !== binder ||
                target(args) != window) return@withContext result("stale_or_revoked")
            val ok = BridgeClient.transact(binder, BridgeProtocol.Tx.AUTOMATION_TAP, oneway = false,
                writeArgs = {
                    it.writeDesktopGrant(grant)
                    it.writeInt(window.windowId)
                    it.writeInt(window.displayId)
                    it.writeInt(window.taskId)
                    it.writeString(window.displayUniqueId)
                    it.writeInt(window.contentWidth)
                    it.writeInt(window.contentHeight)
                    it.writeFloat(x)
                    it.writeFloat(y)
                }) { it.readInt() != 0 }
            if (ok == true) result("injected").put("completionVerified", false)
            else result("rejected_or_unsupported")
        }
    }

    suspend fun frame(args: JSONObject): JSONObject = withContext(Dispatchers.Main.immediate) {
        if (!grants.windows || !available()) return@withContext result("denied")
        val (ui, _) = McpWorkspaceRegistry.single() ?: return@withContext result("workspace_unavailable")
        val window = target(args) ?: return@withContext result("stale_or_missing_window")
        if (ui.stageRequested) return@withContext result("stage_mode_unsupported")
        if (window.isMinimized || window.isFullscreen || window.isMaximized) return@withContext result("restore_required")
        val scene = BridgeClient.sceneFlow.value
        fun int(key: String): Int? {
            val n = args.opt(key) as? Number ?: return null
            return n.toInt().takeIf { it.toDouble() == n.toDouble() }
        }
        val x = int("left") ?: return@withContext result("invalid_arguments")
        val y = int("top") ?: return@withContext result("invalid_arguments")
        val right = int("right") ?: return@withContext result("invalid_arguments")
        val bottom = int("bottom") ?: return@withContext result("invalid_arguments")
        if (args.length() != 6 || x < 0 || y < 0 || right > scene.canvasWidth || bottom > scene.canvasHeight ||
            right.toLong() - x < 160 || bottom.toLong() - y < 120) return@withContext result("invalid_frame")
        if (right - x < window.frame.width || bottom - y < window.frame.height) {
            LiveWindowPreviewRegistry.armResizeBridgeSync(window.windowId)
        }
        BridgeClient.updateWindowFrameAsync(window.windowId, x, y, right, bottom, BridgeProtocol.Presentation.FLOATING)
        accepted()
    }

    suspend fun key(args: JSONObject): JSONObject = withContext(Dispatchers.Main.immediate) {
        if (!grants.input || !available()) return@withContext result("denied")
        if (McpWorkspaceRegistry.single() == null) return@withContext result("workspace_unavailable")
        val window = target(args) ?: return@withContext result("stale_or_missing_window")
        if (args.length() != 3 || !window.isLive || !window.focused || !window.taskVerified ||
            window.displayUniqueId.isBlank() || !LiveWindowPreviewRegistry.hasRenderedSurface(window.windowId)) {
            return@withContext result("window_not_ready")
        }
        val key = when (args.optString("key")) {
            "back" -> KeyEvent.KEYCODE_BACK
            "enter" -> KeyEvent.KEYCODE_ENTER
            "tab" -> KeyEvent.KEYCODE_TAB
            "escape" -> KeyEvent.KEYCODE_ESCAPE
            "up" -> KeyEvent.KEYCODE_DPAD_UP
            "down" -> KeyEvent.KEYCODE_DPAD_DOWN
            "left" -> KeyEvent.KEYCODE_DPAD_LEFT
            "right" -> KeyEvent.KEYCODE_DPAD_RIGHT
            else -> return@withContext result("invalid_arguments")
        }
        BridgeClient.injectGuardedWindowKeyAsync(window, KeyEvent.ACTION_DOWN, key, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0)
        BridgeClient.injectGuardedWindowKeyAsync(window, KeyEvent.ACTION_UP, key, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0)
        accepted()
    }

    suspend fun capture(args: JSONObject): JSONObject {
        if (!capturing.compareAndSet(false, true)) return result("capture_busy")
        try {
            return captureOnce(args)
        } finally {
            capturing.set(false)
        }
    }

    private suspend fun captureOnce(args: JSONObject): JSONObject {
        val captured = withContext(Dispatchers.Main.immediate) {
            if (!grants.capture || !available() || args.length() != 2) return@withContext null
            val (_, ctx) = McpWorkspaceRegistry.single() ?: return@withContext null
            val grant = McpWorkspaceRegistry.currentGrant() ?: return@withContext null
            val window = target(args) ?: return@withContext null
            if (!window.isLive || !window.taskVerified || window.displayUniqueId.isBlank()) return@withContext null
            val display = ctx.getSystemService(DisplayManager::class.java)?.getDisplay(window.displayId)
                ?: return@withContext null
            // Never export secure-capable or protected display buffers. Do not use cached previews.
            if ((display.flags and (Display.FLAG_SECURE or Display.FLAG_SUPPORTS_PROTECTED_BUFFERS)) != 0) return@withContext null
            LiveWindowPreviewRegistry.captureFreshAutomationFrame(window.windowId, 1024)?.let { it to grant }
        } ?: return result("denied_or_unavailable")
        val (bitmap, grant) = captured
        return withContext(Dispatchers.Default) {
            try {
                if (!available() || !DesktopSessionCoordinator.isCurrent(grant)) return@withContext result("stale_or_revoked")
                val out = ByteArrayOutputStream()
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out) || out.size() > 1_048_576) {
                    return@withContext result("capture_failed")
                }
                if (!available() || !DesktopSessionCoordinator.isCurrent(grant)) return@withContext result("stale_or_revoked")
                result("ok").put("width", bitmap.width).put("height", bitmap.height)
                    .put("image", Base64.getEncoder().encodeToString(out.toByteArray()))
            } finally { bitmap.recycle() }
        }
    }
}
