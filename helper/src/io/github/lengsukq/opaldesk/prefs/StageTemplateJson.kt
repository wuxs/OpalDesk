package io.github.lengsukq.opaldesk.prefs

/** Strict, bounded JSON grammar validation before parsing untrusted portable layouts. */
internal class StageTemplateJson(private val source: String) {
    private var cursor = 0
    private fun ws() { while (cursor < source.length && source[cursor] in " \t\r\n") cursor++ }
    private fun take(c: Char): Boolean { ws(); return if (source.getOrNull(cursor) == c) { cursor++; true } else false }
    private fun need(c: Char) { require(take(c)) }
    private fun string(): String {
        ws()
        require(source.getOrNull(cursor++) == '"')
        val out = StringBuilder()
        while (cursor < source.length) {
            val c = source[cursor++]
            if (c == '"') return out.toString()
            require(c >= ' ')
            if (c != '\\') { out.append(c); continue }
            val escape = source.getOrNull(cursor++) ?: error("escape")
            when (escape) {
                '"', '\\', '/' -> out.append(escape)
                'b' -> out.append('\b')
                'f' -> out.append('\u000C')
                'n' -> out.append('\n')
                'r' -> out.append('\r')
                't' -> out.append('\t')
                'u' -> {
                    require(cursor + 4 <= source.length)
                    val hex = source.substring(cursor, cursor + 4)
                    require(hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' })
                    out.append(hex.toInt(16).toChar()); cursor += 4
                }
                else -> error("escape")
            }
        }
        error("unterminated string")
    }
    private fun value(depth: Int) {
        require(depth <= 16)
        ws()
        when (source.getOrNull(cursor)) {
            '{' -> {
                cursor++
                val keys = hashSetOf<String>()
                if (!take('}')) {
                    do {
                        require(keys.add(string()))
                        need(':'); value(depth + 1)
                    } while (take(','))
                    need('}')
                }
            }
            '[' -> {
                cursor++
                if (!take(']')) {
                    do { value(depth + 1) } while (take(','))
                    need(']')
                }
            }
            '"' -> string()
            't', 'f', 'n' -> {
                val token = when (source[cursor]) { 't' -> "true"; 'f' -> "false"; else -> "null" }
                require(source.startsWith(token, cursor)); cursor += token.length
            }
            else -> {
                val match = NUMBER.matchAt(source, cursor)
                require(match != null && match.range.first == cursor)
                cursor = match.range.last + 1
            }
        }
    }
    fun valid(): Boolean = runCatching {
        ws(); require(source.getOrNull(cursor) == '{'); value(0); ws(); require(cursor == source.length); true
    }.getOrDefault(false)
    companion object {
        private val NUMBER = Regex("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")
    }
}
