package io.github.lengsukq.opaldesk.fileshelf

internal object FileShelfPolicy {
    const val MAX_ITEMS = 32
    const val MAX_COPY_BYTES = 128L * 1024 * 1024
    const val MAX_CACHE_BYTES = 256L * 1024 * 1024

    fun safeName(raw: String?): String {
        val name = raw.orEmpty().map { if (it == '/' || it == '\\' || it.isISOControl()) '_' else it }
            .joinToString("").trim().trim('.')
        if (name.isEmpty()) return "File"
        val suffix = name.substringAfterLast('.', "").takeIf { it.isNotEmpty() && it.length <= 12 }
        return if (name.length <= 60) name
        else if (suffix != null) name.take(47) + "." + suffix else name.take(60)
    }

    fun copyAllowance(cachedBytes: Long): Long =
        minOf(MAX_COPY_BYTES, (MAX_CACHE_BYTES - cachedBytes.coerceAtLeast(0)).coerceAtLeast(0))

    fun shareMime(mimes: List<String>): String {
        val normalized = mimes.map { it.takeIf { type -> '/' in type } ?: "application/octet-stream" }.distinct()
        return when {
            normalized.size == 1 -> normalized.single()
            normalized.isNotEmpty() && normalized.map { it.substringBefore('/') }.distinct().size == 1 ->
                normalized.first().substringBefore('/') + "/*"
            else -> "*/*"
        }
    }
}
