package dev.linklost.designsystem

/** Just enough JSON to read the design-token files in tests: objects, arrays, strings, numbers. */
internal object MiniJson {
    fun parse(text: String): Any? =
        Reader(text).run {
            value().also {
                skip()
                check(pos == text.length) { "trailing JSON at $pos" }
            }
        }

    @Suppress("UNCHECKED_CAST")
    fun obj(any: Any?): Map<String, Any?> = any as Map<String, Any?>

    @Suppress("UNCHECKED_CAST")
    fun list(any: Any?): List<Any?> = any as List<Any?>

    private class Reader(
        val s: String,
    ) {
        var pos = 0

        fun skip() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        fun value(): Any? {
            skip()
            return when (val c = s[pos]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                else -> if (c == '-' || c.isDigit()) num() else error("unexpected '$c' at $pos")
            }
        }

        private fun obj(): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            pos++
            skip()
            if (s[pos] == '}') return out.also { pos++ }
            while (true) {
                skip()
                val key = str()
                skip()
                check(s[pos++] == ':') { "':' expected at $pos" }
                out[key] = value()
                skip()
                when (s[pos++]) {
                    ',' -> continue
                    '}' -> return out
                    else -> error("',' or '}' expected at $pos")
                }
            }
        }

        private fun arr(): List<Any?> {
            val out = ArrayList<Any?>()
            pos++
            skip()
            if (s[pos] == ']') return out.also { pos++ }
            while (true) {
                out += value()
                skip()
                when (s[pos++]) {
                    ',' -> continue
                    ']' -> return out
                    else -> error("',' or ']' expected at $pos")
                }
            }
        }

        private fun str(): String {
            check(s[pos++] == '"') { "string expected at $pos" }
            val sb = StringBuilder()
            while (s[pos] != '"') {
                if (s[pos] == '\\') {
                    pos++
                    sb.append(
                        when (val e = s[pos]) {
                            'n' -> '\n'
                            't' -> '\t'
                            'u' ->
                                s
                                    .substring(pos + 1, pos + 5)
                                    .toInt(16)
                                    .toChar()
                                    .also { pos += 4 }
                            else -> e
                        },
                    )
                } else {
                    sb.append(s[pos])
                }
                pos++
            }
            pos++
            return sb.toString()
        }

        private fun num(): Double {
            val start = pos
            while (pos < s.length && (s[pos].isDigit() || s[pos] in "-+.eE")) pos++
            return s.substring(start, pos).toDouble()
        }
    }
}
