package io.github.lengsukq.opaldesk.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import io.github.lengsukq.opaldesk.ui.desktopVerticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.ui.*
import io.github.lengsukq.opaldesk.widgets.data.WidgetWeatherRepository
import io.github.lengsukq.opaldesk.widgets.data.WeatherCityOption
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

internal fun DesktopWidgetInstance.options(): JSONObject =
    runCatching { JSONObject(configJson) }.getOrDefault(JSONObject())

internal fun JSONObject.stringList(key: String): List<String>? =
    optJSONArray(key)?.let { arr -> (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }.distinct() }

internal val QUICK_TILE_IDS = listOf("screen_blackout", "split_layout", "trackpad", "mute", "spotlight", "control_center", "widget_store", "edit_layout")

/** One bounded, scrollable editor for all desktop widgets. Only Save commits the draft. */
@Composable
internal fun WidgetConfigEditor(
    instance: DesktopWidgetInstance,
    apps: List<WidgetAppShortcut>,
    isZh: Boolean,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    fun tr(zh: String, en: String) = if (isZh) zh else en
    val ctx = LocalContext.current
    var draft by remember(instance.id) { mutableStateOf(instance.configJson) }
    val config = remember(draft) { runCatching { JSONObject(draft) }.getOrDefault(JSONObject()) }
    fun update(block: (JSONObject) -> Unit) {
        val next = runCatching { JSONObject(draft) }.getOrDefault(JSONObject())
        block(next)
        draft = next.toString()
    }
    fun bool(key: String, value: Boolean) { update { it.put(key, value) } }
    fun number(key: String, value: Int) { update { it.put(key, value) } }
    fun str(key: String, value: String) { update { it.put(key, value) } }
    fun selectIds(key: String, ids: List<String>) { update { it.put(key, JSONArray(ids)) } }
    val spec = DesktopWidgetCatalog.specOf(instance.type)

    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onDismiss() } })
        OpalGlassCard(
            modifier = Modifier.padding(14.dp).widthIn(max = 440.dp).fillMaxWidth()
                .heightIn(max = (maxHeight - 28.dp).coerceAtLeast(1.dp))
                .pointerInput(Unit) { detectTapGestures {} },
            cornerRadius = 18.dp,
            fillColor = OpalPalette.GlassPopover.copy(alpha = 1f),
            contentPadding = PaddingValues(14.dp),
        ) {
            OpalText(tr("编辑小组件", "Edit Widget"), fontSize = 16.sp, fontWeight = FontWeight.Bold)
            OpalText(if (isZh) spec.titleZh else spec.titleEn, fontSize = 12.sp, color = OpalPalette.TextSecondary)
            Spacer(Modifier.height(8.dp))
            Column(Modifier.weight(1f, fill = false).desktopVerticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                OpalSwitchRow(tr("紧凑样式", "Compact style"), tr("减少辅助信息，保留核心操作", "Show essential content"), config.optBoolean("compactStyle", false), { bool("compactStyle", it) })
                OpalText(tr("卡片透明度", "Card opacity"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                OpalSegmentedRow(listOf(tr("通透", "Glass"), tr("标准", "Default"), tr("实色", "Solid")),
                    config.optInt("cardOpacity", 1).coerceIn(0, 2), { number("cardOpacity", it) })
                when (instance.type) {
                    DesktopWidgetType.SYSTEM_APP_WIDGET -> {
                        OpalText(tr("组件内容由原应用管理", "Content is managed by the original app"), fontSize = 12.sp)
                        val id = SystemWidgetHost.id(instance)
                        if (id != null) OpalButton(label = tr("重新配置组件", "Configure widget"), onClick = {
                            if (SystemWidgetPickerActivity.reconfigure(ctx, id)) onDismiss()
                        }, compact = true, filled = false)
                    }
                    DesktopWidgetType.WEATHER_FORECAST -> {
                        OpalSegmentedRow(listOf("°C", "°F"), if (config.optBoolean("fahrenheit")) 1 else 0, { bool("fahrenheit", it == 1) })
                        OpalSegmentedRow(listOf(tr("逐时", "Hourly"), tr("四天", "4 days")), if (config.optBoolean("daily")) 1 else 0, { bool("daily", it == 1) })
                        var query by remember { mutableStateOf("") }
                        var results by remember { mutableStateOf<List<WeatherCityOption>>(emptyList()) }
                        var searching by remember { mutableStateOf(false) }
                        var useShared by remember { mutableStateOf(false) }
                        LaunchedEffect(query, isZh) {
                            results = emptyList()
                            if (query.trim().isNotEmpty()) {
                                searching = true; delay(320)
                                results = WidgetWeatherRepository.searchCities(query.trim(), isZh)
                            }
                            searching = false
                        }
                        OpalText(tr("城市", "City") + " · " + (config.optJSONObject("city")?.optString("name") ?: tr("跟随全局", "Shared city")), fontSize = 12.sp)
                        OpalButton(label = tr("跟随全局天气", "Follow shared city"), filled = false, compact = true, onClick = { update { it.remove("city"); it.remove("setSharedCity") } })
                        OpalTextInput(value = query, onValueChange = { query = it }, placeholder = tr("搜索城市", "Search city"), modifier = Modifier.fillMaxWidth())
                        OpalSwitchRow(tr("同时设为全局城市", "Set shared city too"), tr("同步中枢与 Dock 天气", "Sync Hub and Dock weather"), useShared, { useShared = it })
                        if (searching) OpalText(tr("搜索中…", "Searching…"), fontSize = 11.sp)
                        else if (query.isNotBlank() && results.isEmpty()) OpalText(tr("未找到城市，试试城市英文名", "No cities found. Try another name."), fontSize = 11.sp, color = OpalPalette.TextSecondary)
                        else (if (query.isBlank()) WidgetWeatherRepository.popularCities(isZh) else results).forEach { city ->
                            OpalButton(label = listOf(city.name, city.admin).filter { it.isNotBlank() }.joinToString(" · "),
                                filled = config.optJSONObject("city")?.let { it.optDouble("lat") == city.latitude && it.optDouble("lon") == city.longitude } == true, compact = true, onClick = {
                                    update {
                                        it.put("city", JSONObject().put("name",city.name).put("admin",city.admin).put("lat",city.latitude).put("lon",city.longitude))
                                        if (useShared) it.put("setSharedCity", true) else it.remove("setSharedCity")
                                    }
                                }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    DesktopWidgetType.CLOCK_TIMER -> {
                        WidgetDurationChoice(tr("专注分钟", "Focus minutes"), listOf(15,25,45,60), config.optInt("focusMinutes",25), 120) { number("focusMinutes", it) }
                        WidgetDurationChoice(tr("休息分钟", "Break minutes"), listOf(3,5,10,15), config.optInt("breakMinutes",5), 60) { number("breakMinutes", it) }
                    }
                    DesktopWidgetType.APP_GROUP_LAUNCHER -> {
                        OpalTextInput(value = config.optString("groupName"), onValueChange = { str("groupName",it.take(32)) }, placeholder = tr("应用组名称", "Group name"), modifier = Modifier.fillMaxWidth())
                        val ids = config.stringList("apps") ?: apps.take(8).map { it.packageName }
                        var query by remember { mutableStateOf("") }
                        OpalText(tr("点击选择；选中的应用按添加顺序启动", "Tap to select; selection order is launch order"), fontSize = 11.sp, color = OpalPalette.TextSecondary)
                        OpalTextInput(value = query, onValueChange = { query = it }, placeholder = tr("搜索应用", "Search apps"), modifier = Modifier.fillMaxWidth())
                        val selected = ids.mapNotNull { id -> apps.firstOrNull { it.packageName == id } }
                        val available = apps.filter { it.packageName !in ids && (it.label.contains(query,true) || it.packageName.contains(query,true)) }
                        (selected + available.take(60)).distinctBy { it.packageName }.forEach { app ->
                            val index = ids.indexOf(app.packageName)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                OpalButton(label = (if (index >= 0) "${index+1}. " else "+ ") + app.label,
                                    filled = index >= 0, compact = true, enabled = index >= 0 || ids.size < 12,
                                    onClick = { selectIds("apps", if (index >= 0) ids - app.packageName else (ids + app.packageName).take(12)) }, modifier = Modifier.weight(1f))
                                if (index >= 0) {
                                    OpalButton(label = "↑", compact = true, filled = false, enabled = index > 0, onClick = { selectIds("apps", ids.toMutableList().apply { add(index - 1, removeAt(index)) }) })
                                    OpalButton(label = "↓", compact = true, filled = false, enabled = index < ids.lastIndex, onClick = { selectIds("apps", ids.toMutableList().apply { add(index + 1, removeAt(index)) }) })
                                }
                            }
                        }
                    }
                    DesktopWidgetType.QUICK_ACTION_TILES -> {
                        val ids = config.stringList("tiles") ?: QUICK_TILE_IDS
                        val names = if (isZh) listOf("手机息屏","分屏","触控板","静音","搜索","控制中心","组件商店","编辑布局") else listOf("Screen","Split","Trackpad","Mute","Search","Controls","Widget store","Edit layout")
                        (ids + QUICK_TILE_IDS).distinct().filter { it in QUICK_TILE_IDS }.forEach { id ->
                            val name = names[QUICK_TILE_IDS.indexOf(id)]
                            val index = ids.indexOf(id)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                OpalButton(label = (if (index >= 0) "${index+1}. " else "+ ") + name,
                                    filled = index >= 0, compact = true, enabled = index < 0 || ids.size > 1,
                                    onClick = { selectIds("tiles", if (index >= 0) ids - id else ids + id) }, modifier = Modifier.weight(1f))
                                if (index >= 0) {
                                    OpalButton(label = "↑", compact = true, filled = false, enabled = index > 0, onClick = { selectIds("tiles", ids.toMutableList().apply { add(index - 1, removeAt(index)) }) })
                                    OpalButton(label = "↓", compact = true, filled = false, enabled = index < ids.lastIndex, onClick = { selectIds("tiles", ids.toMutableList().apply { add(index + 1, removeAt(index)) }) })
                                }
                            }
                        }
                    }
                    DesktopWidgetType.MEDIA_PLAYER -> OpalSwitchRow(tr("媒体节奏动画", "Media rhythm animation"), tr("关闭可减少 GPU 刷新", "Disable to reduce GPU updates"), config.optBoolean("mediaMotion",true), { bool("mediaMotion",it) })
                    DesktopWidgetType.WORKSTATION_STATUS -> OpalSwitchRow(tr("窗口数量", "Window count"), tr("展示正在运行的窗口数", "Show running windows"), config.optBoolean("windowCount",true), { bool("windowCount",it) })
                    DesktopWidgetType.NOTIFICATION_OTP -> OpalSwitchRow(tr("隐藏验证码速览", "Hide OTP preview"), tr("保护屏幕共享时的隐私", "Privacy while sharing"), config.optBoolean("hideOtp",false), { bool("hideOtp",it) })
                    DesktopWidgetType.QUICK_NOTES -> {
                        OpalTextInput(value = config.optString("customTitle"), onValueChange = { str("customTitle",it.take(32)) }, placeholder = tr("便签标题", "Note title"), modifier = Modifier.fillMaxWidth())
                        WidgetNumberChoice(tr("字体大小", "Font size"), listOf(11,13,15,17),config.optInt("noteFont",13)) { number("noteFont",it) }
                    }
                    DesktopWidgetType.TODO_CHECKLIST -> {
                        OpalTextInput(value = config.optString("customTitle"), onValueChange = { str("customTitle",it.take(32)) }, placeholder = tr("清单标题", "Checklist title"), modifier = Modifier.fillMaxWidth())
                        OpalSwitchRow(tr("隐藏已完成", "Hide completed"), "", config.optBoolean("hideDone",false), { bool("hideDone",it) })
                    }
                    DesktopWidgetType.CALENDAR_MONTH -> {
                        OpalText(tr("每周起始日", "Start of week"), fontSize = 12.sp)
                        OpalSegmentedRow(listOf(tr("星期一","Monday"),tr("星期日","Sunday")), if (config.optBoolean("mondayFirst",isZh)) 0 else 1, { bool("mondayFirst",it == 0) })
                    }
                    DesktopWidgetType.DISPLAY_CARD -> {
                        OpalText(tr("紧凑布局优先显示", "Compact detail"), fontSize = 12.sp)
                        OpalSegmentedRow(listOf(tr("刷新率", "Refresh rate"), tr("逻辑密度", "Density")),
                            if (config.optBoolean("preferDensity")) 1 else 0, { bool("preferDensity", it == 1) })
                    }
                    DesktopWidgetType.SYSTEM_MONITOR -> WidgetNumberChoice(tr("采样间隔（秒）", "Sample interval (s)"), listOf(2,5,10,30),config.optInt("sampleSeconds",5)) { number("sampleSeconds",it) }
                    DesktopWidgetType.DESKTOP_HUB -> {
                        OpalText(tr("默认页面", "Initial page"), fontSize = 12.sp)
                        OpalSegmentedRow(if (isZh) listOf("总览","控制","媒体","通知") else listOf("Home","Controls","Media","Alerts"),
                            config.optInt("hubPage",0).coerceIn(0,3), { number("hubPage",it) })
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OpalButton(label = tr("恢复外观","Reset style"), filled = false, compact = true, onClick = { update { it.put("compactStyle", false); it.put("cardOpacity", 1) } }, modifier = Modifier.weight(1f))
                OpalButton(label = tr("取消","Cancel"), filled = false, compact = true, onClick = onDismiss, modifier = Modifier.weight(1f))
                OpalButton(label = tr("保存","Save"), compact = true, onClick = {
                    val next = runCatching { JSONObject(draft) }.getOrDefault(JSONObject())
                    if (instance.type == DesktopWidgetType.WEATHER_FORECAST && next.optBoolean("setSharedCity")) {
                        next.optJSONObject("city")?.let { city ->
                            WidgetWeatherRepository.selectCity(ctx, WeatherCityOption(city.optString("name"),city.optString("admin"),city.optDouble("lat"),city.optDouble("lon")))
                        }
                    }
                    next.remove("setSharedCity")
                    onSave(next.toString()); onDismiss()
                }, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun WidgetDurationChoice(title: String, values: List<Int>, selected: Int, max: Int, onSelect: (Int) -> Unit) {
    val safe = selected.coerceIn(1, max)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OpalText(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        OpalButton(label = "−", compact = true, filled = false, enabled = safe > 1, onClick = { onSelect(safe - 1) })
        OpalText("$safe", fontSize = 12.sp, color = OpalPalette.AccentBlue)
        OpalButton(label = "+", compact = true, filled = false, enabled = safe < max, onClick = { onSelect(safe + 1) })
    }
    OpalGlassSlider(value = safe.toFloat(), valueRange = 1f..max.toFloat(), onCommit = { onSelect(kotlin.math.round(it).toInt().coerceIn(1,max)) }, modifier = Modifier.fillMaxWidth())
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        values.forEach { value -> OpalButton(label = "$value", compact = true, filled = safe == value, onClick = { onSelect(value) }, modifier = Modifier.weight(1f)) }
    }
}

@Composable
private fun WidgetNumberChoice(title: String, values: List<Int>, selected: Int, onSelect: (Int) -> Unit) {
    OpalText(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    OpalSegmentedRow(values.map(Int::toString), values.indexOf(selected).coerceAtLeast(0), { onSelect(values[it]) })
}
