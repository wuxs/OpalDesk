package io.github.lengsukq.opaldesk.compositor

import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lengsukq.opaldesk.prefs.DockPosition

internal data class DockRunningMarker(
    val edge: Alignment,
    val width: Dp,
    val height: Dp,
    val inset: Dp,
    val hoverClearance: Dp,
)

/** Overlay the marker without moving the app icon off the adjacent tool buttons' centerline. */
internal fun dockRunningMarker(position: DockPosition, scale: Float): DockRunningMarker {
    val length = (8f * scale).dp
    val thickness = (2.8f * scale).coerceIn(2.2f, 3.8f).dp
    val inset = 1.dp
    val anchor = when (position) {
        DockPosition.BOTTOM -> Alignment.BottomCenter
        DockPosition.TOP -> Alignment.TopCenter
        DockPosition.LEFT -> Alignment.CenterStart
        DockPosition.RIGHT -> Alignment.CenterEnd
    }
    return DockRunningMarker(anchor, if (position.isVertical) thickness else length,
        if (position.isVertical) length else thickness, inset, (inset + thickness) * 2)
}
