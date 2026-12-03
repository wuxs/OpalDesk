package io.github.lengsukq.opaldesk.external

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Axis-aligned rectangle inside OpalDesk's local extended-desktop coordinate space.
 */
data class ArrangementBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = max(0, right - left)
    val height: Int get() = max(0, bottom - top)
    val isEmpty: Boolean get() = width == 0 || height == 0
}

/**
 * One physical (or virtual) display placed on OpalDesk's local extended-desktop canvas.
 *
 * [displayId] mirrors `android.view.Display.getDisplayId()`; the built-in tablet panel is `0`.
 */
data class ArrangedDisplay(
    val displayId: Int,
    val widthPx: Int,
    val heightPx: Int,
    val x: Int = 0,
    val y: Int = 0,
    val label: String = "",
) {
    val right: Int get() = x + widthPx
    val bottom: Int get() = y + heightPx
    val centerX: Int get() = x + widthPx / 2
    val centerY: Int get() = y + heightPx / 2
    val bounds: ArrangementBounds get() = ArrangementBounds(x, y, right, bottom)

    fun contains(px: Int, py: Int): Boolean = px >= x && px < right && py >= y && py < bottom

    fun overlaps(other: ArrangedDisplay): Boolean =
        x < other.right && other.x < right && y < other.bottom && other.y < bottom
}

/** Direction in which a display is placed relative to an anchor display. */
enum class ArrangementDirection { LEFT, RIGHT, ABOVE, BELOW }

/**
 * Gesture-scoped drag state, bound to the reconciled display topology it started on.
 *
 * A display hotplug during a drag replaces the reconciled layout. Committing or rolling back the
 * gesture's snapshot afterwards would persist/resurrect a topology that no longer exists, so both
 * outcomes are gated on the topology revision still matching.
 */
data class ArrangementDragSession(
    val revision: Long,
    val snapshot: List<ArrangedDisplay>,
) {
    fun isCurrent(currentRevision: Long): Boolean = revision == currentRevision

    /** Layout to persist on drop, or `null` when the topology changed under the gesture. */
    fun commitResult(currentRevision: Long, current: List<ArrangedDisplay>): List<ArrangedDisplay>? =
        if (isCurrent(currentRevision)) current else null

    /** Layout to restore on cancel, or `null` when the stale snapshot must be dropped. */
    fun cancelResult(currentRevision: Long): List<ArrangedDisplay>? =
        if (isCurrent(currentRevision)) snapshot else null
}

/** Perpendicular alignment used when one display is placed next to another. */
enum class ArrangementAlignment { START, CENTER, END }

/**
 * Immutable desktop -> preview-canvas mapping (uniform scale + centring padding).
 *
 * A drag gesture freezes one instance for its whole lifetime: recomputing it per frame would both
 * rescale the preview and (because the old `pointerInput` key included the scale) restart the
 * gesture mid-drag.
 */
data class ArrangementPreviewTransform(
    val bounds: ArrangementBounds,
    val scale: Float,
    val offsetX: Float,
    val offsetY: Float,
) {
    fun leftPx(display: ArrangedDisplay): Float = offsetX + (display.x - bounds.left) * scale

    fun topPx(display: ArrangedDisplay): Float = offsetY + (display.y - bounds.top) * scale

    fun widthPx(display: ArrangedDisplay): Float = display.widthPx * scale

    fun heightPx(display: ArrangedDisplay): Float = display.heightPx * scale

    /** Converts a preview-space drag delta back into desktop pixels. */
    fun desktopDelta(px: Float): Int = (px / scale).roundToInt()
}

/**
 * Pure JVM-testable geometry for the local physical-display arrangement ("显示器排列"):
 * side-by-side / stacked relative placement, edge snapping, overlap-free dragging, persistence,
 * and reconciliation against the displays that are physically connected right now.
 *
 * This is a **local logical layout** only. It never injects input events and does not change
 * Android's own input routing: whether the platform cursor may cross physical displays remains a
 * platform/OEM capability, independent of this arrangement.
 */
object DisplayArrangementPolicy {
    const val MIN_EDGE_PX = 320
    const val MAX_EDGE_PX = 8192
    const val MAX_DISPLAYS = 6
    const val SNAP_THRESHOLD_PX = 64
    const val LABEL_MAX_CHARS = 24

    private const val COORD_LIMIT_PX = MAX_EDGE_PX * MAX_DISPLAYS

