package io.github.lengsukq.opaldesk.automation

import io.github.lengsukq.opaldesk.BridgeClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Credentials and listener are process-local; no automatic restart or persistent grant. */
internal object LocalMcpRuntime {
    private val _active = MutableStateFlow(false)
    val active = _active.asStateFlow()
    private var server: LocalMcpServer? = null
    private var disconnectObserver: Job? = null
    private var grants = McpGrants()

    @Synchronized fun start(requested: McpGrants = McpGrants()): Boolean {
        if (server != null) return true
        if (!BridgeClient.statusFlow.value.connected) return false
        val instance = LocalMcpServer(LocalMcpProtocol(AutomationGateway(), McpDesktopSession(requested)))
        return try {
            instance.start()
            server = instance
            grants = requested
            _active.value = true
            disconnectObserver = CoroutineScope(Dispatchers.Default).launch {
                BridgeClient.statusFlow.first { !it.connected }
                stopIfCurrent(instance)
            }
            true
        } catch (_: Exception) {
            instance.close()
            false
        }
    }

    @Synchronized private fun stopIfCurrent(instance: LocalMcpServer) {
        if (server === instance) stop()
    }

    @Synchronized fun stop() {
        disconnectObserver?.cancel()
        disconnectObserver = null
        server?.close()
        server = null
        _active.value = false
    }

    @Synchronized fun endpoint(): String? = server?.let { "http://127.0.0.1:${it.port}/mcp" }
    @Synchronized fun token(): String? = server?.bearerToken
    @Synchronized fun currentGrants(): McpGrants = if (server != null) grants else McpGrants()
    @Synchronized fun adbCommand(): String? = server?.let { "adb forward tcp:${it.port} tcp:${it.port}" }
    @Synchronized fun connectionConfig(): String? = server?.let {
        McpConnectionConfig.json(it.port, it.bearerToken)
    }
    @Synchronized fun codexConfig(): String? = server?.let {
        McpConnectionConfig.codex(it.port)
    }
    @Synchronized fun rotate(): Boolean {
        val previous = grants
        stop()
        return start(previous)
    }
}
