package io.github.lengsukq.opaldesk.compositor

import android.content.Context
import android.view.ViewTreeObserver
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isForwardPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.lengsukq.opaldesk.BridgeService
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.external.WorkspaceEdgeHintPolicy
import io.github.lengsukq.opaldesk.external.WorkspaceEdgeSide
import io.github.lengsukq.opaldesk.external.WorkspaceEdgeTarget
import io.github.lengsukq.opaldesk.external.ExternalInputRescue
import io.github.lengsukq.opaldesk.external.applyMouseTargetSelection
import io.github.lengsukq.opaldesk.external.rememberDisplayArrangementLayout
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import io.github.lengsukq.opaldesk.ui.OpalButton
import io.github.lengsukq.opaldesk.ui.OpalPalette
import io.github.lengsukq.opaldesk.ui.OpalText
import io.github.lengsukq.opaldesk.ui.liquidGlassSurface
import io.github.lengsukq.opaldesk.ui.resolveActiveExternalDisplayId
import kotlin.math.roundToInt

// The badge sits EdgeHintBadgeInset inside the edge; that MUST stay smaller than the band so moving
// from the edge onto the badge starts while the joined edge is still detected (otherwise the badge
// would vanish before the hover hand-off and its manual switch could never be clicked).
private val EdgeHintBand = 18.dp
private val EdgeHintBadgeInset = 10.dp
private val EdgeHintLineThickness = 3.dp

private fun sameHintDisplayTarget(a: WorkspaceEdgeTarget?, b: WorkspaceEdgeTarget?): Boolean {
    if (a === b) return true
    if (a == null || b == null) return false
    return a.edge == b.edge &&
        a.targetDisplayId == b.targetDisplayId &&
        a.targetEntryEdge == b.targetEntryEdge &&
        a.joinStartFraction == b.joinStartFraction &&
        a.joinEndFraction == b.joinEndFraction
}

/**
 * Result of [rememberWorkspaceEdgeHint]: the pointer-observation [modifier] for the workspace root,
 * the joined edge that should be shown, and the hover hook the badge uses so the hint does not
 * disappear while the user moves onto its own controls.
 */
internal class WorkspaceEdgeHintState(
    val target: WorkspaceEdgeTarget?,
    val modifier: Modifier,
    val onBadgeHoverChanged: (Boolean) -> Unit,
) {
    companion object {
        val Disabled = WorkspaceEdgeHintState(null, Modifier, {})
    }
}

/**
 * Opt-in workspace boundary hint (prototype) for **physical mouse edge crossing**.
 *
 * This observes ordinary foreground Compose pointer events inside OpalDesk's own fullscreen
 * workspace and compares the pointer position with the **saved arrangement**. It only reports the
 * target display and entry edge — it performs no input capture, injection, routing, rebinding or
 * display-topology change. Switching the physical mouse target remains the existing, explicitly
 * user-triggered action exposed by [WorkspaceEdgeHintBadge].
 *
 * The feature is off by default ([AppPrefs.workspaceEdgeHintEnabledFlow]); disabling it removes the
 * pointer modifier entirely. Moving the pointer away from the edge, leaving the window, losing
 * window focus, pressing/dragging with an out-of-window sample (never clamped to the edge), a
 * hotplug, or a saved-arrangement change all reset the hint.
 *
 * The 18 dp window band is converted into the active display's saved pixel space per axis
 * ([WorkspaceEdgeHintPolicy.displayBandPx]), so density/UI scaling cannot silently shrink or grow
 * the effective edge band. The badge sits closer to the edge than the band, which lets the pointer
 * hand off onto the badge before the joined edge is lost.
 */