    /**
     * Drops invalid/duplicate ids, clamps leaders to sane physical sizes, sanitizes labels and
     * returns a stable id-ordered layout so serialization stays deterministic.
     */
    fun sanitize(raw: List<ArrangedDisplay>): List<ArrangedDisplay> =
        raw.asSequence()
            .filter { it.displayId >= 0 }
            .distinctBy { it.displayId }
            .sortedBy { it.displayId }
            .take(MAX_DISPLAYS)
            .map { display ->
                display.copy(
                    widthPx = display.widthPx.coerceIn(MIN_EDGE_PX, MAX_EDGE_PX),
                    heightPx = display.heightPx.coerceIn(MIN_EDGE_PX, MAX_EDGE_PX),
                    x = display.x.coerceIn(-COORD_LIMIT_PX, COORD_LIMIT_PX),
                    y = display.y.coerceIn(-COORD_LIMIT_PX, COORD_LIMIT_PX),
                    label = sanitizeLabel(display.label),
                )
            }
            .toList()

    fun sanitizeLabel(raw: String): String =
        raw.trim()
            .replace("|", "")
            .replace("\n", " ")
            .replace("\r", " ")
            .take(LABEL_MAX_CHARS)

    /** Union rectangle of every display; empty layout collapses to `(0,0)-(0,0)`. */
    fun bounds(displays: List<ArrangedDisplay>): ArrangementBounds {
        if (displays.isEmpty()) return ArrangementBounds(0, 0, 0, 0)
        return ArrangementBounds(
            left = displays.minOf { it.x },
            top = displays.minOf { it.y },
            right = displays.maxOf { it.right },
            bottom = displays.maxOf { it.bottom },
        )
    }

    /** Shifts the whole layout so the union starts at the origin (persisted coordinates stay small). */
    fun normalize(displays: List<ArrangedDisplay>): List<ArrangedDisplay> {
        if (displays.isEmpty()) return emptyList()
        val minX = displays.minOf { it.x }
        val minY = displays.minOf { it.y }
        if (minX == 0 && minY == 0) return displays
        return displays.map { it.copy(x = it.x - minX, y = it.y - minY) }
    }

    /** Display underneath a desktop-space point, or `null` for the gap between displays. */
    fun hitTest(displays: List<ArrangedDisplay>, px: Int, py: Int): ArrangedDisplay? =
        displays.firstOrNull { it.contains(px, py) }

    /** Left-to-right, top-aligned default layout used on first run and after "重置". */
    fun defaultArrangement(displays: List<ArrangedDisplay>): List<ArrangedDisplay> {
        var cursorX = 0
        return sanitize(displays).map { display ->
            val placed = display.copy(x = cursorX, y = 0)
            cursorX += display.widthPx
            placed
        }
    }

    /**
     * Places [displayId] directly against one edge of [anchorId], aligned on the perpendicular
     * axis — the Windows/macOS "position this display to the left/right/above/below" behaviour.
     * The result never overlaps another display.
     */
    fun placeRelative(
        displays: List<ArrangedDisplay>,
        displayId: Int,
        anchorId: Int,
        direction: ArrangementDirection,
        alignment: ArrangementAlignment = ArrangementAlignment.CENTER,
    ): List<ArrangedDisplay> {
        val moving = displays.firstOrNull { it.displayId == displayId } ?: return displays
        val anchor = displays.firstOrNull { it.displayId == anchorId } ?: return displays
        if (moving.displayId == anchor.displayId) return displays

        val perpendicular = when (direction) {
            ArrangementDirection.LEFT, ArrangementDirection.RIGHT ->
                alignedOffset(anchor.y, anchor.heightPx, moving.heightPx, alignment)
            ArrangementDirection.ABOVE, ArrangementDirection.BELOW ->
                alignedOffset(anchor.x, anchor.widthPx, moving.widthPx, alignment)
        }
        val placed = when (direction) {
            ArrangementDirection.LEFT -> moving.copy(x = anchor.x - moving.widthPx, y = perpendicular)
            ArrangementDirection.RIGHT -> moving.copy(x = anchor.right, y = perpendicular)
            ArrangementDirection.ABOVE -> moving.copy(x = perpendicular, y = anchor.y - moving.heightPx)
            ArrangementDirection.BELOW -> moving.copy(x = perpendicular, y = anchor.bottom)
        }
        return replace(displays, settle(placed, displays.filterNot { it.displayId == displayId }))
    }

