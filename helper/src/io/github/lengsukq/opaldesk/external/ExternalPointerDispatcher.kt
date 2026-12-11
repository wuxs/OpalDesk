package io.github.lengsukq.opaldesk.external

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View
import android.widget.FrameLayout
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.ExternalDesktopActivity
import io.github.lengsukq.opaldesk.service.DisplayLaunchHelper

/**
 * Shared synthetic pointer/touch/scroll dispatcher for in-process external monitor Compose hosts
 * ([ExternalMonitorPresentation] and Direct Extended [ExternalDesktopActivity]).
 */
class ExternalPointerDispatcher(
    defaultWidthPx: Int,
    defaultHeightPx: Int,
    private val targetViewProvider: () -> View?,
    private val onCursorChanged: ((Float, Float) -> Unit)? = null,
) {
    private var fallbackWidthPx: Int = defaultWidthPx.coerceAtLeast(640)
    private var fallbackHeightPx: Int = defaultHeightPx.coerceAtLeast(480)

    val cursorPosState = mutableStateOf(
        Offset(fallbackWidthPx * 0.5f, fallbackHeightPx * 0.5f),
    )
    val showVirtualCursorState = mutableStateOf(false)

    private var primaryDownTimeMs: Long = 0L
    private var isPrimaryPressed: Boolean = false

    fun updateDefaultBounds(widthPx: Int, heightPx: Int) {
        if (widthPx >= 320 && heightPx >= 320) {
            if (widthPx != fallbackWidthPx || heightPx != fallbackHeightPx) cancelPrimaryGesture()
            fallbackWidthPx = widthPx
            fallbackHeightPx = heightPx
            val cur = cursorPosState.value
            val (cx, cy) = ExternalTrackpadPolicy.clampCursorPosition(
                x = cur.x,
                y = cur.y,
                widthPx = currentSurfaceWidthPx(),
                heightPx = currentSurfaceHeightPx(),
            )
            cursorPosState.value = Offset(cx, cy)
        }
    }

    fun currentSurfaceWidthPx(): Int =
        targetViewProvider()?.width?.takeIf { it > 0 } ?: fallbackWidthPx

    fun currentSurfaceHeightPx(): Int =
        targetViewProvider()?.height?.takeIf { it > 0 } ?: fallbackHeightPx

    fun hideCursor() {
        cancelPrimaryGesture()
        if (showVirtualCursorState.value) {
            showVirtualCursorState.value = false
        }
    }

    /** Update the software hotspot without emitting an additional synthetic event. */
    internal fun seedCursor(x: Float, y: Float) {
        val (nx, ny) = ExternalTrackpadPolicy.clampCursorPosition(x, y, currentSurfaceWidthPx(), currentSurfaceHeightPx())
        val next = Offset(nx, ny)
        if (next != cursorPosState.value) {
            cursorPosState.value = next
            onCursorChanged?.invoke(nx, ny)
        }
    }

    fun moveCursorBy(dxPx: Float, dyPx: Float) {
        if (!showVirtualCursorState.value) showVirtualCursorState.value = true
        val cur = cursorPosState.value
        val (nx, ny) = ExternalTrackpadPolicy.clampCursorPosition(
            x = cur.x + dxPx,
            y = cur.y + dyPx,
            widthPx = currentSurfaceWidthPx(),
            heightPx = currentSurfaceHeightPx(),
        )
        val next = Offset(nx, ny)
        cursorPosState.value = next
        onCursorChanged?.invoke(nx, ny)
        if (isPrimaryPressed) {
            dispatchPointerTouch(MotionEvent.ACTION_MOVE, nx, ny)
        } else {
            dispatchPointerHover(nx, ny)
        }
    }

    fun setPrimaryButton(pressed: Boolean) {
        if (!showVirtualCursorState.value && pressed) showVirtualCursorState.value = true
        val pos = cursorPosState.value
        if (pressed && !isPrimaryPressed) {
            isPrimaryPressed = true
            primaryDownTimeMs = SystemClock.uptimeMillis()
            dispatchPointerTouch(MotionEvent.ACTION_DOWN, pos.x, pos.y)
        } else if (!pressed && isPrimaryPressed) {
            isPrimaryPressed = false
            dispatchPointerTouch(MotionEvent.ACTION_UP, pos.x, pos.y)
        }
    }

    fun tapPrimary() {
        if (!showVirtualCursorState.value) showVirtualCursorState.value = true
        cancelPrimaryGesture()
        val pos = cursorPosState.value
        val now = SystemClock.uptimeMillis()
        isPrimaryPressed = false
        primaryDownTimeMs = now
        dispatchPointerTouch(MotionEvent.ACTION_DOWN, pos.x, pos.y, now)
        dispatchPointerTouch(MotionEvent.ACTION_UP, pos.x, pos.y, now + 18L)
        primaryDownTimeMs = 0L
    }

    /** Only the air mouse requests a real secondary click; legacy trackpad Back is untouched. */
    fun tapAirSecondary() {
        val target = targetViewProvider() ?: return
        if (isPrimaryPressed) return
        showVirtualCursorState.value = true
        val pos = cursorPosState.value
        val now = SystemClock.uptimeMillis()
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE })
        val coords = arrayOf(MotionEvent.PointerCoords().apply { x = pos.x; y = pos.y })
        AirMouseDispatchScope.run(secondary = true) {
            for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                coords[0].pressure = if (action == MotionEvent.ACTION_DOWN) 1f else 0f
                val event = MotionEvent.obtain(now, now, action, 1, props, coords, 0,
                    if (action == MotionEvent.ACTION_DOWN) MotionEvent.BUTTON_SECONDARY else 0,
                    1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
                try { target.dispatchTouchEvent(event) } finally { event.recycle() }
            }
        }
    }

    private fun cancelPrimaryGesture() {
        if (isPrimaryPressed) {
            isPrimaryPressed = false
            val pos = cursorPosState.value
            dispatchPointerTouch(MotionEvent.ACTION_CANCEL, pos.x, pos.y)
        }
        primaryDownTimeMs = 0L
    }

    fun scrollAtCursor(hScroll: Float, vScroll: Float) {
        val target = targetViewProvider() ?: return
        if (!showVirtualCursorState.value) showVirtualCursorState.value = true
        val pos = cursorPosState.value
        val now = SystemClock.uptimeMillis()
        val props = arrayOf(
            MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_MOUSE
            },
        )
        val coords = arrayOf(
            MotionEvent.PointerCoords().apply {
                x = pos.x
                y = pos.y
                setAxisValue(MotionEvent.AXIS_HSCROLL, hScroll)
                setAxisValue(MotionEvent.AXIS_VSCROLL, vScroll)
            },
        )
        val ev = MotionEvent.obtain(
            now, now, MotionEvent.ACTION_SCROLL, 1, props, coords,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0,
        )
        try {
            target.dispatchGenericMotionEvent(ev)
        } finally {
            ev.recycle()
        }
    }

    private fun dispatchPointerTouch(
        action: Int,
        x: Float,
        y: Float,
        eventTimeMs: Long = SystemClock.uptimeMillis(),
    ) {
        val target = targetViewProvider() ?: return
        val downTime = if (primaryDownTimeMs > 0L) primaryDownTimeMs else eventTimeMs
        val ev = MotionEvent.obtain(downTime, eventTimeMs, action, x, y, 0)
        ev.source = InputDevice.SOURCE_TOUCHSCREEN
        try {
            target.dispatchTouchEvent(ev)
        } finally {
            ev.recycle()
        }
    }

    private fun dispatchPointerHover(x: Float, y: Float) {
        val target = targetViewProvider() ?: return
        val now = SystemClock.uptimeMillis()
        val ev = MotionEvent.obtain(now, now, MotionEvent.ACTION_HOVER_MOVE, x, y, 0)
        ev.source = InputDevice.SOURCE_MOUSE
        try {
            target.dispatchGenericMotionEvent(ev)
        } finally {
            ev.recycle()
        }
    }
}