@Composable
internal fun rememberWorkspaceEdgeHint(activeDisplayId: Int): WorkspaceEdgeHintState {
    val enabled by AppPrefs.workspaceEdgeHintEnabledFlow.collectAsState()
    val autoEdge by AppPrefs.mouseAutoEdgeFlow.collectAsState()
    val rescue by ExternalInputRescue.session.collectAsState()
    val rescueActive = rescue?.displayId?.let(ExternalInputRescue::owns) == true
    // Automatic edge switching replaces this opt-in hint; the hint must also not interrupt a
    // temporary input-rescue session.
    if (!enabled || autoEdge || rescueActive) return WorkspaceEdgeHintState.Disabled

    val layout = rememberDisplayArrangementLayout()
    val density = LocalDensity.current
    val bandPx = with(density) { EdgeHintBand.toPx() }
        .roundToInt()
        .coerceIn(WorkspaceEdgeHintPolicy.MIN_BAND_PX, WorkspaceEdgeHintPolicy.MAX_BAND_PX)

    var edgeTarget by remember { mutableStateOf<WorkspaceEdgeTarget?>(null) }
    var retainedTarget by remember { mutableStateOf<WorkspaceEdgeTarget?>(null) }
    var badgeHovered by remember { mutableStateOf(false) }

    // A hotplug/rearrangement replaces the layout; a sample that was valid for the old topology must
    // never survive it, otherwise the badge would point at a display that is no longer there.
    LaunchedEffect(layout, activeDisplayId) {
        edgeTarget = null
        retainedTarget = null
        badgeHovered = false
    }

    // Window focus loss / activity pause: no pointer event arrives afterwards, so waiting for a
    // move would leave a stale badge on screen. The Android window-focus listener also catches
    // another window (notification shade, dialog) taking focus; the view-tree lifecycle observer
    // catches pause/stop, and dispose covers composable/activity teardown.
    val view = LocalView.current
    val lifecycleOwner = view.findViewTreeLifecycleOwner()
    DisposableEffect(view, lifecycleOwner) {
        val observer = view.viewTreeObserver
        val listener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (!hasFocus) {
                edgeTarget = null
                badgeHovered = false
            }
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                edgeTarget = null
                badgeHovered = false
            }
        }
        observer.addOnWindowFocusChangeListener(listener)
        lifecycleOwner?.lifecycle?.addObserver(lifecycleObserver)
        onDispose {
            runCatching { observer.removeOnWindowFocusChangeListener(listener) }
            lifecycleOwner?.lifecycle?.removeObserver(lifecycleObserver)
            edgeTarget = null
            badgeHovered = false
        }
    }

    // Keep the last joined edge while the pointer is over the badge itself: the badge sits just
    // inside the edge band, and its buttons must stay clickable after the pointer leaves the band.
    LaunchedEffect(edgeTarget) {
        if (edgeTarget != null) retainedTarget = edgeTarget
    }
    val target = WorkspaceEdgeHintPolicy.visibleTarget(edgeTarget, retainedTarget, badgeHovered)

    val modifier = Modifier.pointerInput(enabled, layout, activeDisplayId, bandPx) {
        val active = layout.firstOrNull { it.displayId == activeDisplayId }
        awaitPointerEventScope {
            while (true) {
                // Initial pass: observe without consuming, so window/taskbar/dock input is untouched.
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Exit) {
                    if (edgeTarget != null) edgeTarget = null
                    badgeHovered = false
                    continue
                }
                // A press/drag (out-of-bounds pointer capture) is a leave; never clamp it to an edge.
                // badgeHovered is deliberately left alone so a press on the badge's own button does
                // not tear the badge down before the click completes.
                val pressed = event.buttons.isPrimaryPressed ||
                    event.buttons.isSecondaryPressed ||
                    event.buttons.isTertiaryPressed ||
                    event.buttons.isBackPressed ||
                    event.buttons.isForwardPressed
                if (event.type == PointerEventType.Press ||
                    event.type == PointerEventType.Release ||
                    pressed
                ) {
                    if (edgeTarget != null) edgeTarget = null
                    continue
                }
                if (event.type != PointerEventType.Enter && event.type != PointerEventType.Move) continue
                val change = event.changes.firstOrNull { it.type == PointerType.Mouse } ?: continue
                if (active == null || size.width <= 0 || size.height <= 0) continue
                val position = change.position
                if (position.x < 0f || position.y < 0f ||
                    position.x >= size.width || position.y >= size.height
                ) {
                    if (edgeTarget != null) edgeTarget = null
                    continue
                }
                val desktop = WorkspaceEdgeHintPolicy.pointerToDesktop(
                    active = active,
                    xFraction = position.x / size.width.toFloat(),
                    yFraction = position.y / size.height.toFloat(),
                )
                val nextTarget = if (desktop == null) {
                    null
                } else {
                    val bandXPx = WorkspaceEdgeHintPolicy.displayBandPx(bandPx, size.width, active.widthPx)
                    val bandYPx = WorkspaceEdgeHintPolicy.displayBandPx(bandPx, size.height, active.heightPx)
                    WorkspaceEdgeHintPolicy.findTarget(
                        layout = layout,
                        activeDisplayId = activeDisplayId,
                        pointerX = desktop.first,
                        pointerY = desktop.second,
                        bandXPx = bandXPx,
                        bandYPx = bandYPx,
                    )
                }
                // Only mutate Compose state when the displayed target actually changes, preventing
                // full-workspace recomposition on every hover pixel.
                if (!sameHintDisplayTarget(edgeTarget, nextTarget)) {
                    edgeTarget = nextTarget
                }
            }
        }
    }
    return WorkspaceEdgeHintState(target, modifier) { hovered -> badgeHovered = hovered }
}