    /**
     * Infers the current relative [ArrangementDirection] and perpendicular [ArrangementAlignment]
     * of [displayId] relative to [anchorId], keeping UI segmented controls strictly synchronized
     * with the actual layout (default/reset, dragged, or relative-placed).
     */
    fun inferRelativePlacement(
        displays: List<ArrangedDisplay>,
        displayId: Int,
        anchorId: Int,
    ): Pair<ArrangementDirection, ArrangementAlignment> {
        val moving = displays.firstOrNull { it.displayId == displayId }
            ?: return ArrangementDirection.RIGHT to ArrangementAlignment.START
        val anchor = displays.firstOrNull { it.displayId == anchorId }
            ?: return ArrangementDirection.RIGHT to ArrangementAlignment.START
        if (moving.displayId == anchor.displayId) {
            return ArrangementDirection.RIGHT to ArrangementAlignment.START
        }
        val direction = when {
            moving.right <= anchor.x -> ArrangementDirection.LEFT
            moving.x >= anchor.right -> ArrangementDirection.RIGHT
            moving.bottom <= anchor.y -> ArrangementDirection.ABOVE
            moving.y >= anchor.bottom -> ArrangementDirection.BELOW
            else -> {
                val dx = moving.centerX - anchor.centerX
                val dy = moving.centerY - anchor.centerY
                if (abs(dx) >= abs(dy)) {
                    if (dx < 0) ArrangementDirection.LEFT else ArrangementDirection.RIGHT
                } else {
                    if (dy < 0) ArrangementDirection.ABOVE else ArrangementDirection.BELOW
                }
            }
        }
        val (anchorOrigin, anchorSize, movingOrigin, movingSize) = when (direction) {
            ArrangementDirection.LEFT, ArrangementDirection.RIGHT ->
                intArrayOf(anchor.y, anchor.heightPx, moving.y, moving.heightPx)
            ArrangementDirection.ABOVE, ArrangementDirection.BELOW ->
                intArrayOf(anchor.x, anchor.widthPx, moving.x, moving.widthPx)
        }
        val alignment = listOf(
            ArrangementAlignment.START,
            ArrangementAlignment.CENTER,
            ArrangementAlignment.END,
        ).minBy { candidate ->
            abs(movingOrigin - alignedOffset(anchorOrigin, anchorSize, movingSize, candidate))
        }
        return direction to alignment
    }

    /**
     * Free-form drag target in desktop space. Edges within [SNAP_THRESHOLD_PX] of a neighbour
     * snap flush (adjacent sides and aligned edges), and the result is pushed out of any overlap.
     */
    fun moveTo(displays: List<ArrangedDisplay>, displayId: Int, x: Int, y: Int): List<ArrangedDisplay> {
        val moving = displays.firstOrNull { it.displayId == displayId } ?: return displays
        val others = displays.filterNot { it.displayId == displayId }

        val snappedY = snapCandidate(
            proposed = y,
            candidates = others
                .filter { spansOverlap(x, moving.widthPx, it.x, it.widthPx) }
                .flatMap { listOf(it.y, it.bottom - moving.heightPx, it.bottom, it.y - moving.heightPx) },
        ) ?: y
        val snappedX = snapCandidate(
            proposed = x,
            candidates = others
                .filter { spansOverlap(snappedY, moving.heightPx, it.y, it.heightPx) }
                .flatMap { listOf(it.x, it.right - moving.widthPx, it.right, it.x - moving.widthPx) },
        ) ?: x
        return replace(displays, settle(moving.copy(x = snappedX, y = snappedY), others))
    }

