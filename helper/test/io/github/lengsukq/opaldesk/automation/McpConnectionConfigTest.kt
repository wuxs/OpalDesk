package io.github.lengsukq.opaldesk.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class McpConnectionConfigTest {
    @Test fun clientConfigPreservesEndpointAndKeepsCodexSecretOutOfToml() {
        val token = "test-token"
        val json = JSONObject(McpConnectionConfig.json(8766, token))
            .getJSONObject("mcpServers").getJSONObject("opaldesk")
        assertEquals("http://127.0.0.1:8766/mcp", json.getString("url"))
        assertEquals("Bearer $token", json.getJSONObject("headers").getString("Authorization"))
        val toml = McpConnectionConfig.codex(8766)
        assertTrue(toml.contains("OPALDESK_MCP_TOKEN"))
        assertFalse(toml.contains(token))
    }
}
