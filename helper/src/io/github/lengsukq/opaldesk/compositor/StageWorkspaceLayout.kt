package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.protocol.WindowRect
import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.CompositorGeometry
import io.github.lengsukq.opaldesk.protocol.ResizeEdge
import io.github.lengsukq.opaldesk.protocol.WindowTilingLayout
import kotlin.math.min
import kotlin.math.roundToInt

/** Stage layout is independent of the ordinary desktop's snap policy. */
internal object StageWorkspaceLayout {
    const val TOP_RAIL_HEIGHT_DP = 94f

    fun usesTopRail(width: Int, height: Int): Boolean = width > 0 && height > width

    fun railWidthDp(width: Int, density: Float, compact: Boolean, leftDockDp: Float, rightDockDp: Float): Float =
        minOf(if (compact) 84f else 112f,
            ((width - 260f) / density.coerceAtLeast(.01f) - leftDockDp - rightDockDp - 24f).coerceAtLeast(48f))

    fun usesOverlayRail(width: Int, height: Int, autoHide: Boolean, density: Float = 1f,
        topDp: Float = 0f, bottomDp: Float = 0f): Boolean =
        autoHide || (usesTopRail(width, height) &&
            height - ((topDp + bottomDp + 20f + TOP_RAIL_HEIGHT_DP) * density).roundToInt() < 260)

    fun workArea(
        width: Int, height: Int, density: Float, railDp: Float, towardRight: Boolean,
        leftDockDp: Float, rightDockDp: Float, topDp: Float, bottomDp: Float,
    ): WindowRect? {
        if (width <= 0 || height <= 0 || density <= 0f) return null
        fun px(dp: Float) = (dp * density).roundToInt().coerceAtLeast(0)
        val topRail = usesTopRail(width, height)
        val sidePadding = if (topRail) 0f else 12f
        val l = px(leftDockDp + sidePadding + if (topRail || towardRight) 0f else railDp)
        val r = width - px(rightDockDp + sidePadding + if (!topRail && towardRight) railDp else 0f)
        val t = px(topDp + 10f + if (topRail) railDp else 0f)
        val b = height - px(bottomDp + 10f)
        // On phones the workspace may be smaller than the usual desktop minimum.
        // Reserve a rail only if the daemon's minimum 260px window still fits.
        if (r - l < 260 || b - t < 260) return null
        return WindowRect(l, t, l + ((r - l) and 1.inv()), t + ((b - t) and 1.inv()))
    }

    fun remap(frame: WindowRect, old: WindowRect, area: WindowRect): WindowRect {
        if (old.isEmpty || old == area) return clamp(frame, area)
        fun x(value: Int) = area.left + ((value - old.left).toDouble() / old.width * area.width).roundToInt()
        fun y(value: Int) = area.top + ((value - old.top).toDouble() / old.height * area.height).roundToInt()
        return clamp(WindowRect(x(frame.left), y(frame.top), x(frame.right), y(frame.bottom)), area)
    }

    fun planRemembered(ids: List<Int>, area: WindowRect, gap: Int, previous: StageSavedLayout?): Map<Int, WindowRect> {
        val defaults = defaultFrames(ids, area, gap)
        if (previous == null || ids.size == 1 && previous.frames.size != 1) return defaults
        if (previous.frames.keys == ids.toSet())
            return ids.associateWith { remap(previous.frames.getValue(it), previous.area, area) }
        // Preserve a customized layout on membership changes, except when a formerly
        // single full-area window needs to make room for its first companion.
        if (!previous.customized || previous.frames.size == 1 && previous.frames.values.single() == previous.area) return defaults
        val retained = ids.mapNotNull { id -> previous.frames[id]?.let { id to remap(it, previous.area, area) } }.toMap()
        if (!StageVacancyPolicy.disjoint(retained.values)) return defaults
        val result = retained.toMutableMap()
        val candidates = StageVacancyPolicy.quarters(area, gap) + defaults.values +
            listOf(snap(area, BridgeProtocol.Presentation.SNAP_LEFT, gap), snap(area, BridgeProtocol.Presentation.SNAP_RIGHT, gap))
        for (id in ids.filterNot { it in result }) {
            val frame = StageVacancyPolicy.freeSlots(candidates + StageVacancyPolicy.freeRectangles(area, result.values, gap), result.values).maxByOrNull { it.width.toLong() * it.height } ?: return defaults
            result[id] = frame
        }
        return result
    }

    fun tiling(layout: WindowTilingLayout, ids: List<Int>, area: WindowRect, density: Float): Map<Int, WindowRect> {
        val gap = (8 * density).roundToInt()
        if (ids.size == 1) return mapOf(ids.first() to area)
        // Reuse the desktop tiling engine on a local canvas with its insets compensated.
        val pad = (6 * density).roundToInt()
        val top = (4 * density).roundToInt()
        val frames = CompositorGeometry.computeTilingFrames(layout, ids.size, area.width + 2 * pad,
            area.height + 2 * top, density, 4f, 0f).map {
            clamp(WindowRect(it.left - pad + area.left, it.top - top + area.top,
                it.right - pad + area.left, it.bottom - top + area.top), area)
        }
        val invalid = frames.any { it.width < 260 || it.height < 260 } ||
            (layout != WindowTilingLayout.CASCADE && frames.indices.any { i -> (0 until i).any { j -> intersects(frames[i], frames[j]) } })
        return if (invalid || frames.isEmpty()) defaultFrames(ids, area, gap) else ids.take(frames.size).zip(frames).toMap()
    }

