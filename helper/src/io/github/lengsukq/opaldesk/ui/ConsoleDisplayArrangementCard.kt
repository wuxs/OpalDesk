package io.github.lengsukq.opaldesk.ui

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.BridgeService
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.external.ArrangedDisplay
import io.github.lengsukq.opaldesk.external.ArrangementAlignment
import io.github.lengsukq.opaldesk.external.ArrangementDirection
import io.github.lengsukq.opaldesk.external.ArrangementDragSession
import io.github.lengsukq.opaldesk.external.ArrangementPreviewTransform
import io.github.lengsukq.opaldesk.external.DisplayArrangementPolicy
import io.github.lengsukq.opaldesk.external.applyMouseTargetSelection
import io.github.lengsukq.opaldesk.external.rememberDisplayArrangementLayout
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import io.github.lengsukq.opaldesk.protocol.DaemonStatus
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val ConsoleDirectionOptions = listOf(
    ArrangementDirection.LEFT,
    ArrangementDirection.RIGHT,
    ArrangementDirection.ABOVE,
    ArrangementDirection.BELOW,
)

private val ConsoleAlignmentOptions = listOf(
    ArrangementAlignment.START,
    ArrangementAlignment.CENTER,
    ArrangementAlignment.END,
)

/**
 * Windows-style interactive draggable multi-display arrangement card in the main Console "显示" tab.
 *
 * Users can directly drag monitor tiles (numbered 1 / 2 / ...) to snap their relative left/right/top/bottom
 * edge alignment for automatic cross-screen mouse handoff, or wake a disabled connected external display
 * (e.g. after tapping Cancel on the system "Mirror display?" dialog on Android 15–17).
 */
