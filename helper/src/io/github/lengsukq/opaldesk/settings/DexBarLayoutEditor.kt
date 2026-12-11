package io.github.lengsukq.opaldesk.settings

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.bar.*
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import io.github.lengsukq.opaldesk.compositor.AppCatalogRepository
import io.github.lengsukq.opaldesk.ui.*

@Composable
internal fun DexBarLayoutEditor(isZh: Boolean) {
    val ctx = LocalContext.current
    val saved by BarLayoutStore.observe(ctx).collectAsState()
    val swapped by AppPrefs.swapWindowHeaderButtonsFlow.collectAsState()
    val topVisible by AppPrefs.topBarVisibleFlow.collectAsState()
    val dockVisible by AppPrefs.dockVisibleFlow.collectAsState()
    val pins by AppPrefs.dockPinnedFlow.collectAsState()
    var kind by remember { mutableStateOf(BarKind.TOP) }
    fun defaults(target: BarKind): BarLayout = BarComponentRegistry.default(target, swapped)
    val layout = saved[kind] ?: defaults(kind)
    val appLabels by produceState(emptyMap<String, String>(), kind, pins) {
        value = if (kind == BarKind.DOCK) AppCatalogRepository.loadLaunchableApps(ctx).associate { it.appKey to it.label } else emptyMap()
    }
    val registry = BarComponentRegistry.items(kind) + if (kind == BarKind.DOCK) pins.distinct().map { key ->
        val label = appLabels[key] ?: key
        BarComponent(BarComponentRegistry.dockAppId(key), label, label)
    } else emptyList()
    var libraryQuery by remember(kind) { mutableStateOf("") }
    fun label(id: String) = registry.firstOrNull { it.id == id }?.label(isZh) ?: id
    var picked by remember { mutableStateOf<String?>(null) }
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragPoint by remember { mutableStateOf(Offset.Zero) }
    val rowBounds = remember(kind) { mutableMapOf<String, Rect>() }
    val handleOrigins = remember(kind) { mutableMapOf<String, Offset>() }
    val zoneBounds = remember(kind) { mutableMapOf<BarRegion, Rect>() }
    val currentKind by rememberUpdatedState(kind)
    val currentSwapped by rememberUpdatedState(swapped)
    fun currentLayout(target: BarKind): BarLayout = BarLayoutStore.observe(ctx).value[target]
        ?: BarComponentRegistry.default(target, currentSwapped)
    fun saveFailed() {
        Toast.makeText(ctx, if (isZh) "保存失败" else "Save failed", Toast.LENGTH_SHORT).show()
    }
    fun change(target: BarKind = currentKind, transform: (BarLayout) -> BarLayout) {
        val before = currentLayout(target)
        val after = BarComponentRegistry.sanitize(target, transform(before))
        if (before == after) return
        if (!BarLayoutStore.save(ctx, target, after)) saveFailed()
    }
    fun selectKind(next: BarKind) {
        kind = next; picked = null; dragging = null
    }
    fun drop(id: String, point: Offset) {
        val zone = BarRegion.entries.firstOrNull { zoneBounds[it]?.contains(point) == true } ?: return
        change { current ->
            val others = current.zone(zone).items.filterNot { it.id == id }
            val index = others.indexOfFirst { item -> rowBounds[item.id]?.center?.y?.let { point.y < it } == true }
            current.move(id, zone, if (index < 0) others.size else index)
        }
    }
    DexSettingsGroupCard(
        title = if (isZh) "布局与工具栏" else "Layout & toolbars",
        subtitle = if (isZh) "修改即时生效。拖动手柄跨区排序。" else "Changes take effect immediately. Drag handles to reorder across regions.",
    ) {
        OpalSegmentedRow(
            options = if (isZh) listOf("桌面顶栏","窗口栏","Dock") else listOf("Menu bar","Window","Dock"),
            selectedIndex = kind.ordinal,
            onSelect = { selectKind(BarKind.entries[it]) },
        )
        DexSettingsActionRow(
            title = if (isZh) "恢复默认布局" else "Restore default layout",
            subtitle = if (isZh) "仅恢复当前工具栏的组件与排列" else "Reset components and ordering of the selected toolbar only",
            actionLabel = if (isZh) "恢复默认" else "Reset",
            onClick = {
                if (BarLayoutStore.reset(ctx, kind)) {
                    picked = null
                    dragging = null
                } else saveFailed()
            },
        )
        when (kind) {
            BarKind.TOP -> OpalSwitchRow(if (isZh) "显示顶部菜单栏" else "Show Top Menu Bar",
                if (isZh) "全部插槽生效；开启时自动处理顶部 Dock 避让" else "Global across slots; automatically keeps the top Dock clear", topVisible,
                onCheckedChange = { io.github.lengsukq.opaldesk.compositor.TopMenuBarPolicy.toggleTopBarVisible(ctx, it) })
            BarKind.DOCK -> OpalSwitchRow(if (isZh) "显示 Dock 栏" else "Show Dock", "", dockVisible,
                onCheckedChange = { AppPrefs.setDockVisible(ctx, it) })
            BarKind.WINDOW -> OpalText(if (isZh) "可隐藏所有普通组件；保留窗口拖动区域与恢复操作。" else "Hide ordinary components while retaining window dragging and recovery.", fontSize = 11.sp)
        }
        Row(Modifier.fillMaxWidth().background(OpalPalette.ChipFill, RoundedCornerShape(8.dp)).padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
            BarRegion.entries.forEach { region ->
                val values = layout.visibleItems(region)
                OpalText(values.joinToString(" · ") { label(it) }.ifEmpty { "—" }, modifier = Modifier.weight(1f),
                    fontSize = 10.sp, maxLines = 2, color = OpalPalette.TextSecondary)
            }
        }
        if (BarComponentRegistry.requiresRecovery(kind, layout)) {
            OpalText(if (isZh) "必要操作将保留在备用入口中。" else "Essential actions remain available through a recovery control.", fontSize = 11.sp, color = OpalPalette.AccentAmber)
        }
        BarRegion.entries.forEach { region ->
            val zone = layout.zone(region)
            Column(Modifier.fillMaxWidth().onGloballyPositioned { zoneBounds[region] = it.boundsInRoot() }
                .border(1.dp, if (dragging != null && zoneBounds[region]?.contains(dragPoint) == true) OpalPalette.AccentBlue else OpalPalette.BorderHairline, RoundedCornerShape(8.dp))
                .padding(6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                val regionLabel = if (isZh) listOf("左侧 / 上方","中间","右侧 / 下方")[region.ordinal] else listOf("Left / top","Center","Right / bottom")[region.ordinal]
                OpalSwitchRow(regionLabel, "", zone.visible, onCheckedChange = { v -> change { it.changeZone(region) { z -> z.copy(visible = v) } } })
                zone.items.forEachIndexed { index, item ->
                    key(item.id) {
                        Row(Modifier.fillMaxWidth().onGloballyPositioned { rowBounds[item.id] = it.boundsInRoot() }
                            .background(if (dragging == item.id || picked == item.id) OpalPalette.ChipActiveFill else OpalPalette.ChipFill, RoundedCornerShape(6.dp)).padding(3.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Box(Modifier.size(28.dp).onGloballyPositioned { handleOrigins[item.id] = it.localToRoot(Offset.Zero) }.pointerInput(item.id, currentKind) {
                                detectDragGestures(onDragStart = { offset ->
                                    dragging = item.id
                                    dragPoint = (handleOrigins[item.id] ?: rowBounds[item.id]?.topLeft ?: Offset.Zero) + offset
                                }, onDrag = { change, amount -> change.consume(); dragPoint += amount },
                                    onDragEnd = { drop(item.id, dragPoint); dragging = null },
                                    onDragCancel = { dragging = null })
                            }, contentAlignment = Alignment.Center) { OpalText("≡", fontSize = 17.sp) }
                            OpalText(label(item.id), modifier = Modifier.weight(1f), maxLines = 1, fontSize = 12.sp,
                                color = if (item.visible && zone.visible) OpalPalette.TextPrimary else OpalPalette.TextMuted)
                            OpalButton(if (item.visible) (if (isZh) "隐藏" else "Hide") else (if (isZh) "显示" else "Show"),
                                onClick = { change { it.setItemVisible(item.id, !item.visible) } }, compact = true, filled = false)
                            OpalButton("↑", onClick = { change { it.move(item.id, region, index-1) } }, enabled = index > 0, compact = true, filled = false)
                            OpalButton("↓", onClick = { change { it.move(item.id, region, index+1) } }, enabled = index < zone.items.lastIndex, compact = true, filled = false)
                            OpalButton("−", onClick = { change { it.remove(item.id) }; rowBounds.remove(item.id) }, compact = true, filled = false)
                        }
                    }
                }
                OpalButton(if (isZh) "添加 / 移到此处" else "Add / move here", enabled = picked != null,
                    onClick = { picked?.let { id -> change { it.move(id, region, it.zone(region).items.size) } }; picked = null },
                    compact = true, filled = false)
            }
        }
        OpalText(if (isZh) "组件库（选择后添加到指定区域）" else "Component library (select, then add to a region)", fontSize = 12.sp)
        if (kind == BarKind.DOCK) {
            OpalText(if (isZh) "固定应用可单独放入任意区域；移除后回到应用组。" else "Place pinned apps individually in any region; removing a placement returns it to the app group.", fontSize = 11.sp, color = OpalPalette.TextSecondary)
            BasicTextField(libraryQuery, { libraryQuery = it }, singleLine = true,
                modifier = Modifier.fillMaxWidth().background(OpalPalette.ChipFill, RoundedCornerShape(6.dp)).padding(8.dp),
                textStyle = TextStyle(color = OpalPalette.TextPrimary, fontSize = 13.sp),
                cursorBrush = SolidColor(OpalPalette.AccentBlue),
                decorationBox = { inner ->
                    Box { if (libraryQuery.isEmpty()) OpalText(if (isZh) "搜索固定应用或组件" else "Search pinned apps or components", fontSize = 12.sp, color = OpalPalette.TextMuted); inner() }
                })
        }
        registry.filter { libraryQuery.isBlank() || it.label(isZh).contains(libraryQuery, ignoreCase = true) || it.id.contains(libraryQuery, ignoreCase = true) }.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                pair.forEach { item -> OpalButton(item.label(isZh), modifier = Modifier.weight(1f), filled = picked == item.id, compact = true, onClick = { picked = item.id }) }
            }
        }
    }
}

