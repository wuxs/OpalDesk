package io.github.lengsukq.opaldesk.prefs

/** Portable layout only: excludes profile credentials, device bindings, and transient window IDs. */
internal object StageTemplateCodec {
    const val MAX_BYTES = 64 * 1024
    private const val KIND = "opaldesk-stage"
    fun encode(snapshot: SavedStageWorkspace): String? {
        val clean = StageWorkspaceCodec.sanitize(snapshot)
        if (clean.groups.isEmpty()) return null
        val result = buildString {
            append("{\"kind\":\"").append(KIND).append("\",\"version\":1,\"workspace\":")
            StageWorkspaceCodec.append(this, clean.copy(enabled = true))
            append('}')
        }
        return result.takeIf { it.toByteArray(Charsets.UTF_8).size <= MAX_BYTES }
    }

    fun decode(data: ByteArray): SavedStageWorkspace? {
        if (data.isEmpty() || data.size > MAX_BYTES) return null
        val json = runCatching { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(data)).toString() }.getOrNull() ?: return null
        if (!StageTemplateJson(json).valid()) return null
        return runCatching {
            val root = ProfileConfigCodec.MiniJson.parseObject(json) ?: return null
            if (root["kind"] != KIND || (root["version"] as? Number)?.toDouble() != 1.0) return null
            val raw = root["workspace"] as? Map<*, *> ?: return null
            val groups = raw["groups"] as? List<*> ?: return null
            if (groups.isEmpty() || groups.size > StageWorkspaceCodec.MAX_GROUPS) return null
            var count = 0
            val ids = hashSetOf<Int>()
            for (item in groups) {
                val group = item as? Map<*, *> ?: return null
                val id = (group["id"] as? Number)?.toDouble() ?: return null
                if (id !in 1.0..1_000_000.0 || id % 1 != 0.0 || !ids.add(id.toInt())) return null
                val windows = group["windows"] as? List<*> ?: return null
                count += windows.size
                if (windows.isEmpty() || count > StageWorkspaceCodec.MAX_WINDOWS) return null
                for (itemWindow in windows) {
                    val w = itemWindow as? Map<*, *> ?: return null
                    val pkg = w["pkg"] as? String ?: return null
                    if (pkg.length !in 1..255 || !pkg.matches(Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)*"))) return null
                    if (listOf("l", "t", "r", "b").any { k -> (w[k] as? Number)?.toDouble()?.let { !it.isFinite() || it !in 0.0..10000.0 || it % 1 != 0.0 } != false }) return null
                    if ((w["l"] as Number).toDouble() >= (w["r"] as Number).toDouble() || (w["t"] as Number).toDouble() >= (w["b"] as Number).toDouble()) return null
                    if (w.containsKey("userId") && (w["userId"] as? Number)?.toDouble()?.let { it !in 0.0..Int.MAX_VALUE.toDouble() || it % 1 != 0.0 } != false) return null
                }
            }
            StageWorkspaceCodec.parse(raw)?.takeIf { it.groups.size == groups.size && it.windowCount == count }?.copy(enabled = true)
        }.getOrNull()
    }
}
