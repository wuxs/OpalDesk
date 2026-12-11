package io.github.lengsukq.opaldesk.bar

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.dp

/** Keep regions bounded and independently scrollable, leaving room for protected trailing actions. */
@Composable
internal fun BarLayoutRenderer(
    layout: BarLayout,
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
    limitSideWidth: Boolean = true,
    render: @Composable (String) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val left = layout.visibleItems(BarRegion.LEFT)
        val center = layout.visibleItems(BarRegion.CENTER)
        val right = layout.visibleItems(BarRegion.RIGHT)
        val sideFraction = if (center.isEmpty()) .50f else .43f
        val availableWidth = maxWidth
        val sideWidth = availableWidth * sideFraction
        val leftScroll = rememberScrollState()
        val centerScroll = rememberScrollState()
        val rightScroll = rememberScrollState()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.widthIn(max = if (!limitSideWidth || (right.isEmpty() && center.isEmpty())) availableWidth else sideWidth).then(if (scrollable) Modifier.horizontalScroll(leftScroll) else Modifier.clipToBounds()),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                left.forEach { id -> key(id) { render(id) } }
            }
            Row(Modifier.weight(1f).then(if (scrollable) Modifier.horizontalScroll(centerScroll) else Modifier.clipToBounds()),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                center.forEach { id -> key(id) { render(id) } }
            }
            Row(Modifier.widthIn(max = if (!limitSideWidth || (left.isEmpty() && center.isEmpty())) availableWidth else sideWidth).then(if (scrollable) Modifier.horizontalScroll(rightScroll) else Modifier.clipToBounds()),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                right.forEach { id -> key(id) { render(id) } }
            }
        }
    }
}
