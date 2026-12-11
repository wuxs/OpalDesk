package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.protocol.WindowRect
import kotlin.math.abs

internal data class StageLinkedFrameRequest(
    val groupId: Int, val revision: Long?, val area: WindowRect,
    val members: Set<Int>, val before: Map<Int, WindowRect>, val desired: Map<Int, WindowRect>,
) {
    fun matches(groupId: Int, revision: Long?, area: WindowRect, members: Set<Int>, frames: Map<Int, WindowRect>) =
        this.groupId == groupId && this.revision == revision && this.area == area &&
            this.members == members && before == frames && desired.isNotEmpty() &&
            before.keys.containsAll(desired.keys) &&
            StageVacancyPolicy.disjoint((before + desired).values)
}

/** Shared edges are derived from the current layout, never from a separate window model. */
internal object StageLinkedLayout {
    enum class Axis { X, Y }
    data class Boundary(val axis: Axis, val negative: Map<Int, WindowRect>, val positive: Map<Int, WindowRect>,
        val center: Int, val spanStart: Int, val spanEnd: Int) {
        private fun extent(frame: WindowRect) = if (axis == Axis.X) frame.width else frame.height
        private val lower = negative.values.maxOf { 260 - extent(it) }
        private val upper = positive.values.minOf { extent(it) - 260 }
        fun offset(delta: Int): Int = (delta / 2 * 2).coerceIn(
            Math.floorDiv(lower + 1, 2) * 2, Math.floorDiv(upper, 2) * 2)
        fun preview(delta: Int): Map<Int, WindowRect> {
            val d = offset(delta)
            return negative.mapValues { (_, f) ->
                if (axis == Axis.X) f.copy(right = f.right + d) else f.copy(bottom = f.bottom + d)
            } + positive.mapValues { (_, f) ->
                if (axis == Axis.X) f.copy(left = f.left + d) else f.copy(top = f.top + d)
            }
        }
        fun equalOffset(): Int {
            val lo = negative.values.minOf { if (axis == Axis.X) it.left else it.top }
            val hi = positive.values.maxOf { if (axis == Axis.X) it.right else it.bottom }
            return offset((lo + hi) / 2 - center)
        }
        fun snapOffset(delta: Int, tolerance: Int): Int {
            val equal = equalOffset()
            return if (abs(delta - equal) <= tolerance) equal else offset(delta)
        }
    }
    private data class Edge(val a: Int, val b: Int, val end: Int, val start: Int, val lo: Int, val hi: Int)
    fun boundaries(area: WindowRect, frames: Map<Int, WindowRect>, maxGap: Int, tolerance: Int = 2): List<Boundary> {
        if (frames.size < 2 || maxGap < 0 || frames.values.any {
                it.width < 260 || it.height < 260 || it.left < area.left || it.top < area.top ||
                    it.right > area.right || it.bottom > area.bottom
            } || !StageVacancyPolicy.disjoint(frames.values)) return emptyList()
        return Axis.entries.flatMap { axis ->
            fun start(f: WindowRect) = if (axis == Axis.X) f.left else f.top
            fun end(f: WindowRect) = if (axis == Axis.X) f.right else f.bottom
            fun lo(f: WindowRect) = if (axis == Axis.X) f.top else f.left
            fun hi(f: WindowRect) = if (axis == Axis.X) f.bottom else f.right
            val remaining = frames.flatMap { (a, f) ->
                frames.mapNotNull { (b, g) ->
                    val gap = start(g) - end(f)
                    val l = maxOf(lo(f), lo(g))
                    val h = minOf(hi(f), hi(g))
                    if (a != b && gap in 0..maxGap && h - l > tolerance)
                        Edge(a, b, end(f), start(g), l, h) else null
                }
            }.toMutableList()
            buildList {
                while (remaining.isNotEmpty()) {
                    val seed = remaining.removeAt(0)
                    val group = mutableListOf(seed)
                    do {
                        val next = remaining.firstOrNull { e ->
                            abs(e.end - seed.end) <= tolerance && abs(e.start - seed.start) <= tolerance &&
                                group.any { g -> e.a == g.a || e.b == g.b ||
                                    (e.lo <= g.hi + maxGap && g.lo <= e.hi + maxGap) }
                        }
                        if (next != null) { group += next; remaining.remove(next) }
                    } while (next != null)
                    val negative = group.map { it.a }.distinct().associateWith(frames::getValue)
                    val positive = group.map { it.b }.distinct().associateWith(frames::getValue)
                    if (negative.keys.any { it in positive }) continue
                    fun span(side: Collection<WindowRect>): Pair<Int, Int>? {
                        val sorted = side.sortedBy(::lo)
                        var right = hi(sorted.first())
                        for (f in sorted.drop(1)) {
                            if (lo(f) > right + maxGap + tolerance) return null
                            right = maxOf(right, hi(f))
                        }
                        return lo(sorted.first()) to right
                    }
                    val a = span(negative.values) ?: continue
                    val b = span(positive.values) ?: continue
                    if (abs(a.first - b.first) > tolerance || abs(a.second - b.second) > tolerance) continue
                    val boundary = Boundary(axis, negative, positive, (seed.end + seed.start) / 2,
                        maxOf(a.first, b.first), minOf(a.second, b.second))
                    // Only expose a handle when both extreme positions are valid, including uninvolved windows.
                    val lower = negative.values.maxOf { 260 - (if (axis == Axis.X) it.width else it.height) }
                    val upper = positive.values.minOf { (if (axis == Axis.X) it.width else it.height) - 260 }
                    if (boundary.offset(lower) == 0 && boundary.offset(upper) == 0) continue
                    if (listOf(lower, upper).all { StageVacancyPolicy.disjoint((frames + boundary.preview(it)).values) })
                        add(boundary)
                }
            }
        }
    }
}
