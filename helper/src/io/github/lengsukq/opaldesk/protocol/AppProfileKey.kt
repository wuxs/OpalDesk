package io.github.lengsukq.opaldesk.protocol

import java.util.Locale

/**
 * Pure JVM single source of truth for multi-user / cloned app identity keys, profile classification,
 * and secondary-user catalog JSON decoding shared across `:helper` local compositor and remote cast.
 */
object AppProfileKey {
    const val PROFILE_PRIMARY = ""
    const val PROFILE_CLONE = "clone"
    const val PROFILE_WORK = "work"
    const val PROFILE_PRIVATE = "private"
    const val PROFILE_SECONDARY = "profile"

    data class SecondaryAppRecord(
        val pkg: String,
        val activityClass: String,
        val label: String,
        val userId: Int,
        val profileType: String,
    ) {
        val appKey: String get() = format(pkg, userId)
    }

    data class AppShortcutRecord(
        val pkg: String,
        val shortcutId: String,
        val instanceKey: String,
        val activityClass: String,
        val label: String,
        val intentAction: String,
        val intentDataUri: String,
        val providerAuthority: String,
        val userId: Int = 0,
    ) {
        val appKey: String get() = format(pkg, userId, instanceKey)
    }

    /** Formats canonical app key: plain `pkg` for user 0, `pkg#u<userId>` for secondary profiles. */
    fun format(pkg: String, userId: Int): String {
        val clean = pkg.trim()
        if (clean.isEmpty()) return ""
        return if (userId > 0) "$clean#u$userId" else clean
    }