/**
 * Container detecting native hardware Bluetooth/USB mouse events (`deviceId > 0`) on an external
 * display so the synthetic trackpad cursor hides immediately with zero double-cursor artifacts,
 * and suppressing Android's outer system pointer icon whenever OpalDesk's virtual trackpad cursor
 * or a remote PC cursor owns pointer rendering.
 */
class HardwareMouseDetectingFrameLayout(
    ctx: Context,
    private val shouldSuppressSystemPointerIcon: () -> Boolean = { false },
    private val onHardwareMouseSeen: () -> Unit,
) : FrameLayout(ctx) {
    private var precisionCapture: PrecisionMouseCapture? = null
    private var precisionTarget: View? = null
    private var pointerLayoutListener: View.OnLayoutChangeListener? = null
    private var navigationInput: ExternalNavigationInput? = null

    internal fun bindExternalNavigation(controller: ExternalNavigationController, enabled: () -> Boolean, content: () -> View?,
        edgeDp: () -> Int, fourEnabled: () -> Boolean) {
        navigationInput = ExternalNavigationInput(enabled, content, controller, edgeDp, fourEnabled)
    }

    internal fun bindPrecisionPointer(pointer: ExternalPointerDispatcher, target: () -> View?, allowed: () -> Boolean) {
        precisionCapture?.release()
        pointerLayoutListener?.let { precisionTarget?.removeOnLayoutChangeListener(it) }
        precisionCapture = PrecisionMouseCapture(this, pointer, target, allowed)
        precisionTarget = target()
        pointerLayoutListener = View.OnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (r - l != oldR - oldL || b - t != oldB - oldT) {
                precisionCapture?.release()
                val pos = pointer.cursorPosState.value
                pointer.seedCursor(pos.x, pos.y)
            }
        }.also { precisionTarget?.addOnLayoutChangeListener(it) }
    }

    internal fun refreshPrecisionPointer() = precisionCapture?.refresh()
    internal fun releasePrecisionPointer() = precisionCapture?.release()

    override fun dispatchCapturedPointerEvent(event: MotionEvent): Boolean =
        precisionCapture?.dispatch(event) == true || super.dispatchCapturedPointerEvent(event)

    override fun onPointerCaptureChange(hasCapture: Boolean) {
        super.onPointerCaptureChange(hasCapture)
        precisionCapture?.onCaptureChanged(hasCapture)
        syncSystemPointerIcon()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) {
            navigationInput?.cancel()
            invalidate()
            releasePrecisionPointer()
            // Never leave TYPE_NULL behind while another window owns input.
            pointerIcon = null
        } else {
            syncSystemPointerIcon()
        }
    }

    override fun onDetachedFromWindow() {
        navigationInput?.reset()
        releasePrecisionPointer()
        precisionCapture = null
        pointerLayoutListener?.let { precisionTarget?.removeOnLayoutChangeListener(it) }
        pointerLayoutListener = null
        precisionTarget = null
        pointerIcon = null
        super.onDetachedFromWindow()
    }

    private val nullPointerIcon: PointerIcon by lazy {
        PointerIcon.getSystemIcon(context, PointerIcon.TYPE_NULL)
    }

    fun syncSystemPointerIcon() {
        val targetIcon = if (shouldSuppressSystemPointerIcon()) nullPointerIcon else null
        if (pointerIcon != targetIcon) {
            pointerIcon = targetIcon
        }
    }

    override fun onResolvePointerIcon(event: MotionEvent, pointerIndex: Int): PointerIcon? {
        if (shouldSuppressSystemPointerIcon()) {
            return nullPointerIcon
        }
        return super.onResolvePointerIcon(event, pointerIndex)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (isHardwareMouseEvent(ev) && ev.actionMasked != MotionEvent.ACTION_HOVER_EXIT &&
            ev.actionMasked != MotionEvent.ACTION_CANCEL) {
            onHardwareMouseSeen()
            precisionCapture?.observeNative(ev)
            syncSystemPointerIcon()
        }
        if (super.dispatchGenericMotionEvent(ev)) return true
        return io.github.lengsukq.opaldesk.input.LocalInputBindingExecutor.dispatchDesktopFallbackMouseGenericMotion(ev)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!isHardwareMouseEvent(ev) && ev.actionMasked == MotionEvent.ACTION_DOWN) releasePrecisionPointer()
        if (navigationInput?.dispatch(this, ev) { event ->
            val cancelled = MotionEvent.obtain(event)
            try { cancelled.action = MotionEvent.ACTION_CANCEL; super.dispatchTouchEvent(cancelled) }
            finally { cancelled.recycle() }
        } == true) return true
        if (isHardwareMouseEvent(ev) && ev.actionMasked != MotionEvent.ACTION_CANCEL) {
            onHardwareMouseSeen()
            syncSystemPointerIcon()
        }
        if (super.dispatchTouchEvent(ev)) return true
        return io.github.lengsukq.opaldesk.input.LocalInputBindingExecutor.shouldConsumeDesktopFallbackMouseTouch(ev)
    }

    override fun dispatchDraw(canvas: android.graphics.Canvas) {
        super.dispatchDraw(canvas)
        navigationInput?.draw(this, canvas)
    }

    companion object {
        fun isHardwareMouseEvent(ev: MotionEvent): Boolean {
            if (ev.deviceId <= 0) return false
            val device = ev.device ?: return false
            // UHID injections may also have positive IDs. They must not take
            // cursor ownership away from the software trackpad or precision pointer.
            if (device.isVirtual || device.name.startsWith("OpalDesk Virtual")) return false
            val src = ev.source
            return (src and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE ||
                (src and InputDevice.SOURCE_MOUSE_RELATIVE) == InputDevice.SOURCE_MOUSE_RELATIVE ||
                (ev.pointerCount > 0 && ev.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE)
        }
    }
}

