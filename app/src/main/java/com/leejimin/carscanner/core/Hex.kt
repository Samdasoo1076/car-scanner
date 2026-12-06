package com.leejimin.carscanner.core

/**
 * Hex helpers shared by the ELM327 parser and the demo vehicle.
 *
 * Everything is plain Kotlin (no Android) so the whole protocol layer is unit-tested on the JVM.
 */
object Hex {

    /** Uppercases and removes the spaces/tabs ELM327 clones sprinkle through their replies. */
    fun compact(text: String): String {
        val out = StringBuilder(text.length)
        for (c in text) {
            if (c == ' ' || c == '\t' || c == '\u00A0') continue
            out.append(c.uppercaseChar())
        }
        return out.toString()
    }

    /** Parses an even-length hex string into bytes; returns null for anything that is not pure hex. */
    fun toBytes(text: String): IntArray? {
        val s = compact(text)
        if (s.isEmpty() || s.length % 2 != 0) return null
        for (c in s) if (Character.digit(c, 16) < 0) return null
        val out = IntArray(s.length / 2)
        for (i in out.indices) {
            out[i] = (Character.digit(s[i * 2], 16) shl 4) or Character.digit(s[i * 2 + 1], 16)
        }
        return out
    }

    fun fromBytes(values: IntArray, separator: String = " "): String {
        val out = StringBuilder(values.size * 3)
        for ((index, value) in values.withIndex()) {
            if (index > 0) out.append(separator)
            out.append(HEX[value and 0xFF])
        }
        return out.toString()
    }

    fun fromBytes(values: ByteArray, separator: String = " "): String {
        val ints = IntArray(values.size) { values[it].toInt() and 0xFF }
        return fromBytes(ints, separator)
    }

    /** Command bytes for a request such as 010C. */
    fun request(vararg bytes: Int): String = fromBytes(bytes, "")

    private val HEX = Array(256) { "%02X".format(it) }
}
