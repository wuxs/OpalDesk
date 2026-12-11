package io.github.lengsukq.opaldesk.compositor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.protocol.CompositorScene
import io.github.lengsukq.opaldesk.protocol.WindowRect
import io.github.lengsukq.opaldesk.ui.*
import kotlin.math.roundToInt

@Composable
internal fun StageWorkspaceOverlays(ui: WorkspaceUiState, scene: CompositorScene, area: WindowRect, modifier: Modifier = Modifier, interactive: Boolean = true) {
    val density = LocalDensity.current
    val group = ui.stage.groups?.active ?: return
    val windows = scene.visibleWindows.filter { it.windowId in group.windows && !it.isFullscreen }
    val frames = windows.associate { it.windowId to it.frame }
    val assist = (ui.stage.splitAssist ?: ui.stage.pickerSplitAssist)?.takeIf { StageVacancyPolicy.matches(it, group.id, area, frames) }
    LaunchedEffect(group.id, frames, area, ui.stage.busy) {
        if (!ui.stage.busy && ui.stage.splitAssist != null && assist == null) ui.stage.splitAssist = null
    }
    Box(modifier.fillMaxSize()) {
        if (ui.stage.busy) ui.stage.linkedPreview.values.forEach { frame ->
            Box(Modifier.offset { IntOffset(frame.left, frame.top) }
                .size(with(density) { frame.width.toDp() }, with(density) { frame.height.toDp() })
                .border(1.5.dp, OpalPalette.AccentBlue.copy(alpha = .85f), RoundedCornerShape(12.dp)))
        }
        if (assist != null && !ui.stage.busy && ui.stage.pendingSplit == null) StageSplitAssistant(ui, scene, assist, interactive)
        if (interactive && assist == null && !ui.stage.busy) {
            val maxGap = with(density) { 24.dp.roundToPx() }
            val boundaries = remember(area, frames, maxGap) { StageLinkedLayout.boundaries(area, frames, maxGap) }
            boundaries.forEach { boundary ->
                key(group.id, boundary.axis, boundary.negative.keys, boundary.positive.keys) {
                    StageLinkedDivider(boundary) { desired ->
                        if (ui.stage.groups?.active?.id == group.id && !ui.stage.busy)
                            ui.stage.frameRequest = StageLinkedFrameRequest(group.id, ui.stage.slotRevision, area,
                                group.windows, frames, desired)
                    }
                }
            }
        }
    }
}

@Composable
private fun StageSplitAssistant(ui: WorkspaceUiState, scene: CompositorScene, assist: StageSplitAssist, interactive: Boolean) {
    val occupiedKeys = remember(scene.windows, assist.occupied) {
        scene.windows.filter { it.windowId in assist.occupied }.map { it.appKey }.toSet()
    }
    val recent = remember(scene.windows) { scene.windows.sortedByDescending { it.zOrder }.map { it.appKey }.distinct() }
    var search by remember(assist.groupId, assist.anchorId) { mutableStateOf("") }
    val apps = remember(ui.allApps, occupiedKeys, recent, search) {
        ui.allApps.filter { it.appKey !in occupiedKeys && (search.isBlank() || it.label.contains(search, true) || it.pkg.contains(search, true)) }
            .sortedWith(compareBy<InstalledAppEntry> { recent.indexOf(it.appKey).let { i -> if (i < 0) Int.MAX_VALUE else i } }.thenBy { it.label.lowercase() })
    }
    assist.vacancies.forEach { slot ->
        key(slot) {
            StageVacancyPicker(slot, apps, search, { search = it },
                onDismiss = {
                    if (!interactive) return@StageVacancyPicker
                    val remaining = assist.vacancies - slot
                    ui.stage.splitAssist = if (remaining.isEmpty()) null else assist.copy(vacancies = remaining)
                },
                onSelect = { app -> if (interactive) WorkspaceWindowActions.selectSplitCompanion(ui, app.appKey, scene, slot) })
        }
    }
}