/**
 * Small foreground badge showing the joined edge and its target, plus the existing **manual** mouse
 * target switch. The manual switch reuses exactly the call the console's pointer card already makes
 * and only ever runs from an explicit click; nothing here reacts to pointer movement.
 */
@Composable
internal fun BoxScope.WorkspaceEdgeHintBadge(
    target: WorkspaceEdgeTarget,
    canvasW: Int,
    canvasH: Int,
    onHoverChanged: (Boolean) -> Unit,
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val isZh = remember(ctx) {
        runCatching {
            ctx.resources.configuration.locales[0].language == "zh"
        }.getOrDefault(false)
    }
    val extDisplay by BridgeService.externalDisplayFlow.collectAsState()

    val label = target.targetLabel.ifBlank { "Display ${target.targetDisplayId}" }
    val title = if (isZh) {
        "相邻屏：$label · 进入其${target.targetEntryEdge.zhName()}"
    } else {
        "Adjacent: $label · enters at ${target.targetEntryEdge.enName()}"
    }
    val note = if (isZh) {
        "提示不会自动切换；如需免点击穿越，请在鼠标目标中选“自动切换”"
    } else {
        "This hint never switches by itself; pick “Auto switch” as the mouse target for click-free crossing"
    }
    val lineThicknessPx = with(density) { EdgeHintLineThickness.roundToPx() }
    val insetPx = with(density) { EdgeHintBadgeInset.roundToPx() }
    val maxBadgeHalfW = with(density) { 160.dp.roundToPx() }
    val maxBadgeHalfH = with(density) { 72.dp.roundToPx() }
    val anchorFraction = ((target.joinStartFraction + target.joinEndFraction) / 2f).coerceIn(0f, 1f)
    val pillOffset = when (target.edge) {
        WorkspaceEdgeSide.LEFT, WorkspaceEdgeSide.RIGHT -> {
            val maxShiftY = ((canvasH - insetPx * 2) / 2 - maxBadgeHalfH).coerceAtLeast(0)
            val rawY = (anchorFraction * canvasH - canvasH / 2f).roundToInt()
            IntOffset(0, rawY.coerceIn(-maxShiftY, maxShiftY))
        }
        WorkspaceEdgeSide.TOP, WorkspaceEdgeSide.BOTTOM -> {
            val maxShiftX = ((canvasW - insetPx * 2) / 2 - maxBadgeHalfW).coerceAtLeast(0)
            val rawX = (anchorFraction * canvasW - canvasW / 2f).roundToInt()
            IntOffset(rawX.coerceIn(-maxShiftX, maxShiftX), 0)
        }
    }
    val pillAlignment = when (target.edge) {
        WorkspaceEdgeSide.LEFT -> Alignment.CenterStart
        WorkspaceEdgeSide.RIGHT -> Alignment.CenterEnd
        WorkspaceEdgeSide.TOP -> Alignment.TopCenter
        WorkspaceEdgeSide.BOTTOM -> Alignment.BottomCenter
    }

    Box(modifier = Modifier.fillMaxSize().zIndex(10_006f)) {
        // Accent line only across the joined span; the rest of the edge has no neighbour.
        if (target.edge == WorkspaceEdgeSide.LEFT || target.edge == WorkspaceEdgeSide.RIGHT) {
            val spanFraction = (target.joinEndFraction - target.joinStartFraction).coerceAtLeast(0f)
            val spanHeight = (spanFraction * canvasH).roundToInt().coerceAtLeast(lineThicknessPx)
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = if (target.edge == WorkspaceEdgeSide.LEFT) 0 else canvasW - lineThicknessPx,
                            y = (target.joinStartFraction * canvasH).roundToInt(),
                        )
                    }
                    .width(EdgeHintLineThickness)
                    .height(with(density) { spanHeight.toDp() })
                    .background(OpalPalette.AccentBlue.copy(alpha = 0.9f)),
            )
        } else {
            val spanFraction = (target.joinEndFraction - target.joinStartFraction).coerceAtLeast(0f)
            val spanWidth = (spanFraction * canvasW).roundToInt().coerceAtLeast(lineThicknessPx)
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (target.joinStartFraction * canvasW).roundToInt(),
                            y = if (target.edge == WorkspaceEdgeSide.TOP) 0 else canvasH - lineThicknessPx,
                        )
                    }
                    .width(with(density) { spanWidth.toDp() })
                    .height(EdgeHintLineThickness)
                    .background(OpalPalette.AccentBlue.copy(alpha = 0.9f)),
            )
        }

        Box(modifier = Modifier.fillMaxSize().padding(EdgeHintBadgeInset)) {
            Column(
                modifier = Modifier
                    .align(pillAlignment)
                    .offset { pillOffset }
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                // Initial pass and no consumption: only observe hover for retention.
                                when (awaitPointerEvent(PointerEventPass.Initial).type) {
                                    PointerEventType.Enter -> onHoverChanged(true)
                                    PointerEventType.Exit -> onHoverChanged(false)
                                    else -> Unit
                                }
                            }
                        }
                    }
                    .widthIn(max = 320.dp)
                    .liquidGlassSurface(
                        shape = RoundedCornerShape(14.dp),
                        fill = OpalPalette.LiquidPopoverFill,
                        rim = OpalPalette.LiquidGlassRim,
                        elevation = 16.dp,
                    )
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                OpalText(
                    text = if (isZh) {
                        "工作区边缘提示 · ${target.edge.zhName()}"
                    } else {
                        "Workspace edge hint · ${target.edge.enName()}"
                    },
                    fontSize = 10.sp,
                    color = OpalPalette.TextMuted,
                    maxLines = 1,
                )
                OpalText(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = OpalPalette.TextPrimary,
                    maxLines = 2,
                )
                OpalText(
                    text = note,
                    fontSize = 10.sp,
                    color = OpalPalette.TextSecondary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OpalButton(
                        label = if (isZh) "手动切换" else "Manual switch",
                        compact = true,
                        accent = OpalPalette.AccentBlue,
                        onClick = {
                            // The only routing call in this feature: the same existing, user-initiated
                            // manual switch the console's pointer card exposes. Never called from a
                            // pointer event.
                            switchMouseTargetManually(
                                ctx = ctx,
                                target = target,
                                activeExternalDisplayId = resolveActiveExternalDisplayId(extDisplay),
                            )
                        },
                    )
                    OpalButton(
                        label = if (isZh) "关闭提示" else "Turn off",
                        compact = true,
                        filled = false,
                        accent = OpalPalette.TextMuted,
                        onClick = { AppPrefs.setWorkspaceEdgeHintEnabled(ctx, false) },
                    )
                }
            }
        }
    }
}

