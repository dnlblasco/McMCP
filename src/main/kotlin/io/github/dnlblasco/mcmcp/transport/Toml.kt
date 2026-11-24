package io.github.dnlblasco.mcmcp.transport

/**
 * Parser for the subset of TOML used by the config file: top level keys with strings, integers, booleans and
 * arrays of those, plus comments.
 *
 * Error messages give the line number and never quote the file, because it contains the token.
 */
internal fun parseToml(text: String): Map<String, Any> = TomlParser(text).parse()

internal fun tomlString(value: String) = buildString {
    append('"')
    for (char in value) {
        when {
            char == '"' || char == '\\' -> append('\\').append(char)
            char.code < 0x20 || char.code == 0x7F -> append("\\u%04X".format(char.code))
            else -> append(char)
        }
    }
    append('"')
}

private class TomlParser(private val text: String) {
    private var position = 0

    fun parse(): Map<String, Any> {
        val result = LinkedHashMap<String, Any>()
        skip(newlines = true)
        while (position < text.length) {
            val start = position
            while (position < text.length && (text[position].isLetterOrDigit() || text[position] in "_-")) position++
            if (position == start) fail("expected a key")
            val key = text.substring(start, position)
            skip(newlines = false)
            expect('=')
            skip(newlines = false)
            if (result.put(key, value()) != null) fail("duplicate key")
            skip(newlines = false)
            if (position < text.length && text[position] != '\n') fail("expected the end of the line")
            skip(newlines = true)
        }
        return result
    }

    private fun value(): Any = when (text.getOrNull(position)) {
        '"' -> basicString()
        '\'' -> literalString()
        '[' -> array()
        else -> bare()
    }

    private fun basicString(): String {
        position++
        val result = StringBuilder()
        while (true) {
            when (val char = text.getOrNull(position++)) {
                null, '\n' -> fail("unterminated string")
                '"' -> return result.toString()
                '\\' -> when (text.getOrNull(position++)) {
                    '"' -> result.append('"')
                    '\\' -> result.append('\\')
                    'n' -> result.append('\n')
                    't' -> result.append('\t')
                    'r' -> result.append('\r')
                    'u' -> {
                        val code = text.substring(position, minOf(position + 4, text.length)).toIntOrNull(16)
                            ?: fail("invalid unicode escape")
                        result.append(code.toChar())
                        position += 4
                    }
                    else -> fail("invalid escape sequence")
                }
                else -> result.append(char)
            }
        }
    }

    private fun literalString(): String {
        val end = text.indexOf('\'', position + 1)
        if (end < 0 || text.substring(position, end).contains('\n')) fail("unterminated string")
        return text.substring(position + 1, end).also { position = end + 1 }
    }

    private fun array(): List<Any> {
        position++
        val items = mutableListOf<Any>()
        while (true) {
            skip(newlines = true)
            if (text.getOrNull(position) == ']') break
            items += value()
            skip(newlines = true)
            when (text.getOrNull(position)) {
                ',' -> position++
                ']' -> break
                else -> fail("expected ',' or ']'")
            }
        }
        position++
        return items
    }

    private fun bare(): Any {
        val start = position
        while (position < text.length && (text[position].isLetterOrDigit() || text[position] in "+-_")) position++
        return when (val word = text.substring(start, position)) {
            "true" -> true
            "false" -> false
            else -> word.replace("_", "").toLongOrNull() ?: fail("expected a string, number, boolean or array")
        }
    }

    private fun skip(newlines: Boolean) {
        while (position < text.length) {
            val char = text[position]
            when {
                char == '#' -> while (position < text.length && text[position] != '\n') position++
                char == ' ' || char == '\t' || char == '\r' || (char == '\n' && newlines) -> position++
                else -> return
            }
        }
    }

    private fun expect(char: Char) {
        if (text.getOrNull(position) != char) fail("expected '$char'")
        position++
    }

    private fun fail(reason: String): Nothing {
        val line = text.take(position.coerceAtMost(text.length)).count { it == '\n' } + 1
        throw IllegalArgumentException("line $line: $reason")
    }
}
