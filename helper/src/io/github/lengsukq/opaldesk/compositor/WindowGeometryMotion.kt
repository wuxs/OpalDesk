package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.ui.OpalShapes

import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import io.github.lengsukq.opaldesk.prefs.DesktopChromeAppearance
import io.github.lengsukq.opaldesk.ui.LocalDesktopChromeAppearance
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.lengsukq.opaldesk.prefs.DockPosition
import io.github.lengsukq.opaldesk.protocol.WindowRect
import io.github.lengsukq.opaldesk.ui.DesktopMotion
import io.github.lengsukq.opaldesk.ui.OpalPalette
import java.util.WeakHashMap

/** Anchors are scoped to the actual Compose host, not a global canvas/display. */
internal object DockMotionAnchors {
    private data class Entry(val owner: Any, val rect: Rect)
    private val hosts = WeakHashMap<View, MutableMap<String, Entry>>()
    fun update(host: View, key: String, owner: Any, bounds: Rect) {
        if (bounds.width <= 1f || bounds.height <= 1f) {
            remove(host, key, owner)
            return
        }
        hosts.getOrPut(host) { mutableMapOf() }[key] = Entry(owner, bounds)
    }
    fun remove(host: View, key: String, owner: Any) {
        val entries = hosts[host] ?: return
        if (entries[key]?.owner === owner) entries.remove(key)
        if (entries.isEmpty()) hosts.remove(host)
    }
    fun get(host: View, key: String): Rect? = hosts[host]?.get(key)?.rect
}

internal object WindowMotionPolicy {
    fun dockFallback(position: DockPosition, canvasWidth: Float, canvasHeight: Float, inset: Float): Offset =
        when (position) {
            DockPosition.BOTTOM -> Offset(canvasWidth / 2, canvasHeight - inset)
            DockPosition.TOP -> Offset(canvasWidth / 2, inset)
            DockPosition.LEFT -> Offset(inset, canvasHeight / 2)
            DockPosition.RIGHT -> Offset(canvasWidth - inset, canvasHeight / 2)
        }

    fun thumbnailScale(frame: WindowRect, anchorWidth: Float, anchorHeight: Float): Float =
        minOf(anchorWidth / frame.width.coerceAtLeast(1), anchorHeight / frame.height.coerceAtLeast(1)).coerceIn(.04f, .45f)

    fun floatingCloseScale(progress: Float, shrinkPercent: Int = 2): Float =
        1f - shrinkPercent.coerceIn(0, 6) / 100f * progress.coerceIn(0f, 1f)
}

private data class GeometryTarget(val frame: WindowRect, val fullscreen: Boolean, val immediate: Boolean)

private fun geometrySpec(from: GeometryTarget, to: GeometryTarget, appearance: DesktopChromeAppearance): androidx.compose.animation.core.FiniteAnimationSpec<Float> =
    if (to.immediate) snap() else tween(
        appearance.duration(if (from.fullscreen != to.fullscreen) DesktopMotion.WINDOW_FULLSCREEN else DesktopMotion.WINDOW_SNAP),
        easing = DesktopMotion.Ease,
    )

/**
 * Layout stays at committed geometry; only a GPU matrix interpolates between visual bounds.
 * Drag/resize directly follows the pointer. A new target interrupts the running transition.
 */
