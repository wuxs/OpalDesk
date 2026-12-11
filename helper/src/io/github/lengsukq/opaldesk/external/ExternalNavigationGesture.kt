package io.github.lengsukq.opaldesk.external

import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.roundToInt

enum class ExternalNavigationAction { BACK, HOME, OVERVIEW, PREVIOUS, NEXT, EXIT_FULLSCREEN }

/** One instance per host; never dispatches into another workspace's composition. */
class ExternalNavigationController {
    internal var actionHandler: ((ExternalNavigationAction) -> Unit)? = null
    internal var fullscreenTarget: (() -> Int?)? = null
    internal fun dispatch(action: ExternalNavigationAction) { actionHandler?.invoke(action) }
}

internal object ExternalNavigationPolicy {
    enum class Edge { LEFT, RIGHT, BOTTOM }
    fun insetPx(size: Int, density: Float, enabled: Boolean, edgeDp: Int = 8): Int =
        if (!enabled || size < 200) 0 else (edgeDp.coerceIn(4, 24) * density.coerceIn(.75f, 4f)).roundToInt()
            .coerceIn(3, (size / 20).coerceAtLeast(3))

    // Only reserve the outer margin, never the content area. Keep corners unassigned.
    fun startEdge(x: Float, y: Float, width: Int, height: Int, horizontal: Int, bottom: Int): Edge? {
        if (width <= 0 || height <= 0 || !x.isFinite() || !y.isFinite() ||
            x < 0 || y < 0 || x >= width || y >= height) return null
        if (y >= height - bottom && x >= width * .15f && x <= width * .85f) return Edge.BOTTOM
        if (y < height * .12f || y > height * .88f) return null
        return when {
            x < horizontal -> Edge.LEFT
            x >= width - horizontal -> Edge.RIGHT
            else -> null
        }
    }

    fun direction(edge: Edge, dx: Float, dy: Float, distance: Float): ExternalNavigationAction? {
        if (!dx.isFinite() || !dy.isFinite()) return null
        val ax = abs(dx); val ay = abs(dy)
        return when (edge) {
            Edge.LEFT -> if (dx >= distance && ax >= ay * 1.4f) ExternalNavigationAction.BACK else null
            Edge.RIGHT -> if (-dx >= distance && ax >= ay * 1.4f) ExternalNavigationAction.BACK else null
            Edge.BOTTOM -> when {
                -dy >= distance && ay >= ax * 1.4f -> ExternalNavigationAction.HOME
                ax >= distance && ax >= ay * 1.4f -> if (dx > 0) ExternalNavigationAction.PREVIOUS else ExternalNavigationAction.NEXT
                else -> null
            }
        }
    }

    fun finish(action: ExternalNavigationAction?, stationaryMs: Long): ExternalNavigationAction? =
        if (action == ExternalNavigationAction.HOME && stationaryMs >= 320L) ExternalNavigationAction.OVERVIEW else action

    fun fourFingerDownward(dx: FloatArray, dy: FloatArray, threshold: Float): Boolean =
        dx.size == 4 && dy.size == 4 && dx.indices.all { i ->
            dx[i].isFinite() && dy[i].isFinite() && dy[i] >= threshold && dy[i] >= abs(dx[i]) * 1.5f
        }
}