    /** Sanitizes an optional multi-instance key (e.g. web-app shortcut ID). */
    fun sanitizeInstanceKey(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val trimmed = raw.trim()
        val sb = StringBuilder(minOf(trimmed.length, 96))
        for (ch in trimmed) {
            if (sb.length >= 96) break
            if ((ch in 'a'..'z') || (ch in 'A'..'Z') || (ch in '0'..'9') || ch == '-' || ch == '_' || ch == '.') {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    /** Formats canonical app/instance key, appending `#i<instanceKey>` when [instanceKey] is non-empty. */
    fun format(pkg: String, userId: Int, instanceKey: String): String {
        val base = format(pkg, userId)
        if (base.isEmpty()) return ""
        val safeInst = sanitizeInstanceKey(instanceKey)
        return if (safeInst.isEmpty()) base else "$base#i$safeInst"
    }

    /** Parses a canonical app key back into `(pkg, userId, instanceKey)`. */
    fun parseFull(appKey: String): Triple<String, Int, String> {
        val clean = appKey.trim()
        val instIdx = clean.indexOf("#i")
        val basePart = if (instIdx > 0) clean.substring(0, instIdx) else clean
        val instKey = if (instIdx > 0 && instIdx + 2 < clean.length) {
            sanitizeInstanceKey(clean.substring(instIdx + 2))
        } else {
            ""
        }
        val uidIdx = basePart.lastIndexOf("#u")
        if (uidIdx > 0 && uidIdx + 2 < basePart.length) {
            val uid = basePart.substring(uidIdx + 2).toIntOrNull()
            if (uid != null && uid > 0) {
                return Triple(basePart.substring(0, uidIdx), uid, instKey)
            }
        }
        return Triple(basePart, 0, instKey)
    }

    /** Parses a canonical app key back into `(pkg, userId)`, ignoring any `#i<instanceKey>` suffix. */
    fun parse(appKey: String): Pair<String, Int> {
        val (pkg, uid, _) = parseFull(appKey)
        return pkg to uid
    }

    fun normalizeProfileType(raw: String?, userId: Int): String {
        if (userId <= 0) return PROFILE_PRIMARY
        val clean = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (clean == PROFILE_CLONE || clean == PROFILE_WORK || clean == PROFILE_PRIVATE || clean == PROFILE_SECONDARY) {
            return clean
        }
        return when (userId) {
            999, 95, 128 -> PROFILE_CLONE
            else -> PROFILE_SECONDARY
        }
    }

    /** Extra search keywords so users can type "分身" / "双开" / "clone" / "工作" / "work". */
    fun searchKeywords(profileType: String, userId: Int): List<String> {
        if (userId <= 0) return emptyList()
        return when (normalizeProfileType(profileType, userId)) {
            PROFILE_CLONE -> listOf("分身", "双开", "多开", "clone", "dual", "u$userId")
            PROFILE_WORK -> listOf("工作", "work", "managed", "u$userId")
            PROFILE_PRIVATE -> listOf("隐私", "private", "u$userId")
            else -> listOf("多用户", "profile", "user", "u$userId")
        }
    }

    private val strFieldRegex = Regex(""""([^"\\]+)"\s*:\s*"((?:\\.|[^"\\])*)"""")
    private val numFieldRegex = Regex(""""([^"\\]+)"\s*:\s*(-?\d+)""")

    /** Pure-JVM JSON array parser for daemon `TX_GET_SECONDARY_USER_APPS` responses. */
    fun parseSecondaryAppsJson(json: String?): List<SecondaryAppRecord> {
        if (json.isNullOrBlank()) return emptyList()
        val objects = extractFlatObjects(json)
        if (objects.isEmpty()) return emptyList()
        val out = ArrayList<SecondaryAppRecord>(objects.size)
        val seen = HashSet<String>()
        for (rawObj in objects) {
            val strs = HashMap<String, String>()
            strFieldRegex.findAll(rawObj).forEach { m ->
                strs[m.groupValues[1]] = unescapeJson(m.groupValues[2])
            }
            val nums = HashMap<String, Int>()
            numFieldRegex.findAll(rawObj).forEach { m ->
                m.groupValues[2].toIntOrNull()?.let { nums[m.groupValues[1]] = it }
            }
            val pkg = strs["pkg"].orEmpty().trim()
            val userId = (nums["userId"] ?: 0).coerceAtLeast(0)
            if (pkg.isEmpty() || userId <= 0) continue
            val key = format(pkg, userId)
            if (!seen.add(key)) continue
            val cls = strs["cls"].orEmpty().trim()
            val label = strs["label"].orEmpty().trim().ifEmpty { pkg }
            val profileType = normalizeProfileType(strs["profileType"], userId)
            out.add(SecondaryAppRecord(pkg, cls, label, userId, profileType))
        }
        return out
    }

    /** Pure-JVM JSON array parser for app-exposed OpalDesk shortcut provider catalogs. */
    fun parseAppShortcutsJson(
        json: String?,
        ownerPkg: String,
        providerAuthority: String,
    ): List<AppShortcutRecord> {
        val cleanPkg = ownerPkg.trim()
        if (json.isNullOrBlank() || cleanPkg.isEmpty()) return emptyList()
        val objects = extractFlatObjects(json)
        if (objects.isEmpty()) return emptyList()
        val out = ArrayList<AppShortcutRecord>(objects.size)
        val seen = HashSet<String>()
        for (rawObj in objects) {
            val strs = HashMap<String, String>()
            strFieldRegex.findAll(rawObj).forEach { m ->
                strs[m.groupValues[1]] = unescapeJson(m.groupValues[2])
            }
            val shortcutId = strs["id"].orEmpty().trim()
            val rawInst = strs["instanceKey"].orEmpty().trim().ifEmpty { shortcutId }
            val instanceKey = sanitizeInstanceKey(rawInst)
            val cls = strs["cls"].orEmpty().trim()
            val action = strs["action"].orEmpty().trim()
            val dataUri = strs["dataUri"].orEmpty().trim()
            val label = strs["label"].orEmpty().trim()
            if (instanceKey.isEmpty() || cls.isEmpty() || label.isEmpty()) continue
            val key = format(cleanPkg, 0, instanceKey)
            if (!seen.add(key)) continue
            out.add(
                AppShortcutRecord(
                    pkg = cleanPkg,
                    shortcutId = shortcutId.ifEmpty { instanceKey },
                    instanceKey = instanceKey,
                    activityClass = cls,
                    label = label,
                    intentAction = action,
                    intentDataUri = dataUri,
                    providerAuthority = providerAuthority.trim(),
                ),
            )
        }
        return out
    }

    private fun extractFlatObjects(json: String): List<String> {
        val out = ArrayList<String>()
        var inStr = false
        var escape = false
        var depth = 0
        var start = -1
        for (i in json.indices) {
            val ch = json[i]
            if (escape) {
                escape = false
                continue
            }
            if (inStr) {
                if (ch == '\\') escape = true
                else if (ch == '"') inStr = false
                continue
            }
            when (ch) {
                '"' -> inStr = true
                '{' -> {
                    if (depth == 0) start = i
                    depth++
                }
                '}' -> {
                    if (depth > 0) {
                        depth--
                        if (depth == 0 && start >= 0) {
                            out.add(json.substring(start, i + 1))
                            start = -1
                        }
                    }
                }
            }
        }
        return out
    }

    private fun unescapeJson(raw: String): String {
        if (!raw.contains('\\')) return raw
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                when (val next = raw[i + 1]) {
                    '"', '\\', '/' -> sb.append(next)
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'u' -> {
                        if (i + 5 < raw.length) {
                            val code = raw.substring(i + 2, i + 6).toIntOrNull(16)
                            if (code != null) {
                                sb.append(code.toChar())
                                i += 6
                                continue
                            }
                        }
                        sb.append(next)
                    }
                    else -> sb.append(next)
                }
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }
}