    /**
     * Windows-style drop snap: pulls [displayId] flush against the nearest side of its closest
     * neighbour without overlapping any display, ensuring no accidental air-gap breaks automatic
     * mouse edge-crossing after a free-form drag.
     */
    fun snapFlushToNearestNeighbour(displays: List<ArrangedDisplay>, displayId: Int): List<ArrangedDisplay> {
        val moving = displays.firstOrNull { it.displayId == displayId } ?: return displays
        val others = displays.filterNot { it.displayId == displayId }
        if (others.isEmpty()) return displays

        // Already flush with at least one neighbour -> keep exact dragged alignment.
        val alreadyFlush = others.any { other ->
            moving.right == other.x ||
                moving.x == other.right ||
                moving.bottom == other.y ||
                moving.y == other.bottom
        }
        if (alreadyFlush && others.none { moving.overlaps(it) }) return displays

        var best: ArrangedDisplay? = null
        var bestCost = Int.MAX_VALUE
        fun consider(candidate: ArrangedDisplay) {
            if (others.any { candidate.overlaps(it) }) return
            val cost = abs(candidate.x - moving.x) + abs(candidate.y - moving.y)
            if (cost < bestCost) {
                bestCost = cost
                best = candidate
            }
        }
        for (other in others) {
            val clampedY = moving.y.coerceIn(other.y - moving.heightPx + 1, other.bottom - 1)
            val clampedX = moving.x.coerceIn(other.x - moving.widthPx + 1, other.right - 1)
            consider(moving.copy(x = other.x - moving.widthPx, y = clampedY))
            consider(moving.copy(x = other.right, y = clampedY))
            consider(moving.copy(x = clampedX, y = other.y - moving.heightPx))
            consider(moving.copy(x = clampedX, y = other.bottom))
        }
        val snapped = best ?: settle(moving, others)
        return replace(displays, snapped)
    }

    /**
     * Merges a persisted arrangement with the displays connected right now: saved positions are
     * restored, sizes follow current hardware modes, new displays are appended to the right, and
     * disconnected displays are dropped.
     */
    fun reconcile(persisted: List<ArrangedDisplay>, connected: List<ArrangedDisplay>): List<ArrangedDisplay> {
        val current = sanitize(connected)
        if (current.isEmpty()) return emptyList()
        val savedById = sanitize(persisted).associateBy { it.displayId }
        val restored = current.mapNotNull { display ->
            savedById[display.displayId]?.let { saved -> display.copy(x = saved.x, y = saved.y) }
        }
        var cursorX = if (restored.isEmpty()) 0 else bounds(restored).right
        val settled = ArrayList<ArrangedDisplay>(current.size)
        for (display in current) {
            val saved = savedById[display.displayId]
            val placed = if (saved != null) {
                display.copy(x = saved.x, y = saved.y)
            } else {
                val fresh = display.copy(x = cursorX, y = 0)
                cursorX += display.widthPx
                fresh
            }
            settled += settle(placed, settled)
        }
        return normalize(settled)
    }

    /** Uniform scale that fits the whole arrangement into an available preview area. */
    fun fitScale(bounds: ArrangementBounds, availableWidth: Float, availableHeight: Float): Float =
        if (bounds.isEmpty || availableWidth <= 0f || availableHeight <= 0f) {
            1f
        } else {
            min(availableWidth / bounds.width, availableHeight / bounds.height)
        }

    /**
     * Builds the desktop -> preview mapping for [bounds]. Callers capture this once at gesture start
     * and keep using it until the gesture ends, so dragging never rescales or re-centres the canvas.
     */
    fun previewTransform(
        bounds: ArrangementBounds,
        availableWidth: Float,
        availableHeight: Float,
        fillFraction: Float = 0.94f,
    ): ArrangementPreviewTransform {
        val safeFill = fillFraction.coerceIn(0.1f, 1f)
        val rawScale = fitScale(bounds, availableWidth * safeFill, availableHeight * safeFill)
        val safeScale = if (rawScale.isFinite() && rawScale > 0f) rawScale.coerceAtLeast(0.0001f) else 1f
        return ArrangementPreviewTransform(
            bounds = bounds,
            scale = safeScale,
            offsetX = (availableWidth - bounds.width * safeScale) / 2f,
            offsetY = (availableHeight - bounds.height * safeScale) / 2f,
        )
    }

    /**
     * Native mode dimensions rotated into the orientation the user actually sees: a portrait
     * monitor reports 1080x1920 for a 90/270 degree rotation, and `Display.Mode` never swaps them.
     */
    fun orientedDisplaySize(widthPx: Int, heightPx: Int, rotationDegrees: Int): Pair<Int, Int> {
        val normalized = ((rotationDegrees % 360) + 360) % 360
        return if (normalized == 90 || normalized == 270) heightPx to widthPx else widthPx to heightPx
    }

