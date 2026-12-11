package io.github.lengsukq.opaldesk.compositor

import android.graphics.Bitmap
import android.os.SystemClock
import io.github.lengsukq.opaldesk.BridgeClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.ui.LocalDesktopChromeAppearance
import io.github.lengsukq.opaldesk.ui.DesktopMotion
import kotlin.math.roundToInt

internal object ExposeMotionPolicy {
    fun fit(bounds: Rect, imageWidth: Int, imageHeight: Int): Rect {
        if (bounds.width <= 0f || bounds.height <= 0f || imageWidth <= 0 || imageHeight <= 0) return Rect.Zero
        val scale = minOf(bounds.width / imageWidth, bounds.height / imageHeight)
        val w = imageWidth * scale
        val h = imageHeight * scale
        return Rect(bounds.center.x - w / 2f, bounds.center.y - h / 2f,
            bounds.center.x + w / 2f, bounds.center.y + h / 2f)
    }

    fun interpolate(from: Rect, to: Rect, progress: Float): Rect {
        val t = progress.coerceIn(0f, 1f)
        fun lerp(a: Float, b: Float) = a + (b - a) * t
        return Rect(lerp(from.left, to.left), lerp(from.top, to.top),
            lerp(from.right, to.right), lerp(from.bottom, to.bottom))
    }
}

internal class ExposeGhost(
    val id: Int,
    val bitmap: Bitmap,
    val from: Rect,
    val to: Rect,
    val returning: Boolean,
    val previewInRoot: Rect? = null,
) {
    val progress = Animatable(0f)
    val opacity = Animatable(1f)
    fun visualBounds(): Rect = ExposeMotionPolicy.interpolate(from, to, progress.value)
}

/** Snapshot-only, bounded overview transitions; no live window layout or daemon state changes. */
internal class ExposeMotionState {
    private val active = mutableStateMapOf<Int, ExposeGhost>()
    private val seen = mutableSetOf<Int>()
    private var openedAt = SystemClock.uptimeMillis()
    private var open = false
    var origin = Offset.Zero
    val ghosts get() = active.values.toList()
    val returnPreviewInRoot: Rect? get() = active.values.firstOrNull { it.returning }?.previewInRoot
    val hasReturning: Boolean get() = active.values.any { it.returning }
    fun isReturning(id: Int): Boolean = active[id]?.returning == true
    fun clear() { active.clear(); seen.clear() }

    fun setOpen(value: Boolean) {
        if (open == value) return
        open = value
        if (value) {
            openedAt = SystemClock.uptimeMillis()
            seen.clear()
            active.clear()
        } else {
            active.entries.filter { !it.value.returning }.map { it.key }.forEach { active.remove(it) }
        }
    }

    private fun local(bounds: Rect): Rect = Rect(bounds.left - origin.x, bounds.top - origin.y,
        bounds.right - origin.x, bounds.bottom - origin.y)

    private fun source(window: CompositorWindow, bitmap: Bitmap, headerPx: Float): Rect =
        ExposeMotionPolicy.fit(Rect(window.frame.left.toFloat(),
            window.frame.top + if (window.isFullscreen) 0f else headerPx,
            window.frame.right.toFloat(), window.frame.bottom.toFloat()), bitmap.width, bitmap.height)

    fun enter(window: CompositorWindow, bitmap: Bitmap, preview: Rect, headerPx: Float) {
        if (!open || SystemClock.uptimeMillis() - openedAt > 200L || active.size >= 6 ||
            window.isMinimized || window.isHibernated || bitmap.isRecycled || window.windowId in seen) return
        val from = source(window, bitmap, headerPx)
        val to = ExposeMotionPolicy.fit(local(preview), bitmap.width, bitmap.height)
        if (from.width <= 0f || to.width <= 0f) return
        seen.add(window.windowId)
        active[window.windowId] = ExposeGhost(window.windowId, bitmap, from, to, false)
    }

    fun returnToWindow(window: CompositorWindow, bitmap: Bitmap?, preview: Rect?, headerPx: Float) {
        if (!open || bitmap == null || bitmap.isRecycled || preview == null) return
        val old = active[window.windowId]
        val snapshot = old?.bitmap?.takeUnless { it.isRecycled } ?: bitmap
        val from = old?.visualBounds() ?: ExposeMotionPolicy.fit(local(preview), snapshot.width, snapshot.height)
        val to = source(window, snapshot, headerPx)
        if (from.width <= 0f || to.width <= 0f) return
        active.clear()
        active[window.windowId] = ExposeGhost(window.windowId, snapshot, from, to, true, preview)
    }

    fun cancelEntry(id: Int) {
        if (active[id]?.returning == false) active.remove(id)
    }

    fun hidesPreview(id: Int): Boolean = active.containsKey(id)
    fun finish(ghost: ExposeGhost) {
        if (active[ghost.id] === ghost) active.remove(ghost.id)
    }
}

@Composable
internal fun ExposeMotionLayer(state: ExposeMotionState) {
    val density = LocalDensity.current
    val appearance = LocalDesktopChromeAppearance.current
    Box(Modifier.fillMaxSize()) {
        for (ghost in state.ghosts) key(ghost) {
            LaunchedEffect(ghost) {
                try {
                    ghost.progress.animateTo(1f, tween(appearance.duration(DesktopMotion.WINDOW_RESTORE), easing = DesktopMotion.Ease))
                    if (ghost.returning) {
                        withTimeoutOrNull(DesktopMotion.SURFACE_HANDOFF_TIMEOUT_MS) {
                            while (!isTargetReady(ghost.id)) {
                                if (!BridgeClient.statusFlow.value.connected ||
                                    BridgeClient.sceneFlow.value.windows.none { it.windowId == ghost.id }) break
                                delay(DesktopMotion.SURFACE_POLL_MS)
                            }
                        }
                        ghost.opacity.animateTo(0f, tween(appearance.duration(DesktopMotion.SURFACE_HANDOFF_FADE), easing = DesktopMotion.Ease))
                    }
                } finally {
                    state.finish(ghost)
                }
            }
            if (!ghost.bitmap.isRecycled) {
                val target = ghost.to
                Image(ghost.bitmap.asImageBitmap(), contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .offset { IntOffset(target.left.roundToInt(), target.top.roundToInt()) }
                        .size(with(density) { target.width.toDp() }, with(density) { target.height.toDp() })
                        .graphicsLayer {
                            val visual = ghost.visualBounds()
                            transformOrigin = TransformOrigin(0f, 0f)
                            translationX = visual.left - target.left
                            translationY = visual.top - target.top
                            scaleX = visual.width / target.width.coerceAtLeast(1f)
                            scaleY = visual.height / target.height.coerceAtLeast(1f)
                            alpha = ghost.opacity.value
                        }
                        .clip(RoundedCornerShape(8.dp)))
            }
        }
    }
}

private fun isTargetReady(id: Int): Boolean {
    val window = BridgeClient.sceneFlow.value.windows.firstOrNull { it.windowId == id } ?: return false
    return window.isLive && window.focused && LiveWindowPreviewRegistry.hasRenderedSurface(id)
}
