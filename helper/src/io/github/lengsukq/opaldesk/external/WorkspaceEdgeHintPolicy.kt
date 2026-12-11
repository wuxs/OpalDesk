package io.github.lengsukq.opaldesk.external

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Side of an [ArrangedDisplay] in OpalDesk's local desktop coordinate space. */
enum class WorkspaceEdgeSide { LEFT, TOP, RIGHT, BOTTOM }

/**
 * A joined workspace edge the pointer is currently touching, plus the display it leads to.
 *
 * [joinStartFraction] / [joinEndFraction] are the portion of the active display's edge that is
 * actually flush with [targetDisplayId] (fractions of the active edge, e.g. `0.0`..`1.0` of its
 * height for [WorkspaceEdgeSide.LEFT]/[WorkspaceEdgeSide.RIGHT]). [entryFraction] is where the same
 * pointer position would land on the neighbour's opposite edge, so mixed display sizes still map
 * coherently.
 */
data class WorkspaceEdgeTarget(
    val edge: WorkspaceEdgeSide,
    val targetDisplayId: Int,
    val targetLabel: String,
    val targetEntryEdge: WorkspaceEdgeSide,
    val entryFraction: Float,
    val joinStartFraction: Float,
    val joinEndFraction: Float,
) {
    val isExternalTarget: Boolean get() = targetDisplayId != 0
}

/**
 * Pure geometry behind the opt-in **workspace edge hint** prototype ("物理鼠标边缘穿越提示").
 *
 * The hint is deliberately a *local, descriptive* interaction: while the pointer is inside
 * OpalDesk's own foreground workspace it reports which saved-arrangement neighbour is joined at the
 * touched edge. It never routes, injects, captures or rebinds input, and never changes Android's
 * display topology; crossing remains an explicit user action through the existing manual switch.
 *
 * Only flush (zero-gap) edges count, and the pointer must lie inside the neighbour's span on the
 * shared edge. That keeps the mapping coherent when displays have different heights/widths or are
 * centre/end aligned: the outer part of a short edge does not claim a neighbour that the cursor
 * would not actually enter.
 *
 * Coordinates are desktop pixels from [ArrangedDisplay], so callers first map the Compose pointer
 * position into the active display with [pointerToDesktop].
 */
object WorkspaceEdgeHintPolicy {
    const val MIN_BAND_PX = 1
    const val MAX_BAND_PX = 160