/** Owns only DOWNs in a reserved rail. No delayed/replayed app events or mid-stream interception. */
internal class ExternalNavigationInput(
    private val enabled: () -> Boolean,
    private val content: () -> View?,
    private val controller: ExternalNavigationController,
    private val edgeDp: () -> Int,
    private val fourEnabled: () -> Boolean,
) {
    private val four = FourFingerExitInput(enabled, fourEnabled, content, controller)
    private val feedback = ExternalNavigationFeedback()
    private var edge: ExternalNavigationPolicy.Edge? = null
    private var owned = false
    private var deviceId = -1
    private var downTime = -1L
    private var startX = 0f
    private var startY = 0f
    private var anchorX = 0f
    private var anchorY = 0f
    private var stationarySince = 0L
    private var action: ExternalNavigationAction? = null
    private var startWidth = 0
    private var startHeight = 0
    private var startLeft = 0
    private var startBottom = 0
    private var startEdgeDp = 0

    fun cancel() { edge = null; action = null; four.cancel(); feedback.clear() }
    fun reset() { cancel(); four.reset(); owned = false; deviceId = -1; downTime = -1L }
    fun draw(host: View, canvas: Canvas) = feedback.draw(host, canvas)

    fun dispatch(host: View, ev: MotionEvent, cancelChild: (MotionEvent) -> Unit): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            if (feedback.visible) host.invalidate()
            reset()
            if (!enabled() || controller.actionHandler == null || !isNativeFinger(ev) || ev.device?.isVirtual != false) return false
            val child = content() ?: return false
            val density = host.resources.displayMetrics.density
            startEdgeDp = edgeDp()
            val horizontal = minOf(child.left, host.width - child.right, ExternalNavigationPolicy.insetPx(host.width, density, true, startEdgeDp))
            val bottom = minOf(host.height - child.bottom, ExternalNavigationPolicy.insetPx(host.height, density, true, startEdgeDp))
            edge = ExternalNavigationPolicy.startEdge(ev.x, ev.y, host.width, host.height, horizontal, bottom)
            if (edge == null) return four.dispatch(host, ev, cancelChild)
            owned = true; deviceId = ev.deviceId; downTime = ev.downTime
            startX = ev.x; startY = ev.y; anchorX = ev.x; anchorY = ev.y
            stationarySince = ev.eventTime
            startWidth = host.width; startHeight = host.height
            startLeft = child.left; startBottom = child.bottom
            return true
        }
        if (!owned) return four.dispatch(host, ev, cancelChild)
        if (ev.deviceId != deviceId || ev.downTime != downTime) return false
        val child = content()
        if (!enabled() || controller.actionHandler == null || !isNativeFinger(ev) ||
            host.width != startWidth || host.height != startHeight || startEdgeDp != edgeDp() ||
            child == null || child.left != startLeft || child.bottom != startBottom ||
            ev.actionMasked == MotionEvent.ACTION_POINTER_DOWN || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            cancel(); host.invalidate()
        }
        val current = edge
        if (current != null && (ev.actionMasked == MotionEvent.ACTION_MOVE || ev.actionMasked == MotionEvent.ACTION_UP)) {
            val density = host.resources.displayMetrics.density.coerceIn(.75f, 4f)
            val candidate = ExternalNavigationPolicy.direction(current, ev.x - startX, ev.y - startY, 48f * density)
            if (candidate != action || abs(ev.x - anchorX) > 8f * density || abs(ev.y - anchorY) > 8f * density) {
                action = candidate; anchorX = ev.x; anchorY = ev.y; stationarySince = ev.eventTime
            }
            if (ev.actionMasked == MotionEvent.ACTION_MOVE) {
                feedback.update(current, startX, startY, ev.x - startX, ev.y - startY, candidate, density)
                host.postInvalidateOnAnimation()
            }
        }
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            val result = if (ev.actionMasked == MotionEvent.ACTION_UP && edge != null)
                ExternalNavigationPolicy.finish(action, ev.eventTime - stationarySince) else null
            edge = null; action = null; owned = false; deviceId = -1; downTime = -1L
            four.reset()
            if (feedback.visible) {
                feedback.finish()
                host.postInvalidateOnAnimation()
            }
            if (result != null) controller.dispatch(result)
        }
        return true
    }

    private fun isNativeFinger(ev: MotionEvent): Boolean {
        if (ev.pointerCount != 1 || ev.deviceId <= 0 || ev.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER ||
            ev.source and InputDevice.SOURCE_TOUCHSCREEN != InputDevice.SOURCE_TOUCHSCREEN) return false
        return true
    }
}

