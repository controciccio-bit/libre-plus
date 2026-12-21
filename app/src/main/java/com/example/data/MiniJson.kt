package com.example.data

/**
 * Minimal, dependency-free RFC 8259 JSON parser and serializer usable on both
 * Android runtime and pure JVM unit tests without mocked org.json stubs.
 */
internal object MiniJson {

    fun parseObject(raw: String): Map<String, Any?> {
        val parser = Parser(raw)
        parser.skipWhitespace()
        val value = parser.parseObject()
        parser.skipWhitespace()
        if (!parser.isAtEnd()) {
            throw IllegalArgumentException("Caratteri inattesi dopo la fine del JSON alla posizione ${parser.pos}.")
        }
        return value
    }

    fun encode(value: Any?, pretty: Boolean = false): String = buildString {
        writeValue(this, value, pretty, 0)
    }

    private fun writeValue(sb: StringBuilder, value: Any?, pretty: Boolean, indent: Int) {
        when (value) {
            null -> sb.append("null")
            is Boolean -> sb.append(if (value) "true" else "false")
            is Int, is Long -> sb.append(value.toString())
            is Double -> {
                if (value.isNaN() || value.isInfinite()) {
                    sb.append("null")
                } else {
                    sb.append(value.toString())
                }
            }
            is Float -> {
                if (value.isNaN() || value.isInfinite()) {
                    sb.append("null")
                } else {
                    sb.append(value.toString())
                }
            }
            is Number -> sb.append(value.toString())
            is String -> writeString(sb, value)
            is Map<*, *> -> {
                if (value.isEmpty()) {
                    sb.append("{}")
                    return
                }
                sb.append('{')
                val entries = value.entries.toList()
                entries.forEachIndexed { index, (k, v) ->
                    if (pretty) {
                        sb.append('\n')
                        repeat((indent + 1) * 2) { sb.append(' ') }
                    }
                    writeString(sb, k.toString())
                    sb.append(if (pretty) ": " else ":")
                    writeValue(sb, v, pretty, indent + 1)
                    if (index < entries.lastIndex) sb.append(',')
                }
                if (pretty) {
                    sb.append('\n')
                    repeat(indent * 2) { sb.append(' ') }
                }
                sb.append('}')
            }
            is List<*> -> {
                if (value.isEmpty()) {
                    sb.append("[]")
                    return
                }
                sb.append('[')
                value.forEachIndexed { index, item ->
                    if (pretty) {
                        sb.append('\n')
                        repeat((indent + 1) * 2) { sb.append(' ') }
                    }
                    writeValue(sb, item, pretty, indent + 1)
                    if (index < value.lastIndex) sb.append(',')
                }
                if (pretty) {
                    sb.append('\n')
                    repeat(indent * 2) { sb.append(' ') }
                }
                sb.append(']')
            }
            else -> writeString(sb, value.toString())
        }
    }

