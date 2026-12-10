package im.majo.mikufans.feats.export

/**
 * Strict, bounded JSON reader for untrusted persisted cache entries.
 *
 * Only objects, arrays, strings, numbers, booleans and null are supported. Unknown
 * syntax, duplicate keys, excessive nesting and oversized values are rejected. The
 * parser is pure Kotlin so cache identity validation can be tested on the JVM.
 */
internal object MiniJson {
    private const val MAX_DEPTH = 24
    private const val MAX_ITEMS = 16_384
    private const val MAX_STRING = 262_144

    @Suppress("UNCHECKED_CAST")
    fun parseObject(text: String, maxChars: Int): Map<String, Any?>? {
        if (text.isEmpty() || text.length > maxChars) return null
        return try {
            Parser(text).parseDocument() as? Map<String, Any?>
        } catch (ignored: InvalidJsonException) {
            null
        }
    }

    private class InvalidJsonException : Exception()

    private class Parser(private val text: String) {
        private var index = 0

        fun parseDocument(): Any? {
            val value = parseValue(0)
            skipWhitespace()
            if (index != text.length) throw InvalidJsonException()
            return value
        }

        private fun parseValue(depth: Int): Any? {
            if (depth > MAX_DEPTH) throw InvalidJsonException()
            skipWhitespace()
            if (index >= text.length) throw InvalidJsonException()
            return when (text[index]) {
                '{' -> parseObject(depth)
                '[' -> parseArray(depth)
                '"' -> parseString()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> {
                    val char = text[index]
                    if (char == '-' || char in '0'..'9') parseNumber() else throw InvalidJsonException()
                }
            }
        }

        private fun literal(word: String, value: Any?): Any? {
            if (!text.startsWith(word, index)) throw InvalidJsonException()
            index += word.length
            return value
        }

        private fun parseObject(depth: Int): Map<String, Any?> {
            index++
            skipWhitespace()
            val result = LinkedHashMap<String, Any?>()
            if (peek() == '}') {
                index++
                return result
            }
            while (true) {
                skipWhitespace()
                if (peek() != '"') throw InvalidJsonException()
                val key = parseString()
                skipWhitespace()
                if (peek() != ':') throw InvalidJsonException()
                index++
                val value = parseValue(depth + 1)
                if (result.containsKey(key)) throw InvalidJsonException()
                result[key] = value
                if (result.size > MAX_ITEMS) throw InvalidJsonException()
                skipWhitespace()
                when (peek()) {
                    ',' -> index++
                    '}' -> {
                        index++
                        return result
                    }

                    else -> throw InvalidJsonException()
                }
            }
        }

        private fun parseArray(depth: Int): List<Any?> {
            index++
            skipWhitespace()
            val result = ArrayList<Any?>()
            if (peek() == ']') {
                index++
                return result
            }
            while (true) {
                result.add(parseValue(depth + 1))
                if (result.size > MAX_ITEMS) throw InvalidJsonException()
                skipWhitespace()
                when (peek()) {
                    ',' -> index++
                    ']' -> {
                        index++
                        return result
                    }

                    else -> throw InvalidJsonException()
                }
            }
        }

        private fun parseString(): String {
            if (peek() != '"') throw InvalidJsonException()
            index++
            val builder = StringBuilder()
            while (true) {
                if (index >= text.length) throw InvalidJsonException()
                val char = text[index++]
                when {
                    char == '"' -> return builder.toString()
                    char == '\\' -> {
                        if (index >= text.length) throw InvalidJsonException()
                        when (val escaped = text[index++]) {
                            '"', '\\', '/' -> builder.append(escaped)
                            'b' -> builder.append('\b')
                            'f' -> builder.append('\u000C')
                            'n' -> builder.append('\n')
                            'r' -> builder.append('\r')
                            't' -> builder.append('\t')
                            'u' -> {
                                if (index + 4 > text.length) throw InvalidJsonException()
                                var code = 0
                                repeat(4) { code = (code shl 4) or hex(text[index++]) }
                                builder.append(code.toChar())
                            }

                            else -> throw InvalidJsonException()
                        }
                    }

                    char < ' ' -> throw InvalidJsonException()
                    else -> builder.append(char)
                }
                if (builder.length > MAX_STRING) throw InvalidJsonException()
            }
        }

        private fun parseNumber(): Any {
            val start = index
            if (peek() == '-') index++
            if (index >= text.length) throw InvalidJsonException()
            if (text[index] == '0') {
                index++
            } else {
                if (text[index] !in '1'..'9') throw InvalidJsonException()
                while (index < text.length && text[index] in '0'..'9') index++
            }

            var floating = false
            if (index < text.length && text[index] == '.') {
                floating = true
                index++
                if (index >= text.length || text[index] !in '0'..'9') throw InvalidJsonException()
                while (index < text.length && text[index] in '0'..'9') index++
            }
            if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
                floating = true
                index++
                if (index < text.length && (text[index] == '+' || text[index] == '-')) index++
                if (index >= text.length || text[index] !in '0'..'9') throw InvalidJsonException()
                while (index < text.length && text[index] in '0'..'9') index++
            }

            val raw = text.substring(start, index)
            if (!floating) raw.toLongOrNull()?.let { return it }
            val double = raw.toDoubleOrNull() ?: throw InvalidJsonException()
            if (!double.isFinite()) throw InvalidJsonException()
            return double
        }

        private fun skipWhitespace() {
            while (index < text.length) {
                when (text[index]) {
                    ' ', '\t', '\n', '\r' -> index++
                    else -> return
                }
            }
        }

        private fun peek(): Char = if (index < text.length) text[index] else throw InvalidJsonException()

        private fun hex(char: Char): Int = when (char) {
            in '0'..'9' -> char - '0'
            in 'a'..'f' -> char - 'a' + 10
            in 'A'..'F' -> char - 'A' + 10
            else -> throw InvalidJsonException()
        }
    }
}
