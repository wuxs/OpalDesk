package io.github.lengsukq.opaldesk.external

import android.annotation.SuppressLint
import android.content.Context
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.ui.ChromeGlyph
import io.github.lengsukq.opaldesk.ui.OpalGlyphIcon
import io.github.lengsukq.opaldesk.ui.OpalPalette
import io.github.lengsukq.opaldesk.ui.OpalText
import io.github.lengsukq.opaldesk.ui.liquidGlassSurface
import kotlin.math.hypot

@Composable
internal fun TrackpadControlDeck(
    leftButtonHeld: Boolean,
    rightButtonHeld: Boolean,
    dragLockToggled: Boolean,
    hostScreenOff: Boolean,
    onLeftPressChange: (Boolean) -> Unit,
    onRightPressChange: (Boolean) -> Unit,
    onRightClick: () -> Unit,
    onToggleDragLock: () -> Unit,
    onShowDesktop: () -> Unit,
    onToggleHostScreenPower: () -> Unit,
    secondaryLabel: String = stringResource(R.string.trackpad_right_back),
    compactLayout: Boolean? = null,
    onLeftCancel: () -> Unit = { onLeftPressChange(false) },
) {
    val isDark = OpalPalette.isDark
    val curOnLeftPress by rememberUpdatedState(onLeftPressChange)
    val curOnRightPress by rememberUpdatedState(onRightPressChange)
    val curOnRightClick by rememberUpdatedState(onRightClick)
    val curOnLeftCancel by rememberUpdatedState(onLeftCancel)

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val compact = compactLayout ?: (maxWidth < 560.dp)
        if (compact) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .liquidGlassSurface(
                            shape = RoundedCornerShape(16.dp),
                            fill = OpalPalette.LiquidDockFill,
                            rim = OpalPalette.LiquidGlassRim,
                            elevation = 8.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TrackpadPrimaryHalf(
                        held = leftButtonHeld,
                        label = stringResource(if (leftButtonHeld) R.string.trackpad_left_dragging else R.string.trackpad_left_drag_hint),
                        onPressChange = { curOnLeftPress(it) },
                        onCancel = { curOnLeftCancel() },
                        modifier = Modifier.weight(1f),
                    )
                    TrackpadDockDivider()
                    TrackpadSecondaryHalf(
                        held = rightButtonHeld,
                        label = secondaryLabel,
                        onPressChange = { curOnRightPress(it) },
                        onTrigger = { curOnRightClick() },
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .liquidGlassSurface(
                            shape = RoundedCornerShape(14.dp),
                            fill = OpalPalette.LiquidDockFill,
                            rim = OpalPalette.LiquidGlassRim,
                            elevation = 6.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TrackpadUtilitySegment(
                        glyph = ChromeGlyph.LOCK,
                        label = stringResource(if (dragLockToggled) R.string.trackpad_drag_locked else R.string.trackpad_drag_lock),
                        active = dragLockToggled,
                        activeAccent = OpalPalette.AccentAmber,
                        idleIconTint = OpalPalette.TextSecondary,
                        isDark = isDark,
                        onClick = onToggleDragLock,
                        modifier = Modifier.weight(1f),
                    )
                    TrackpadDockDivider()
                    TrackpadUtilitySegment(
                        glyph = ChromeGlyph.EXPOSE,
                        label = stringResource(R.string.dash_hero_show_desktop),
                        active = false,
                        activeAccent = OpalPalette.AccentBlue,
                        idleIconTint = OpalPalette.TextSecondary,
                        isDark = isDark,
                        onClick = onShowDesktop,
                        modifier = Modifier.weight(1f),
                    )
                    TrackpadDockDivider()
                    TrackpadUtilitySegment(
                        glyph = ChromeGlyph.SCREEN_OFF,
                        label = stringResource(if (hostScreenOff) R.string.dash_hero_wake_screen else R.string.trackpad_screen_off_btn),
                        active = hostScreenOff,
                        activeAccent = OpalPalette.AccentEmerald,
                        idleIconTint = OpalPalette.AccentEmerald,
                        isDark = isDark,
                        onClick = onToggleHostScreenPower,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .liquidGlassSurface(
                        shape = RoundedCornerShape(16.dp),
                        fill = OpalPalette.LiquidDockFill,
                        rim = OpalPalette.LiquidGlassRim,
                        elevation = 8.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TrackpadPrimaryHalf(
                    held = leftButtonHeld,
                    label = stringResource(if (leftButtonHeld) R.string.trackpad_left_held else R.string.trackpad_left_short),
                    onPressChange = { curOnLeftPress(it) },
                    onCancel = { curOnLeftCancel() },
                    modifier = Modifier.weight(1.2f),
                )
                TrackpadDockDivider()
                TrackpadSecondaryHalf(
                    held = rightButtonHeld,
                    label = secondaryLabel,
                    onPressChange = { curOnRightPress(it) },
                    onTrigger = { curOnRightClick() },
                    modifier = Modifier.weight(1.0f),
                )
                TrackpadDockDivider()
                TrackpadUtilitySegment(
                    glyph = ChromeGlyph.LOCK,
                    label = stringResource(if (dragLockToggled) R.string.trackpad_drag_locked else R.string.trackpad_drag_lock),
                    active = dragLockToggled,
                    activeAccent = OpalPalette.AccentAmber,
                    idleIconTint = OpalPalette.TextSecondary,
                    isDark = isDark,
                    onClick = onToggleDragLock,
                    modifier = Modifier.weight(0.95f),
                )
                TrackpadDockDivider()
                TrackpadUtilitySegment(
                    glyph = ChromeGlyph.EXPOSE,
                    label = stringResource(R.string.dash_hero_show_desktop),
                    active = false,
                    activeAccent = OpalPalette.AccentBlue,
                    idleIconTint = OpalPalette.TextSecondary,
                    isDark = isDark,
                    onClick = onShowDesktop,
                    modifier = Modifier.weight(0.9f),
                )
                TrackpadDockDivider()
                TrackpadUtilitySegment(
                    glyph = ChromeGlyph.SCREEN_OFF,
                    label = stringResource(if (hostScreenOff) R.string.dash_hero_wake_screen else R.string.trackpad_screen_off_btn),
                    active = hostScreenOff,
                    activeAccent = OpalPalette.AccentEmerald,
                    idleIconTint = OpalPalette.AccentEmerald,
                    isDark = isDark,
                    onClick = onToggleHostScreenPower,
                    modifier = Modifier.weight(0.95f),
                )
            }
        }
    }
}

@Composable
private fun TrackpadPrimaryHalf(
    held: Boolean,
    label: String,
    onPressChange: (Boolean) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val curPress by rememberUpdatedState(onPressChange)
    val curCancel by rememberUpdatedState(onCancel)
    val bgBrush = if (held) {
        Brush.verticalGradient(listOf(OpalPalette.AccentBlue, OpalPalette.AccentBlue.copy(alpha = 0.88f)))
    } else {
        Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
    }
    Box(
        modifier = modifier
            .fillMaxHeight()
            .background(bgBrush)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    curPress(true)
                    var completed = false
                    try {
                        completed = waitForUpOrCancellation() != null
                    } finally {
                        if (completed) curPress(false) else curCancel()
                    }
                }
            }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        OpalText(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (held) Color.White else OpalPalette.TextPrimary,
            maxLines = 1,
        )
    }
}

