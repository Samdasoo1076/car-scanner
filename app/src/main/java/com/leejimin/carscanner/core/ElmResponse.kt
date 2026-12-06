package com.leejimin.carscanner.core

/**
 * Turns a raw ELM327 byte stream into clean logical lines.
 *
 * Cheap ELM327 v1.5/v2.1 clones answer with any mix of: the echoed command, `SEARCHING...`,
 * `BUS INIT: ...OK`, NUL padding, stray CR/LF, a `>` prompt, and `?` for unsupported AT commands.
 * This cleaner normalises all of that so the protocol layer only ever sees data lines.
 */
object ElmResponse {

    private val FRAME_PREFIX = Regex("^[0-9A-F]{1,2}:")
    private val COUNTER_LINE = Regex("^[0-9A-F]{3}$")

    fun clean(command: String, raw: String): String {
        val commandKey = Hex.compact(command)
        val lines = ArrayList<String>()
        for (piece in raw.replace("\u0000", " ").split('\r', '\n')) {
            var line = piece.trim().trim('\u0002', '\u0003', '\u0006', '\u0007', '>').trim()
            if (line.isEmpty()) continue
            if (line == ">") continue
            if (line.uppercase().startsWith("SEARCHING")) continue
            if (line.uppercase().startsWith("BUS INIT") && line.uppercase().contains("OK")) continue
            // Echo: with ATE1 on (or a clone that ignores ATE0) the command comes back first.
            val key = Hex.compact(line)
            if (key == commandKey) continue
            if (line.uppercase() == "STOPPED") continue
            line = normalize(line)
            if (line.isEmpty()) continue
            lines.add(line)
        }
        return lines.joinToString("\n")
    }

    /** Strips frame prefixes (`0:`, `1:`), `014`-style counters and compacts hex data. */
    fun normalize(line: String): String {
        var text = line.trim()
        if (text.isEmpty()) return ""
        if (text == "?") return "?"
        text = text.replace(FRAME_PREFIX, "").trim()
        if (COUNTER_LINE.matches(Hex.compact(text))) return ""
        val compact = Hex.compact(text)
        if (compact.isEmpty()) return ""
        val hexish = compact.all { Character.digit(it, 16) >= 0 || it == ':' }
        if (hexish && ':' !in compact) return compact
        // Text replies (ATI, ATRV, error messages) keep their spacing and case.
        return text.uppercase()
    }

    fun isError(cleaned: String): Boolean {
        if (cleaned.isBlank()) return true
        val upper = cleaned.uppercase()
        return cleaned.trim() == "?" || upper.contains("UNABLE TO CONNECT") || upper.contains("CAN ERROR") ||
            upper.contains("BUS ERROR") || upper.contains("BUS INIT: ERROR") || upper.contains("BUFFER FULL")
    }

    fun isNoData(cleaned: String): Boolean =
        cleaned.uppercase().replace(" ", "").contains("NODATA")

    /** Pulls a voltage like 12.6V out of ATRV text. */
    fun parseVoltage(cleaned: String): Double? {
        val match = Regex("(\\d{1,2}(?:[.,]\\d{1,2})?)\\s*V").find(cleaned) ?: return null
        return match.groupValues[1].replace(',', '.').toDoubleOrNull()
    }
}
