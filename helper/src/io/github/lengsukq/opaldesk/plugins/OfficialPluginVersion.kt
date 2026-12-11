package io.github.lengsukq.opaldesk.plugins

/** Independent signed plugin versions; do not compare version names lexically. */
internal object OfficialPluginVersion {
    const val UNKNOWN = -1L
    const val NOT_PUBLISHED = 0L
    const val MAX_CODE = 999999999L

    fun name(code: Long): String =
        if (code in 1..MAX_CODE) "${code / 1000000}.${code / 1000 % 1000}.${code % 1000}" else "—"

    fun hasUpdate(installed: Long, latest: Long): Boolean =
        installed > 0 && latest in 1..MAX_CODE && latest > installed
}
