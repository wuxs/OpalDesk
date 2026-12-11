package io.github.lengsukq.opaldesk.automation

import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.DaemonStatus
import io.github.lengsukq.opaldesk.protocol.RemoteStreamStatus
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Read-only automation boundary. Uses the existing pushed runtime state; never
 * starts the daemon, polls Binder, or exposes private application content.
 * Transport and mutation adapters must enforce authorization before calling it.
 */
internal class AutomationGateway(
    private val status: StateFlow<DaemonStatus> = BridgeClient.statusFlow,
    private val scene: StateFlow<CompositorScene> = BridgeClient.sceneFlow,
    private val remote: StateFlow<RemoteStreamStatus> = BridgeClient.remoteStatusFlow,
) {
    fun snapshot(): JSONObject = snapshotOf(status.value, scene.value, remote.value)

    fun observations() = combine(status, scene, remote) { daemon, current, cast ->
        // Keep event payloads compact and avoid app titles, addresses or log text.
        JSONObject().put("daemonConnected", daemon.connected).put("sequence", current.seq)
            .put("castConnected", daemon.connected && cast.connected)
            .put("inputBackend", daemon.inputBackendMode).put("inputStatus", daemon.injectStatus)
            .put("castWidth", if (cast.connected) cast.width else 0)
            .put("castHeight", if (cast.connected) cast.height else 0)
            .put("castFpsX100", if (cast.connected) cast.fpsX100 else 0)
            .put("canvasWidth", current.canvasWidth).put("canvasHeight", current.canvasHeight)
            .put("canvasDpi", current.canvasDpi).put("memoryPressure", current.memoryPressure)
            .put("windows", JSONArray().apply {
                if (daemon.connected) current.windows.take(64).forEach { window ->
                    put(JSONObject().put("id", window.windowId).put("displayId", window.displayId)
                        .put("state", window.state).put("presentation", window.presentation)
                        .put("focused", window.focused).put("width", window.contentWidth).put("height", window.contentHeight)
                        .put("dpi", window.contentDpi))
                }
            })
    }

    fun capabilities(): JSONObject = JSONObject().apply {
        put("androidApi", android.os.Build.VERSION.SDK_INT)
        put("daemonConnected", status.value.connected)
        put("protocolVersion", status.value.protocolVersion)
        put("rootEnhanced", status.value.rootEnhanced)
        put("inputBackend", status.value.inputBackendMode)
        put("inputStatus", status.value.injectStatus)
        put("supportedTools", JSONArray().put("runtime.get_state").put("device.get_capabilities")
            .put("window.list").put("display.list").put("cast.get_state").put("state.wait_for_scene_after"))
        put("access", "read_only")
        put("captureSupported", false)
        put("inputControlSupported", false)
        put("lanSupported", false)
    }

    fun windows(): JSONObject {
        val state = snapshot().getJSONObject("scene")
        return JSONObject().put("available", state.getBoolean("available"))
            .put("sequence", state.opt("sequence") ?: JSONObject.NULL)
            .put("windows", state.optJSONArray("windows") ?: JSONArray())
    }

    fun displays(): JSONObject {
        val state = snapshot().getJSONObject("scene")
        val result = JSONArray()
        val windows = state.optJSONArray("windows") ?: JSONArray()
        val seen = HashSet<Int>()
        for (i in 0 until windows.length()) {
            val window = windows.getJSONObject(i)
            val id = window.getInt("displayId")
            if (id <= 0 || !seen.add(id)) continue
            result.put(JSONObject().put("displayId", id).put("windowId", window.getInt("windowId"))
                .put("width", window.getInt("contentWidth")).put("height", window.getInt("contentHeight"))
                .put("dpi", window.getInt("contentDpi")))
        }
        return JSONObject().put("available", state.getBoolean("available"))
            .put("scope", "compositor_window_displays").put("displays", result)
    }

    fun castState(): JSONObject = snapshot().getJSONObject("cast")

    /** Only fixed diagnostic categories are exported; arbitrary log text remains private. */
    fun logMetadata(after: Long): JSONObject {
        val safeTags = setOf("IPC", "Window", "ResizeBridge", "Service", "Surface", "Cast", "Input")
        val entries = io.github.lengsukq.opaldesk.diagnostics.OpalLogStore.entriesFlow.value
            .filter { it.seq > after && it.tag in safeTags }.take(100)
        return JSONObject().put("messagesOmitted", true).put("events", JSONArray().apply {
            entries.forEach { entry ->
                put(JSONObject().put("sequence", entry.seq).put("timestampMs", entry.timestampMs)
                    .put("category", entry.tag).put("level", entry.level.code))
            }
        })
    }

    suspend fun waitForWindow(windowId: Int, after: Long, condition: String, timeoutMs: Long): JSONObject {
        require(windowId > 0 && after >= 0 && timeoutMs in 1..10_000)
        val result = withTimeoutOrNull(timeoutMs) {
            combine(status, scene) { daemon, current -> daemon to current }
                .first { (daemon, current) ->
                    if (!daemon.connected) true
                    else if (current.seq <= after) false
                    else windowMatches(current, windowId, condition)
                }
        }
        return JSONObject().put("outcome", when {
            result == null -> "timeout"
            !result.first.connected -> "disconnected"
            else -> "matched"
        }).put("sequence", result?.second?.seq ?: scene.value.seq)
    }

    fun checkRuntime(): JSONObject {
        val daemon = status.value
        val current = scene.value
        val cast = remote.value
        if (!daemon.connected) return JSONObject().put("outcome", "disconnected")
        val checks = JSONArray()
        fun check(name: String, ok: Boolean) {
            checks.put(JSONObject().put("name", name).put("passed", ok))
        }
        check("canvas_dimensions", current.canvasWidth > 0 && current.canvasHeight > 0 && current.canvasDpi > 0)
        check("unique_window_ids", current.windows.map { it.windowId }.distinct().size == current.windows.size)
        val live = current.windows.filter { it.isLive }
        check("live_display_identity", live.all { it.displayId > 0 && it.contentWidth > 0 && it.contentHeight > 0 })
        check("unique_live_display_ids", live.map { it.displayId }.distinct().size == live.size)
        check("cast_dimensions", !cast.connected || (cast.width > 0 && cast.height > 0))
        val passed = (0 until checks.length()).all { checks.getJSONObject(it).getBoolean("passed") }
        return JSONObject().put("outcome", if (passed) "passed" else "failed")
            .put("sequence", current.seq).put("checks", checks)
            .put("observationalOnly", true)
    }

    /** A disconnect terminates the wait; a stale cached scene is not a success. */
    suspend fun waitForSceneAfter(sequence: Long, timeoutMs: Long): JSONObject {
        require(sequence >= 0)
        require(timeoutMs in 1..30_000)
        val observed = withTimeoutOrNull(timeoutMs) {
            combine(status, scene) { daemon, current -> daemon to current }
                .first { (daemon, current) -> !daemon.connected || current.seq > sequence }
        }
        return JSONObject().apply {
            put("outcome", when {
                observed == null -> "timeout"
                !observed.first.connected -> "disconnected"
                else -> "changed"
            })
            put("sequence", observed?.second?.seq ?: scene.value.seq)
        }
    }

    companion object {
        internal fun windowMatches(scene: CompositorScene, windowId: Int, condition: String): Boolean {
            val window = scene.windows.firstOrNull { it.windowId == windowId }
            return when (condition) {
                "closed" -> window == null
                "live" -> window?.isLive == true && window.taskVerified
                "focused" -> window?.focused == true
                "minimized" -> window?.isMinimized == true
                "maximized" -> window?.isMaximized == true
                "fullscreen" -> window?.isFullscreen == true
                "floating" -> window?.presentation == "FLOATING" && !window.isMinimized
                "snap_left" -> window?.presentation == "SNAP_LEFT"
                "snap_right" -> window?.presentation == "SNAP_RIGHT"
                else -> false
            }
        }
        internal fun snapshotOf(daemon: DaemonStatus, scene: CompositorScene, cast: RemoteStreamStatus): JSONObject =
            JSONObject().apply {
                put("daemon", JSONObject().apply {
                    put("connected", daemon.connected)
                    put("protocolVersion", daemon.protocolVersion)
                    put("uid", daemon.daemonUid)
                    put("rootEnhanced", daemon.rootEnhanced)
                    put("inputBackendMode", daemon.inputBackendMode)
                    put("inputStatus", daemon.injectStatus)
                    put("restartRequired", daemon.restartRequired)
                })
                put("scene", JSONObject().apply {
                    put("available", daemon.connected)
                    if (daemon.connected) {
                        put("sequence", scene.seq)
                        put("canvasWidth", scene.canvasWidth)
                        put("canvasHeight", scene.canvasHeight)
                        put("canvasDpi", scene.canvasDpi)
                        put("activeDisplays", scene.activeVdCount)
                        put("maxDisplays", scene.maxVdCount)
                        put("memoryPressure", scene.memoryPressure)
                        put("windows", JSONArray().apply {
                            scene.windows.forEach { window ->
                                put(JSONObject().apply {
                                    put("windowId", window.windowId)
                                    put("displayId", window.displayId)
                                    put("taskId", window.taskId)
                                    put("taskVerified", window.taskVerified)
                                    put("state", window.state)
                                    put("presentation", window.presentation)
                                    put("focused", window.focused)
                                    put("contentWidth", window.contentWidth)
                                    put("contentHeight", window.contentHeight)
                                    put("contentDpi", window.contentDpi)
                                    put("frame", JSONObject().apply {
                                        put("left", window.frame.left)
                                        put("top", window.frame.top)
                                        put("right", window.frame.right)
                                        put("bottom", window.frame.bottom)
                                    })
                                })
                            }
                        })
                    }
                })
                put("cast", JSONObject().apply {
                    put("connected", daemon.connected && cast.connected)
                    if (daemon.connected && cast.connected) {
                        put("sinkType", cast.sinkType)
                        put("width", cast.width)
                        put("height", cast.height)
                        put("fpsX100", cast.fpsX100)
                        put("bitrateKbps", cast.bitrateKbps)
                        put("desktopDisplayId", cast.desktopDisplayId)
                    }
                })
            }
    }
}