@Composable
private fun TrackpadSecondaryHalf(
    held: Boolean,
    label: String,
    onPressChange: (Boolean) -> Unit,
    onTrigger: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val curPress by rememberUpdatedState(onPressChange)
    val curTrigger by rememberUpdatedState(onTrigger)
    Box(
        modifier = modifier
            .fillMaxHeight()
            .background(if (held) OpalPalette.ChipActiveFill else Color.Transparent)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    curPress(true)
                    val up = try {
                        waitForUpOrCancellation()
                    } finally {
                        curPress(false)
                    }
                    if (up != null) {
                        curTrigger()
                    }
                }
            }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        OpalText(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = OpalPalette.TextPrimary,
            maxLines = 1,
        )
    }
}

@Composable
private fun TrackpadUtilitySegment(
    glyph: ChromeGlyph,
    label: String,
    active: Boolean,
    activeAccent: Color,
    idleIconTint: Color,
    isDark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (active) activeAccent.copy(alpha = if (isDark) 0.22f else 0.14f) else Color.Transparent
    val textColor = if (active) activeAccent else OpalPalette.TextPrimary
    val iconTint = if (active) activeAccent else idleIconTint
    Row(
        modifier = modifier
            .fillMaxHeight()
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OpalGlyphIcon(glyph = glyph, tint = iconTint, size = 14.dp)
        Spacer(Modifier.width(5.5.dp))
        OpalText(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            color = textColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun TrackpadDockDivider() {
    Box(
        modifier = Modifier
            .width(0.8.dp)
            .fillMaxHeight()
            .padding(vertical = 10.dp)
            .background(OpalPalette.DividerColor),
    )
}

@SuppressLint("ClickableViewAccessibility")
@Composable
internal fun TrackpadTouchSurface(
    sensitivity: Float,
    onMoveCursor: (Float, Float) -> Unit,
    onSetPrimaryButton: (Boolean) -> Unit,
    onTapPrimary: () -> Unit,
    onScroll: (Float, Float) -> Unit,
    onSecondaryAction: () -> Unit,
    modifier: Modifier = Modifier,
    edgeScrollEnabled: Boolean = false,
    longPressDragEnabled: Boolean = false,
    touchSwipeEnabled: Boolean = false,
    onBeginSwipe: () -> Boolean = { false },
    onSwipeMove: (Float, Float) -> Unit = { _, _ -> },
    onEndSwipe: (Boolean) -> Unit = {},
    onMousePrimaryChanged: (Boolean) -> Unit = onSetPrimaryButton,
    onCancelSurfacePrimary: () -> Unit = { onSetPrimaryButton(false) },
    onCancelMousePrimary: () -> Unit = { onMousePrimaryChanged(false) },
) {
    val curSens by rememberUpdatedState(sensitivity)
    val curMove by rememberUpdatedState(onMoveCursor)
    val curPrimary by rememberUpdatedState(onSetPrimaryButton)
    val curTap by rememberUpdatedState(onTapPrimary)
    val curScroll by rememberUpdatedState(onScroll)
    val curSecondary by rememberUpdatedState(onSecondaryAction)
    val curEdgeScroll by rememberUpdatedState(edgeScrollEnabled)
    val curLongDrag by rememberUpdatedState(longPressDragEnabled)
    val curTouchSwipe by rememberUpdatedState(touchSwipeEnabled)
    val curBeginSwipe by rememberUpdatedState(onBeginSwipe)
    val curSwipeMove by rememberUpdatedState(onSwipeMove)
    val curEndSwipe by rememberUpdatedState(onEndSwipe)
    val curMousePrimary by rememberUpdatedState(onMousePrimaryChanged)
    val curCancelSurface by rememberUpdatedState(onCancelSurfacePrimary)
    val curCancelMouse by rememberUpdatedState(onCancelMousePrimary)

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            PrecisionTrackpadView(
                ctx = ctx,
                getSensitivity = { curSens },
                onMove = { dx, dy -> curMove(dx, dy) },
                onPrimaryChanged = { down -> curPrimary(down) },
                onTap = { curTap() },
                onScroll = { hx, vy -> curScroll(hx, vy) },
                onSecondary = { curSecondary() },
                edgeScrollEnabled = { curEdgeScroll },
                longPressDragEnabled = { curLongDrag },
                touchSwipeEnabled = { curTouchSwipe },
                onBeginSwipe = { curBeginSwipe() },
                onSwipeMove = { dx, dy -> curSwipeMove(dx, dy) },
                onEndSwipe = { cancelled -> curEndSwipe(cancelled) },
                onMousePrimaryChanged = { down -> curMousePrimary(down) },
                onCancelSurfacePrimary = { curCancelSurface() },
                onCancelMousePrimary = { curCancelMouse() },
            )
        },
    )
}

@SuppressLint("ViewConstructor")
private class PrecisionTrackpadView(
    ctx: Context,
    private val getSensitivity: () -> Float,
    private val onMove: (Float, Float) -> Unit,
    private val onPrimaryChanged: (Boolean) -> Unit,
    private val onTap: () -> Unit,
    private val onScroll: (Float, Float) -> Unit,
    private val onSecondary: () -> Unit,
    private val edgeScrollEnabled: () -> Boolean,
    private val longPressDragEnabled: () -> Boolean,
    private val touchSwipeEnabled: () -> Boolean,
    private val onBeginSwipe: () -> Boolean,
    private val onSwipeMove: (Float, Float) -> Unit,
    private val onEndSwipe: (Boolean) -> Unit,
    private val onMousePrimaryChanged: (Boolean) -> Unit,
    private val onCancelSurfacePrimary: () -> Unit,
    private val onCancelMousePrimary: () -> Unit,
) : View(ctx) {

    private var downTimeMs = 0L
    private var lastTapUpMs = 0L
    private var maxPointers = 0
    private var totalDistance = 0f
    private var startX = 0f
    private var startY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var lastHoverX = Float.NaN
    private var lastHoverY = Float.NaN
    private var dragLockActive = false
    private var secondTap = false
    private var edgeGesture = false
    private var scrolled = false
    private var gestureActive = false
    private var mousePrimaryHeld = false
    private var swipeMode = false
    private var swipeAttempted = false
    private var swiping = false
    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()
    private val tapTimeout = ViewConfiguration.getDoubleTapTimeout().toLong()
    private val holdDrag = Runnable {
        if (gestureActive && maxPointers == 1 && !edgeGesture && totalDistance <= slop &&
            (secondTap || longPressDragEnabled())) startDrag()
    }

    private fun startDrag() {
        if (!dragLockActive) {
            dragLockActive = true
            lastTapUpMs = 0L
            onPrimaryChanged(true)
        }
    }

    private fun finishGesture(cancelled: Boolean) {
        removeCallbacks(holdDrag)
        gestureActive = false
        if (dragLockActive) {
            dragLockActive = false
            if (cancelled) onCancelSurfacePrimary() else onPrimaryChanged(false)
        }
        if (cancelled) lastTapUpMs = 0L
        if (swiping) onEndSwipe(cancelled)
        swiping = false
        swipeAttempted = false
        swipeMode = false
        secondTap = false
        edgeGesture = false
        scrolled = false
        maxPointers = 0
    }

    override fun onDetachedFromWindow() {
        finishGesture(true)
        releaseMouse()
        super.onDetachedFromWindow()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) {
            finishGesture(true)
            releaseMouse()
        }
    }

    private fun releaseMouse() {
        if (mousePrimaryHeld) {
            mousePrimaryHeld = false
            onCancelMousePrimary()
        }
        lastHoverX = Float.NaN
        lastHoverY = Float.NaN
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val isMouse = (ev.source and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE
        if (isMouse) return handleMouseTouch(ev)

        val masked = ev.actionMasked
        val count = ev.pointerCount
        when (masked) {
            MotionEvent.ACTION_DOWN -> {
                if (gestureActive) finishGesture(true)
                val now = ev.eventTime
                downTimeMs = now
                gestureActive = true
                swipeMode = touchSwipeEnabled()
                maxPointers = 1
                totalDistance = 0f
                lastX = ev.x
                lastY = ev.y
                startX = ev.x
                startY = ev.y
                edgeGesture = TrackpadGesturePolicy.edgeScroll(ev.x, width, 40f * density, edgeScrollEnabled())
                secondTap = !edgeGesture && TrackpadGesturePolicy.isSecondTap(lastTapUpMs, now, tapTimeout)
                if (edgeGesture) lastTapUpMs = 0L
                if (secondTap || longPressDragEnabled()) postDelayed(holdDrag, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (!gestureActive) return true
                removeCallbacks(holdDrag)
                secondTap = false
                lastTapUpMs = 0L
                if (count > maxPointers) maxPointers = count
                if (count > 2 && swiping) {
                    onEndSwipe(true)
                    swiping = false
                }
                if (dragLockActive) {
                    dragLockActive = false
                    onPrimaryChanged(false)
                }
                lastX = avgX(ev)
                lastY = avgY(ev)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!gestureActive) return true
                val cx = if (count >= 2) avgX(ev) else ev.x
                val cy = if (count >= 2) avgY(ev) else ev.y
                val dx = cx - lastX
                val dy = cy - lastY
                lastX = cx
                lastY = cy
                // Stationary taps must tolerate small jitter even in the optional edge
                // scroll strip. Multi-finger gestures retain cumulative movement.
                totalDistance = if (maxPointers == 1) {
                    TrackpadGesturePolicy.peakDisplacement(totalDistance, startX, startY, cx, cy)
                } else totalDistance + hypot(dx, dy)
                if (totalDistance > slop) {
                    removeCallbacks(holdDrag)
                    if (secondTap && maxPointers == 1 && !edgeGesture) startDrag()
                }

                if (count >= 2 || edgeGesture) {
                    if (totalDistance > slop) {
                        scrolled = true
                        if (swipeMode && !edgeGesture) {
                            if (TrackpadGesturePolicy.shouldBeginTouchSwipe(swipeAttempted, count, maxPointers, edgeGesture)) {
                                swipeAttempted = true
                                swiping = onBeginSwipe()
                            }
                            if (swiping && count == 2) onSwipeMove(dx * getSensitivity(), dy * getSensitivity())
                        } else {
                            val scrollScale = (0.045f / density.coerceAtLeast(1f)) * getSensitivity()
                            onScroll(if (edgeGesture) 0f else -dx * scrollScale, dy * scrollScale)
                        }
                    }
                } else if (maxPointers >= 2) {
                    // The final finger of a two-finger gesture must not move the cursor.
                    return true
                } else if (secondTap && !dragLockActive) {
                    // Small jitter on the second tap is not a drag or cursor relocation.
                    return true
                } else {
                    val speed = hypot(dx, dy)
                    val accel = (1f + (speed / 28f).coerceAtMost(1.35f)) * getSensitivity()
                    onMove(dx * accel, dy * accel)
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (swiping && count <= 2) {
                    onEndSwipe(false)
                    swiping = false
                }
                lastX = avgX(ev, ev.actionIndex)
                lastY = avgY(ev, ev.actionIndex)
            }
            MotionEvent.ACTION_UP -> {
                if (!gestureActive) return true
                val elapsed = ev.eventTime - downTimeMs
                if (dragLockActive) {
                    lastTapUpMs = 0L
                } else if (TrackpadGesturePolicy.shouldClick(elapsed, totalDistance, tapTimeout, slop, scrolled)) {
                    if (maxPointers == 2) {
                        if (!edgeGesture) onSecondary()
                        lastTapUpMs = 0L
                    } else if (maxPointers == 1) {
                        onTap()
                        lastTapUpMs = if (secondTap || edgeGesture) 0L else ev.eventTime
                    }
                } else lastTapUpMs = 0L
                finishGesture(false)
            }
            MotionEvent.ACTION_CANCEL -> {
                finishGesture(true)
            }
        }
        return true
    }

    override fun onGenericMotionEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_HOVER_MOVE -> {
                if (!lastHoverX.isNaN() && !lastHoverY.isNaN()) {
                    onMove((ev.x - lastHoverX) * getSensitivity(), (ev.y - lastHoverY) * getSensitivity())
                }
                lastHoverX = ev.x
                lastHoverY = ev.y
                return true
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                lastHoverX = Float.NaN
                lastHoverY = Float.NaN
                return true
            }
            MotionEvent.ACTION_SCROLL -> {
                onScroll(ev.getAxisValue(MotionEvent.AXIS_HSCROLL), ev.getAxisValue(MotionEvent.AXIS_VSCROLL))
                return true
            }
        }
        return super.onGenericMotionEvent(ev)
    }

    private fun handleMouseTouch(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastHoverX = ev.x
                lastHoverY = ev.y
                if ((ev.buttonState and MotionEvent.BUTTON_SECONDARY) != 0) {
                    onSecondary()
                } else {
                    mousePrimaryHeld = true
                    onMousePrimaryChanged(true)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!lastHoverX.isNaN() && !lastHoverY.isNaN()) {
                    onMove((ev.x - lastHoverX) * getSensitivity(), (ev.y - lastHoverY) * getSensitivity())
                }
                lastHoverX = ev.x
                lastHoverY = ev.y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (mousePrimaryHeld) {
                    if (ev.actionMasked == MotionEvent.ACTION_CANCEL) onCancelMousePrimary() else onMousePrimaryChanged(false)
                }
                mousePrimaryHeld = false
                lastHoverX = ev.x
                lastHoverY = ev.y
            }
        }
        return true
    }

    private fun avgX(ev: MotionEvent, exclude: Int = -1): Float {
        var sum = 0f
        for (i in 0 until ev.pointerCount) if (i != exclude) sum += ev.getX(i)
        return sum / (ev.pointerCount - if (exclude >= 0) 1 else 0).coerceAtLeast(1)
    }

    private fun avgY(ev: MotionEvent, exclude: Int = -1): Float {
        var sum = 0f
        for (i in 0 until ev.pointerCount) if (i != exclude) sum += ev.getY(i)
        return sum / (ev.pointerCount - if (exclude >= 0) 1 else 0).coerceAtLeast(1)
    }
}
