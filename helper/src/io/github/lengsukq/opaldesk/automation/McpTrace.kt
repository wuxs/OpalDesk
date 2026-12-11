package io.github.lengsukq.opaldesk.automation

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Optional hooks carry primitive event data only; idle runtime has no subscriber. */
internal object McpTraceHooks {
    data class SurfaceEvent(val windowId: Int, val phase: String, val monotonicNs: Long)
    @Volatile private var sink: MutableSharedFlow<SurfaceEvent>? = null
    fun attach(flow: MutableSharedFlow<SurfaceEvent>) { sink = flow }
    fun detach(flow: MutableSharedFlow<SurfaceEvent>) { if (sink === flow) sink = null }
    fun surface(windowId: Int, phase: String) {
        val current = sink ?: return
        current.tryEmit(SurfaceEvent(windowId, phase, System.nanoTime()))
    }
    fun enabled(): Boolean = sink != null
}

/** Explicit opt-in bounded trace. No background collection when the service is off. */
internal class McpTrace(private val gateway: AutomationGateway) {
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var observer: Job? = null
    private var traceId: String? = null
    private var sequence = 0L
    private var dropped = 0L
    private val events = ArrayDeque<JSONObject>()
    private var revoked = false
    private var recording = false
    private var surfaceEvents: MutableSharedFlow<McpTraceHooks.SurfaceEvent>? = null

    fun begin(): JSONObject = synchronized(lock) {
        if (revoked) return@synchronized JSONObject().put("outcome", "revoked")
        if (observer?.isActive == true) return@synchronized JSONObject().put("outcome", "already_running").put("traceId", traceId)
        val id = UUID.randomUUID().toString()
        traceId = id
        events.clear()
        sequence = 0
        dropped = 0
        recording = true
        append(id, "trace.begin", JSONObject())
        val surfaces = MutableSharedFlow<McpTraceHooks.SurfaceEvent>(extraBufferCapacity = 32)
        surfaceEvents = surfaces
        McpTraceHooks.attach(surfaces)
        observer = scope.launch {
            val expiry = launch { delay(120_000); end(id) }
            val surfaceCollector = launch {
                surfaces.collect { event ->
                    append(id, "surface." + event.phase, JSONObject().put("windowId", event.windowId)
                        .put("observedMonotonicNs", event.monotonicNs))
                }
            }
            try {
                gateway.observations().collect { observation -> append(id, "runtime.snapshot", observation) }
            } finally { expiry.cancel(); surfaceCollector.cancel(); McpTraceHooks.detach(surfaces) }
        }
        JSONObject().put("outcome", "started").put("traceId", id).put("maxDurationMs", 120_000).put("capacity", 128)
    }

    private fun append(id: String, type: String, payload: JSONObject) = synchronized(lock) {
        if (traceId != id || revoked || !recording) return@synchronized
        if (events.size >= 128) { events.removeFirst(); dropped++ }
        events.addLast(JSONObject().put("sequence", ++sequence).put("monotonicNs", System.nanoTime())
            .put("type", type).put("data", payload))
    }

    fun tool(name: String, outcome: String) = synchronized(lock) {
        val id = traceId ?: return@synchronized
        if (observer?.isActive == true) append(id, "tool.result", JSONObject().put("name", name).put("outcome", outcome))
    }

    fun end(id: String): JSONObject = synchronized(lock) {
        if (traceId != id) return@synchronized JSONObject().put("outcome", "unknown_trace")
        if (observer?.isActive == true) {
            append(id, "trace.end", JSONObject())
            recording = false
            surfaceEvents?.let(McpTraceHooks::detach)
            surfaceEvents = null
            observer?.cancel()
            observer = null
        }
        JSONObject().put("outcome", "stopped").put("traceId", id)
    }

    fun read(id: String, after: Long): JSONObject = synchronized(lock) {
        if (traceId != id) return@synchronized JSONObject().put("outcome", "unknown_trace")
        JSONObject().put("outcome", "ok").put("traceId", id)
            .put("running", observer?.isActive == true).put("dropped", dropped)
            .put("events", JSONArray().apply {
                events.filter { it.getLong("sequence") > after }.take(32).forEach { put(it) }
            })
    }

    fun revoke() = synchronized(lock) {
        revoked = true
        recording = false
        surfaceEvents?.let(McpTraceHooks::detach)
        surfaceEvents = null
        observer?.cancel()
        observer = null
        scope.cancel()
        events.clear()
        traceId = null
    }
}
