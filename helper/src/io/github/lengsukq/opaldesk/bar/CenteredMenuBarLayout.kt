package io.github.lengsukq.opaldesk.bar

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.dp

/** Position within the cutout-safe width, not the midpoint of the leftover gap. */
internal fun menuBarCenterStart(width: Int, start: Int, end: Int, center: Int): Int =
    ((width - center) / 2).coerceIn(start, width - end - center)

@Composable
internal fun CenteredMenuBarLayout(
    bar: BarLayout,
    protectedEnd: @Composable () -> Unit,
    render: @Composable (String) -> Unit,
) {
    val start = bar.visibleItems(BarRegion.LEFT)
    val center = bar.visibleItems(BarRegion.CENTER)
    val end = bar.visibleItems(BarRegion.RIGHT)
    val spacing = 4.dp
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            for (items in listOf(start, center, end)) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(spacing),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items.forEach { id -> key(id) { render(id) } }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(spacing), verticalAlignment = Alignment.CenterVertically) {
                protectedEnd()
            }
        },
    ) { children, constraints ->
        val width = constraints.maxWidth
        fun measure(index: Int, room: Int) = children[index].measure(
            constraints.copy(minWidth = 0, maxWidth = room, minHeight = 0),
        )

        // Recovery actions never scroll away. Share the remaining width between independently
        // scrollable regions; a lone region gets the whole space.
        val fixed = measure(3, width)
        val fixedGap = if (fixed.width > 0 && end.isNotEmpty()) minOf(spacing.roundToPx(), width - fixed.width) else 0
        val free = width - fixed.width - fixedGap
        val sideCap = (free * if (center.isEmpty()) .50f else .43f).toInt()
        val leading = measure(0, if (end.isEmpty() && center.isEmpty()) free else sideCap)
        val trailing = measure(2, if (start.isEmpty() && center.isEmpty()) free else minOf(sideCap, free - leading.width))
        val endWidth = trailing.width + (if (trailing.width > 0) fixedGap else 0) + fixed.width
        val gap = width - leading.width - endWidth
        // Put ordinary region spacing on either side of the center if it fits.
        val leftGap = if (leading.width > 0) minOf(spacing.roundToPx(), gap / 3) else 0
        val rightGap = if (endWidth > 0) minOf(spacing.roundToPx(), gap / 3) else 0
        val middle = measure(1, gap - leftGap - rightGap)
        val height = maxOf(constraints.minHeight, leading.height, middle.height, trailing.height, fixed.height)
        layout(width, height) {
            leading.placeRelative(0, (height - leading.height) / 2)
            val x = menuBarCenterStart(width, leading.width + leftGap, endWidth + rightGap, middle.width)
            middle.placeRelative(x, (height - middle.height) / 2)
            trailing.placeRelative(width - endWidth, (height - trailing.height) / 2)
            fixed.placeRelative(width - fixed.width, (height - fixed.height) / 2)
        }
    }
}
