package io.github.lengsukq.opaldesk.compositor

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import io.github.lengsukq.opaldesk.prefs.DesktopChromeAppearance
import io.github.lengsukq.opaldesk.ui.DesktopMotion
import io.github.lengsukq.opaldesk.ui.LocalDesktopChromeAppearance

/** Own one clock across open/close reversals, independently of thumbnail availability. */
internal class ExposeOverviewProgress {
    private val fraction = Animatable(0f)
    val value: Float get() = fraction.value
    val hasPixels by derivedStateOf { fraction.value > 0f }

    suspend fun settle(open: Boolean, appearance: DesktopChromeAppearance, enabled: Boolean) {
        val target = if (open) 1f else 0f
        val duration = appearance.duration(if (open) DesktopMotion.ENTER else DesktopMotion.EXIT)
        if (!enabled || duration == 0) fraction.snapTo(target)
        else if (value != target) fraction.animateTo(target, tween(duration, easing = DesktopMotion.Ease))
    }
}

internal class ExposeOverviewPresentation(
    private val clock: ExposeOverviewProgress,
    private val open: Boolean,
    val animationsEnabled: Boolean,
    val shrink: Int,
) {
    val progress get() = if (animationsEnabled) clock.value else if (open) 1f else 0f
    fun hasChrome(isOpen: Boolean) = isOpen || (animationsEnabled && clock.hasPixels)
}

@Composable
internal fun ExposeOverviewFrame(
    isOpen: Boolean,
    hasReturning: Boolean,
    modifier: Modifier,
    content: @Composable (ExposeOverviewPresentation) -> Unit,
) {
    val appearance = LocalDesktopChromeAppearance.current
    val systemScale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val enabled = appearance.speed > 0 && systemScale != 0f
    val clock = remember { ExposeOverviewProgress() }
    val presentation = remember(clock, isOpen, enabled, appearance.shrink) {
        ExposeOverviewPresentation(clock, isOpen, enabled, appearance.shrink)
    }
    LaunchedEffect(isOpen, appearance.speed, enabled) { clock.settle(isOpen, appearance, enabled) }
    // A returning preview has its own existing Surface handoff lifetime.
    if (presentation.hasChrome(isOpen) || hasReturning) Box(modifier) { content(presentation) }
}

@Composable
internal fun ExposePanel(
    open: Boolean,
    presentation: ExposeOverviewPresentation,
    modifier: Modifier = Modifier,
    chrome: Boolean = false,
    maskInRoot: Rect? = null,
    content: @Composable () -> Unit,
) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val mask = if (open || maskInRoot == null) Modifier else Modifier.drawWithContent {
        val r = maskInRoot.translate(-origin)
        // Only the returning preview should be visible, not a duplicate frozen in the grid.
        clipRect(r.left, r.top, r.right, r.bottom, ClipOp.Difference) { this@drawWithContent.drawContent() }
    }
    PanelExitLayer(
        visible = open,
        opacity = { 1f },
        modifier = modifier.onGloballyPositioned { origin = it.positionInRoot() }
            .graphicsLayer {
                val p = presentation.progress
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = p
                // Never move grid coordinates: the window preview flight targets those bounds.
                if (chrome) {
                    scaleX = 1f - presentation.shrink / 100f * (1f - p)
                    scaleY = scaleX
                }
            }.then(mask),
        content = content,
    )
}
