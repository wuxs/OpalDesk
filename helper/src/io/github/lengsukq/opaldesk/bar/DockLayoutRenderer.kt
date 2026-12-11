package io.github.lengsukq.opaldesk.bar

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal data class DockLayoutEntry(val key: String, val component: String, val preferredDp: Float, val appIndex: Int = -1)

/** Fit small collections naturally; distribute constrained length fairly so no populated zone vanishes. */
internal fun allocateDockRegions(desired: List<Float>, available: Float): List<Float> {
    val clean = desired.map { it.coerceAtLeast(0f) }
    if (clean.sum() <= available) return clean
    var remaining = available.coerceAtLeast(0f)
    val result = MutableList(clean.size) { 0f }
    val active = clean.indices.filter { clean[it] > 0f }.toMutableList()
    while (active.isNotEmpty()) {
        val share = remaining / active.size
        val small = active.filter { clean[it] <= share }
        if (small.isEmpty()) {
            active.forEach { result[it] = share }
            break
        }
        small.forEach { result[it] = clean[it]; remaining -= clean[it]; active.remove(it) }
    }
    return result
}

@Composable
internal fun DockLayoutRenderer(
    regions: List<List<DockLayoutEntry>>,
    vertical: Boolean,
    spacing: Dp,
    modifier: Modifier = Modifier,
    render: @Composable (DockLayoutEntry, Modifier) -> Unit,
) {
    BoxWithConstraints(modifier) {
        val limit = if (vertical) maxHeight.value else maxWidth.value
        val desired = regions.map { region -> region.sumOf { it.preferredDp.toDouble() }.toFloat() + (region.size-1).coerceAtLeast(0)*spacing.value }
        val gap = spacing.value * (regions.count { it.isNotEmpty() } - 1).coerceAtLeast(0)
        val sizes = allocateDockRegions(desired, (limit-gap).coerceAtLeast(0f))
        // A tiny region can otherwise clip every item. Use one scrollable
        // strip in that case, retaining region order and full icon dimensions.
        val merge = regions.indices.any { index ->
            val region = regions[index]
            region.isNotEmpty() && sizes[index] < region.maxOf { it.preferredDp }
        }
        val renderRegions = if (merge) listOf(regions.flatten()) else regions
        val renderSizes = if (merge) listOf(limit.coerceAtLeast(0f)) else sizes
        if (vertical) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(spacing)) {
                renderRegions.forEachIndexed { index, region ->
                    if (region.isNotEmpty() && renderSizes[index] > 0f) LazyColumn(
                        modifier = Modifier.height(renderSizes[index].dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(spacing, Alignment.CenterVertically),
                    ) {
                        items(region, key = { it.key }) { render(it, Modifier.animateItem()) }
                    }
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing)) {
                renderRegions.forEachIndexed { index, region ->
                    if (region.isNotEmpty() && renderSizes[index] > 0f) LazyRow(
                        modifier = Modifier.width(renderSizes[index].dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing, Alignment.CenterHorizontally),
                    ) {
                        items(region, key = { it.key }) { render(it, Modifier.animateItem()) }
                    }
                }
            }
        }
    }
}