    /**
     * Nearest **eligible joined** edge under `(pointerX, pointerY)`, or `null` when no edge within
     * the band has a flush neighbour at the pointer's perpendicular position.
     *
     * Edges are considered nearest-first, but an edge that is merely close with no joined neighbour
     * is skipped: at a corner where the geometrically nearest edge is unjoined, a slightly farther
     * but actually joined edge still resolves instead of the hint going blank.
     *
     * Ties (exact corners) resolve deterministically by [WorkspaceEdgeSide] declaration order with a
     * strictly smaller distance, so the same pointer sample always yields the same edge.
     *
     * [bandXPx] applies to LEFT/RIGHT and [bandYPx] to TOP/BOTTOM. Callers convert their window-space
     * band with [displayBandPx] when the workspace canvas is scaled relative to the display's
     * reported pixel size, so edge detection stays consistent under display scaling.
     */
    fun findTarget(
        layout: List<ArrangedDisplay>,
        activeDisplayId: Int,
        pointerX: Int,
        pointerY: Int,
        bandXPx: Int,
        bandYPx: Int,
        allowFullEdgeFallback: Boolean = false,
    ): WorkspaceEdgeTarget? {
        val active = layout.firstOrNull { it.displayId == activeDisplayId } ?: return null
        if (active.widthPx <= 0 || active.heightPx <= 0) return null
        if (pointerX < active.x || pointerX >= active.right) return null
        if (pointerY < active.y || pointerY >= active.bottom) return null

        val candidates = WorkspaceEdgeSide.values()
            .map { side -> side to edgeDistance(side, active, pointerX, pointerY) }
            .filter { (side, distance) ->
                // A zero/invalid band for an axis disables that axis entirely; an exact edge pixel
                // must not count when the caller could not compute a usable band.
                when (side) {
                    WorkspaceEdgeSide.LEFT, WorkspaceEdgeSide.RIGHT ->
                        bandXPx >= MIN_BAND_PX && distance <= bandXPx
                    WorkspaceEdgeSide.TOP, WorkspaceEdgeSide.BOTTOM ->
                        bandYPx >= MIN_BAND_PX && distance <= bandYPx
                }
            }
            .sortedWith(compareBy({ it.second }, { it.first.ordinal }))

        for ((edge, _) in candidates) {
            val flushNeighbors = layout.filter {
                it.displayId != active.displayId &&
                    it.widthPx > 0 &&
                    it.heightPx > 0 &&
                    it.isJoinedTo(active, edge)
            }
            if (flushNeighbors.isEmpty()) continue

            val strictTarget = flushNeighbors
                .filter { it.ownsPerpendicular(edge, pointerX, pointerY) }
                .minByOrNull { it.displayId }

            if (!allowFullEdgeFallback) {
                val target = strictTarget ?: continue
                return WorkspaceEdgeTarget(
                    edge = edge,
                    targetDisplayId = target.displayId,
                    targetLabel = target.label,
                    targetEntryEdge = edge.opposite(),
                    entryFraction = entryFraction(edge, target, pointerX, pointerY),
                    joinStartFraction = joinStartFraction(active, target, edge),
                    joinEndFraction = joinEndFraction(active, target, edge),
                )
            }

            // Full-edge mode (used by automatic mouse crossing):
            // - Single flush neighbor whose perpendicular span does not cover all of `active`
            //   (e.g. 3200x2136 tablet next to 1920x1080 monitor): map 0%..100% of `active`'s
            //   shared edge smoothly and monotonically onto 0%..100% of `target`'s opposite edge.
            // - Single flush neighbor that fully contains `active`'s perpendicular span (e.g.
            //   crossing back from 1080p monitor to taller tablet): preserve physical alignment.
            // - Multiple stacked neighbors on the same edge: pick strict owner first, else nearest.
            if (flushNeighbors.size == 1) {
                val target = flushNeighbors[0]
                val activeWithinTarget = activeWithinTargetPerpendicularSpan(active, target, edge)
                val frac = if (activeWithinTarget) {
                    entryFraction(edge, target, pointerX, pointerY)
                } else {
                    proportionalActiveEdgeFraction(edge, active, pointerX, pointerY)
                }
                return WorkspaceEdgeTarget(
                    edge = edge,
                    targetDisplayId = target.displayId,
                    targetLabel = target.label,
                    targetEntryEdge = edge.opposite(),
                    entryFraction = frac,
                    joinStartFraction = 0f,
                    joinEndFraction = 1f,
                )
            }

            val target = strictTarget
                ?: flushNeighbors.minWithOrNull(
                    compareBy<ArrangedDisplay> { perpendicularDistanceToSpan(it, edge, pointerX, pointerY) }
                        .thenBy { it.displayId },
                )
                ?: continue
            return WorkspaceEdgeTarget(
                edge = edge,
                targetDisplayId = target.displayId,
                targetLabel = target.label,
                targetEntryEdge = edge.opposite(),
                entryFraction = entryFraction(edge, target, pointerX, pointerY),
                joinStartFraction = joinStartFraction(active, target, edge),
                joinEndFraction = joinEndFraction(active, target, edge),
            )
        }
        return null
    }

    /** Convenience overload for a symmetric band (used by tests and simple callers). */
    fun findTarget(
        layout: List<ArrangedDisplay>,
        activeDisplayId: Int,
        pointerX: Int,
        pointerY: Int,
        bandPx: Int,
    ): WorkspaceEdgeTarget? =
        findTarget(layout, activeDisplayId, pointerX, pointerY, bandPx, bandPx)