@Composable
private fun StageVacancyPicker(slot: WindowRect, apps: List<InstalledAppEntry>, search: String,
    onSearch: (String) -> Unit, onDismiss: () -> Unit, onSelect: (InstalledAppEntry) -> Unit) {
    val density = LocalDensity.current
    val ctx = LocalContext.current
    val zh = ctx.resources.configuration.locales[0].language == "zh"
    val width = with(density) { slot.width.toDp() }
    val height = with(density) { slot.height.toDp() }
    val compact = width < 240.dp || height < 220.dp
    val shape = OpalShapes.card
    Column(Modifier.offset { IntOffset(slot.left, slot.top) }
        .size(width, height)
        .desktopPanelEntrance(travelDp = 5f)
        .liquidGlassSurface(shape, fill = OpalPalette.LiquidPopoverFill, rim = OpalPalette.LiquidGlassRim, elevation = 8.dp)
        .clip(shape).padding(if (compact) 6.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                OpalText(if (zh) "选择应用" else "Choose app", fontWeight = FontWeight.SemiBold, fontSize = if (compact) 12.sp else 15.sp, maxLines = 1)
                if (!compact) OpalText(if (zh) "加入当前任务组" else "Add to this stage", color = OpalPalette.TextSecondary, fontSize = 11.sp)
            }
            OpalGlyphButton(ChromeGlyph.CLOSE, size = if (compact) 22.dp else 26.dp, onClick = onDismiss)
        }
        if (height >= 160.dp) OpalTextInput(value = search, onValueChange = onSearch, placeholder = if (zh) "搜索应用" else "Search apps", modifier = Modifier.fillMaxWidth())
        val gridState = rememberLazyGridState()
        LazyVerticalGrid(columns = GridCells.Adaptive(if (compact) 52.dp else 82.dp),
            state = gridState, modifier = Modifier.weight(1f).desktopMouseWheel(gridState),
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
            items(apps, key = { it.appKey }) { app ->
                val icon by produceState<androidx.compose.ui.graphics.ImageBitmap?>(AppCatalogRepository.getCachedIcon(app.pkg, app.userId), app.appKey) {
                    value = AppCatalogRepository.loadAppIconAsync(ctx, app.pkg, app.userId, app.profileType)
                }
                Column(Modifier.fillMaxWidth().clip(OpalShapes.compact).background(OpalPalette.GlassSurface)
                    .desktopMotionClick(onClick = { onSelect(app) }).padding(if (compact) 4.dp else 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (icon != null) DesktopStyledAppIcon(icon!!, app.label, Modifier.size(if (compact) 24.dp else 32.dp))
                    else OpalGlyphIcon(ChromeGlyph.STAGE_MANAGER, size = if (compact) 24.dp else 30.dp)
                    OpalText(app.label, fontSize = if (compact) 10.sp else 11.sp, maxLines = 1)
                }
            }
        }
        if (apps.isEmpty() && !compact) OpalText(if (zh) "没有匹配的应用" else "No matching apps", color = OpalPalette.TextSecondary, fontSize = 11.sp)
    }
}

@Composable
private fun StageLinkedDivider(boundary: StageLinkedLayout.Boundary, onCommit: (Map<Int, WindowRect>) -> Unit) {
    val density = LocalDensity.current
    val vertical = boundary.axis == StageLinkedLayout.Axis.X
    var delta by remember(boundary) { mutableFloatStateOf(0f) }
    var dragging by remember(boundary) { mutableStateOf(false) }
    val snapTolerance = with(density) { 8.dp.roundToPx() }
    val preview = boundary.preview(boundary.snapOffset(delta.roundToInt(), snapTolerance))
    val latestCommit by rememberUpdatedState(onCommit)
    if (dragging) {
        preview.values.forEach { frame ->
            Box(Modifier.offset { IntOffset(frame.left, frame.top) }
                .size(with(density) { frame.width.toDp() }, with(density) { frame.height.toDp() })
                .clip(RoundedCornerShape(12.dp)).background(OpalPalette.AccentBlue.copy(alpha = .10f))
                .border(1.5.dp, OpalPalette.AccentBlue.copy(alpha = .85f), RoundedCornerShape(12.dp)))
        }
    }
    val thickness = 16.dp
    val half = with(density) { thickness.roundToPx() } / 2
    val span = with(density) { (boundary.spanEnd - boundary.spanStart).toDp() }
    val cursor = if (vertical) android.view.PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW
        else android.view.PointerIcon.TYPE_VERTICAL_DOUBLE_ARROW
    val offset = if (dragging) boundary.snapOffset(delta.roundToInt(), snapTolerance) else 0
    Box(Modifier.offset {
        if (vertical) IntOffset(boundary.center - half, boundary.spanStart)
        else IntOffset(boundary.spanStart, boundary.center - half)
    }.size(if (vertical) thickness else span, if (vertical) span else thickness)
        .pointerHoverIcon(PointerIcon(android.view.PointerIcon.getSystemIcon(LocalContext.current, cursor)))
        .pointerInput(boundary) {
            detectTapGestures(onDoubleTap = {
                if (boundary.equalOffset() != 0) latestCommit(boundary.preview(boundary.equalOffset()))
            })
        }
        .pointerInput(boundary) {
            detectDragGestures(onDragStart = { dragging = true; delta = 0f },
                onDrag = { change, amount -> change.consume(); delta += if (vertical) amount.x else amount.y },
                onDragCancel = { dragging = false; delta = 0f },
                onDragEnd = {
                    val shift = boundary.snapOffset(delta.roundToInt(), snapTolerance)
                    if (shift != 0) latestCommit(boundary.preview(shift))
                    dragging = false; delta = 0f
                })
        }, contentAlignment = Alignment.Center) {
        val length = if (dragging) 50.dp else 36.dp
        Box(Modifier.offset { if (vertical) IntOffset(offset, 0) else IntOffset(0, offset) }
            .size(if (vertical) 4.dp else length, if (vertical) length else 4.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(if (dragging) OpalPalette.AccentBlue else OpalPalette.TextSecondary.copy(alpha = .65f)))
    }
}