@Composable
internal fun DexTopBarAppearanceSettings(isZh: Boolean) {
    val ctx = LocalContext.current
    val appearance by TopBarAppearanceStore.observe(ctx).collectAsState()
    DexSettingsGroupCard(if (isZh) "菜单栏外观" else "Menu bar appearance") {
        OpalText(if (isZh) "菜单标题（留空仅显示图标）" else "Menu title (empty for icon only)", fontSize = 12.sp)
        BasicTextField(value = appearance.title,
            onValueChange = { value -> TopBarAppearanceStore.update(ctx) { it.copy(title = value) } },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().background(OpalPalette.ChipFill, RoundedCornerShape(6.dp)).padding(8.dp),
            textStyle = TextStyle(color = OpalPalette.TextPrimary, fontSize = 13.sp),
            cursorBrush = SolidColor(OpalPalette.AccentBlue))
        OpalText(if (isZh) "电量显示" else "Battery display", fontSize = 12.sp)
        OpalSegmentedRow(if (isZh) listOf("文字","图标","内部","外部") else listOf("Text","Icon","Inside","Outside"),
            appearance.battery.ordinal, onSelect = { i -> TopBarAppearanceStore.update(ctx) { it.copy(battery = BatteryDisplay.entries[i]) } })
        TopBarBattery(86, false, appearance.battery)
        OpalText(if (isZh) "时间格式" else "Time format", fontSize = 12.sp)
        OpalSegmentedRow(if (isZh) listOf("默认","系统","24 小时","12 小时") else listOf("Default","System","24-hour","12-hour"),
            appearance.clock.ordinal, onSelect = { i -> TopBarAppearanceStore.update(ctx) { it.copy(clock = ClockDisplay.entries[i]) } })
        OpalSwitchRow(if (isZh) "显示日期" else "Show date", "", appearance.showDate, onCheckedChange = { v -> TopBarAppearanceStore.update(ctx) { it.copy(showDate = v) } })
        OpalSwitchRow(if (isZh) "显示星期" else "Show weekday", "", appearance.showWeekday, onCheckedChange = { v -> TopBarAppearanceStore.update(ctx) { it.copy(showWeekday = v) } })
        OpalSwitchRow(if (isZh) "显示秒数" else "Show seconds", "", appearance.showSeconds, onCheckedChange = { v -> TopBarAppearanceStore.update(ctx) { it.copy(showSeconds = v) } })
    }
}
