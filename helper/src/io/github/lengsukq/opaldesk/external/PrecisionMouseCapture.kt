package io.github.lengsukq.opaldesk.external

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import io.github.lengsukq.opaldesk.prefs.MousePointerPrefs
import io.github.lengsukq.opaldesk.input.LocalInputBindingExecutor

internal enum class PrecisionCaptureStatus { IDLE, REQUESTING, ACTIVE, FALLBACK }

/** Publishes only a token and status, not an Activity or View. */
internal object PrecisionMouseStatus {
    private val mutable = MutableStateFlow(PrecisionCaptureStatus.IDLE)
    val state = mutable.asStateFlow()
    private var owner: Any? = null
    fun publish(token: Any, status: PrecisionCaptureStatus) {
        owner = token
        mutable.value = status
    }
    fun clear(token: Any) {
        if (owner === token) {
            owner = null
            mutable.value = PrecisionCaptureStatus.IDLE
        }
    }
}

/**
 * One controller per mounted desktop view. Relative capture is opt-in and never
 * requests view focus. A refused request leaves the native input path intact.
 */
internal class PrecisionMouseCapture(
    private val host: View,
    private val pointer: ExternalPointerDispatcher,
    private val target: () -> View?,
    private val allowed: () -> Boolean,
) {
    private val statusToken = Any()
    private val captureTimeout = Runnable {
        if (attempted && !ownsCapture) PrecisionMouseStatus.publish(statusToken, PrecisionCaptureStatus.FALLBACK)
    }
    private var attempted = false
    private var ownsCapture = false
    private var lastEventTime = 0L
    private var downTime = 0L
    private var lastDevice = 0
    private var lastMeta = 0

    fun observeNative(event: MotionEvent) {
        if (!allowed() || !MousePointerPrefs.config.value.precision || attempted ||
            !host.hasWindowFocus() || !host.isAttachedToWindow || host.hasPointerCapture()) return
        if (event.actionMasked != MotionEvent.ACTION_HOVER_MOVE || event.buttonState != 0) return
        val view = target() ?: return
        if (view.width <= 0 || view.height <= 0) return
        val hostPos = IntArray(2)
        val targetPos = IntArray(2)
        host.getLocationInWindow(hostPos)
        view.getLocationInWindow(targetPos)
        pointer.seedCursor(event.x + hostPos[0] - targetPos[0], event.y + hostPos[1] - targetPos[1])
        attempted = true
        PrecisionMouseStatus.publish(statusToken, PrecisionCaptureStatus.REQUESTING)
        host.removeCallbacks(captureTimeout)
        host.postDelayed(captureTimeout, 700L)
        runCatching { host.requestPointerCapture() }.onFailure {
            host.removeCallbacks(captureTimeout)
            PrecisionMouseStatus.publish(statusToken, PrecisionCaptureStatus.FALLBACK)
        }
    }

    fun onCaptureChanged(captured: Boolean) {
        host.removeCallbacks(captureTimeout)
        if (!captured) {
            if (attempted && allowed() && MousePointerPrefs.config.value.precision) {
                PrecisionMouseStatus.publish(statusToken, PrecisionCaptureStatus.FALLBACK)
            } else PrecisionMouseStatus.clear(statusToken)
            cancelGesture()
            if (ownsCapture) pointer.hideCursor()
            ownsCapture = false
            lastEventTime = 0L
            return
        }
        if (!attempted || !allowed() || !MousePointerPrefs.config.value.precision) {
            host.releasePointerCapture()
            return
        }
        ownsCapture = true
        PrecisionMouseStatus.publish(statusToken, PrecisionCaptureStatus.ACTIVE)
        pointer.showVirtualCursorState.value = true
    }

    fun refresh() {
        if (!allowed() || !MousePointerPrefs.config.value.precision) release()
        else if (!ownsCapture && !host.hasPointerCapture()) attempted = false
    }

    fun release(resetAttempt: Boolean = true) {
        host.removeCallbacks(captureTimeout)
        PrecisionMouseStatus.clear(statusToken)
        val ownedOrRequested = ownsCapture || attempted
        cancelGesture()
        if (ownsCapture) pointer.hideCursor()
        ownsCapture = false
        lastEventTime = 0L
        if (ownedOrRequested) runCatching { host.releasePointerCapture() }
        if (resetAttempt) attempted = false
    }

    fun dispatch(event: MotionEvent): Boolean {
        if (!ownsCapture) return false
        if (!allowed() || !MousePointerPrefs.config.value.precision) {
            release()
            return true
        }
        val view = target() ?: run { release(); return true }
        val config = MousePointerPrefs.config.value
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_HOVER_MOVE) {
            // Captured mouse X/Y are relative deltas; batched samples must not be discarded.
            var x = pointer.cursorPosState.value.x
            var y = pointer.cursorPosState.value.y
            for (i in 0..event.historySize) {
                val historical = i < event.historySize
                val time = if (historical) event.getHistoricalEventTime(i) else event.eventTime
                val dx = if (historical) event.getHistoricalX(i) else event.x
                val dy = if (historical) event.getHistoricalY(i) else event.y
                val next = PrecisionPointerPolicy.move(x, y, dx, dy, view.width, view.height,
                    config.gain, config.acceleration, if (lastEventTime == 0L) 8L else time - lastEventTime)
                x = next.first
                y = next.second
                lastEventTime = time
            }
            pointer.seedCursor(x, y)
        } else pointer.seedCursor(pointer.cursorPosState.value.x, pointer.cursorPosState.value.y)
        pointer.showVirtualCursorState.value = true
        lastDevice = event.deviceId
        lastMeta = event.metaState
        if (action == MotionEvent.ACTION_DOWN) downTime = event.eventTime
        // Preserve native mouse tool type, button masks, wheel axes and timestamps.
        val translatedAction = if (action == MotionEvent.ACTION_MOVE && downTime == 0L && event.buttonState == 0)
            MotionEvent.ACTION_HOVER_MOVE else event.action
        val translated = MotionEvent.obtainNoHistory(event)
        translated.action = translatedAction
        translated.source = InputDevice.SOURCE_MOUSE
        translated.setLocation(pointer.cursorPosState.value.x, pointer.cursorPosState.value.y)
        try {
            if (translatedAction == MotionEvent.ACTION_DOWN || translatedAction == MotionEvent.ACTION_MOVE ||
                translatedAction == MotionEvent.ACTION_UP || translatedAction == MotionEvent.ACTION_CANCEL) {
                view.dispatchTouchEvent(translated)
            } else if (!view.dispatchGenericMotionEvent(translated)) {
                LocalInputBindingExecutor.dispatchDesktopFallbackMouseGenericMotion(translated)
            }
        } finally { translated.recycle() }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) downTime = 0L
        return true
    }

    private fun cancelGesture() {
        if (downTime != 0L) {
            val now = SystemClock.uptimeMillis()
            val event = MotionEvent.obtain(downTime, now, MotionEvent.ACTION_CANCEL, 1,
                arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE }),
                arrayOf(MotionEvent.PointerCoords().apply {
                    x = pointer.cursorPosState.value.x; y = pointer.cursorPosState.value.y
                }), lastMeta, 0, 1f, 1f, lastDevice, 0, InputDevice.SOURCE_MOUSE, 0)
            try { target()?.dispatchTouchEvent(event) } finally { event.recycle() }
        }
        downTime = 0L
    }
}
