package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.ui.OpalShapes

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.animateIntSizeAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.lengsukq.opaldesk.protocol.WindowRect
import io.github.lengsukq.opaldesk.ui.DesktopMotion
import io.github.lengsukq.opaldesk.ui.OpalPalette

/** Only animates the snap affordance; live app surfaces and committed geometry are untouched. */
@Composable
internal fun AnimatedSnapPreview(rect: WindowRect?, modifier: Modifier = Modifier) {
    var last by remember { mutableStateOf<WindowRect?>(null) }
    SideEffect { if (rect != null) last = rect }
    val target = rect ?: last ?: return
    val density = LocalDensity.current
    val alpha by animateFloatAsState(if (rect == null) 0f else 1f, tween(if (rect == null) 110 else 150), label = "snapAlpha")
    val position by animateIntOffsetAsState(IntOffset(target.left, target.top), tween(145, easing = DesktopMotion.Ease), label = "snapPosition")
    val size by animateIntSizeAsState(IntSize(target.width.coerceAtLeast(1), target.height.coerceAtLeast(1)), tween(145, easing = DesktopMotion.Ease), label = "snapSize")
    if (alpha <= .001f && rect == null) return
    val shape = OpalShapes.window
    Box(modifier.offset { position }.size(with(density) { size.width.toDp() }, with(density) { size.height.toDp() })
        .graphicsLayer { this.alpha = alpha }.clip(shape)
        .background(OpalPalette.AccentBlue.copy(alpha = .18f))
        .border(1.5.dp, OpalPalette.AccentBlue.copy(alpha = .78f), shape))
}