internal fun externalNavigationInsets(width: Int, height: Int, density: Float,
    overscan: Pair<Int, Int>, enabled: Boolean, edgeDp: Int = 8): Pair<Int, Int> =
    maxOf(overscan.first, ExternalNavigationPolicy.insetPx(width, density, enabled, edgeDp)) to
        maxOf(overscan.second, ExternalNavigationPolicy.insetPx(height, density, enabled, edgeDp))

/** Lightweight drawing over the host: no touch target, window layout or Compose recomposition. */
private class ExternalNavigationFeedback {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var edge: ExternalNavigationPolicy.Edge? = null
    private var x = 0f
    private var y = 0f
    private var progress = 0f
    private var action: ExternalNavigationAction? = null
    private var fadeStart = 0L
    val visible: Boolean get() = edge != null
    fun clear() { edge = null; fadeStart = 0 }
    fun finish() { if (edge != null) fadeStart = SystemClock.uptimeMillis() }
    fun update(e: ExternalNavigationPolicy.Edge, sx: Float, sy: Float, dx: Float, dy: Float,
        candidate: ExternalNavigationAction?, density: Float) {
        val inward = when(e) {
            ExternalNavigationPolicy.Edge.LEFT -> dx
            ExternalNavigationPolicy.Edge.RIGHT -> -dx
            ExternalNavigationPolicy.Edge.BOTTOM -> maxOf(-dy, abs(dx))
        }
        progress = (inward / (48f * density)).coerceIn(0f, 1f)
        edge = if (progress > .08f) e else null
        x = sx; y = sy; action = candidate; fadeStart = 0
    }
    fun draw(host: View, c: Canvas) {
        val e = edge ?: return
        val opacity = if (fadeStart == 0L) 1f else (1f - (SystemClock.uptimeMillis() - fadeStart) / 150f).coerceIn(0f, 1f)
        if (opacity <= 0f) { clear(); return }
        val d = host.resources.displayMetrics.density.coerceIn(.75f, 4f)
        val radius = (9f + 7f * progress) * d
        if (host.width < radius * 2f || host.height < radius * 2f) { clear(); return }
        val cx = when(e) {
            ExternalNavigationPolicy.Edge.LEFT -> radius + 4f*d
            ExternalNavigationPolicy.Edge.RIGHT -> host.width - radius - 4f*d
            ExternalNavigationPolicy.Edge.BOTTOM -> x.coerceIn(radius, host.width.toFloat()-radius)
        }
        val cy = if(e == ExternalNavigationPolicy.Edge.BOTTOM) host.height-radius-4f*d else y.coerceIn(radius, host.height.toFloat()-radius)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb((opacity * (100f + 100f * progress)).toInt(), 32, 38, 48)
        c.drawCircle(cx, cy, radius, paint)
        paint.color = Color.argb((opacity*255).toInt(), 255, 255, 255)
        paint.strokeWidth = 2f*d; paint.strokeCap = Paint.Cap.ROUND
        val s = radius*.36f
        val angle = when(e) {
            ExternalNavigationPolicy.Edge.LEFT -> 90f
            ExternalNavigationPolicy.Edge.RIGHT -> -90f
            ExternalNavigationPolicy.Edge.BOTTOM -> when(action) {
                ExternalNavigationAction.PREVIOUS -> 90f
                ExternalNavigationAction.NEXT -> -90f
                else -> 0f
            }
        }
        c.save(); c.rotate(angle,cx,cy)
        c.drawLine(cx-s,cy+s*.5f,cx,cy-s,paint)
        c.drawLine(cx,cy-s,cx+s,cy+s*.5f,paint)
        c.restore()
        if(fadeStart != 0L) host.postInvalidateOnAnimation()
    }
}