    /**
     * Whether a `DisplayManager` entry belongs in the arrangement preview.
     *
     * Delegates the physical/private/virtual decision to [ExternalDisplayPolicy] so OpalDesk's own
     * `OpalWin-*` virtual displays and other private surfaces never leak into the layout. The
     * built-in panel is always retained, even while its screen is off, so the arrangement keeps a
     * stable anchor instead of collapsing to the external display alone.
     *
     * [displayType] is best-effort: `android.view.Display` exposes no public type accessor (verified
     * against the platform `android.jar`; `getType()` is not public API), so callers pass
     * [ExternalDisplayPolicy.TYPE_UNKNOWN] and rely on [ExternalDisplayPolicy]'s name heuristics
     * plus the public `FLAG_PRIVATE` / `FLAG_PRESENTATION` bits. Using reflection or hidden APIs to
     * recover the real type is deliberately avoided.
     */
    fun isArrangementEligible(
        displayId: Int,
        name: String?,
        flags: Int,
        state: Int,
        isValid: Boolean = true,
        displayType: Int = ExternalDisplayPolicy.TYPE_UNKNOWN,
    ): Boolean {
        if (!isValid) return false
        if (displayId == ExternalDisplayPolicy.DEFAULT_DISPLAY_ID) return true
        if (displayId < 0) return false
        return ExternalDisplayPolicy.classifyExternalDisplay(
            displayId = displayId,
            isValid = isValid,
            name = name,
            flags = flags,
            state = state,
            displayType = displayType,
        ) != null
    }

    /**
     * Keeps the selection on a display that still exists: a disconnected or reset display must never
     * leave the card pointing at an id that is no longer part of the layout.
     */
    fun resolveSelectedDisplayId(layout: List<ArrangedDisplay>, current: Int): Int =
        if (layout.any { it.displayId == current }) current else layout.firstOrNull()?.displayId ?: current

    fun serialize(displays: List<ArrangedDisplay>): String =
        sanitize(displays).joinToString("\n") { display ->
            "${display.displayId}|${display.widthPx}|${display.heightPx}|" +
                "${display.x}|${display.y}|${display.label}"
        }

    fun parse(raw: String?): List<ArrangedDisplay> {
        if (raw.isNullOrBlank()) return emptyList()
        val parsed = ArrayList<ArrangedDisplay>()
        for (line in raw.lineSequence()) {
            val parts = line.trim().split('|')
            if (parts.size < 5) continue
            val displayId = parts[0].toIntOrNull() ?: continue
            val width = parts[1].toIntOrNull() ?: continue
            val height = parts[2].toIntOrNull() ?: continue
            val x = parts[3].toIntOrNull() ?: continue
            val y = parts[4].toIntOrNull() ?: continue
            parsed += ArrangedDisplay(displayId, width, height, x, y, parts.getOrNull(5).orEmpty())
        }
        return sanitize(parsed)
    }

    private fun alignedOffset(
        anchorStart: Int,
        anchorSpan: Int,
        movingSpan: Int,
        alignment: ArrangementAlignment,
    ): Int = when (alignment) {
        ArrangementAlignment.START -> anchorStart
        ArrangementAlignment.CENTER -> anchorStart + (anchorSpan - movingSpan) / 2
        ArrangementAlignment.END -> anchorStart + anchorSpan - movingSpan
    }

    private fun spansOverlap(aStart: Int, aSpan: Int, bStart: Int, bSpan: Int): Boolean =
        aStart < bStart + bSpan && bStart < aStart + aSpan

    private fun snapCandidate(proposed: Int, candidates: List<Int>): Int? =
        candidates.filter { abs(it - proposed) <= SNAP_THRESHOLD_PX }.minByOrNull { abs(it - proposed) }

    /**
     * Pushes [moving] to the cheapest overlap-free slot against [others]; falls back to the right
     * of the whole layout, which is always free.
     */
    private fun settle(moving: ArrangedDisplay, others: List<ArrangedDisplay>): ArrangedDisplay {
        if (others.none { moving.overlaps(it) }) return moving
        var best: ArrangedDisplay? = null
        var bestCost = Int.MAX_VALUE
        fun consider(candidate: ArrangedDisplay) {
            if (others.any { candidate.overlaps(it) }) return
            val cost = abs(candidate.x - moving.x) + abs(candidate.y - moving.y)
            if (cost < bestCost) {
                bestCost = cost
                best = candidate
            }
        }
        for (other in others) {
            consider(moving.copy(x = other.x - moving.widthPx))
            consider(moving.copy(x = other.right))
            consider(moving.copy(y = other.y - moving.heightPx))
            consider(moving.copy(y = other.bottom))
        }
        return best ?: moving.copy(x = others.maxOf { it.right })
    }

    private fun replace(displays: List<ArrangedDisplay>, updated: ArrangedDisplay): List<ArrangedDisplay> =
        displays.map { if (it.displayId == updated.displayId) updated else it }
}
