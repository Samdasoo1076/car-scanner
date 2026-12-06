package com.leejimin.carscanner.core

/**
 * 아주 작은 JSON 인코더·파서.
 *
 * 서버 응답을 읽고 요청 본문을 만들 때만 쓴다. Android 클래스(org.json)에 기대지 않으므로
 * 단위 시험에서 실제 직렬화·해석을 그대로 확인할 수 있다. 값은 null·Boolean·Long·Double·
 * String·List·Map 만 다룬다.
 */
object Json {

    fun write(value: Any?): String {
        val out = StringBuilder()
        writeTo(out, value)
        return out.toString()
    }

    private fun writeTo(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append("null")
            is Boolean -> out.append(if (value) "true" else "false")
            is Int, is Long, is Short, is Byte -> out.append(value.toString())
            is Double -> out.append(number(value))
            is Float -> out.append(number(value.toDouble()))
            is Number -> out.append(value.toString())
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((key, item) in value) {
                    if (!first) out.append(',')
                    first = false
                    string(out, key?.toString() ?: "")
                    out.append(':')
                    writeTo(out, item)
                }
                out.append('}')
            }
            is Iterable<*> -> {
                out.append('[')
                var first = true
                for (item in value) {
                    if (!first) out.append(',')
                    first = false
                    writeTo(out, item)
                }
                out.append(']')
            }
            is Array<*> -> writeTo(out, value.toList())
            else -> string(out, value.toString())
        }
    }

    private fun number(value: Double): String {
        if (value.isNaN() || value.isInfinite()) return "null"
        if (value == value.toLong().toDouble() && kotlin.math.abs(value) < 1e15) return value.toLong().toString()
        return value.toString()
    }

    private fun string(out: StringBuilder, value: String) {
        out.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (ch < ' ') out.append("\\u").append(String.format("%04x", ch.code)) else out.append(ch)
            }
        }
        out.append('"')
    }

    fun parse(text: String): Any? {
        val reader = Reader(text)
        reader.skip()
        val value = reader.value()
        reader.skip()
        if (!reader.done()) throw IllegalArgumentException("JSON 뒤에 알 수 없는 내용이 있습니다.")
        return value
    }

    @Suppress("UNCHECKED_CAST")
    fun parseObject(text: String): Map<String, Any?> {
        val value = parse(text)
        return value as? Map<String, Any?> ?: throw IllegalArgumentException("JSON 객체가 아닙니다.")
    }

    private class Reader(private val text: String) {
        private var index = 0

        fun done(): Boolean = index >= text.length

        fun skip() {
            while (index < text.length && text[index].isWhitespace()) index++
        }

        fun value(): Any? {
            skip()
            if (index >= text.length) throw IllegalArgumentException("JSON이 일찍 끝났습니다.")
            return when (val ch = text[index]) {
                '{' -> obj()
                '[' -> list()
                '"' -> str()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (ch == '-' || ch.isDigit()) num() else throw IllegalArgumentException("JSON 값이 아닙니다: $ch")
            }
        }

        private fun obj(): Map<String, Any?> {
            index++ // {
            val result = LinkedHashMap<String, Any?>()
            skip()
            if (peek() == '}') { index++; return result }
            while (true) {
                skip()
                if (peek() != '"') throw IllegalArgumentException("JSON 키가 문자열이 아닙니다.")
                val key = str()
                skip()
                if (peek() != ':') throw IllegalArgumentException("JSON 키 뒤에 :가 없습니다.")
                index++
                result[key] = value()
                skip()
                when (peek()) {
                    ',' -> { index++; continue }
                    '}' -> { index++; return result }
                    else -> throw IllegalArgumentException("JSON 객체가 닫히지 않았습니다.")
                }
            }
        }

        private fun list(): List<Any?> {
            index++ // [
            val result = ArrayList<Any?>()
            skip()
            if (peek() == ']') { index++; return result }
            while (true) {
                result.add(value())
                skip()
                when (peek()) {
                    ',' -> { index++; continue }
                    ']' -> { index++; return result }
                    else -> throw IllegalArgumentException("JSON 배열이 닫히지 않았습니다.")
                }
            }
        }

        private fun str(): String {
            index++ // "
            val out = StringBuilder()
            while (true) {
                if (index >= text.length) throw IllegalArgumentException("JSON 문자열이 닫히지 않았습니다.")
                val ch = text[index++]
                when (ch) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (index >= text.length) throw IllegalArgumentException("JSON 이스케이프가 잘렸습니다.")
                        when (val esc = text[index++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (index + 4 > text.length) throw IllegalArgumentException("JSON 유니코드가 잘렸습니다.")
                                out.append(text.substring(index, index + 4).toInt(16).toChar())
                                index += 4
                            }
                            else -> throw IllegalArgumentException("알 수 없는 이스케이프: $esc")
                        }
                    }
                    else -> out.append(ch)
                }
            }
        }

        private fun num(): Number {
            val start = index
            if (peek() == '-') index++
            while (index < text.length && text[index].isDigit()) index++
            var fractional = false
            if (index < text.length && text[index] == '.') {
                fractional = true
                index++
                while (index < text.length && text[index].isDigit()) index++
            }
            if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
                fractional = true
                index++
                if (index < text.length && (text[index] == '+' || text[index] == '-')) index++
                while (index < text.length && text[index].isDigit()) index++
            }
            val raw = text.substring(start, index)
            return if (fractional) raw.toDouble() else raw.toLongOrNull() ?: raw.toDouble()
        }

        private fun literal(word: String, value: Any?): Any? {
            if (!text.startsWith(word, index)) throw IllegalArgumentException("JSON 값이 아닙니다.")
            index += word.length
            return value
        }

        private fun peek(): Char = if (index < text.length) text[index] else '\u0000'
    }
}