/** Explicit opt-in, fullscreen-only, same device and four independent finger IDs. */
private class FourFingerExitInput(
    private val enabled: () -> Boolean,
    private val fourEnabled: () -> Boolean,
    private val content: () -> View?,
    private val controller: ExternalNavigationController,
) {
    private var target: Int? = null
    private var device = -1
    private var down = -1L
    private var firstX = 0f
    private var firstY = 0f
    private var width = 0
    private var height = 0
    private var contentLeft = 0
    private var contentTop = 0
    private var contentRight = 0
    private var contentBottom = 0
    private var captured = false
    private var ids: IntArray? = null
    private var xs: FloatArray? = null
    private var ys: FloatArray? = null
    private val dx = FloatArray(4)
    private val dy = FloatArray(4)
    fun cancel() { target = null; ids = null; xs = null; ys = null }
    fun reset() { cancel(); captured = false; device = -1; down = -1L }
    fun dispatch(host: View, ev: MotionEvent, cancelChild: (MotionEvent) -> Unit): Boolean {
        val action = ev.actionMasked
        if(action == MotionEvent.ACTION_DOWN) {
            reset()
            if(!enabled() || !fourEnabled() || ev.deviceId <= 0 || ev.device?.isVirtual != false ||
                ev.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER ||
                ev.source and InputDevice.SOURCE_TOUCHSCREEN != InputDevice.SOURCE_TOUCHSCREEN) return false
            val child = content() ?: return false
            if(ev.x < child.left || ev.x >= child.right || ev.y < child.top || ev.y >= child.bottom) return false
            target = controller.fullscreenTarget?.invoke() ?: return false
            device = ev.deviceId; down = ev.downTime; width = host.width; height = host.height
            contentLeft = child.left; contentTop = child.top
            contentRight = child.right; contentBottom = child.bottom
            firstX = ev.x; firstY = ev.y
            return false
        }
        if(ev.deviceId != device || ev.downTime != down) return false
        if(target == null && !captured) return false
        val currentContent = content()
        if(!enabled() || !fourEnabled() || host.width != width || host.height != height ||
            currentContent == null || currentContent.left != contentLeft || currentContent.top != contentTop ||
            currentContent.right != contentRight || currentContent.bottom != contentBottom ||
            target != controller.fullscreenTarget?.invoke() || action == MotionEvent.ACTION_CANCEL ||
            ev.pointerCount > 4 || (0 until ev.pointerCount).any { ev.getToolType(it) != MotionEvent.TOOL_TYPE_FINGER }) cancel()
        if(captured) {
            if(action == MotionEvent.ACTION_POINTER_UP && target != null) {
                cancel(); controller.dispatch(ExternalNavigationAction.EXIT_FULLSCREEN)
            }
            if(action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) reset()
            return true
        }
        if(target == null) return false
        val density = host.resources.displayMetrics.density.coerceIn(.75f,4f)
        if(action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) { cancel(); return false }
        if(ids == null) {
            if(ev.eventTime - down > 250L || abs(ev.getX(0)-firstX)>24f*density || abs(ev.getY(0)-firstY)>24f*density) {
                cancel(); return false
            }
            if(action == MotionEvent.ACTION_POINTER_DOWN && ev.pointerCount == 4) {
                val child = content() ?: run { cancel(); return false }
                if((0 until 4).any { ev.getX(it)<child.left || ev.getX(it)>=child.right || ev.getY(it)<child.top || ev.getY(it)>=child.bottom }) {
                    cancel(); return false
                }
                ids = IntArray(4) { ev.getPointerId(it) }
                xs = FloatArray(4) { ev.getX(it) }; ys = FloatArray(4) { ev.getY(it) }
            }
            return false
        }
        if(action != MotionEvent.ACTION_MOVE || ev.pointerCount != 4) return false
        val pointerIds = ids ?: return false
        for(i in 0 until 4) {
            val index = ev.findPointerIndex(pointerIds[i])
            if(index<0) { cancel(); return false }
            dx[i] = ev.getX(index)-xs!![i]; dy[i] = ev.getY(index)-ys!![i]
        }
        if(!ExternalNavigationPolicy.fourFingerDownward(dx,dy,64f*density)) return false
        cancelChild(ev); captured = true
        return true
    }
}
