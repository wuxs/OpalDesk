package io.github.lengsukq.opaldesk.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/** Short, interruptible, layer-only desktop transitions. Compose honors system animator scale. */
internal object DesktopMotion {
    const val ENTER = 200
    const val EXIT = 140
    const val PRESS = 85
    const val RELEASE = 150
    const val FOCUS = 120
    const val WINDOW_OPEN = 240
    const val WINDOW_CLOSE = 160
    const val WINDOW_MINIMIZE = 280
    const val WINDOW_RESTORE = 260
    const val WINDOW_FULLSCREEN = 320
    const val WINDOW_SNAP = 220
    const val STAGE_SWITCH = 280
    const val SURFACE_HANDOFF_TIMEOUT_MS = 900L
    const val SURFACE_POLL_MS = 32L
    const val SURFACE_HANDOFF_FADE = 100
    const val DOCK_LAUNCH_LIFT = 100
    const val DOCK_LAUNCH_SETTLE = 180
    const val DOCK_ENTER = 210
    const val DOCK_EXIT = 190
    val Ease = CubicBezierEasing(0.2f, 0f, 0f, 1f)
}

/** Animate only the panel layer, never its measured size or the live application Surface. */
internal fun Modifier.desktopPanelEntrance(
    origin: TransformOrigin = TransformOrigin.Center,
    duration: Int = DesktopMotion.ENTER,
    travelDp: Float = 6f,
): Modifier = composed {
    var shown by remember { mutableStateOf(false) }
    val progress = animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(duration, easing = DesktopMotion.Ease),
        label = "desktopPanelEntrance",
    )
    LaunchedEffect(Unit) { shown = true }
    graphicsLayer {
        val p = progress.value
        transformOrigin = origin
        alpha = p
        scaleX = 0.975f + 0.025f * p
        scaleY = scaleX
        translationY = travelDp.dp.toPx() * (1f - p)
    }
}

/** Desktop controls use a restrained state tint, without scaling their hit area. */
internal fun Modifier.desktopMotionClick(
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val tint = animateFloatAsState(
        targetValue = if (!enabled) 0f else if (pressed) .13f else if (hovered || focused) .065f else 0f,
        animationSpec = tween(if (pressed) DesktopMotion.PRESS else DesktopMotion.RELEASE, easing = DesktopMotion.Ease),
        label = "desktopPress",
    )
    val ink = if (OpalPalette.isDark) Color.White else Color.Black
    drawWithContent {
        drawContent()
        if (tint.value > 0f) drawRect(ink.copy(alpha = tint.value))
    }.hoverable(interaction, enabled = enabled)
        .clickable(interactionSource = interaction, indication = null,
            enabled = enabled, onClick = onClick)
}