    private fun intersects(a: WindowRect, b: WindowRect) =
        a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom

    fun splitPair(area: WindowRect, divider: Int, gap: Int): Pair<WindowRect, WindowRect>? {
        val halfGap = (gap.coerceAtLeast(0) + 1) / 2
        val lo = area.left + 260 + halfGap
        val hi = area.right - 260 - halfGap
        if (lo > hi) return null
        val x = divider.coerceIn(lo, hi)
        val left = WindowRect(area.left, area.top, area.left + ((x - halfGap - area.left) and 1.inv()), area.bottom)
        val rightStart = x + halfGap
        val right = WindowRect(rightStart, area.top, rightStart + ((area.right - rightStart) and 1.inv()), area.bottom)
        return left to right
    }

    /** Broad side targets remain reachable while dragging a title bar. Only true
     * corners produce quarters; the top edge must not steal the side targets.
     * The caller gives the task-group rail priority over any snap target. */
    fun detectSnap(area: WindowRect, x: Float, y: Float, density: Float,
        canvasWidth: Int = area.right + (24f * density).roundToInt(),
        canvasHeight: Int = area.bottom + (24f * density).roundToInt()): String? {
        if (area.isEmpty || density <= 0f || x !in 0f..canvasWidth.toFloat() || y !in 0f..canvasHeight.toFloat()) return null
        if (x < area.left - 24f * density) return null
        val side = maxOf(44f * density, area.width * .25f).coerceAtMost(area.width * .33f)
        val edge = (24f * density).coerceAtMost(min(area.width, area.height) * .12f)
        val corner = (44f * density).coerceAtMost(min(area.width, area.height) * .12f)
        val left = x <= area.left + side
        val right = x >= area.right - side
        val leftCorner = x <= area.left + corner
        val rightCorner = x >= area.right - corner
        val top = y <= area.top + edge
        val bottom = y >= area.bottom - edge
        val minimumSplit = 520 + (8 * density).roundToInt()
        val canSplitX = area.width >= minimumSplit
        val canSplitY = area.height >= minimumSplit
        val centerX = (x - area.left) / area.width
        val centerY = (y - area.top) / area.height
        return when {
            canSplitX && canSplitY && leftCorner && y <= area.top + corner -> BridgeProtocol.Presentation.SNAP_TL
            canSplitX && canSplitY && rightCorner && y <= area.top + corner -> BridgeProtocol.Presentation.SNAP_TR
            canSplitX && canSplitY && leftCorner && y >= area.bottom - corner -> BridgeProtocol.Presentation.SNAP_BL
            canSplitX && canSplitY && rightCorner && y >= area.bottom - corner -> BridgeProtocol.Presentation.SNAP_BR
            canSplitX && left -> BridgeProtocol.Presentation.SNAP_LEFT
            canSplitX && right -> BridgeProtocol.Presentation.SNAP_RIGHT
            top -> BridgeProtocol.Presentation.MAXIMIZED
            !bottom && centerX in .43f.. .57f && centerY in .40f.. .60f -> BridgeProtocol.Presentation.MAXIMIZED
            else -> null
        }
    }

    /** The first stage visit fills the work area. Groups use a deterministic non-overlapping
     * layout when possible; small displays fall back to layered full-area windows. */
    fun defaultFrames(ids: List<Int>, area: WindowRect, gap: Int): Map<Int, WindowRect> {
        val unique = ids.distinct()
        if (unique.isEmpty()) return emptyMap()
        if (unique.size == 1) return mapOf(unique.single() to area)
        val count = unique.size
        val columns = if (area.width >= area.height) kotlin.math.ceil(kotlin.math.sqrt(count.toDouble())).toInt() else kotlin.math.sqrt(count.toDouble()).toInt().coerceAtLeast(1)
        val rows = (count + columns - 1) / columns
        val spacing = gap.coerceAtLeast(0)
        if ((area.width - spacing * (columns - 1)) / columns < 260 || (area.height - spacing * (rows - 1)) / rows < 260) {
            // Keep every title bar reachable on constrained canvases instead of stacking
            // identical rectangles. If the canvas is truly at minimum size, no offset fits.
            val stepX = min((area.width - 260).coerceAtLeast(0) / (count - 1), 24)
            val stepY = min((area.height - 260).coerceAtLeast(0) / (count - 1), 36)
            val w = (area.width - stepX * (count - 1)) and 1.inv()
            val h = (area.height - stepY * (count - 1)) and 1.inv()
            return unique.mapIndexed { i, id ->
                val x = area.left + stepX * i
                val y = area.top + stepY * i
                id to WindowRect(x, y, x + w, y + h)
            }.toMap()
        }
        return unique.mapIndexed { index, id ->
            val row = index / columns
            val col = index % columns
            val rowCount = min(columns, count - row * columns)
            val w = area.width - spacing * (rowCount - 1)
            val h = area.height - spacing * (rows - 1)
            val left = area.left + w * col / rowCount + spacing * col
            val top = area.top + h * row / rows + spacing * row
            val right = area.left + w * (col + 1) / rowCount + spacing * col
            val bottom = area.top + h * (row + 1) / rows + spacing * row
            id to WindowRect(left, top, left + ((right - left) and 1.inv()), top + ((bottom - top) and 1.inv()))
        }.toMap()
    }