    /**
     * Converts a band measured in workspace-window pixels into the display's saved pixel space.
     *
     * The workspace canvas is not guaranteed to have the same pixel extent as the arrangement's
     * `Display.Mode` size (density/UI scaling, external monitor scale). Comparing a window-pixel band
     * directly against desktop pixels would shrink or grow the effective edge band under scaling;
     * this keeps the same physical-distance band on both axes. Returns `0` for unusable input.
     */
    fun displayBandPx(windowBandPx: Int, windowExtentPx: Int, displayExtentPx: Int): Int {
        if (windowBandPx < MIN_BAND_PX || windowExtentPx <= 0 || displayExtentPx <= 0) return 0
        val scaled = (windowBandPx.toLong() * displayExtentPx) / windowExtentPx
        return scaled.coerceIn(1L, displayExtentPx.toLong()).toInt()
    }

    /**
     * Target to draw: the live hit, or the last hit while the pointer is on the badge's own buttons
     * (the badge sits inside the band, so moving onto it would otherwise hide the hint mid-click).
     */
    fun visibleTarget(
        current: WorkspaceEdgeTarget?,
        retained: WorkspaceEdgeTarget?,
        badgeHovered: Boolean,
    ): WorkspaceEdgeTarget? = current ?: retained?.takeIf { badgeHovered }

    /**
     * Maps a normalised workspace pointer position onto [active]'s saved desktop rectangle.
     *
     * Returns `null` for non-finite or out-of-bounds fractions instead of clamping: a pointer that
     * leaves the window (for example while a mouse button is held and the platform reports drag
     * positions outside the surface) is a leave, not a pointer standing on the edge.
     */
    fun pointerToDesktop(active: ArrangedDisplay, xFraction: Float, yFraction: Float): Pair<Int, Int>? {
        if (!xFraction.isFinite() || !yFraction.isFinite()) return null
        if (xFraction < 0f || xFraction > 1f || yFraction < 0f || yFraction > 1f) return null
        if (active.widthPx <= 0 || active.heightPx <= 0) return null
        val x = active.x + (xFraction * (active.widthPx - 1)).roundToInt()
        val y = active.y + (yFraction * (active.heightPx - 1)).roundToInt()
        if (x < active.x || x >= active.right || y < active.y || y >= active.bottom) return null
        return x to y
    }

    private fun edgeDistance(
        side: WorkspaceEdgeSide,
        active: ArrangedDisplay,
        pointerX: Int,
        pointerY: Int,
    ): Int = when (side) {
        WorkspaceEdgeSide.LEFT -> pointerX - active.x
        WorkspaceEdgeSide.TOP -> pointerY - active.y
        WorkspaceEdgeSide.RIGHT -> active.right - 1 - pointerX
        WorkspaceEdgeSide.BOTTOM -> active.bottom - 1 - pointerY
    }

    /** Neighbour must touch the active display exactly, not across a gap in the saved layout. */
    private fun ArrangedDisplay.isJoinedTo(active: ArrangedDisplay, edge: WorkspaceEdgeSide): Boolean =
        when (edge) {
            WorkspaceEdgeSide.LEFT -> right == active.x
            WorkspaceEdgeSide.RIGHT -> x == active.right
            WorkspaceEdgeSide.TOP -> bottom == active.y
            WorkspaceEdgeSide.BOTTOM -> y == active.bottom
        }

    /** Mixed-size coherent mapping: only the shared part of the edge belongs to the neighbour. */
    private fun ArrangedDisplay.ownsPerpendicular(
        edge: WorkspaceEdgeSide,
        pointerX: Int,
        pointerY: Int,
    ): Boolean = when (edge) {
        WorkspaceEdgeSide.LEFT, WorkspaceEdgeSide.RIGHT -> pointerY >= y && pointerY < bottom
        WorkspaceEdgeSide.TOP, WorkspaceEdgeSide.BOTTOM -> pointerX >= x && pointerX < right
    }

