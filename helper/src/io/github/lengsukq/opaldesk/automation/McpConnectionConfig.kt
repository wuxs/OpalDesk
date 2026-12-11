package io.github.lengsukq.opaldesk.automation

import org.json.JSONObject

internal object McpConnectionConfig {
    fun json(port: Int, token: String): String = JSONObject()
        .put("mcpServers", JSONObject().put("opaldesk", JSONObject()
            .put("url", "http://127.0.0.1:$port/mcp")
            .put("headers", JSONObject().put("Authorization", "Bearer $token"))))
        .toString(2)

    // Keep the actual secret out of config.toml; set this environment variable on the host.
    fun codex(port: Int): String = """
        [mcp_servers.opaldesk]
        url = "http://127.0.0.1:$port/mcp"
        bearer_token_env_var = "OPALDESK_MCP_TOKEN"
    """.trimIndent()
}
