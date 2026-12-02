package io.github.lengsukq.opaldesk.settings

import android.content.Context
import android.hardware.display.DisplayManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.external.ArrangedDisplay
import io.github.lengsukq.opaldesk.external.ArrangementAlignment
import io.github.lengsukq.opaldesk.external.ArrangementDirection
import io.github.lengsukq.opaldesk.external.ArrangementDragSession
import io.github.lengsukq.opaldesk.external.ArrangementPreviewTransform
import io.github.lengsukq.opaldesk.external.DisplayArrangementPolicy
import io.github.lengsukq.opaldesk.external.SystemDisplayTopology
import io.github.lengsukq.opaldesk.external.SystemTopologyAvailability
import io.github.lengsukq.opaldesk.external.SystemTopologyPreview
import io.github.lengsukq.opaldesk.external.SystemTopologySnapshot
import io.github.lengsukq.opaldesk.external.SystemTopologySync
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import io.github.lengsukq.opaldesk.ui.OpalButton
import io.github.lengsukq.opaldesk.ui.OpalPalette
import io.github.lengsukq.opaldesk.ui.OpalSegmentedRow
import io.github.lengsukq.opaldesk.ui.OpalStatusBadge
import io.github.lengsukq.opaldesk.ui.OpalText
import kotlin.math.roundToInt

private val DirectionValues = listOf(
    ArrangementDirection.LEFT,
    ArrangementDirection.RIGHT,
    ArrangementDirection.ABOVE,
    ArrangementDirection.BELOW,
)

private val AlignmentValues = listOf(
    ArrangementAlignment.START,
    ArrangementAlignment.CENTER,
    ArrangementAlignment.END,
)

/**
 * Windows/macOS-style physical display arrangement card: a draggable preview of the local
 * extended desktop plus explicit relative-position and alignment shortcuts.
 *
 * The layout is a **local** OpalDesk workspace arrangement. Dragging here edits stored geometry
 * only — it neither injects input events nor changes Android's own input routing, so it makes no
 * promise that the system cursor crosses physical displays.
 */