    private fun entryFraction(
        edge: WorkspaceEdgeSide,
        target: ArrangedDisplay,
        pointerX: Int,
        pointerY: Int,
    ): Float = when (edge) {
        WorkspaceEdgeSide.LEFT, WorkspaceEdgeSide.RIGHT ->
            ((pointerY - target.y).toFloat() / target.heightPx).coerceIn(0f, 1f)
        WorkspaceEdgeSide.TOP, WorkspaceEdgeSide.BOTTOM ->
            ((pointerX - target.x).toFloat() / target.widthPx).coerceIn(0f, 1f)
    }

    private fun proportionalActiveEdgeFraction(
        edge: WorkspaceEdgeSide,
        active: ArrangedDisplay,
        pointerX: Int,
        pointerY: Int,
    ): Float = when (edge) {
        WorkspaceEdgeSide.LEFT, WorkspaceEdgeSide.RIGHT ->
            ((pointerY - active.y).toFloat() / active.heightPx).coerceIn(0f, 1f)
        WorkspaceEdgeSide.TOP, WorkspaceEdgeSide.BOTTOM ->
            ((pointerX - active.x).toFloat() / active.widthPx).coerceIn(0f, 1f)
    }

    private fun activeWithinTargetPerpendicularSpan(
        active: ArrangedDisplay,
        target: ArrangedDisplay,
        edge: WorkspaceEdgeSide,
    ): Boolean = when (edge) {
        WorkspaceEdgeSide.LEFT, WorkspaceEdgeSide.RIGHT ->
            active.y >= target.y && active.bottom <= target.bottom
        WorkspaceEdgeSide.TOP, WorkspaceEdgeSide.BOTTOM ->
            active.x >= target.x && active.right <= target.right
    }

    private fun perpendicularDistanceToSpan(
        cand: ArrangedDisplay,
        edge: WorkspaceEdgeSide,
        pointerX: Int,
        pointerY: Int,
    ): Int = when (edge) {
        WorkspaceEdgeSide.LEFT, WorkspaceEdgeSide.RIGHT -> when {
            pointerY < cand.y -> cand.y - pointerY
            pointerY >= cand.bottom -> pointerY - (cand.bottom - 1)
            else -> 0
        }
        WorkspaceEdgeSide.TOP, WorkspaceEdgeSide.BOTTOM -> when {
            pointerX < cand.x -> cand.x - pointerX
            pointerX >= cand.right -> pointerX - (cand.right - 1)
            else -> 0
        }
    }

    private fun joinStartFraction(
        active: ArrangedDisplay,
        target: ArrangedDisplay,
        edge: WorkspaceEdgeSide,
    ): Float = when (edge) {
        WorkspaceEdgeSide.LEFT, WorkspaceEdgeSide.RIGHT ->
            (max(active.y, target.y) - active.y).toFloat() / active.heightPx
        WorkspaceEdgeSide.TOP, WorkspaceEdgeSide.BOTTOM ->
            (max(active.x, target.x) - active.x).toFloat() / active.widthPx
    }

    private fun joinEndFraction(
        active: ArrangedDisplay,
        target: ArrangedDisplay,
        edge: WorkspaceEdgeSide,
    ): Float = when (edge) {
        WorkspaceEdgeSide.LEFT, WorkspaceEdgeSide.RIGHT ->
            (min(active.bottom, target.bottom) - active.y).toFloat() / active.heightPx
        WorkspaceEdgeSide.TOP, WorkspaceEdgeSide.BOTTOM ->
            (min(active.right, target.right) - active.x).toFloat() / active.widthPx
    }

    private fun WorkspaceEdgeSide.opposite(): WorkspaceEdgeSide = when (this) {
        WorkspaceEdgeSide.LEFT -> WorkspaceEdgeSide.RIGHT
        WorkspaceEdgeSide.RIGHT -> WorkspaceEdgeSide.LEFT
        WorkspaceEdgeSide.TOP -> WorkspaceEdgeSide.BOTTOM
        WorkspaceEdgeSide.BOTTOM -> WorkspaceEdgeSide.TOP
    }
}
