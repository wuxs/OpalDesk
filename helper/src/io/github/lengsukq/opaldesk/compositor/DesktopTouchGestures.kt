package io.github.lengsukq.opaldesk.compositor

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs
import kotlin.math.hypot

internal enum class DesktopGesture { OVERVIEW, PREVIOUS_GROUP, NEXT_GROUP, SHOW_DESKTOP }

internal object DesktopGesturePolicy {
    fun classify(dxDp: Float, dyDp: Float, pinchRatio: Float): DesktopGesture? {
        if (!dxDp.isFinite() || !dyDp.isFinite() || !pinchRatio.isFinite()) return null
        if (pinchRatio < .72f && abs(dxDp) < 44f && abs(dyDp) < 44f) return DesktopGesture.SHOW_DESKTOP
        if (dyDp < -52f && abs(dyDp) > abs(dxDp)*1.3f) return DesktopGesture.OVERVIEW
        if (abs(dxDp) > 60f && abs(dxDp) > abs(dyDp)*1.3f) return if (dxDp > 0f) DesktopGesture.PREVIOUS_GROUP else DesktopGesture.NEXT_GROUP
        return null
    }
}

/**
 * Gesture recognizer attached only to the desktop wallpaper, not the app Surface or global input.
 * Waits for three touchscreen pointers before claiming a gesture; mouse and single/two-finger
 * events retain their existing semantics. Dispatch exactly once on release.
 */
internal fun Modifier.desktopTouchGestures(enabled: Boolean, onGesture: (DesktopGesture) -> Unit): Modifier = composed {
    val currentAction by rememberUpdatedState(onGesture)
    if (!enabled) return@composed this
    pointerInput(Unit) {
        fun center(points: List<Offset>) = Offset(points.sumOf { it.x.toDouble() }.toFloat()/points.size, points.sumOf { it.y.toDouble() }.toFloat()/points.size)
        fun spread(points: List<Offset>, center: Offset) = points.sumOf { hypot((it.x-center.x).toDouble(), (it.y-center.y).toDouble()) }.toFloat()/points.size
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.type != PointerType.Touch) return@awaitEachGesture
            var ids: Set<androidx.compose.ui.input.pointer.PointerId>? = null
            var start = Offset.Zero
            var startSpread = 1f
            var last = Offset.Zero
            var ratio = 1f
            var ended = false
            var cancelled = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val touches = event.changes.filter { it.pressed && it.type == PointerType.Touch }
                val activeIds = touches.map { it.id }.toSet()
                if (touches.size > 3) cancelled = true
                if (ids == null && touches.size == 3 && !cancelled) {
                    ids = activeIds
                    val points = touches.map { it.position }
                    start = center(points)
                    last = start
                    startSpread = spread(points, start).coerceAtLeast(8f)
                }
                if (ids != null) {
                    if (!ended && activeIds == ids) {
                        val points = touches.map { it.position }
                        last = center(points)
                        ratio = spread(points, last) / startSpread
                    } else if (touches.size < 3) ended = true
                    else if (activeIds != ids) cancelled = true
                    event.changes.forEach { it.consume() }
                }
                if (event.changes.none { it.pressed }) break
            }
            if (ids != null && !cancelled) {
                DesktopGesturePolicy.classify((last.x-start.x)/density, (last.y-start.y)/density, ratio)?.let(currentAction)
            }
        }
    }
}
