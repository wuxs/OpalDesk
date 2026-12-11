package io.github.lengsukq.opaldesk.compositor

import io.github.lengsukq.opaldesk.prefs.SavedLayoutWindow

/** Deferred members have no virtual display until their group is activated. */
internal data class StageTaskGroup(val id: Int, val name: String, val windows: Set<Int>,
    val deferred: List<SavedLayoutWindow> = emptyList(), val deferredFocusKey: String? = null) {
    val hasMembers: Boolean get() = windows.isNotEmpty() || deferred.isNotEmpty()
}

internal data class StageTaskGroups(
    val groups: List<StageTaskGroup>,
    val activeId: Int,
    val hiddenByStage: Set<Int> = emptySet(),
    val nextId: Int = 2,
) {
    val active: StageTaskGroup get() = groups.first { it.id == activeId }

    fun reconcile(existing: Set<Int>, visible: Set<Int>): StageTaskGroups {
        // An app explicitly opened from Dock/Spotlight belongs to the current group.
        val assigned = groups.flatMap { it.windows }.toSet()
        val adopt = (existing - assigned) + (visible - active.windows)
        return copy(
            groups = groups.map { group ->
                group.copy(windows = if (group.id == activeId) {
                    (group.windows intersect existing) + adopt
                } else {
                    (group.windows intersect existing) - adopt
                })
            },
            hiddenByStage = (hiddenByStage intersect existing) - visible,
        )
    }

    fun create(name: String): StageTaskGroups =
        copy(groups = groups + StageTaskGroup(nextId, name, emptySet()), nextId = nextId + 1)

    fun joinUnassigned(ids: Set<Int>, keys: Map<Int, String> = emptyMap()): StageTaskGroups {
        val fresh = ids - groups.flatMap { it.windows }.toSet()
        var target = active
        fresh.sorted().forEach { id ->
            if (keys[id]?.let { StageCatalogDropPolicy.duplicate(target, it, keys) } != true)
                target = target.copy(windows = target.windows + id)
        }
        return copy(groups = groups.map { if (it.id == activeId) target else it })
    }

    fun splitWindow(windowId: Int, name: String): StageTaskGroups {
        if (groups.size >= 16 || groups.none { windowId in it.windows }) return this
        return create(name).moveWindow(windowId, nextId)
    }

    fun reorderTo(id: Int, targetId: Int): StageTaskGroups {
        val from = groups.indexOfFirst { it.id == id }
        val to = groups.indexOfFirst { it.id == targetId }
        return if (from < 0 || to < 0) this else reorder(id, to - from)
    }

    /** Explicitly focusing an inactive group switches to it instead of stealing its windows. */
    fun reconcileDesktop(existing: Set<Int>, visible: Set<Int>, focused: Int?, keys: Map<Int, String> = emptyMap(), name: (Int) -> String): Pair<StageTaskGroups, Int> {
        var next = copy(groups = groups.map { it.copy(windows = it.windows intersect existing) },
            hiddenByStage = (hiddenByStage intersect existing) - visible)
        val fresh = existing - next.groups.flatMap { it.windows }.toSet()
        for (id in fresh.sorted()) {
            if (!next.active.hasMembers || next.groups.size >= 16) {
                next = next.admitExisting(id, keys)
            } else {
                next = next.create(name(next.nextId)).let { created ->
                    created.copy(groups = created.groups.map { if (it.id == next.nextId) it.copy(windows = setOf(id)) else it })
                }
            }
        }
        val target = next.groups.firstOrNull { focused != null && focused in it.windows }?.id
            ?: if (active.hasMembers && !next.active.hasMembers)
                next.groups.firstOrNull { it.id != next.activeId && (it.deferred.isNotEmpty() || it.windows.any { id -> id in next.hiddenByStage }) }?.id ?: next.activeId
            else next.activeId
        return next.copy(groups = next.groups.filter { it.hasMembers || it.id == target || it.id == next.activeId }) to target
    }

    /** At capacity use a group without this identity; leave overflow unassigned
     * rather than closing a live app or violating per-group uniqueness. */
    fun admitExisting(id: Int, keys: Map<Int, String>): StageTaskGroups {
        if (groups.any { id in it.windows }) return this
        val target = (listOf(active) + groups.filter { it.id != activeId }).firstOrNull { group ->
            keys[id]?.let { !StageCatalogDropPolicy.duplicate(group, it, keys) } ?: true
        } ?: return this
        return copy(groups = groups.map { if (it.id == target.id) it.copy(windows = it.windows + id) else it })
    }

    fun rename(id: Int, name: String): StageTaskGroups =
        copy(groups = groups.map { if (it.id == id) it.copy(name = name.trim().take(60).ifBlank { it.name }) else it })

    fun moveWindow(windowId: Int, targetId: Int): StageTaskGroups {
        if (groups.none { it.id == targetId } || groups.none { windowId in it.windows }) return this
        return copy(groups = groups.map { it.copy(windows = if (it.id == targetId) it.windows + windowId else it.windows - windowId) })
    }

    fun reorder(id: Int, delta: Int): StageTaskGroups {
        val from = groups.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in groups.indices) return this
        return copy(groups = groups.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun mergeIntoActive(id: Int): StageTaskGroups {
        if (id == activeId) return this
        val source = groups.firstOrNull { it.id == id } ?: return this
        return copy(groups = groups.filterNot { it.id == id }.map {
            if (it.id == activeId) it.copy(windows = it.windows + source.windows, deferred = it.deferred + source.deferred) else it
        })
    }

    fun transition(targetId: Int, visible: Set<Int>): StageTransition? {
        val target = groups.firstOrNull { it.id == targetId } ?: return null
        return StageTransition(visible - target.windows, hiddenByStage intersect target.windows)
    }

    fun applied(targetId: Int, minimized: Set<Int>, restored: Set<Int>): StageTaskGroups =
        copy(activeId = targetId, hiddenByStage = (hiddenByStage + minimized) - restored)

    companion object {
        const val NEW_GROUP_TARGET = -1
        fun start(name: String, windows: Set<Int>) = StageTaskGroups(listOf(StageTaskGroup(1, name, windows)), 1)

        fun startDesktop(windows: List<Int>, focused: Int?, visible: Set<Int>, keys: Map<Int, String> = emptyMap(), name: (Int) -> String): StageTaskGroups {
            val activeWindow = focused?.takeIf { it in visible } ?: windows.firstOrNull { it in visible }
            val others = windows.distinct().filter { it != activeWindow }
            val groups = mutableListOf(StageTaskGroup(1, name(1), setOfNotNull(activeWindow)))
            others.take(15).forEachIndexed { index, id ->
                groups.add(StageTaskGroup(index + 2, name(index + 2), setOf(id)))
            }
            var result = StageTaskGroups(groups, 1, nextId = groups.size + 1)
            others.drop(15).forEach { result = result.admitExisting(it, keys) }
            return result
        }
    }
}

internal data class StageTransition(val minimize: Set<Int>, val restore: Set<Int>)

internal object StageSnapPolicy {
    /** Explicit central drop zone in opt-in Stage Manager only; ordinary freeform is unchanged. */
    fun isCenterTarget(x: Float, y: Float, width: Int, height: Int): Boolean =
        width > 0 && height > 0 && x / width in .43f.. .57f && y / height in .40f.. .60f
}