@Composable
internal fun ConsoleDisplayArrangementCard(
    status: DaemonStatus,
    extDisplay: BridgeService.ExternalDisplayInfo?,
    navController: ConsoleNavigationController?,
) {
    val ctx = LocalContext.current
    val layout = rememberDisplayArrangementLayout()
    val autoEdge by AppPrefs.mouseAutoEdgeFlow.collectAsState()
    val mouseTarget by AppPrefs.mouseTargetFlow.collectAsState()

    val layoutState = remember { mutableStateOf(layout) }
    val frozenTransform = remember { mutableStateOf<ArrangementPreviewTransform?>(null) }
    var topologyRevision by remember { mutableStateOf(0L) }

    LaunchedEffect(layout) {
        layoutState.value = layout
        frozenTransform.value = null
        topologyRevision += 1L
    }

    var selectedId by remember {
        mutableStateOf(
            layout.firstOrNull { it.displayId > 0 }?.displayId
                ?: layout.firstOrNull()?.displayId
                ?: 0,
        )
    }
    LaunchedEffect(layoutState.value) {
        val resolved = DisplayArrangementPolicy.resolveSelectedDisplayId(layoutState.value, selectedId)
        if (resolved != selectedId) selectedId = resolved
    }

    val anchorId = layoutState.value.firstOrNull { it.displayId != selectedId }?.displayId ?: -1
    val (direction, alignment) = DisplayArrangementPolicy.inferRelativePlacement(
        displays = layoutState.value,
        displayId = selectedId,
        anchorId = anchorId,
    )
    var scanningExternal by remember { mutableStateOf(false) }

    fun persistLayout(next: List<ArrangedDisplay>) {
        val normalized = DisplayArrangementPolicy.normalize(DisplayArrangementPolicy.sanitize(next))
        layoutState.value = normalized
        AppPrefs.setDisplayArrangement(ctx, normalized)
    }

    fun placeSelectedRelative(dir: ArrangementDirection, align: ArrangementAlignment) {
        val anchorId = layoutState.value.firstOrNull { it.displayId != selectedId }?.displayId ?: return
        persistLayout(
            DisplayArrangementPolicy.placeRelative(
                displays = layoutState.value,
                displayId = selectedId,
                anchorId = anchorId,
                direction = dir,
                alignment = align,
            ),
        )
    }

    fun triggerDetectAndWakeExternal() {
        if (!status.connected) {
            Toast.makeText(ctx, ctx.getString(R.string.toast_activate_engine_first), Toast.LENGTH_SHORT).show()
            return
        }
        scanningExternal = true
        BridgeClient.enableConnectedExternalDisplaysAsync { enabledCount ->
            scanningExternal = false
            BridgeService.requestExternalDisplayRescan(0L)
            BridgeService.requestExternalDisplayRescan(500L)
            val msg = if (enabledCount > 0) {
                ctx.getString(R.string.display_wake_ext_success_toast, enabledCount)
            } else {
                ctx.getString(R.string.display_wake_ext_none_toast)
            }
            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
        }
    }

    val summaryText = if (layoutState.value.size > 1) {
        stringResource(R.string.display_arrange_summary_multi, layoutState.value.size)
    } else {
        stringResource(R.string.display_arrange_summary_single)
    }

    OpalCollapsibleSectionCard(
        title = stringResource(R.string.display_arrange_section_title),
        subtitle = stringResource(R.string.display_arrange_section_sub),
        sectionKey = ConsoleSectionKeys.DISPLAY_ARRANGEMENT,
        controller = navController,
        summaryText = summaryText,
        summaryAccent = if (layoutState.value.size > 1) OpalPalette.AccentEmerald else OpalPalette.AccentBlue,
        defaultExpanded = true,
    ) {
        val displays = layoutState.value
        val bounds = DisplayArrangementPolicy.bounds(displays)

        // Windows-style drag canvas
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(226.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(OpalPalette.BgElevated)
                .border(0.9.dp, OpalPalette.BorderSubtle, RoundedCornerShape(14.dp)),
        ) {
            val density = LocalDensity.current
            val availableWidth = with(density) { maxWidth.toPx() }
            val availableHeight = with(density) { maxHeight.toPx() }
            val liveTransform = DisplayArrangementPolicy.previewTransform(
                bounds = bounds,
                availableWidth = availableWidth,
                availableHeight = availableHeight,
                fillFraction = 0.86f,
            )
            val transform = frozenTransform.value ?: liveTransform
            val latestTransform = rememberUpdatedState(liveTransform)
            val gridDotColor = OpalPalette.TextMuted.copy(alpha = 0.16f)
            val seamGlowColor = OpalPalette.AccentEmerald

            // Subtle dot grid + glowing shared crossing edges
            Canvas(modifier = Modifier.fillMaxSize()) {
                val step = 22.dp.toPx()
                var gx = step
                while (gx < size.width) {
                    var gy = step
                    while (gy < size.height) {
                        drawCircle(color = gridDotColor, radius = 1.2.dp.toPx(), center = Offset(gx, gy))
                        gy += step
                    }
                    gx += step
                }

                // Highlight flush edges where mouse crossing is active
                for (i in displays.indices) {
                    val a = displays[i]
                    for (j in i + 1 until displays.size) {
                        val b = displays[j]
                        if (a.right == b.x || b.right == a.x) {
                            val sharedX = if (a.right == b.x) a.right else b.right
                            val px = transform.offsetX + (sharedX - transform.bounds.left) * transform.scale
                            val rawStartY = min(a.y, b.y)
                            val rawEndY = max(a.bottom, b.bottom)
                            val startY = transform.offsetY + (rawStartY - transform.bounds.top) * transform.scale
                            val endY = transform.offsetY + (rawEndY - transform.bounds.top) * transform.scale
                            drawLine(
                                color = seamGlowColor.copy(alpha = 0.85f),
                                start = Offset(px, startY + 4f),
                                end = Offset(px, endY - 4f),
                                strokeWidth = 3.5.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        } else if (a.bottom == b.y || b.bottom == a.y) {
                            val sharedY = if (a.bottom == b.y) a.bottom else b.bottom
                            val py = transform.offsetY + (sharedY - transform.bounds.top) * transform.scale
                            val rawStartX = min(a.x, b.x)
                            val rawEndX = max(a.right, b.right)
                            val startX = transform.offsetX + (rawStartX - transform.bounds.left) * transform.scale
                            val endX = transform.offsetX + (rawEndX - transform.bounds.left) * transform.scale
                            drawLine(
                                color = seamGlowColor.copy(alpha = 0.85f),
                                start = Offset(startX + 4f, py),
                                end = Offset(endX - 4f, py),
                                strokeWidth = 3.5.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                }
            }

            if (displays.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    OpalText(
                        text = stringResource(R.string.display_arrange_empty),
                        fontSize = 12.sp,
                        color = OpalPalette.TextMuted,
                    )
                }
            } else {
                displays.forEachIndexed { idx, display ->
                    key(display.displayId) {
                        val selected = display.displayId == selectedId
                        val tileNumber = idx + 1
                        val boxShape = RoundedCornerShape(10.dp)
                        val boxWidth = with(density) { transform.widthPx(display).toDp().coerceAtLeast(1.dp) }
                        val boxHeight = with(density) { transform.heightPx(display).toDp().coerceAtLeast(1.dp) }
                        val boxX = transform.leftPx(display)
                        val boxY = transform.topPx(display)
                        val accent = if (display.displayId == 0) OpalPalette.AccentBlue else OpalPalette.AccentCyan
                        val fill = if (selected) {
                            accent.copy(alpha = if (OpalPalette.isDark) 0.30f else 0.20f)
                        } else {
                            OpalPalette.ChipFill
                        }
                        val borderColor = if (selected) accent else OpalPalette.BorderSubtle

                        Box(
                            modifier = Modifier
                                .offset { IntOffset(boxX.roundToInt(), boxY.roundToInt()) }
                                .size(boxWidth, boxHeight)
                                .clip(boxShape)
                                .background(fill)
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = borderColor,
                                    shape = boxShape,
                                )
                                .clickable { selectedId = display.displayId }
                                .pointerInput(display.displayId) {
                                    var startX = 0
                                    var startY = 0
                                    var accumX = 0f
                                    var accumY = 0f
                                    var dragScale = 1f
                                    var session: ArrangementDragSession? = null
                                    detectDragGestures(
                                        onDragStart = {
                                            selectedId = display.displayId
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
                                            session?.cancelResult(topologyRevision)?.let { restored ->
                                                layoutState.value = restored
                                            }
                                            session = null
                                        },
                                        onDragEnd = {
                                            frozenTransform.value = null
                                            session?.commitResult(topologyRevision, layoutState.value)?.let { committed ->
                                                persistLayout(
                                                    DisplayArrangementPolicy.snapFlushToNearestNeighbour(
                                                        committed,
                                                        display.displayId,
                                                    ),
                                                )
                                            }
                                            session = null
                                        },
                                    ) { change, dragAmount ->
                                        change.consume()
                                        if (session?.isCurrent(topologyRevision) == true) {
                                            accumX += dragAmount.x
                                            accumY += dragAmount.y
                                            val proposedX = startX + (accumX / dragScale).roundToInt()
                                            val proposedY = startY + (accumY / dragScale).roundToInt()
                                            layoutState.value = DisplayArrangementPolicy.moveTo(
                                                displays = layoutState.value,
                                                displayId = display.displayId,
                                                x = proposedX,
                                                y = proposedY,
                                            )
                                        }
                                    }
                                }
                                .padding(4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                OpalText(
                                    text = "$tileNumber",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) accent else OpalPalette.TextPrimary,
                                    maxLines = 1,
                                )
                                OpalText(
                                    text = if (display.displayId == 0) {
                                        stringResource(R.string.display_arrange_primary_tag)
                                    } else {
                                        stringResource(R.string.display_arrange_external_tag)
                                    },
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) accent else OpalPalette.TextSecondary,
                                    maxLines = 1,
                                )
                                OpalText(
                                    text = "${display.widthPx}×${display.heightPx}",
                                    fontSize = 8.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = OpalPalette.TextMuted,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        if (displays.size > 1) {
            val selectedDisplay = displays.firstOrNull { it.displayId == selectedId } ?: displays.first()
            val selectedIndex = displays.indexOfFirst { it.displayId == selectedDisplay.displayId } + 1
            OpalText(
                text = stringResource(
                    R.string.display_arrange_drag_hint,
                    selectedIndex,
                    if (selectedDisplay.displayId == 0) {
                        stringResource(R.string.display_arrange_primary_tag)
                    } else {
                        stringResource(R.string.display_arrange_external_tag)
                    },
                ),
                fontSize = 11.5.sp,
                color = OpalPalette.TextSecondary,
            )
            Spacer(Modifier.height(8.dp))
            OpalSegmentedRow(
                options = listOf(
                    stringResource(R.string.display_arrange_dir_left),
                    stringResource(R.string.display_arrange_dir_right),
                    stringResource(R.string.display_arrange_dir_above),
                    stringResource(R.string.display_arrange_dir_below),
                ),
                selectedIndex = ConsoleDirectionOptions.indexOf(direction).coerceAtLeast(0),
                onSelect = { index ->
                    placeSelectedRelative(ConsoleDirectionOptions[index], alignment)
                },
            )
            Spacer(Modifier.height(6.dp))
            OpalSegmentedRow(
                options = listOf(
                    stringResource(R.string.display_arrange_align_start),
                    stringResource(R.string.display_arrange_align_center),
                    stringResource(R.string.display_arrange_align_end),
                ),
                selectedIndex = ConsoleAlignmentOptions.indexOf(alignment).coerceAtLeast(0),
                onSelect = { index ->
                    placeSelectedRelative(direction, ConsoleAlignmentOptions[index])
                },
            )
            Spacer(Modifier.height(10.dp))
            OpalSwitchRow(
                title = stringResource(R.string.display_arrange_auto_cross_title),
                subtitle = stringResource(R.string.display_arrange_auto_cross_sub),
                checked = autoEdge,
                onCheckedChange = { enableAuto ->
                    val activeExtId = resolveActiveExternalDisplayId(extDisplay)
                    val targetIdx = if (enableAuto) 2 else if (mouseTarget == AppPrefs.MOUSE_TARGET_EXTERNAL) 1 else 0
                    applyMouseTargetSelection(
                        ctx = ctx,
                        clickedIndex = targetIdx,
                        activeExternalDisplayId = activeExtId,
                        currentManualMode = mouseTarget,
                    )
                },
            )
        } else {
            OpalText(
                text = stringResource(R.string.display_arrange_single_hint),
                fontSize = 11.5.sp,
                color = OpalPalette.TextMuted,
                lineHeight = 16.sp,
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OpalButton(
                label = stringResource(
                    if (scanningExternal) R.string.display_wake_ext_scanning_btn else R.string.display_wake_ext_btn,
                ),
                compact = true,
                filled = displays.size <= 1,
                enabled = !scanningExternal,
                accent = OpalPalette.AccentBlue,
                onClick = { triggerDetectAndWakeExternal() },
                modifier = Modifier.weight(1f),
            )
            if (displays.size > 1) {
                OpalButton(
                    label = stringResource(R.string.display_arrange_reset_btn),
                    compact = true,
                    filled = false,
                    accent = OpalPalette.AccentAmber,
                    onClick = {
                        frozenTransform.value = null
                        AppPrefs.setDisplayArrangement(ctx, emptyList())
                        Toast.makeText(ctx, ctx.getString(R.string.display_arrange_reset_toast), Toast.LENGTH_SHORT).show()
                    },
                )
            }
        }
    }
}
