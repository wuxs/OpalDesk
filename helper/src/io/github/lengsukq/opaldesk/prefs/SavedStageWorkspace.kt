package io.github.lengsukq.opaldesk.prefs

/** Bounds are relative to the Stage work area; no transient window IDs. */
data class SavedStageGroup(
    val id: Int,
    val name: String,
    val windows: List<SavedLayoutWindow>,
    val focusAppKey: String? = null,
)

data class SavedStageWorkspace(
    val enabled: Boolean = false,
    val config: StageModeConfig = StageModeConfig(),
    val groups: List<SavedStageGroup> = emptyList(),
    val activeGroupId: Int? = null,
) {
    val windowCount: Int get() = groups.sumOf { it.windows.size }
}

internal object StageWorkspaceCodec {
    const val MAX_GROUPS = 16
    const val MAX_WINDOWS = 64

    fun sanitize(raw: SavedStageWorkspace): SavedStageWorkspace {
        val ids = hashSetOf<Int>()
        var remaining = MAX_WINDOWS
        val groups = raw.groups.take(MAX_GROUPS).mapNotNull { group ->
            if (group.id !in 1..1_000_000 || !ids.add(group.id)) return@mapNotNull null
            val apps = hashSetOf<Pair<String, Int>>()
            val windows = group.windows.asSequence().filter { w ->
                w.pkg.isNotBlank() && w.pkg.length <= 255 && w.userId >= 0 &&
                    listOf(w.leftRatio, w.topRatio, w.rightRatio, w.bottomRatio).all { it.isFinite() } &&
                    w.leftRatio >= 0f && w.topRatio >= 0f && w.rightRatio <= 1f && w.bottomRatio <= 1f &&
                    w.rightRatio > w.leftRatio && w.bottomRatio > w.topRatio
            }.filter { remaining > 0 && apps.add(it.pkg to it.userId) }.map {
                remaining--
                it.copy(presentation = io.github.lengsukq.opaldesk.protocol.BridgeProtocol.Presentation.FLOATING, minimized = false)
            }.toList()
            if (windows.isEmpty()) null else group.copy(name = group.name.trim().take(60).ifBlank { "Group ${group.id}" }, windows = windows)
        }
        return raw.copy(groups = groups, activeGroupId = raw.activeGroupId?.takeIf { id -> groups.any { it.id == id } } ?: groups.firstOrNull()?.id)
    }

    fun forSave(working: SavedStageWorkspace?, target: SavedStageWorkspace?, includeLayout: Boolean): SavedStageWorkspace? =
        working?.let {
            sanitize(if (includeLayout) it else it.copy(groups = target?.groups.orEmpty(), activeGroupId = target?.activeGroupId))
        } ?: target

    fun append(sb: StringBuilder, raw: SavedStageWorkspace) = with(sb) {
        val value = sanitize(raw)
        append("{\"enabled\":").append(value.enabled)
        append(",\"top\":").append(ProfileConfigCodec.MiniJson.quote(value.config.top.name))
        append(",\"dock\":").append(ProfileConfigCodec.MiniJson.quote(value.config.dock.name))
        append(",\"autoHideRail\":").append(value.config.autoHideRail)
        append(",\"activeGroupId\":").append(value.activeGroupId ?: 0)
        append(",\"groups\":[")
        value.groups.forEachIndexed { index, group ->
            if (index > 0) append(',')
            append("{\"id\":").append(group.id)
            append(",\"name\":").append(ProfileConfigCodec.MiniJson.quote(group.name))
            group.focusAppKey?.let { append(",\"focus\":").append(ProfileConfigCodec.MiniJson.quote(it)) }
            append(",\"windows\":")
            ProfileConfigCodec.appendSavedLayoutJsonArray(this, group.windows)
            append('}')
        }
        append("]}")
    }

    fun parse(obj: Map<*, *>?): SavedStageWorkspace? {
        if (obj == null) return null
        fun bar(key: String, fallback: StageBarVisibility) =
            StageBarVisibility.entries.firstOrNull { it.name == obj[key] } ?: fallback
        val groups = (obj["groups"] as? List<*>).orEmpty().take(MAX_GROUPS).mapNotNull { item ->
            val group = item as? Map<*, *> ?: return@mapNotNull null
            val id = (group["id"] as? Number)?.toInt() ?: return@mapNotNull null
            val windows = ProfileConfigCodec.parseSavedLayoutJsonArray((group["windows"] as? List<*>)?.take(MAX_WINDOWS))
            SavedStageGroup(id, group["name"] as? String ?: "", windows, (group["focus"] as? String)?.take(300))
        }
        return sanitize(SavedStageWorkspace(
            enabled = obj["enabled"] == true,
            config = StageModeConfig(bar("top", StageBarVisibility.FOLLOW), bar("dock", StageBarVisibility.AUTO_HIDE), obj["autoHideRail"] == true),
            groups = groups,
            activeGroupId = (obj["activeGroupId"] as? Number)?.toInt(),
        ))
    }
}
