package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.protocol.BridgeProtocol
import io.github.lengsukq.opaldesk.protocol.WindowRect

/** Pure geometry: a vacant slot is a valid window rectangle, never an overlapping L-shaped window. */
internal object StageVacancyPolicy {
    private val quarterPresentations = listOf(
        BridgeProtocol.Presentation.SNAP_TL, BridgeProtocol.Presentation.SNAP_TR,
        BridgeProtocol.Presentation.SNAP_BL, BridgeProtocol.Presentation.SNAP_BR,
    )

    fun isQuarter(presentation: String) = presentation in quarterPresentations

    fun quarters(area: WindowRect, gap: Int): List<WindowRect> =
        quarterPresentations.map { StageWorkspaceLayout.snap(area, it, gap) }
            .takeIf { it.distinct().size == 4 && it.none { frame -> frame == area } }.orEmpty()

    fun overlaps(a: WindowRect, b: WindowRect): Boolean =
        a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom

    fun disjoint(frames: Collection<WindowRect>): Boolean {
        val list = frames.toList()
        return list.indices.all { i -> (0 until i).none { j -> overlaps(list[i], list[j]) } }
    }

    /** Rectangular strips around arbitrary remembered windows. Bound the search to
     * their edges; candidates are evaluated only for a layout transaction. */
    fun freeRectangles(area: WindowRect, occupied: Collection<WindowRect>, gap: Int): List<WindowRect> {
        val spacing = gap.coerceAtLeast(0)
        val xs = (listOf(area.left, area.right) + occupied.flatMap {
            listOf((it.left - spacing).coerceIn(area.left, area.right), (it.right + spacing).coerceIn(area.left, area.right))
        }).distinct().sorted()
        val ys = (listOf(area.top, area.bottom) + occupied.flatMap {
            listOf((it.top - spacing).coerceIn(area.top, area.bottom), (it.bottom + spacing).coerceIn(area.top, area.bottom))
        }).distinct().sorted()
        // Stage groups are bounded; cap pathological geometry before enumerating.
        if (xs.size > 34 || ys.size > 34) return emptyList()
        var best: WindowRect? = null
        var score = 0L
        for (l in xs.indices) for (r in l+1 until xs.size) {
            val width = (xs[r] - xs[l]) and 1.inv()
            if (width < 260) continue
            for (t in ys.indices) for (b in t+1 until ys.size) {
                val height = (ys[b] - ys[t]) and 1.inv()
                val size = width.toLong() * height
                if (height < 260 || size <= score) continue
                val candidate = WindowRect(xs[l], ys[t], xs[l] + width, ys[t] + height)
                if (occupied.none { overlaps(it, candidate) }) { best = candidate; score = size }
            }
        }
        return listOfNotNull(best)
    }

    fun freeSlots(candidates: List<WindowRect>, occupied: Collection<WindowRect>): List<WindowRect> =
        candidates.distinct().filter { candidate ->
            candidate.width >= 260 && candidate.height >= 260 && occupied.none { overlaps(candidate, it) }
        }

    fun assist(groupId: Int, anchorId: Int, area: WindowRect, occupied: Map<Int, WindowRect>,
        candidates: List<WindowRect>): StageSplitAssist? {
        if (anchorId !in occupied) return null
        val vacant = freeSlots(candidates, occupied.values)
        return if (vacant.isEmpty()) null else StageSplitAssist(groupId, anchorId, occupied.toMap(), vacant, area)
    }

    /** Preserve every pre-existing frame and fill exactly the selected empty rectangle. */
    fun fill(selection: StageSplitSelection, companionId: Int, ids: Set<Int>, area: WindowRect): Map<Int, WindowRect>? {
        val assist = selection.assist
        if (area != assist.area || companionId in assist.occupied || selection.target !in assist.vacancies ||
            ids != assist.occupied.keys + companionId || assist.occupied.values.any { overlaps(it, selection.target) }) return null
        return assist.occupied + (companionId to selection.target)
    }

    fun remaining(selection: StageSplitSelection, frames: Map<Int, WindowRect>): StageSplitAssist? =
        assist(selection.assist.groupId, selection.assist.anchorId, selection.assist.area, frames,
            selection.assist.vacancies.filterNot { it == selection.target })

    fun matches(assist: StageSplitAssist, groupId: Int, area: WindowRect, frames: Map<Int, WindowRect>): Boolean =
        assist.groupId == groupId && assist.area == area && assist.occupied == frames &&
            freeSlots(assist.vacancies, frames.values) == assist.vacancies
}