    private fun writeString(sb: StringBuilder, s: String) {
        sb.append('"')
        for (ch in s) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append(String.format("\\u%04x", ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
    }

    private class Parser(private val src: String) {
        var pos: Int = 0

        fun isAtEnd(): Boolean = pos >= src.length

        fun skipWhitespace() {
            while (pos < src.length && (src[pos] == ' ' || src[pos] == '\n' || src[pos] == '\r' || src[pos] == '\t')) {
                pos++
            }
        }

        private fun expect(ch: Char) {
            if (pos >= src.length || src[pos] != ch) {
                throw IllegalArgumentException("Atteso '$ch' alla posizione $pos nel JSON.")
            }
            pos++
        }

        fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= src.length) throw IllegalArgumentException("Fine inattesa del JSON.")
            return when (val ch = src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Carattere JSON non valido '$ch' alla posizione $pos.")
            }
        }

        fun parseObject(): Map<String, Any?> {
            expect('{')
            skipWhitespace()
            val map = linkedMapOf<String, Any?>()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                if (pos >= src.length || src[pos] != '"') {
                    throw IllegalArgumentException("Chiave JSON attesa alla posizione $pos.")
                }
                val key = parseString()
                skipWhitespace()
                expect(':')
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                if (pos >= src.length) throw IllegalArgumentException("Oggetto JSON non chiuso.")
                when (src[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Atteso ',' o '}' alla posizione $pos.")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            skipWhitespace()
            val list = mutableListOf<Any?>()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                if (pos >= src.length) throw IllegalArgumentException("Array JSON non chiuso.")
                when (src[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Atteso ',' o ']' alla posizione $pos.")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) throw IllegalArgumentException("Sequenza di escape incompleta.")
                        when (val esc = src[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) throw IllegalArgumentException("Escape unicode incompleto.")
                                val hex = src.substring(pos, pos + 4)
                                val code = hex.toIntOrNull(16)
                                    ?: throw IllegalArgumentException("Escape unicode non valido: \\u$hex")
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("Escape JSON non valido: \\$esc")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Stringa JSON non chiusa.")
        }

        private fun parseLiteral(literal: String, value: Any?): Any? {
            if (!src.startsWith(literal, pos)) {
                throw IllegalArgumentException("Valore JSON non valido alla posizione $pos.")
            }
            pos += literal.length
            return value
        }

        private fun parseNumber(): Number {
            val start = pos
            if (src[pos] == '-') pos++
            if (pos >= src.length || src[pos] !in '0'..'9') {
                throw IllegalArgumentException("Numero JSON non valido alla posizione $start.")
            }
            while (pos < src.length && src[pos] in '0'..'9') pos++
            var isFloating = false
            if (pos < src.length && src[pos] == '.') {
                isFloating = true
                pos++
                if (pos >= src.length || src[pos] !in '0'..'9') {
                    throw IllegalArgumentException("Parte decimale non valida alla posizione $start.")
                }
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloating = true
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                if (pos >= src.length || src[pos] !in '0'..'9') {
                    throw IllegalArgumentException("Esponente non valido alla posizione $start.")
                }
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            val token = src.substring(start, pos)
            return if (isFloating) {
                token.toDoubleOrNull() ?: throw IllegalArgumentException("Numero non valido: $token")
            } else {
                token.toLongOrNull() ?: token.toDoubleOrNull()
                    ?: throw IllegalArgumentException("Numero non valido: $token")
            }
        }
    }

    fun Map<String, Any?>.optString(key: String, default: String = ""): String =
        (this[key] as? String) ?: this[key]?.toString() ?: default

    fun Map<String, Any?>.optInt(key: String, default: Int): Int = when (val v = this[key]) {
        is Number -> v.toInt()
        is String -> v.toIntOrNull() ?: default
        else -> default
    }

    fun Map<String, Any?>.optIntOrNull(key: String): Int? = when (val v = this[key]) {
        is Number -> v.toInt()
        is String -> v.toIntOrNull()
        else -> null
    }

    fun Map<String, Any?>.optLong(key: String, default: Long): Long = when (val v = this[key]) {
        is Number -> v.toLong()
        is String -> v.toLongOrNull() ?: default
        else -> default
    }

    fun Map<String, Any?>.optLongOrNull(key: String): Long? = when (val v = this[key]) {
        is Number -> v.toLong()
        is String -> v.toLongOrNull()
        else -> null
    }

    fun Map<String, Any?>.optDouble(key: String, default: Double): Double = when (val v = this[key]) {
        is Number -> v.toDouble()
        is String -> v.toDoubleOrNull() ?: default
        else -> default
    }

    fun Map<String, Any?>.optDoubleOrNull(key: String): Double? = when (val v = this[key]) {
        is Number -> v.toDouble()
        is String -> v.toDoubleOrNull()
        else -> null
    }

    fun Map<String, Any?>.optBoolean(key: String, default: Boolean): Boolean = when (val v = this[key]) {
        is Boolean -> v
        is String -> v.equals("true", ignoreCase = true)
        else -> default
    }

    @Suppress("UNCHECKED_CAST")
    fun Map<String, Any?>.optObject(key: String): Map<String, Any?>? = this[key] as? Map<String, Any?>

    fun Map<String, Any?>.optArray(key: String): List<Any?>? = this[key] as? List<Any?>
}
