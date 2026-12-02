package io.github.lengsukq.opaldesk.settings

import android.content.Context
import android.hardware.display.DisplayManager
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
            "已保存的本地排列预览：记录各显示器的相对摆放，供日后参考"
        } else {
            "Saved local arrangement preview: records your preferred relative placement"
        },
    ) {
        if (layoutState.value.isEmpty()) {
            OpalText(
                text = if (isZh) "未检测到可用显示器" else "No display detected",
                fontSize = 12.sp,
                color = OpalPalette.TextMuted,
            )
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
                label = "${bounds.width}×${bounds.height}",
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
        OpalText(
            text = if (isZh) {
                "这是保存下来的本地排列预览，只记录你偏好的相对摆放；OpalDesk 合成器与输入路由目前不会据此跨屏摆放窗口或光标。"
            } else {
                "This is a saved local arrangement preview that records your preferred relative placement only. The OpalDesk compositor and input routing do not use it to span windows or the cursor across displays today."
            },
            fontSize = 11.sp,
            color = OpalPalette.TextMuted,
        )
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
