package io.github.lengsukq.opaldesk.compositor

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.lengsukq.opaldesk.protocol.WindowRect
import io.github.lengsukq.opaldesk.ui.DesktopMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

internal data class StageWindowGhost(val id: Int, val frame: WindowRect, val bitmap: Bitmap, val thumbnail: Rect?, val incoming: Boolean)

/** One-shot cached previews provide a smooth outgoing transition without animating a live Surface. */
@Composable
internal fun StageTransitionGhostLayer(ui: WorkspaceUiState, towardRight: Boolean, canvasWidth: Int, canvasHeight: Int, modifier: Modifier = Modifier) {
    val ghosts = ui.stage.ghosts
    if (ghosts.isEmpty()) return
    val density = LocalDensity.current
    val progress = remember(ghosts) { Animatable(0f) }
    val handoff = remember(ghosts) { Animatable(1f) }
    LaunchedEffect(ghosts) {
        try {
            progress.animateTo(1f, tween(DesktopMotion.STAGE_SWITCH, easing = DesktopMotion.Ease))
            val incoming = ghosts.filter { it.incoming }
            if (incoming.isNotEmpty()) {
                withTimeoutOrNull(DesktopMotion.SURFACE_HANDOFF_TIMEOUT_MS) {
                    while (ui.stage.busy || incoming.any { !LiveWindowPreviewRegistry.hasRenderedSurface(it.id) }) {
                        if (!io.github.lengsukq.opaldesk.BridgeClient.statusFlow.value.connected) break
                        delay(DesktopMotion.SURFACE_POLL_MS)
                    }
                }
                handoff.animateTo(0f, tween(DesktopMotion.SURFACE_HANDOFF_FADE, easing = DesktopMotion.Ease))
            }
        } finally {
            if (ui.stage.ghosts === ghosts) ui.stage.ghosts = emptyList()
        }
    }
    Box(modifier.fillMaxSize()) {
        ghosts.forEach { ghost ->
            if (!ghost.bitmap.isRecycled) key(ghost.id) {
                Image(ghost.bitmap.asImageBitmap(), null,
                    modifier = Modifier.offset { IntOffset(ghost.frame.left, ghost.frame.top) }
                        .size(with(density) { ghost.frame.width.toDp() }, with(density) { ghost.frame.height.toDp() })
                        .graphicsLayer {
                            val t = if (ghost.incoming) 1f - progress.value else progress.value
                            val target = ghost.thumbnail
                            val topRail = StageWorkspaceLayout.usesTopRail(canvasWidth, canvasHeight)
                            val targetX = target?.center?.x ?: if (topRail) ghost.frame.left + ghost.frame.width / 2f else if (towardRight) canvasWidth - 48.dp.toPx() else 48.dp.toPx()
                            val targetY = target?.center?.y ?: if (topRail) 48.dp.toPx() else ghost.frame.top + ghost.frame.height / 2f
                            val targetScale = minOf((target?.width ?: 72.dp.toPx()) / ghost.frame.width.coerceAtLeast(1),
                                (target?.height ?: 72.dp.toPx()) / ghost.frame.height.coerceAtLeast(1))
                            alpha = if (ghost.incoming) handoff.value else 1f - progress.value
                            scaleX = 1f + (targetScale.coerceIn(.03f, 1f) - 1f) * t
                            scaleY = scaleX
                            translationX = (targetX - ghost.frame.left - ghost.frame.width / 2f) * t
                            translationY = (targetY - ghost.frame.top - ghost.frame.height / 2f) * t
                        }.clip(RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.FillBounds)
            }
        }
    }
}
