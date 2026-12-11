package io.github.lengsukq.opaldesk.automation

import org.json.JSONArray
import org.json.JSONObject

/** Stateless MCP 2025-11-25 compatibility endpoint with session-scoped desktop grants. */
internal class LocalMcpProtocol(
    private val gateway: AutomationGateway,
    private val desktop: McpDesktopSession = McpDesktopSession(),
) {
    private val trace = McpTrace(gateway)
    private val audit = ArrayDeque<JSONObject>()
    fun auditEvent(event: String, outcome: String = "") = synchronized(audit) {
        if (audit.size >= 100) audit.removeFirst()
        audit.addLast(JSONObject().put("timestampMs", System.currentTimeMillis()).put("event", event).put("outcome", outcome))
    }
    private fun auditSnapshot(): JSONObject = synchronized(audit) {
        JSONObject().put("scope", "current_session").put("events", JSONArray(audit.toList()))
    }
    fun revoke() {
        desktop.revoke()
        trace.revoke()
    }
    companion object {
        const val VERSION = "2025-11-25"
        val supportedVersions = setOf("2025-03-26", "2025-06-18", VERSION)
        private fun schema(properties: JSONObject = JSONObject(), required: JSONArray = JSONArray()) =
            JSONObject().put("type", "object").put("properties", properties)
                .put("required", required).put("additionalProperties", false)
        private fun tool(name: String, description: String, input: JSONObject, readOnly: Boolean = true) =
            JSONObject().put("name", name).put("description", description).put("inputSchema", input)
                .put("annotations", JSONObject().put("readOnlyHint", readOnly).put("openWorldHint", false))
        private fun args(vararg fields: Pair<String, JSONObject>) = schema(
            JSONObject().apply { fields.forEach { (k, v) -> put(k, v) } },
            JSONArray().apply { fields.forEach { (k, _) -> put(k) } },
        )
        private fun integer() = JSONObject().put("type", "integer")
        private fun string() = JSONObject().put("type", "string")
        private fun choices(vararg values: String) = string().put("enum", JSONArray(values.toList()))
        private fun target(vararg fields: Pair<String, JSONObject>) =
            args("windowId" to integer(), "sequence" to integer(), *fields)
        fun tools(grants: McpGrants = McpGrants()): JSONArray = JSONArray()
            .put(tool("runtime.get_state", "Read sanitized daemon, window geometry and cast status.", schema()))
            .put(tool("device.get_capabilities", "Read supported automation capabilities and daemon input backend.", schema()))
            .put(tool("window.list", "List managed window IDs, task IDs and geometry.", schema()))
            .put(tool("window.get_state", "Inspect a window and first-frame readiness at a current scene sequence.", target()))
            .put(tool("display.list", "List virtual displays attached to managed compositor windows, not every physical display.", schema()))
            .put(tool("cast.get_state", "Read sanitized current casting state.", schema()))
            .put(tool("trace.begin", "Begin a bounded two-minute runtime trace.", schema(), false))
            .put(tool("trace.read", "Read up to 32 sanitized trace events after a sequence.", args("traceId" to string(), "after" to integer())))
            .put(tool("trace.end", "Stop a runtime trace.", args("traceId" to string()), false))
            .put(tool("test.check_runtime", "Check read-only compositor and casting invariants.", schema()))
            .put(tool("diagnostics.get_events", "Read recent structured diagnostic metadata without raw log messages.", args("after" to integer())))
            .put(tool("audit.list", "Read bounded current-session request and tool outcome metadata.", schema()))
            .put(tool("state.wait_for_window", "Wait for a window condition after an observed scene sequence.", args(
                "windowId" to integer(), "after" to integer(), "condition" to choices("closed", "live", "focused", "minimized", "maximized",
                    "fullscreen", "floating", "snap_left", "snap_right"), "timeoutMs" to integer())))
            .put(tool("state.wait_for_scene_after", "Wait for a newer scene sequence or disconnect.", schema(
                JSONObject()
                    .put("sequence", JSONObject().put("type", "integer").put("minimum", 0))
                    .put("timeoutMs", JSONObject().put("type", "integer").put("minimum", 1).put("maximum", 10000)),
                JSONArray().put("sequence").put("timeoutMs"),
            ))).apply {
                if (grants.windows) {
                    put(tool("app.list", "List launchable applications from the active desktop catalog.", schema()))
                    put(tool("app.launch", "Launch or focus an application from app.list.", args(
                        "package" to string(), "activity" to string(), "userId" to integer()), false))
                    put(tool("window.action", "Dispatch an explicit window action using a fresh scene sequence; verify completion separately.", target(
                        "action" to choices("focus", "close", "minimize", "maximize", "fullscreen", "restore", "snap_left", "snap_right")), false))
                    put(tool("window.set_frame", "Move or resize a floating window in canvas pixels.", target(
                        "left" to integer(), "top" to integer(), "right" to integer(), "bottom" to integer()), false))
                }
                if (grants.input) {
                    put(tool("input.key", "Dispatch one navigation key to a focused, verified live window.", target(
                        "key" to choices("back", "enter", "tab", "escape", "up", "down", "left", "right")), false))
                    put(tool("input.tap", "Tap a focused live window using content pixel coordinates; requires a matching daemon.", target(
                        "x" to JSONObject().put("type", "number"), "y" to JSONObject().put("type", "number")), false))
                }
                if (grants.capture) {
                    put(tool("capture.window", "Capture a fresh non-secure live managed window as JPEG, if supported.", target()))
                    put(tool("capture.display", "Capture a managed virtual display by ID. Physical and secure displays are unsupported.", args(
                        "displayId" to integer(), "sequence" to integer())))
                }
            }
    }

    suspend fun handle(request: JSONObject): JSONObject? {
        val id = request.opt("id") ?: JSONObject.NULL
        fun response(result: JSONObject) = JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result)
        fun error(code: Int, message: String) = JSONObject().put("jsonrpc", "2.0").put("id", id)
            .put("error", JSONObject().put("code", code).put("message", message))
        val method = request.opt("method") as? String
        if (request.optString("jsonrpc") != "2.0" || method.isNullOrEmpty() ||
            (id != JSONObject.NULL && id !is String && id !is Number)) return error(-32600, "Invalid Request")
        if (!request.has("id")) return null
        if (id == JSONObject.NULL) return error(-32600, "Invalid Request")
        val params = request.optJSONObject("params")
        if (request.has("params") && params == null) return error(-32602, "Invalid params")
        return when (method) {
            "initialize" -> response(JSONObject()
                .put("protocolVersion", params?.optString("protocolVersion")?.takeIf { it in supportedVersions } ?: VERSION)
                .put("capabilities", JSONObject().put("tools", JSONObject().put("listChanged", false)))
                .put("serverInfo", JSONObject().put("name", "OpalDesk").put("version", "0.1.0")))
            "ping" -> response(JSONObject())
            "tools/list" -> response(JSONObject().put("tools", tools(desktop.grants)))
            "tools/call" -> {
                val args = params?.optJSONObject("arguments") ?: JSONObject()
                if (params?.has("arguments") == true && params.optJSONObject("arguments") == null) return error(-32602, "Invalid arguments")
                val name = params?.optString("name")
                if (name == "capture.window" || name == "capture.display") {
                    if (!desktop.grants.capture) return error(-32602, "Tool not granted")
                    val capture = if (name == "capture.window") desktop.capture(args) else desktop.captureDisplay(args)
                    auditEvent(name, capture.optString("outcome"))
                    val image = capture.optString("image")
                    if (image.isNotEmpty()) {
                        capture.remove("image")
                        trace.tool(name, "ok")
                        return response(JSONObject().put("content", JSONArray()
                            .put(JSONObject().put("type", "text").put("text", capture.toString()))
                            .put(JSONObject().put("type", "image").put("mimeType", "image/jpeg").put("data", image))))
                    }
                    trace.tool(name, capture.optString("outcome"))
                    return response(JSONObject().put("isError", true).put("content", JSONArray()
                        .put(JSONObject().put("type", "text").put("text", capture.toString()))))
                }
                val result = when (name) {
                    "audit.list" -> {
                        if (args.length() != 0) return error(-32602, "Unexpected arguments")
                        auditSnapshot()
                    }
                    "trace.begin" -> {
                        if (args.length() != 0) return error(-32602, "Unexpected arguments")
                        trace.begin()
                    }
                    "trace.read", "trace.end" -> {
                        val traceId = args.opt("traceId") as? String ?: return error(-32602, "Missing trace ID")
                        if (traceId.length != 36) return error(-32602, "Invalid trace ID")
                        if (name == "trace.end") {
                            if (args.length() != 1) return error(-32602, "Unexpected arguments")
                            trace.end(traceId)
                        } else {
                            val after = args.opt("after") as? Number ?: return error(-32602, "Missing sequence")
                            if (args.length() != 2 || after.toLong() < 0 || after.toDouble() != after.toLong().toDouble())
                                return error(-32602, "Invalid sequence")
                            trace.read(traceId, after.toLong())
                        }
                    }
                    "test.check_runtime" -> {
                        if (args.length() != 0) return error(-32602, "Unexpected arguments")
                        gateway.checkRuntime()
                    }
                    "diagnostics.get_events" -> {
                        val after = args.opt("after") as? Number ?: return error(-32602, "Missing sequence")
                        if (args.length() != 1 || after.toLong() < 0 || after.toDouble() != after.toLong().toDouble())
                            return error(-32602, "Invalid sequence")
                        gateway.logMetadata(after.toLong())
                    }
                    "state.wait_for_window" -> {
                        val wid = args.opt("windowId") as? Number ?: return error(-32602, "Missing window ID")
                        val after = args.opt("after") as? Number ?: return error(-32602, "Missing sequence")
                        val timeout = args.opt("timeoutMs") as? Number ?: return error(-32602, "Missing timeout")
                        val condition = args.optString("condition")
                        if (args.length() != 4 || wid.toInt() <= 0 || wid.toDouble() != wid.toInt().toDouble() ||
                            after.toLong() < 0 || after.toDouble() != after.toLong().toDouble() ||
                            timeout.toLong() !in 1..10_000 || timeout.toDouble() != timeout.toLong().toDouble() ||
                            condition !in setOf("closed", "live", "focused", "minimized", "maximized", "fullscreen", "floating", "snap_left", "snap_right"))
                            return error(-32602, "Invalid wait arguments")
                        gateway.waitForWindow(wid.toInt(), after.toLong(), condition, timeout.toLong())
                    }
                    "app.list" -> {
                        if (!desktop.grants.windows || args.length() != 0) return error(-32602, "Tool not granted or invalid arguments")
                        desktop.apps()
                    }
                    "app.launch" -> if (desktop.grants.windows) desktop.launch(args) else return error(-32602, "Tool not granted")
                    "window.action" -> if (desktop.grants.windows) desktop.windowAction(args) else return error(-32602, "Tool not granted")
                    "window.set_frame" -> if (desktop.grants.windows) desktop.frame(args) else return error(-32602, "Tool not granted")
                    "window.get_state" -> desktop.windowState(args)
                    "input.key" -> if (desktop.grants.input) desktop.key(args) else return error(-32602, "Tool not granted")
                    "input.tap" -> if (desktop.grants.input) desktop.tap(args) else return error(-32602, "Tool not granted")
                    "runtime.get_state" -> {
                        if (args.length() != 0) return error(-32602, "Unexpected arguments")
                        gateway.snapshot()
                    }
                    "device.get_capabilities", "window.list", "display.list", "cast.get_state" -> {
                        if (args.length() != 0) return error(-32602, "Unexpected arguments")
                        when (params.optString("name")) {
                            "device.get_capabilities" -> gateway.capabilities().apply {
                                put("windowControlGranted", desktop.grants.windows)
                                put("captureGranted", desktop.grants.capture)
                                put("inputGranted", desktop.grants.input)
                                put("access", if (desktop.grants.windows || desktop.grants.capture || desktop.grants.input) "scoped" else "read_only")
                                put("captureSupported", true)
                                put("inputControlSupported", true)
                                put("captureAvailability", "requires_grant_and_non_secure_live_window")
                                put("inputAvailability", "requires_grant_and_verified_focused_window")
                                put("supportedTools", JSONArray().apply {
                                    val listed = tools(desktop.grants)
                                    for (i in 0 until listed.length()) put(listed.getJSONObject(i).getString("name"))
                                })
                            }
                            "window.list" -> gateway.windows()
                            "display.list" -> gateway.displays()
                            else -> gateway.castState()
                        }
                    }
                    "state.wait_for_scene_after" -> {
                        if (args.length() != 2) return error(-32602, "Invalid arguments")
                        val seq = args.opt("sequence") as? Number ?: return error(-32602, "Invalid sequence")
                        val timeout = args.opt("timeoutMs") as? Number ?: return error(-32602, "Invalid timeout")
                        if (seq.toDouble() != seq.toLong().toDouble() || seq.toLong() < 0 ||
                            timeout.toDouble() != timeout.toLong().toDouble() || timeout.toLong() !in 1..10_000) {
                            return error(-32602, "Invalid bounds")
                        }
                        gateway.waitForSceneAfter(seq.toLong(), timeout.toLong())
                    }
                    else -> return error(-32602, "Unknown tool")
                }
                if (!name.startsWith("trace.")) trace.tool(name, result.optString("outcome", "ok"))
                auditEvent(name, result.optString("outcome", "ok"))
                response(JSONObject().put("content", JSONArray().put(JSONObject().put("type", "text")
                    .put("text", result.toString()))))
            }
            else -> error(-32601, "Method not found")
        }
    }
}
