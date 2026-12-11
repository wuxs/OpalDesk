package io.github.lengsukq.opaldesk.prefs

import android.content.Context
import android.net.Uri
import io.github.lengsukq.opaldesk.bar.BarKind
import io.github.lengsukq.opaldesk.bar.BarLayout
import io.github.lengsukq.opaldesk.bar.BarLayoutStore
import io.github.lengsukq.opaldesk.wallpaper.VideoWallpaperStore
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class DesktopThemeScheme(
    val id: String, val name: String, val themeMode: Int, val wallpaperPreset: Int,
    val customWallpaper: Boolean, val accent: DesktopAccent, val icons: DesktopIconStyle,
    val glassStyle: DockGlassStyle, val dockOpacity: Float,
    val videoId: String? = null,
    val barLayouts: Map<BarKind, BarLayout>? = null,
    val chrome: DesktopChromeAppearance? = null,
    val dockScale: Float? = null,
    val dockSizePreset: DockSizePreset? = null,
    val dockFloatingStyle: Boolean? = null,
    val dockPosition: DockPosition? = null,
)

/** Independent theme snapshots. Wallpaper files are copied, not linked to the active wallpaper. */
object DesktopThemeSchemeStore {
    const val LIMIT = 12
    private val lock = Any()
    private val state = MutableStateFlow<List<DesktopThemeScheme>>(emptyList())
    private var hydrated = false
    val schemes = state.asStateFlow()
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("desktop_theme_schemes_v1", Context.MODE_PRIVATE)
    private fun wallpaper(ctx: Context, id: String) = File(ctx.applicationContext.filesDir, "opal_theme_scheme_${id}.jpg")

    fun hydrate(ctx: Context) = synchronized(lock) {
        if (hydrated) return@synchronized
        val array = runCatching { JSONArray(prefs(ctx).getString("schemes", "[]")) }.getOrDefault(JSONArray())
        state.value = (0 until array.length()).mapNotNull { i ->
            runCatching {
                val o = array.getJSONObject(i)
                val id = UUID.fromString(o.getString("id")).toString()
                DesktopThemeScheme(id, o.getString("name").take(60), o.getInt("theme").coerceIn(0,2),
                    o.getInt("preset").coerceIn(0,3), o.getBoolean("custom"), DesktopAccent.valueOf(o.getString("accent")),
                    DesktopIconStyle.valueOf(o.getString("icons")), DockGlassStyle.valueOf(o.getString("glass")),
                    o.getDouble("opacity").toFloat().coerceIn(0f, 1f),
                    o.optString("videoId", "").takeIf { it.isNotBlank() },
                    o.optJSONObject("barLayouts")?.let { layouts ->
                        BarKind.entries.mapNotNull { kind -> layouts.optString(kind.name).takeIf { it.isNotBlank() }?.let { raw -> BarLayoutStore.decode(kind, raw) }?.let { kind to it } }.toMap()
                    },
                    o.optJSONObject("chrome")?.let { DesktopChromeAppearance(it.optInt("speed", 100), it.optInt("shrink", 2), it.optInt("glass", 100)).normalized() },
                    o.optDouble("dockScale").toFloat().takeIf { it.isFinite() }?.let { io.github.lengsukq.opaldesk.compositor.DockAppearancePolicy.clampScale(it) },
                    runCatching { DockSizePreset.valueOf(o.optString("dockSizePreset")) }.getOrNull(),
                    if (o.has("dockFloatingStyle")) o.optBoolean("dockFloatingStyle") else null,
                    runCatching { DockPosition.valueOf(o.optString("dockPosition")) }.getOrNull())
            }.getOrNull()
        }.distinctBy { it.id }.take(LIMIT)
        hydrated = true
    }

    private fun persist(ctx: Context, next: List<DesktopThemeScheme>): Boolean {
        val array = JSONArray()
        next.forEach { s -> array.put(JSONObject().put("id", s.id).put("name", s.name)
            .put("theme", s.themeMode).put("preset", s.wallpaperPreset).put("custom", s.customWallpaper)
            .put("accent", s.accent.name).put("icons", s.icons.name).put("glass", s.glassStyle.name).put("opacity", s.dockOpacity.toDouble())
            .apply {
                s.videoId?.let { put("videoId", it) }
                s.barLayouts?.let { layouts -> put("barLayouts", JSONObject().apply { layouts.forEach { (kind, layout) -> put(kind.name, BarLayoutStore.encode(layout)) } }) }
                s.chrome?.let { put("chrome", JSONObject().put("speed", it.speed).put("shrink", it.shrink).put("glass", it.glass)) }
                s.dockScale?.let { put("dockScale", it.toDouble()) }
                s.dockSizePreset?.let { put("dockSizePreset", it.name) }
                s.dockFloatingStyle?.let { put("dockFloatingStyle", it) }
                s.dockPosition?.let { put("dockPosition", it.name) }
            }) }
        if (!prefs(ctx).edit().putString("schemes", array.toString()).commit()) return false
        state.value = next
        return true
    }