@Composable
internal fun DexDisplayArrangementCard(isZh: Boolean) {
    val ctx = LocalContext.current
    val saved by AppPrefs.displayArrangementFlow.collectAsState()
    val connected = rememberConnectedDisplays()
    val layout = remember(saved, connected) {
        if (connected.isEmpty()) emptyList() else DisplayArrangementPolicy.reconcile(saved, connected)
    }

    val layoutState = remember { mutableStateOf(layout) }

    // Non-null only while a drag is in flight; freezes the desktop -> preview mapping so a changing
    // layout cannot rescale or re-centre the canvas underneath the finger.
    val frozenTransform = remember { mutableStateOf<ArrangementPreviewTransform?>(null) }

    // Bumped whenever the reconciled topology is replaced (connect/disconnect/resolution change).
    // A drag that started under an older revision must not commit or roll back its stale snapshot.
    var topologyRevision by remember { mutableStateOf(0L) }
    LaunchedEffect(layout) {
        layoutState.value = layout
        frozenTransform.value = null
        topologyRevision += 1L
    }

    var selectedId by remember { mutableStateOf(layout.firstOrNull()?.displayId ?: 0) }
    // A disconnected or reset display must never leave the card pointing at a stale id.
    LaunchedEffect(layoutState.value) {
        val resolved = DisplayArrangementPolicy.resolveSelectedDisplayId(layoutState.value, selectedId)
        if (resolved != selectedId) selectedId = resolved
    }

    var direction by remember { mutableStateOf(ArrangementDirection.RIGHT) }
    var alignment by remember { mutableStateOf(ArrangementAlignment.CENTER) }

    fun persistLayout(next: List<ArrangedDisplay>) {
        // Normalize so persisted coordinates stay anchored at the origin; rendering is
        // bounds-relative, so this never moves a display on screen.
        val normalized = DisplayArrangementPolicy.normalize(DisplayArrangementPolicy.sanitize(next))
        layoutState.value = normalized
        AppPrefs.setDisplayArrangement(ctx, normalized)
    }

    fun placeAgainstNeighbour(anchorAlignment: ArrangementAlignment, anchorDirection: ArrangementDirection) {
        val anchorId = layoutState.value.firstOrNull { it.displayId != selectedId }?.displayId ?: return
        persistLayout(
            DisplayArrangementPolicy.placeRelative(
                displays = layoutState.value,
                displayId = selectedId,
                anchorId = anchorId,
                direction = anchorDirection,
                alignment = anchorAlignment,
            ),
        )
    }

    DexSettingsGroupCard(
        title = if (isZh) "显示器排列（本地预览）" else "Display Arrangement",
        subtitle = if (isZh) {
            "读取系统只读的显示拓扑；真实排列需在系统「显示设置」中调整（入口位置因系统/厂商而异）"
        } else {
            "Reads the read-only system topology; the real arrangement is changed in system display settings (location varies by OEM)"
        },
    ) {
        if (layoutState.value.isEmpty()) {
            OpalText(
                text = if (isZh) "未检测到可用显示器" else "No display detected",
                fontSize = 12.sp,
                color = OpalPalette.TextMuted,
            )
            // The system status and the settings entry point stay reachable even when OpalDesk itself
            // cannot see a display — that is exactly when the user needs the official page.
            SystemTopologySection(isZh = isZh)
            return@DexSettingsGroupCard
        }

        val bounds = DisplayArrangementPolicy.bounds(layoutState.value)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(190.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(OpalPalette.BgElevated)
                .border(0.8.dp, OpalPalette.BorderHairline, RoundedCornerShape(14.dp)),
        ) {
            val density = LocalDensity.current
            val availableWidth = with(density) { maxWidth.toPx() }
            val availableHeight = with(density) { maxHeight.toPx() }
            val liveTransform = DisplayArrangementPolicy.previewTransform(bounds, availableWidth, availableHeight)
            // While dragging, the frozen mapping wins so the preview never rescales mid-gesture.
            val transform = frozenTransform.value ?: liveTransform
            val latestTransform = rememberUpdatedState(liveTransform)

            for (display in layoutState.value) {
                // Stable composition identity per display: a hotplug must not let a tile inherit its
                // neighbour's gesture state (drag accumulators, frozen transform) by slot position.
                key(display.displayId) {
                    val selected = display.displayId == selectedId
                    val boxShape = RoundedCornerShape(9.dp)
                    val boxWidth = with(density) { transform.widthPx(display).toDp() }
                    val boxHeight = with(density) { transform.heightPx(display).toDp() }
                    val boxX = transform.leftPx(display)
                    val boxY = transform.topPx(display)
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(boxX.roundToInt(), boxY.roundToInt()) }
                            .size(boxWidth, boxHeight)
                            .clip(boxShape)
                            .background(
                                if (selected) {
                                    OpalPalette.AccentBlue.copy(alpha = 0.22f)
                                } else {
                                    OpalPalette.ChipFill
                                },
                            )
                            .border(
                                width = if (selected) 1.6.dp else 0.9.dp,
                                color = if (selected) OpalPalette.AccentBlue else OpalPalette.BorderSubtle,
                                shape = boxShape,
                            )
                            .clickable { selectedId = display.displayId }
                            // Keyed on the display only: a scale-dependent key restarts (cancels) the
                            // gesture as soon as the layout changes. Live values are read through
                            // state holders instead.
                            .pointerInput(display.displayId) {
                                var startX = 0
                                var startY = 0
                                var accumX = 0f
                                var accumY = 0f
                                var dragScale = 1f
                                var session: ArrangementDragSession? = null
                                detectDragGestures(
                                    onDragStart = {
                                        val current = layoutState.value
                                            .firstOrNull { it.displayId == display.displayId }
                                        startX = current?.x ?: 0
                                        startY = current?.y ?: 0
                                        accumX = 0f
                                        accumY = 0f
                                        session = ArrangementDragSession(
                                            revision = topologyRevision,
                                            snapshot = layoutState.value,
                                        )
                                        val frozen = latestTransform.value
                                        dragScale = if (frozen.scale > 0f) frozen.scale else 1f
                                        frozenTransform.value = frozen
                                    },
                                    onDragCancel = {
                                        frozenTransform.value = null
                                        // Only restore when the topology this drag started on still
                                        // stands; otherwise a newer hotplug owns the layout.
                                        session?.cancelResult(topologyRevision)?.let { restored ->
                                            layoutState.value = restored
                                        }
                                        session = null
                                    },
                                    onDragEnd = {
                                        frozenTransform.value = null
                                        // Drop an obsolete snapshot instead of persisting a topology
                                        // that a hotplug already replaced.
                                        session?.commitResult(topologyRevision, layoutState.value)?.let { committed ->
                                            persistLayout(committed)
                                        }
                                        session = null
                                    },
                                ) { change, dragAmount ->
                                    change.consume()
                                    if (session?.isCurrent(topologyRevision) == true) {
                                        accumX += dragAmount.x
                                        accumY += dragAmount.y
                                        layoutState.value = DisplayArrangementPolicy.moveTo(
                                            displays = layoutState.value,
                                            displayId = display.displayId,
                                            x = startX + (accumX / dragScale).roundToInt(),
                                            y = startY + (accumY / dragScale).roundToInt(),
                                        )
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        OpalText(
                            text = display.label.ifBlank { "Display ${display.displayId}" },
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) OpalPalette.AccentBlue else OpalPalette.TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        if (layoutState.value.size > 1) {
            OpalText(
                text = if (isZh) "把当前选中的显示器放到：" else "Place the selected display:",
                fontSize = 12.5.sp,
                color = OpalPalette.TextSecondary,
            )
            OpalSegmentedRow(
                options = if (isZh) listOf("左侧", "右侧", "上方", "下方") else listOf("Left", "Right", "Above", "Below"),
                selectedIndex = DirectionValues.indexOf(direction),
                onSelect = { index ->
                    direction = DirectionValues[index]
                    placeAgainstNeighbour(alignment, direction)
                },
            )
            OpalSegmentedRow(
                options = if (isZh) listOf("起始对齐", "居中", "末端对齐") else listOf("Start", "Center", "End"),
                selectedIndex = AlignmentValues.indexOf(alignment),
                onSelect = { index ->
                    alignment = AlignmentValues[index]
                    placeAgainstNeighbour(alignment, direction)
                },
            )
        } else {
            OpalText(
                text = if (isZh) {
                    "当前仅检测到一块显示器；连接外接屏后即可排列"
                } else {
                    "Only one display detected; connect an external display to arrange"
                },
                fontSize = 12.sp,
                color = OpalPalette.TextMuted,
            )
        }

        DexSettingsDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            OpalStatusBadge(
                label = "${bounds.width}×${bounds.height} px",
                color = OpalPalette.AccentCyan,
            )
            OpalButton(
                label = if (isZh) "重置排列" else "Reset",
                compact = true,
                filled = false,
                accent = OpalPalette.AccentAmber,
                onClick = {
                    frozenTransform.value = null
                    // Clearing the store restores the default layout; selection is reconciled
                    // against whatever survives instead of being forced to a hardcoded id.
                    AppPrefs.setDisplayArrangement(ctx, emptyList())
                },
            )
        }
        DexSettingsDivider()
        SystemTopologySection(isZh = isZh)
    }
}

@Composable
private fun rememberConnectedDisplays(): List<ArrangedDisplay> {
    val ctx = LocalContext.current
    var displays by remember(ctx) { mutableStateOf(readConnectedDisplays(ctx)) }
    DisposableEffect(ctx) {
        val manager = ctx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {
                displays = readConnectedDisplays(ctx)
            }

            override fun onDisplayRemoved(displayId: Int) {
                displays = readConnectedDisplays(ctx)
            }

            override fun onDisplayChanged(displayId: Int) {
                displays = readConnectedDisplays(ctx)
            }
        }
        manager?.registerDisplayListener(listener, null)
        onDispose { manager?.unregisterDisplayListener(listener) }
    }
    return displays
}

/**
 * The public API only *describes* the system arrangement, so the card says plainly which mode it is
 * in, in which unit, and points at the official settings page for real changes instead of implying it
 * can move a physical display.
 */
private fun systemTopologyStatusText(isZh: Boolean, snapshot: SystemTopologySnapshot): String {
    val extents = SystemTopologySync.extentsDp(snapshot)
    val dropped = snapshot.droppedDisplayCount
    val limitNote = when {
        dropped <= 0 -> ""
        isZh -> "（另有 ${dropped} 块超出 ${SystemTopologySync.MAX_DISPLAYS} 屏预览上限未绘制）"
        else -> " (${dropped} more exceed the ${SystemTopologySync.MAX_DISPLAYS}-display preview limit)"
    }
    return when (snapshot.availability) {
        SystemTopologyAvailability.AVAILABLE -> when {
            extents != null && isZh ->
                "系统报告 ${snapshot.displayCount} 块光标可达屏，dp 跨度 ${extents.first}×${extents.second} dp" +
                    "$limitNote。坐标为系统 dp，只读；真实排列由系统设置决定。"
            extents != null ->
                "System reports ${snapshot.displayCount} cursor-reachable displays spanning " +
                    "${extents.first}×${extents.second} dp$limitNote. Bounds are system dp and read-only; " +
                    "the real arrangement is owned by the system settings."
            isZh -> "系统报告 ${snapshot.displayCount} 块屏$limitNote。只读。"
            else -> "System reports ${snapshot.displayCount} displays$limitNote. Read-only."
        }
        SystemTopologyAvailability.UNAVAILABLE ->
            if (isZh) {
                "系统未返回拓扑（该接口在部分系统/厂商实现上受限）。上方本地排列预览不受影响。"
            } else {
                "The system returned no topology (the API is restricted on some OEM builds). The local preview above is unaffected."
            }
        SystemTopologyAvailability.UNSUPPORTED ->
            if (isZh) {
                "系统拓扑接口需要 Android 16 QPR2（API 36.1）及以上，当前系统不提供公开接口；系统拓扑预览不可用，上方本地排列预览不受影响。"
            } else {
                "The system topology API requires Android 16 QPR2 (API 36.1) or newer; this release has no public API, so no system preview is shown; the local preview above is unaffected."
            }
    }
}

/**
 * Read-only view of the arrangement the system itself applies, plus the entry point to the official
 * system display settings page.
 *
 * The system geometry is drawn in its own **dp** space and is never merged into the editable local
 * arrangement: the platform reports dp while the local layout is stored in physical pixels, and a
 * single activity density cannot convert between the two for a display that carries its own density.
 * Mixing them would place displays the system considers flush on top of each other.
 *
 * Self-contained on purpose: it owns the topology state, the live listener and the settings launcher,
 * so it renders identically with or without a locally detected display.
 */
@Composable
private fun SystemTopologySection(isZh: Boolean) {
    val ctx = LocalContext.current
    var snapshot by remember(ctx) { mutableStateOf(SystemDisplayTopology.read(ctx)) }

    DisposableEffect(ctx) {
        val handle = SystemDisplayTopology.observe(ctx) { next -> snapshot = next }
        onDispose { runCatching { handle?.close() } }
    }
    val preview = remember(snapshot) { SystemTopologySync.preview(snapshot) }

    // Refresh whenever the user returns from the settings page. This must not depend on the topology
    // listener: an OEM may refuse the registration, and that page is where the arrangement changes.
    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        snapshot = SystemDisplayTopology.read(ctx)
    }
    val noSettingsPage = if (isZh) "未找到系统显示设置页面" else "No system display settings page"

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OpalStatusBadge(
            label = when (snapshot.availability) {
                SystemTopologyAvailability.AVAILABLE ->
                    if (isZh) "系统 ${snapshot.displayCount} 屏" else "System ${snapshot.displayCount}"
                SystemTopologyAvailability.UNAVAILABLE ->
                    if (isZh) "系统拓扑不可用" else "Topology unavailable"
                SystemTopologyAvailability.UNSUPPORTED ->
                    if (isZh) "系统拓扑不支持" else "Topology unsupported"
            },
            color = when (snapshot.availability) {
                SystemTopologyAvailability.AVAILABLE -> OpalPalette.AccentCyan
                SystemTopologyAvailability.UNAVAILABLE -> OpalPalette.AccentAmber
                SystemTopologyAvailability.UNSUPPORTED -> OpalPalette.TextMuted
            },
        )
        OpalText(
            text = systemTopologyStatusText(isZh, snapshot),
            modifier = Modifier.weight(1f),
            fontSize = 11.sp,
            color = OpalPalette.TextMuted,
        )
    }
    if (preview != null) {
        SystemTopologyPreviewCanvas(preview)
    }
    OpalButton(
        label = if (isZh) "打开系统显示设置" else "Open display settings",
        compact = true,
        filled = false,
        accent = OpalPalette.AccentEmerald,
        onClick = {
            // Launch the documented page directly: a package-visibility-limited resolveActivity would
            // report a false negative and suppress a settings page that actually works.
            val launched = SystemDisplayTopology.openDisplaySettings { intent ->
                settingsLauncher.launch(intent)
            }
            if (!launched) {
                Toast.makeText(ctx, noSettingsPage, Toast.LENGTH_SHORT).show()
            }
        },
    )
    OpalText(
        text = if (isZh) {
            "真实排列只能由系统设置修改：公开 API 只提供读到的拓扑（系统 dp 坐标），没有授权写入方式。" +
                "该入口是通用「显示设置」，其中是否包含「外接显示器 / 多显示器」排列编辑取决于系统版本与厂商 ROM。" +
                "上方本地排列预览独立保存，不会被系统拓扑覆盖。"
        } else {
            "Only the system settings can change the real arrangement: the public API exposes the reported topology (in system dp) and has no authorized write path. The entry above is the generic display settings screen — whether it contains an external/multi-display arrangement editor depends on the Android version and the OEM ROM. The local preview above is stored separately and is never overwritten by the system topology."
        },
        fontSize = 11.sp,
        color = OpalPalette.TextMuted,
    )
}

/** Draws the reported system topology exactly as reported, in dp, with a uniform (aspect-true) scale. */
@Composable
private fun SystemTopologyPreviewCanvas(preview: SystemTopologyPreview) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(OpalPalette.BgElevated)
            .border(0.8.dp, OpalPalette.BorderHairline, RoundedCornerShape(14.dp)),
    ) {
        val density = LocalDensity.current
        val canvasWidth = with(density) { maxWidth.toPx() }
        val canvasHeight = with(density) { maxHeight.toPx() }
        val transform = remember(preview, canvasWidth, canvasHeight) {
            preview.transform(canvasWidth, canvasHeight)
        }
        for (tile in preview.tiles) {
            val left = transform.leftPx(preview.union, tile)
            val top = transform.topPx(preview.union, tile)
            val width = with(density) { transform.widthPx(tile).toDp() }
            val height = with(density) { transform.heightPx(tile).toDp() }
            Box(
                modifier = Modifier
                    .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                    .size(width, height)
                    .clip(RoundedCornerShape(9.dp))
                    .background(OpalPalette.ChipFill)
                    .border(0.9.dp, OpalPalette.AccentCyan.copy(alpha = 0.6f), RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center,
            ) {
                OpalText(
                    text = "#${tile.displayId} ${tile.widthDp.roundToInt()}×${tile.heightDp.roundToInt()}",
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = OpalPalette.TextSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Physical displays only: [DisplayArrangementPolicy.isArrangementEligible] delegates to
 * [io.github.lengsukq.opaldesk.external.ExternalDisplayPolicy], so OpalDesk's own `OpalWin-*`
 * virtual displays, private/overlay surfaces and powered-off secondaries never enter the preview,
 * while the built-in panel is retained even while its screen is off. Mode dimensions are rotated
 * into the orientation the user actually sees, since `Display.Mode` always reports the native
 * (unrotated) panel size.
 *
 * Only public `android.view.Display` accessors are used. That interface exposes no public display
 * type accessor, so classification is best-effort: the type is passed as `TYPE_UNKNOWN` and
 * `ExternalDisplayPolicy` falls back to public flags/name heuristics. Reflection and hidden APIs
 * are deliberately not used.
 */
private fun readConnectedDisplays(ctx: Context): List<ArrangedDisplay> {
    val manager = ctx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return emptyList()
    return manager.displays
        .mapNotNull { display ->
            val eligible = DisplayArrangementPolicy.isArrangementEligible(
                displayId = display.displayId,
                name = display.name,
                flags = display.flags,
                state = display.state,
                isValid = display.isValid,
            )
            if (!eligible) return@mapNotNull null

            val mode = display.mode
            val oriented = DisplayArrangementPolicy.orientedDisplaySize(
                widthPx = mode?.physicalWidth?.takeIf { it > 0 } ?: 1920,
                heightPx = mode?.physicalHeight?.takeIf { it > 0 } ?: 1080,
                rotationDegrees = display.rotation * 90,
            )
            ArrangedDisplay(
                displayId = display.displayId,
                widthPx = oriented.first,
                heightPx = oriented.second,
                label = display.name?.takeIf { it.isNotBlank() } ?: "Display ${display.displayId}",
            )
        }
        .sortedBy { it.displayId }
}
