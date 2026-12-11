package io.github.lengsukq.opaldesk.bar

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Saved layouts override registry defaults; absent or damaged data uses the same renderer. */
object BarLayoutStore {
    private const val NAME = "opal_bar_layout_v1"
    private val state = MutableStateFlow<Map<BarKind, BarLayout>>(emptyMap())
    private var hydrated = false
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    @Synchronized
    private fun hydrate(ctx: Context) {
        if (hydrated) return
        state.value = BarKind.entries.mapNotNull { kind ->
            prefs(ctx).getString(kind.name, null)?.let { decode(kind, it) }?.let { kind to it }
        }.toMap()
        hydrated = true
    }
    fun observe(ctx: Context): kotlinx.coroutines.flow.StateFlow<Map<BarKind, BarLayout>> {
        hydrate(ctx)
        return state.asStateFlow()
    }
    @Synchronized
    fun save(ctx: Context, kind: BarKind, layout: BarLayout): Boolean {
        hydrate(ctx)
        val clean = BarComponentRegistry.sanitize(kind, layout)
        if (!prefs(ctx).edit().putString(kind.name, encode(clean)).commit()) return false
        state.value = state.value + (kind to clean)
        return true
    }
    @Synchronized
    fun reset(ctx: Context, kind: BarKind? = null): Boolean {
        hydrate(ctx)
        val edit = prefs(ctx).edit()
        if (kind == null) edit.clear() else edit.remove(kind.name)
        if (!edit.commit()) return false
        state.value = if (kind == null) emptyMap() else state.value - kind
        return true
    }
    @Synchronized
    fun replaceAll(ctx: Context, layouts: Map<BarKind, BarLayout>): Boolean {
        hydrate(ctx)
        val clean = layouts.mapValues { (kind, layout) -> BarComponentRegistry.sanitize(kind, layout) }
        val edit = prefs(ctx).edit().clear()
        clean.forEach { (kind, layout) -> edit.putString(kind.name, encode(layout)) }
        if (!edit.commit()) return false
        state.value = clean
        return true
    }
    fun encode(layout: BarLayout): String = JSONObject().put("version", 1).apply {
        BarRegion.entries.forEach { region ->
            val zone = layout.zone(region)
            put(region.name, JSONObject().put("visible", zone.visible).put("items", JSONArray().apply {
                zone.items.forEach { put(JSONObject().put("id", it.id).put("visible", it.visible)) }
            }))
        }
    }.toString()
    fun decode(kind: BarKind, raw: String): BarLayout? = runCatching {
        val json = JSONObject(raw)
        require(json.getInt("version") == 1)
        BarComponentRegistry.sanitize(kind, BarLayout(BarRegion.entries.associateWith { region ->
            val zone = json.getJSONObject(region.name)
            val items = zone.getJSONArray("items")
            BarZone(zone.getBoolean("visible"), (0 until items.length()).map { i ->
                val item = items.getJSONObject(i)
                BarItem(item.getString("id"), item.getBoolean("visible"))
            })
        }))
    }.getOrNull()
}
