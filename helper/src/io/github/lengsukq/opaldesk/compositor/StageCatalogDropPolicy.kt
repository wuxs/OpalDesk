package io.github.lengsukq.opaldesk.compositor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import io.github.lengsukq.opaldesk.protocol.WindowRect

internal data class StageCatalogDrop(val appKey: String, val groupId: Int, val vacancy: WindowRect? = null)
internal data class StageCatalogTarget(val groupId: Int, val vacancy: WindowRect? = null)

internal object StageCatalogDropPolicy {
    fun resolve(position: Offset, area: Rect?, rail: Map<Int, Rect>, groups: StageTaskGroups,
        vacancies: List<Pair<WindowRect, Rect>>): StageCatalogTarget? {
        if (!position.x.isFinite() || !position.y.isFinite()) return null
        rail.entries.firstOrNull { (id, rect) -> rect.contains(position) &&
            (id == StageTaskGroups.NEW_GROUP_TARGET || groups.groups.any { it.id == id }) }?.let {
            if (it.key == StageTaskGroups.NEW_GROUP_TARGET && groups.groups.size >= 16) return null
            return StageCatalogTarget(it.key)
        }
        if (area?.contains(position) != true) return null
        val vacancy = vacancies.firstOrNull { it.second.contains(position) }?.first
        return StageCatalogTarget(groups.activeId, vacancy)
    }

    fun duplicate(group: StageTaskGroup, appKey: String, keys: Map<Int, String>): Boolean =
        group.windows.any { keys[it] == appKey } || group.deferred.any { StageSlotPolicy.key(it) == appKey }

    fun conflicts(source: StageTaskGroup, target: StageTaskGroup, keys: Map<Int, String>): Boolean {
        val sourceKeys = source.windows.mapNotNull { keys[it] } + source.deferred.map(StageSlotPolicy::key)
        return sourceKeys.any { duplicate(target, it, keys) }
    }
}