private fun switchMouseTargetManually(
    ctx: Context,
    target: WorkspaceEdgeTarget,
    activeExternalDisplayId: Int,
) {
    val local = !target.isExternalTarget
    val option = if (local) AppPrefs.MOUSE_TARGET_LOCAL else AppPrefs.MOUSE_TARGET_EXTERNAL
    val externalDisplayId = if (local) activeExternalDisplayId else target.targetDisplayId
    applyMouseTargetSelection(
        ctx = ctx,
        clickedIndex = option,
        activeExternalDisplayId = externalDisplayId,
        currentManualMode = AppPrefs.getMouseTarget(ctx),
    ) { bound ->
        val message = when {
            local -> ctx.getString(R.string.display_mouse_toast_local)
            bound > 0 -> ctx.getString(R.string.display_mouse_toast_ext_bound)
            else -> ctx.getString(R.string.display_mouse_toast_ext_pending)
        }
        Toast.makeText(ctx.applicationContext, message, Toast.LENGTH_SHORT).show()
    }
}

private fun WorkspaceEdgeSide.zhName(): String = when (this) {
    WorkspaceEdgeSide.LEFT -> "左边缘"
    WorkspaceEdgeSide.TOP -> "上边缘"
    WorkspaceEdgeSide.RIGHT -> "右边缘"
    WorkspaceEdgeSide.BOTTOM -> "下边缘"
}

private fun WorkspaceEdgeSide.enName(): String = when (this) {
    WorkspaceEdgeSide.LEFT -> "left edge"
    WorkspaceEdgeSide.TOP -> "top edge"
    WorkspaceEdgeSide.RIGHT -> "right edge"
    WorkspaceEdgeSide.BOTTOM -> "bottom edge"
}