    /** Call from IO dispatcher. */
    fun save(ctx: Context, name: String): Boolean = synchronized(lock) {
        hydrate(ctx)
        val label = name.trim().take(60)
        if (label.isBlank() || state.value.size >= LIMIT) return@synchronized false
        val id = UUID.randomUUID().toString()
        val path = AppPrefs.customWallpaperPathFlow.value
        val config = DesktopThemePrefs.observe(ctx).value
        val dock = DockCustomizationStore.observe(ctx).value
        val file = wallpaper(ctx, id)
        val video = VideoWallpaperStore.observe(ctx).value
        if (video != null) {
            if (!VideoWallpaperStore.retain(ctx, id, video.id)) return@synchronized false
        } else if (path.isNotBlank()) {
            if (!runCatching { File(path).copyTo(file, overwrite = false); file.length() > 0 }.getOrDefault(false)) {
                file.delete()
                return@synchronized false
            }
        }
        val scheme = DesktopThemeScheme(id, label, AppPrefs.themeModeFlow.value, AppPrefs.wallpaperPresetFlow.value,
            video != null || path.isNotBlank(), config.accent, config.iconStyle, dock.glassStyle, AppPrefs.dockOpacityFlow.value,
            video?.id, BarLayoutStore.observe(ctx).value, config.chrome, AppPrefs.dockScaleFlow.value,
            dock.sizePreset, dock.floatingStyle, dock.position)
        if (!persist(ctx, state.value + scheme)) { file.delete(); VideoWallpaperStore.release(ctx, id); return@synchronized false }
        true
    }

    fun apply(ctx: Context, id: String): Boolean = synchronized(lock) {
        hydrate(ctx)
        val s = state.value.firstOrNull { it.id == id } ?: return@synchronized false
        if (s.videoId != null) {
            if (!VideoWallpaperStore.activate(ctx, s.videoId)) return@synchronized false
        } else if (s.customWallpaper) {
            val file = wallpaper(ctx, s.id)
            if (!file.isFile || WallpaperStorage.importWallpaperFromUri(ctx, Uri.fromFile(file)) == null) return@synchronized false
        } else AppPrefs.clearCustomWallpaper(ctx)
        AppPrefs.setWallpaperPreset(ctx, s.wallpaperPreset)
        AppPrefs.setThemeMode(ctx, s.themeMode)
        DesktopThemePrefs.update(ctx) { it.copy(accent = s.accent, iconStyle = s.icons, chrome = s.chrome ?: it.chrome) }
        DockCustomizationStore.update(ctx) { it.copy(glassStyle = s.glassStyle,
            sizePreset = s.dockSizePreset ?: it.sizePreset,
            floatingStyle = s.dockFloatingStyle ?: it.floatingStyle,
            position = s.dockPosition ?: it.position) }
        s.dockScale?.let { AppPrefs.setDockScale(ctx, it) }
        AppPrefs.setDockOpacity(ctx, s.dockOpacity)
        s.barLayouts?.let { if (!BarLayoutStore.replaceAll(ctx, it)) return@synchronized false }
        true
    }

    fun rename(ctx: Context, id: String, name: String): Boolean = synchronized(lock) {
        hydrate(ctx)
        val label = name.trim().take(60)
        if (label.isBlank() || state.value.none { it.id == id }) return@synchronized false
        persist(ctx, state.value.map { if (it.id == id) it.copy(name = label) else it })
    }

    fun remove(ctx: Context, id: String): Boolean = synchronized(lock) {
        hydrate(ctx)
        if (state.value.none { it.id == id } || !persist(ctx, state.value.filterNot { it.id == id })) return@synchronized false
        wallpaper(ctx, id).delete()
        VideoWallpaperStore.release(ctx, id)
        true
    }
}