internal fun Modifier.windowGeometryMotion(
    frame: WindowRect, fullscreen: Boolean, immediate: Boolean, enter: Boolean,
    appKey: String, restoring: Boolean,
    closeWindowId: Int, closeToken: Long?, softenFloatingClose: Boolean,
): Modifier = composed {
    val appearance = LocalDesktopChromeAppearance.current
    val followFrame = immediate || appearance.speed == 0
    val transition = updateTransition(GeometryTarget(frame, fullscreen, followFrame), label = "windowGeometry")
    val left = transition.animateFloat(transitionSpec = { geometrySpec(initialState, targetState, appearance) }, label = "windowLeft") { it.frame.left.toFloat() }
    val top = transition.animateFloat(transitionSpec = { geometrySpec(initialState, targetState, appearance) }, label = "windowTop") { it.frame.top.toFloat() }
    val width = transition.animateFloat(transitionSpec = { geometrySpec(initialState, targetState, appearance) }, label = "windowWidth") { it.frame.width.coerceAtLeast(220).toFloat() }
    val height = transition.animateFloat(transitionSpec = { geometrySpec(initialState, targetState, appearance) }, label = "windowHeight") { it.frame.height.coerceAtLeast(220).toFloat() }
    val host = LocalView.current
    val anchor = remember { if (enter && !fullscreen) DockMotionAnchors.get(host, appKey) else null }
    val entrance = remember { Animatable(if (enter && !fullscreen && !followFrame) 0f else 1f) }
    LaunchedEffect(followFrame) {
        if (followFrame) entrance.snapTo(1f)
        else if (entrance.value < 1f) entrance.animateTo(1f, tween(appearance.duration(if (restoring) DesktopMotion.WINDOW_RESTORE else DesktopMotion.WINDOW_OPEN), easing = DesktopMotion.Ease))
    }
    val closing = remember { Animatable(0f) }
    LaunchedEffect(closeToken) {
        if (closeToken == null) {
            closing.snapTo(0f)
        } else {
            val systemScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
            val duration = appearance.closeDuration(DesktopMotion.WINDOW_CLOSE, systemScale)
            if (duration == 0) closing.snapTo(1f) else closing.animateTo(1f, tween(duration, easing = DesktopMotion.Ease))
            // Let the transparent frame reach the render pipeline before Surface teardown.
            withFrameNanos { }
            withFrameNanos { }
            WindowCloseMotion.ready(closeWindowId, closeToken)
        }
    }
    graphicsLayer {
        transformOrigin = TransformOrigin(0f, 0f)
        val p = if (followFrame) 1f else entrance.value
        val initialScale = anchor?.let { WindowMotionPolicy.thumbnailScale(frame, it.width, it.height) } ?: .94f
        val openScale = initialScale + (1f - initialScale) * p
        val nominalWidth = frame.width.coerceAtLeast(220).toFloat()
        val nominalHeight = frame.height.coerceAtLeast(220).toFloat()
        val w = if (followFrame) nominalWidth else width.value
        val h = if (followFrame) nominalHeight else height.value
        // Keep the existing draw layer and Surface lifetime; only the visual bounds ease inward.
        val visualScale = openScale * if (softenFloatingClose && !followFrame) {
            WindowMotionPolicy.floatingCloseScale(closing.value, appearance.shrink)
        } else 1f
        scaleX = w / nominalWidth * visualScale
        scaleY = h / nominalHeight * visualScale
        val dx = anchor?.center?.x?.minus(frame.left + nominalWidth / 2f) ?: 0f
        val dy = anchor?.center?.y?.minus(frame.top + nominalHeight / 2f) ?: 0f
        translationX = (if (followFrame) 0f else left.value - frame.left) + w * (1f - visualScale) / 2f + dx * (1f - p)
        translationY = (if (followFrame) 0f else top.value - frame.top) + h * (1f - visualScale) / 2f + dy * (1f - p)
        alpha = (p * 2.5f).coerceAtMost(1f) * (1f - closing.value)
    }
}

@Composable
internal fun WindowExitMotionLayer(store: WindowExitMotionStore, visibleIds: Set<Int>, enabled: Boolean, canvasW: Int, canvasH: Int,
    dockPosition: DockPosition, dockAvailable: Boolean, minimizedIds: Set<Int>,
) {
    val appearance = LocalDesktopChromeAppearance.current
    val animateExits = enabled && appearance.speed != 0
    var previous by remember { mutableStateOf(visibleIds) }
    val ghosts = remember { mutableStateListOf<WindowExitMotion>() }
    DisposableEffect(Unit) { onDispose { ghosts.clear() } }
    LaunchedEffect(visibleIds, animateExits) {
        val exits = (previous - visibleIds).mapNotNull(store::take).filter {
            it.minimized && it.id in minimizedIds
        }
        previous = visibleIds
        ghosts.removeAll { it.id in visibleIds }
        if (animateExits) {
            ghosts.addAll(exits)
            while (ghosts.size > 6) ghosts.removeAt(0)
        } else { ghosts.clear(); store.clear() }
    }
    val density = LocalDensity.current
    val host = LocalView.current
    Box(Modifier.fillMaxSize().zIndex(10_002f)) {
        ghosts.forEach { ghost ->
            key(ghost.id, ghost.timestamp) {
                val progress = remember { Animatable(0f) }
                val anchor = remember { if (ghost.minimized) DockMotionAnchors.get(host, ghost.appKey) else null }
                val target = remember { anchor?.center ?: if (ghost.minimized && dockAvailable) WindowMotionPolicy.dockFallback(dockPosition, canvasW.toFloat(), canvasH.toFloat(), with(density) { 32.dp.toPx() }) else null }
                LaunchedEffect(Unit) {
                    try {
                        progress.animateTo(1f, tween(appearance.duration(DesktopMotion.WINDOW_MINIMIZE), easing = DesktopMotion.Ease))
                    } finally {
                        ghosts.remove(ghost)
                    }
                }
                if (animateExits && !ghost.bitmap.isRecycled) {
                    Image(ghost.bitmap.asImageBitmap(), null,
                        modifier = Modifier.offset { IntOffset(ghost.frame.left, ghost.frame.top) }
                            .size(with(density) { ghost.frame.width.toDp() }, with(density) { ghost.frame.height.toDp() })
                            .graphicsLayer {
                                val t = progress.value
                                val endScale = anchor?.let { WindowMotionPolicy.thumbnailScale(ghost.frame, it.width, it.height) } ?: if (target != null) .10f else .94f
                                scaleX = 1f + (endScale - 1f) * t
                                scaleY = scaleX
                                if (target != null) {
                                    translationX = (target.x - ghost.frame.left - ghost.frame.width / 2f) * t
                                    translationY = (target.y - ghost.frame.top - ghost.frame.height / 2f) * t
                                }
                                alpha = if (target == null) 1f - t else ((1f - t) * 3f).coerceAtMost(1f)
                            }.clip(OpalShapes.window).background(OpalPalette.WindowCanvasBg),
                        contentScale = ContentScale.FillBounds)
                }
            }
        }
    }
}