    fun snap(area: WindowRect, presentation: String, gap: Int): WindowRect {
        val midX = area.left + area.width / 2
        val midY = area.top + area.height / 2
        val g = gap.coerceAtLeast(0) / 2
        val left = WindowRect(area.left, area.top, midX - g, area.bottom)
        val right = WindowRect(midX + g, area.top, area.right, area.bottom)
        val raw = when (presentation) {
            BridgeProtocol.Presentation.SNAP_LEFT -> left
            BridgeProtocol.Presentation.SNAP_RIGHT -> right
            BridgeProtocol.Presentation.SNAP_TL -> left.copy(bottom = midY - g)
            BridgeProtocol.Presentation.SNAP_BL -> left.copy(top = midY + g)
            BridgeProtocol.Presentation.SNAP_TR -> right.copy(bottom = midY - g)
            BridgeProtocol.Presentation.SNAP_BR -> right.copy(top = midY + g)
            else -> area
        }
        return if (raw.width < 260 || raw.height < 260) area
            else raw.copy(right = raw.left + (raw.width and 1.inv()), bottom = raw.top + (raw.height and 1.inv()))
    }

    fun clamp(frame: WindowRect, area: WindowRect): WindowRect {
        val w = frame.width.coerceIn(260.coerceAtMost(area.width), area.width) and 1.inv()
        val h = frame.height.coerceIn(260.coerceAtMost(area.height), area.height) and 1.inv()
        val x = frame.left.coerceIn(area.left, area.right - w)
        val y = frame.top.coerceIn(area.top, area.bottom - h)
        return WindowRect(x, y, x + w, y + h)
    }

    fun resize(base: WindowRect, area: WindowRect, edge: ResizeEdge, dx: Int, dy: Int, density: Float): WindowRect {
        val local = WindowRect(base.left - area.left, base.top - area.top, base.right - area.left, base.bottom - area.top)
        val result = CompositorGeometry.computeResize(local, edge, dx, dy, area.width, area.height, density, 0f,
            flushHorizontalEdges = area.height > area.width)
        return clamp(WindowRect(result.left + area.left, result.top + area.top, result.right + area.left, result.bottom + area.top), area)
    }

    /** Keep existing size where possible, shrink proportionally only when it cannot fit.
     * Even sizes avoid resize-buffer rounding churn. Existing multiwindow layouts keep their relative positions. */
    fun fit(frame: WindowRect, area: WindowRect, center: Boolean): WindowRect {
        if (frame.isEmpty || area.width < 2 || area.height < 2) return frame
        val scale = min(1f, min(area.width.toFloat() / frame.width, area.height.toFloat() / frame.height))
        val w = if (scale == 1f) frame.width else ((frame.width * scale).toInt() and 1.inv()).coerceAtLeast(2)
        val h = if (scale == 1f) frame.height else ((frame.height * scale).toInt() and 1.inv()).coerceAtLeast(2)
        val x = if (center) area.left + (area.width - w) / 2 else frame.left.coerceIn(area.left, area.right - w)
        val y = if (center) area.top + (area.height - h) / 2 else frame.top.coerceIn(area.top, area.bottom - h)
        return WindowRect(x, y, x + w, y + h)
    }
}

internal data class StageLayoutStamp(val area: WindowRect, val members: Set<Int>)
internal data class StageSavedLayout(val area: WindowRect, val frames: Map<Int, WindowRect>, val focusId: Int?, val customized: Boolean)
internal data class StageSplitAssist(
    val groupId: Int,
    val anchorId: Int,
    val occupied: Map<Int, WindowRect>,
    val vacancies: List<WindowRect>,
    val area: WindowRect,
) {
    val anchor: WindowRect get() = occupied.getValue(anchorId)
    val vacant: WindowRect get() = vacancies.first()
}

internal data class StageSplitSelection(
    val assist: StageSplitAssist,
    val appKey: String,
    val target: WindowRect = assist.vacant,
)

internal data class StageFrameAdjustment(val original: WindowRect, val applied: WindowRect) {
    fun restoreIfUnedited(current: WindowRect): WindowRect? = original.takeIf { current == applied }
}
