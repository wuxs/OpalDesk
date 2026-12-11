package io.github.lengsukq.opaldesk.widgets

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Per-type display preferences for the Dock smart stack, independent of desktop instances. */
internal object DockWidgetOptionsStore {
    private const val PREFS = "opaldesk_dock_widget_options"
    private val state = MutableStateFlow<Map<String, Int>>(emptyMap())
    private var initialized = false

    @Synchronized
    fun observe(context: Context): StateFlow<Map<String, Int>> {
        if (!initialized) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            state.value = DockWidgetType.entries.associate { it.id to prefs.getInt(it.id, 0).coerceIn(0,1) }
            initialized = true
        }
        return state
    }

    @Synchronized
    fun set(context: Context, type: DockWidgetType, index: Int) {
        observe(context)
        val safe = index.coerceIn(0,1)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(type.id, safe).apply()
        state.value = state.value + (type.id to safe)
    }

    fun labels(type: DockWidgetType, isZh: Boolean): List<String> = when (type) {
        DockWidgetType.PERF_POWER -> if (isZh) listOf("GPU 优先","内存") else listOf("GPU first","RAM")
        DockWidgetType.TIME_STATUS_COMBO -> if (isZh) listOf("CPU 负载","电池温度") else listOf("CPU load","Battery temp")
        DockWidgetType.BATTERY_CHARGE -> if (isZh) listOf("电池温度","充放电状态") else listOf("Temperature","Charge state")
        DockWidgetType.MINI_MEDIA -> if (isZh) listOf("三键控制","双键控制") else listOf("3 controls","2 controls")
        DockWidgetType.TALLY -> if (isZh) listOf("每次 1 个", "每次 5 个") else listOf("Step: 1", "Step: 5")
        DockWidgetType.TIME_WEATHER -> listOf("°C","°F")
        DockWidgetType.NET_FPS -> if (isZh) listOf("刷新率","网络状态") else listOf("Refresh rate","Network")
    }
}