/**
 * Single launcher coordinating Display 0 phone trackpad activation across Presentation mode,
 * Direct Extended Display mode, and Wireless/USB OpalCast sessions.
 */
object ExternalTrackpadLauncher {
    fun openPhoneTrackpad(ctx: Context): Boolean {
        if (BridgeClient.statusFlow.value.hostScreenOff) {
            BridgeClient.setHostScreenPowerAsync(true)
        }
        val target = ExternalTrackpadPolicy.resolveTrackpadTarget(
            remote = BridgeClient.remoteStatusFlow.value,
            session = ExternalTrackpadBridge.sessionFlow.value,
        )
        return when (target) {
            TrackpadTargetMode.PHYSICAL_PRESENTATION -> {
                val intent = Intent(ctx, ExternalDesktopActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
                    )
                    putExtra("targetDisplayId", ExternalTrackpadBridge.sessionFlow.value.displayId)
                    putExtra(ExternalDesktopActivity.EXTRA_OPEN_TRACKPAD, true)
                }
                DisplayLaunchHelper.launchOnDisplay0(ctx, intent)
            }
            TrackpadTargetMode.PHYSICAL_DIRECT_EXTENDED,
            TrackpadTargetMode.REMOTE_CAST,
            -> {
                val intent = Intent(ctx, RemoteTrackpadActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
                    )
                }
                DisplayLaunchHelper.launchOnDisplay0(ctx, intent)
            }
            TrackpadTargetMode.NONE -> false
        }
    }
}
