package io.github.lengsukq.opaldesk.automation

import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.DaemonStatus
import io.github.lengsukq.opaldesk.protocol.RemoteStreamStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class McpControlProtocolTest {
    private fun gateway() = AutomationGateway(
        MutableStateFlow(DaemonStatus(connected = true)), MutableStateFlow(CompositorScene(seq = 10)),
        MutableStateFlow(RemoteStreamStatus()),
    )

    private fun names(grants: McpGrants): Set<String> {
        val tools = LocalMcpProtocol.tools(grants)
        return (0 until tools.length()).map { tools.getJSONObject(it).getString("name") }.toSet()
    }

    @Test fun grantsAreIndependentAndDefaultDeny() {
        val read = names(McpGrants())
        assertFalse("window.action" in read)
        assertFalse("app.launch" in read)
        assertFalse("capture.window" in read)
        assertFalse("input.tap" in read)
        val windows = names(McpGrants(windows = true))
        assertTrue("window.action" in windows)
        assertTrue("app.launch" in windows)
        assertFalse("capture.window" in windows)
        assertFalse("input.tap" in windows)
        val capture = names(McpGrants(capture = true))
        assertTrue("capture.window" in capture)
        assertTrue("capture.display" in capture)
        assertFalse("window.action" in capture)
        assertFalse("input.tap" in capture)
        val input = names(McpGrants(input = true))
        assertTrue("input.key" in input)
        assertTrue("input.tap" in input)
        assertFalse("app.launch" in input)
        assertFalse("capture.window" in input)
    }

    @Test fun forbiddenToolsCannotBeCalledDirectly() = runBlocking {
        val protocol = LocalMcpProtocol(gateway())
        try {
            for (name in listOf("app.launch", "window.action", "window.set_frame", "input.key", "input.tap", "capture.window", "capture.display")) {
                val request = JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", "tools/call")
                    .put("params", JSONObject().put("name", name).put("arguments", JSONObject()))
                assertTrue(protocol.handle(request)!!.has("error"))
            }
        } finally { protocol.revoke() }
    }

    @Test fun stoppedTraceCannotAppendOrRestartAfterRevocation() = runBlocking {
        val trace = McpTrace(gateway())
        try {
            val id = trace.begin().getString("traceId")
            delay(30)
            trace.tool("window.action", "dispatched")
            trace.end(id)
            val stopped = trace.read(id, 0)
            assertFalse(stopped.getBoolean("running"))
            val before = stopped.getJSONArray("events").length()
            trace.tool("input.tap", "injected")
            delay(20)
            assertEquals(before, trace.read(id, 0).getJSONArray("events").length())
            trace.revoke()
            assertEquals("revoked", trace.begin().getString("outcome"))
            assertEquals("unknown_trace", trace.read(id, 0).getString("outcome"))
        } finally { trace.revoke() }
    }

    @Test fun waitRequiresNewSceneAndInvariantCheckIsObservational() = runBlocking {
        val daemon = MutableStateFlow(DaemonStatus(connected = true))
        val scene = MutableStateFlow(CompositorScene(seq = 10))
        val gateway = AutomationGateway(daemon, scene, MutableStateFlow(RemoteStreamStatus()))
        assertEquals("timeout", gateway.waitForWindow(9, 10, "closed", 20).getString("outcome"))
        scene.value = CompositorScene(seq = 11)
        assertEquals("matched", gateway.waitForWindow(9, 10, "closed", 100).getString("outcome"))
        assertEquals("passed", gateway.checkRuntime().getString("outcome"))
        scene.value = CompositorScene(seq = 12, canvasWidth = 0)
        assertEquals("failed", gateway.checkRuntime().getString("outcome"))
        daemon.value = DaemonStatus()
        assertEquals("disconnected", gateway.waitForWindow(9, 12, "closed", 100).getString("outcome"))
    }
}
