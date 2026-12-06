package com.leejimin.carscanner.core

/**
 * OBD-II response framing.
 *
 * Understands both plain single-frame replies (`41 0C 1A F8`), the ELM327 multi-frame display
 * (`014` / `0: ...` / `1: ...`) and raw ISO-TP over CAN (`10 14 ...` / `21 ...` / `22 ...`),
 * which is what VIN (Mode 09 PID 02) and some freeze-frame replies use.
 */
object ObdFrame {

    /** Assembles ISO-TP consecutive frames into the payload. Anything else is returned unchanged. */
    fun reassemble(bytes: IntArray): IntArray {
        if (bytes.size < 2) return bytes
        if ((bytes[0] and 0xF0) != 0x10) return bytes
        val length = ((bytes[0] and 0x0F) shl 8) or bytes[1]
        if (length <= 0 || length > 4095) return bytes.copyOfRange(2, bytes.size)
        val out = ArrayList<Int>(length)
        var i = 2
        var take = 6 // CAN first frame: 6 data bytes after the two PCI bytes
        while (i < bytes.size && out.size < length && take > 0) {
            out.add(bytes[i]); i++; take--
        }
        while (i < bytes.size && out.size < length) {
            if ((bytes[i] and 0xF0) == 0x20) {
                i++
                take = 7 // consecutive frame: 7 data bytes after the one PCI byte
                while (i < bytes.size && take > 0 && out.size < length) {
                    out.add(bytes[i]); i++; take--
                }
            } else {
                i++
            }
        }
        return out.toIntArray()
    }

    /** All byte payloads that follow a `mode+0x40 [pid]` header, with multi-frame replies assembled. */
    fun payloads(response: String, mode: Int, pid: Int): List<IntArray> {
        if (response.isBlank()) return emptyList()
        val collected = ArrayList<Int>()
        for (line in response.split('\r', '\n')) {
            var text = line.trim()
            if (text.isEmpty() || text == "?" || text == "OK") continue
            if (text.uppercase().contains("NO DATA")) continue
            text = text.replace(Regex("^[0-9A-F]{1,2}:"), "").trim()
            if (text.isEmpty()) continue
            val bytes = Hex.toBytes(text) ?: continue
            for (b in bytes) collected.add(b)
        }
        if (collected.isEmpty()) return emptyList()
        val data = reassemble(collected.toIntArray())
        val header = mode + 0x40
        val result = ArrayList<IntArray>()
        var i = 0
        while (i < data.size - 1) {
            val headerMatches = data[i] == header && (pid < 0 || data[i + 1] == pid)
            if (!headerMatches) {
                i++
                continue
            }
            val start = i + if (pid >= 0) 2 else 1
            var next = data.size
            if (pid >= 0) {
                var j = start
                while (j < data.size - 1) {
                    if (data[j] == header && data[j + 1] == pid) {
                        next = j
                        break
                    }
                    j++
                }
            }
            if (start <= data.size) result.add(data.copyOfRange(start, next))
            i = if (next > i) next else i + 1
        }
        return result
    }

    fun firstPayload(response: String, mode: Int, pid: Int): IntArray? = payloads(response, mode, pid).firstOrNull()

    /** Mode 03/07/0A replies carry DTC byte pairs after the mode byte. */
    fun dtcPayload(response: String, mode: Int): IntArray? = firstPayload(response, mode, -1)
}
