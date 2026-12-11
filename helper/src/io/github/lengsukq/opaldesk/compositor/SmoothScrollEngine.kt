package io.github.lengsukq.opaldesk.compositor

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.InputDevice
import android.view.MotionEvent
import io.github.lengsukq.opaldesk.BridgeClient
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.exp

/**
 * Pure JVM-testable frame-rate-independent exponential ease-out accumulator for mouse wheel
 * smooth scrolling. Converts discrete mechanical wheel detents into silky 60–144Hz sub-steps
 * while passing high-resolution trackpad micro-deltas straight through with zero added latency.
 */
internal class SmoothScrollAccumulator(
    private val dampFactor: Float = APP_SCROLL_DAMP,
    private val tauMs: Float = DEFAULT_TAU_MS,
    private val maxPending: Float = MAX_PENDING_UNITS,
) {
    companion object {
        const val APP_SCROLL_DAMP = 0.55f
        const val MICRO_STEP_THRESHOLD = 0.35f
        const val DEFAULT_TAU_MS = 46f
        const val SETTLE_EPSILON = 0.012f
        const val MAX_PENDING_UNITS = 10f
    }

    var pendingH: Float = 0f
        private set
    var pendingV: Float = 0f
        private set

    val hasPending: Boolean
        get() = abs(pendingH) > 0f || abs(pendingV) > 0f

    /**
     * Returns `true` when the raw scroll delta looks like a fine-grained precision trackpad /
     * high-res wheel micro-step that should be forwarded immediately without smoothing delay.
     */
    fun isMicroStep(rawH: Float, rawV: Float): Boolean =
        !hasPending && abs(rawH) < MICRO_STEP_THRESHOLD && abs(rawV) < MICRO_STEP_THRESHOLD

    fun scaleAxis(raw: Float): Float =
        if (raw.isFinite()) raw * dampFactor else 0f

    fun enqueueRaw(rawH: Float, rawV: Float) {
        val dh = scaleAxis(rawH)
        val dv = scaleAxis(rawV)
        if (dh != 0f) {
            if (pendingH != 0f && (pendingH > 0f) != (dh > 0f)) pendingH = 0f
            pendingH = (pendingH + dh).coerceIn(-maxPending, maxPending)
        }
        if (dv != 0f) {
            if (pendingV != 0f && (pendingV > 0f) != (dv > 0f)) pendingV = 0f
            pendingV = (pendingV + dv).coerceIn(-maxPending, maxPending)
        }
    }

    fun stepFrame(dtMs: Float): Pair<Float, Float> {
        if (!hasPending) return 0f to 0f
        val clampedDt = dtMs.coerceIn(4f, 34f)
        val fraction = (1f - exp((-clampedDt / tauMs).toDouble()).toFloat()).coerceIn(0.08f, 0.75f)
        val stepH = consumeAxis(pendingH, fraction).also { pendingH -= it }
        val stepV = consumeAxis(pendingV, fraction).also { pendingV -= it }
        if (abs(pendingH) < 1e-5f) pendingH = 0f
        if (abs(pendingV) < 1e-5f) pendingV = 0f
        return stepH to stepV
    }

    private fun consumeAxis(remaining: Float, fraction: Float): Float {
        if (remaining == 0f) return 0f
        if (abs(remaining) <= SETTLE_EPSILON) return remaining
        return remaining * fraction
    }

    fun clear() {
        pendingH = 0f
        pendingV = 0f
    }
}

/**
 * Per-window VSync-driven smooth scroll dispatcher shared by both Compose `PointerEventType.Scroll`
 * and Android `onGenericMotionListener` `ACTION_SCROLL` paths.
 */
internal object WindowSmoothScrollDispatcher {
    private class WindowScrollSession(val windowId: Int) {
        val acc = SmoothScrollAccumulator()
        @Volatile var mappedX: Float = 0f
        @Volatile var mappedY: Float = 0f
        var frameScheduled: Boolean = false
        var lastFrameNanos: Long = 0L
    }

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val sessions = ConcurrentHashMap<Int, WindowScrollSession>()

