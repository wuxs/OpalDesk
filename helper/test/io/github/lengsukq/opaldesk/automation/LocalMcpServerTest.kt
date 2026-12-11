package io.github.lengsukq.opaldesk.automation

import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.DaemonStatus
import io.github.lengsukq.opaldesk.protocol.RemoteStreamStatus
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import java.net.Socket

class LocalMcpServerTest {
    @Test fun authenticationHostOriginAndProtocol() {
        val gateway = AutomationGateway(
            MutableStateFlow(DaemonStatus(connected = true)),
            MutableStateFlow(CompositorScene(seq = 7)),
            MutableStateFlow(RemoteStreamStatus()),
        )
        LocalMcpServer(LocalMcpProtocol(gateway), 0).use { server ->
            server.start()
            val init = """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25"}}"""
            fun post(body: String, token: String = server.bearerToken, host: String = "127.0.0.1:${server.port}", extra: String = "") =
                Socket("127.0.0.1", server.port).use { socket ->
                    socket.soTimeout = 5000
                    val bytes = body.toByteArray(Charsets.UTF_8)
                    socket.getOutputStream().apply {
                        write(("POST /mcp HTTP/1.1\r\nHost: $host\r\nAuthorization: Bearer $token\r\n" +
                            "Content-Type: application/json\r\nContent-Length: ${bytes.size}\r\n$extra\r\n").toByteArray(Charsets.US_ASCII))
                        write(bytes)
                        flush()
                    }
                    socket.getInputStream().bufferedReader().readText()
                }
            assertTrue(post(init, token = "wrong").startsWith("HTTP/1.1 401"))
            assertTrue(post(init, host = "untrusted.example").startsWith("HTTP/1.1 403"))
            assertTrue(post(init, extra = "Origin: https://untrusted.example\r\n").startsWith("HTTP/1.1 403"))
            assertTrue(post(init).contains("2025-11-25"))
            val tools = post("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")
            assertTrue(tools.contains("runtime.get_state"))
            assertTrue(tools.contains("device.get_capabilities"))
            assertTrue(tools.contains("window.list"))
            assertTrue(tools.contains("display.list"))
            assertTrue(tools.contains("cast.get_state"))
            assertFalse(tools.contains("window.close"))
            val state = post("""{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"runtime.get_state","arguments":{}}}""")
            assertTrue(state.startsWith("HTTP/1.1 200"))
            assertTrue(state.contains("sequence"))
            val displays = post("""{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"display.list","arguments":{}}}""")
            assertTrue(displays.contains("compositor_window_displays"))
            assertTrue(server.auditSnapshot().any { it.event == "rejected_auth" })
            assertFalse(server.auditSnapshot().toString().contains(server.bearerToken))
        }
    }
}
