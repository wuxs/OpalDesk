package io.github.lengsukq.opaldesk.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.lengsukq.opaldesk.ui.LocalOpalColors
import io.github.lengsukq.opaldesk.ui.OpalButton
import io.github.lengsukq.opaldesk.ui.OpalPalette
import io.github.lengsukq.opaldesk.ui.OpalText
import kotlin.math.roundToInt

@Composable
internal fun DockExclusiveStoreSection(
    isZh: Boolean,
    twoColumns: Boolean,
    widgets: List<DockWidgetType>,
    activeWidgets: List<DockWidgetType>,
    onToggleDockWidget: (DockWidgetType) -> Unit,
    onMoveDockWidget: (Int, Int) -> Unit,
) {
    val colors = LocalOpalColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(OpalPalette.AccentBlue.copy(alpha = if (colors.isDark) 0.14f else 0.08f))
            .border(0.8.dp, OpalPalette.AccentBlue.copy(alpha = 0.28f), RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            OpalText(
                text = if (isZh) "Dock 智能堆叠小组件（仅占 2 格 · 左右滑动切换）" else "Dock Smart Stack (2-Slot · Swipe to Switch)",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = OpalPalette.TextPrimary,
            )
            OpalText(
                text = if (isZh) {
                    "可同时添加多个 Dock 小组件，在 Dock 栏中始终只占 2 个图标位；左右拖动下方胶囊即可排序（已添加 ${activeWidgets.size} 个）"
                } else {
                    "Stack multiple widgets inside one 2-icon Dock slot; drag pills below to reorder (${activeWidgets.size} active)"
                },
                fontSize = 11.5.sp,
                color = OpalPalette.TextSecondary,
            )
        }

        if (activeWidgets.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                activeWidgets.forEachIndexed { idx, type ->
                    DockStackReorderChip(
                        index = idx,
                        total = activeWidgets.size,
                        type = type,
                        isZh = isZh,
                        onMove = { targetIdx -> onMoveDockWidget(idx, targetIdx) },
                        onRemove = { onToggleDockWidget(type) },
                    )
                }
            }
        }
    }

    if (widgets.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 36.dp),
            contentAlignment = Alignment.Center,
        ) {
            OpalText(
                text = if (isZh) "没有找到匹配的 Dock 小组件" else "No matching Dock widgets",
                color = OpalPalette.TextMuted,
                fontSize = 13.5.sp,
            )
        }
        return
    }

    if (twoColumns) {
        widgets.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                pair.forEach { widgetType ->
                    DockStoreWidgetCard(
                        type = widgetType,
                        isZh = isZh,
                        active = widgetType in activeWidgets,
                        stackIndex = activeWidgets.indexOf(widgetType).takeIf { it >= 0 },
                        onToggle = { onToggleDockWidget(widgetType) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    } else {
        widgets.forEach { widgetType ->
            DockStoreWidgetCard(
                type = widgetType,
                isZh = isZh,
                active = widgetType in activeWidgets,
                stackIndex = activeWidgets.indexOf(widgetType).takeIf { it >= 0 },
                onToggle = { onToggleDockWidget(widgetType) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun DockStackReorderChip(
    index: Int,
    total: Int,
    type: DockWidgetType,
    isZh: Boolean,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    val accent = Color(type.accentColorHex)
    var dragOffsetX by remember(index, type.id) { mutableFloatStateOf(0f) }
    val isDragging = kotlin.math.abs(dragOffsetX) > 2f

    Row(
        modifier = Modifier
            .zIndex(if (isDragging) 10f else 0f)
            .offset { IntOffset(dragOffsetX.roundToInt(), 0) }
            .clip(CircleShape)
            .background(if (OpalPalette.isDark) Color(0x881B253B) else Color(0xDDF8FAFF))
            .border(
                width = if (isDragging) 1.2.dp else 0.85.dp,
                color = accent.copy(alpha = if (isDragging) 0.92f else 0.55f),
                shape = CircleShape,
            )
            .pointerInput(index, total, type.id) {
                if (total <= 1) return@pointerInput
                detectHorizontalDragGestures(
                    onDragEnd = {
                        val steps = (dragOffsetX / 96f).roundToInt()
                        if (steps != 0) {
                            val target = (index + steps).coerceIn(0, total - 1)
                            if (target != index) onMove(target)
                        }
                        dragOffsetX = 0f
                    },
                    onDragCancel = { dragOffsetX = 0f },
                ) { change, dragAmount ->
                    change.consume()
                    dragOffsetX += dragAmount
                }
            }
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center,
        ) {
            OpalText("${index + 1}", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = accent)
        }
        OpalText(
            text = type.title(isZh),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = OpalPalette.TextPrimary,
            maxLines = 1,
        )
        if (index > 0) {
            OpalText(
                text = "‹",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = OpalPalette.TextSecondary,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { onMove(index - 1) }
                    .padding(horizontal = 3.dp),
            )
        }
        if (index < total - 1) {
            OpalText(
                text = "›",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = OpalPalette.TextSecondary,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { onMove(index + 1) }
                    .padding(horizontal = 3.dp),
            )
        }
        OpalText(
            text = "×",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = OpalPalette.AccentDanger,
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onRemove)
                .padding(horizontal = 2.dp),
        )
    }
}

@Composable
private fun DockStoreWidgetCard(
    type: DockWidgetType,
    isZh: Boolean,
    active: Boolean,
    stackIndex: Int?,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalOpalColors.current
    val accent = Color(type.accentColorHex)
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val options by remember(ctx) { DockWidgetOptionsStore.observe(ctx) }.collectAsState()
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(colors.glassSurface)
            .border(
                width = if (active) 1.2.dp else 0.9.dp,
                color = if (active) accent.copy(alpha = 0.72f) else OpalPalette.BorderSubtle,
                shape = shape,
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DockWidgetStorePreview(type = type, isZh = isZh, optionIndex = options[type.id] ?: 0)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                OpalText(
                    text = type.title(isZh),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = OpalPalette.TextPrimary,
                    maxLines = 1,
                )
                OpalText(
                    text = if (stackIndex != null) {
                        if (isZh) "堆叠第 ${stackIndex + 1} 位 · ${type.badge(isZh)}" else "Stack #${stackIndex + 1} · ${type.badge(isZh)}"
                    } else {
                        "2×1 · ${type.badge(isZh)}"
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = accent,
                    maxLines = 1,
                )
            }
            OpalButton(
                label = if (active) {
                    if (isZh) "移出堆叠" else "Remove"
                } else {
                    if (isZh) "加入堆叠" else "Add"
                },
                onClick = onToggle,
                accent = if (active) OpalPalette.AccentDanger else accent,
                filled = !active,
                compact = true,
            )
        }
        OpalText(
            text = type.subtitle(isZh),
            fontSize = 11.5.sp,
            color = OpalPalette.TextSecondary,
            maxLines = 2,
        )
        io.github.lengsukq.opaldesk.ui.OpalSegmentedRow(
            options = DockWidgetOptionsStore.labels(type, isZh),
            selectedIndex = options[type.id] ?: 0,
            onSelect = { DockWidgetOptionsStore.set(ctx, type, it) },
        )
        if (active && type == DockWidgetType.TALLY) TallyResetRow(isZh)
    }
}