    fun enqueue(
        windowId: Int,
        mappedX: Float,
        mappedY: Float,
        rawH: Float,
        rawV: Float,
    ) {
        if (rawH == 0f && rawV == 0f) return
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { enqueueOnMain(windowId, mappedX, mappedY, rawH, rawV) }
        } else {
            enqueueOnMain(windowId, mappedX, mappedY, rawH, rawV)
        }
    }

    fun cancelWindow(windowId: Int) {
        val session = sessions[windowId] ?: return
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post {
                session.acc.clear()
                session.frameScheduled = false
                session.lastFrameNanos = 0L
            }
        } else {
            session.acc.clear()
            session.frameScheduled = false
            session.lastFrameNanos = 0L
        }
    }

    private fun enqueueOnMain(
        windowId: Int,
        mappedX: Float,
        mappedY: Float,
        rawH: Float,
        rawV: Float,
    ) {
        val session = sessions.computeIfAbsent(windowId) { WindowScrollSession(it) }
        session.mappedX = mappedX
        session.mappedY = mappedY

        if (session.acc.isMicroStep(rawH, rawV)) {
            injectScrollStep(
                windowId = windowId,
                mappedX = mappedX,
                mappedY = mappedY,
                hScroll = session.acc.scaleAxis(rawH),
                vScroll = session.acc.scaleAxis(rawV),
            )
            return
        }

        session.acc.enqueueRaw(rawH, rawV)
        if (!session.frameScheduled) {
            session.frameScheduled = true
            session.lastFrameNanos = 0L
            // Emit first immediate sub-step on the arrival tick for crisp zero-lag feel,
            // then continue smoothly on subsequent VSync frames.
            val (firstH, firstV) = session.acc.stepFrame(16.67f)
            if (firstH != 0f || firstV != 0f) {
                injectScrollStep(windowId, mappedX, mappedY, firstH, firstV)
            }
            if (session.acc.hasPending) {
                Choreographer.getInstance().postFrameCallback { frameNanos ->
                    onFrame(session, frameNanos)
                }
            } else {
                session.frameScheduled = false
            }
        }
    }

    private fun onFrame(session: WindowScrollSession, frameNanos: Long) {
        if (!session.acc.hasPending) {
            session.frameScheduled = false
            session.lastFrameNanos = 0L
            return
        }
        val dtMs = if (session.lastFrameNanos > 0L && frameNanos > session.lastFrameNanos) {
            ((frameNanos - session.lastFrameNanos) / 1_000_000f)
        } else {
            16.67f
        }
        session.lastFrameNanos = frameNanos
        val (stepH, stepV) = session.acc.stepFrame(dtMs)
        if (stepH != 0f || stepV != 0f) {
            injectScrollStep(session.windowId, session.mappedX, session.mappedY, stepH, stepV)
        }
        if (session.acc.hasPending) {
            Choreographer.getInstance().postFrameCallback { nextNanos ->
                onFrame(session, nextNanos)
            }
        } else {
            session.frameScheduled = false
            session.lastFrameNanos = 0L
        }
    }

    private fun injectScrollStep(
        windowId: Int,
        mappedX: Float,
        mappedY: Float,
        hScroll: Float,
        vScroll: Float,
    ) {
        val now = SystemClock.uptimeMillis()
        BridgeClient.injectWindowMotionOneway(
            windowId = windowId,
            action = MotionEvent.ACTION_SCROLL,
            downTime = now,
            eventTime = now,
            source = InputDevice.SOURCE_MOUSE,
            buttonState = 0,
            actionButton = 0,
            hScroll = hScroll,
            vScroll = vScroll,
            pointerIds = intArrayOf(0),
            toolTypes = intArrayOf(MotionEvent.TOOL_TYPE_MOUSE),
            xs = floatArrayOf(mappedX),
            ys = floatArrayOf(mappedY),
            pressures = floatArrayOf(0f),
            nativeMouse = BridgeClient.sceneFlow.value.windows.firstOrNull { it.windowId == windowId }
                ?.let { prefersNativeMouse(it.pkg) } == true,
        )
    }
}
