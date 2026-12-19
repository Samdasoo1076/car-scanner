package com.leejimin.carscanner.core

import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Bounded TX/RX log shown in the terminal and used for diagnostics. */
class RingLog(val capacity: Int = 400) {

    enum class Kind { TX, RX, INFO, ERROR }

    data class Entry(val timestamp: Long, val kind: Kind, val text: String)

    private val entries = ArrayDeque<Entry>()

    @Synchronized
    fun add(kind: Kind, text: String) {
        entries.addLast(Entry(System.currentTimeMillis(), kind, text))
        while (entries.size > capacity) entries.removeFirst()
    }

    @Synchronized
    fun snapshot(): List<Entry> = entries.toList()

    @Synchronized
    fun clear() = entries.clear()

    @Synchronized
    fun asText(): String {
        val format = SimpleDateFormat("HH:mm:ss.SSS", Locale.KOREA)
        return entries.joinToString("\n") { "${format.format(Date(it.timestamp))} ${it.kind} ${it.text}" }
    }
}

data class ElmConfig(
    val skipAtz: Boolean = false,
    val minGapMs: Long = 30,
    val commandTimeoutMs: Long = 1200,
    val longTimeoutMs: Long = 4500
)

/**
 * An ELM327 conversation: AT setup, PID reads, DTC blocks, freeze frame, VIN.
 *
 * Written around the behaviour of cheap clones: echoed commands are ignored, `?` answers to
 * ATE0/ATAT1 do not abort setup, NUL/noise is filtered, one command at a time with a minimum gap,
 * and a session is usable even when the adapter never sends the `>` prompt.
 */
class Elm327Session(
    val transport: ObdTransport,
    val config: ElmConfig = ElmConfig(),
    val log: RingLog = RingLog()
) {

    @Volatile var adapterId: String = ""
    @Volatile var protocolCode: String = ""
    @Volatile var protocolName: String = ""
    @Volatile var voltage: Double? = null
    @Volatile var supportedPids: Set<Int> = emptySet()
    @Volatile var initialized: Boolean = false

    private val lock = Any()
    private var lastSendAt = 0L
    private val MULTI_FRAME_ISO = Regex("(?m)^\\s*10\\s[0-9A-F]{2}\\s")
    private val MULTI_FRAME_COUNTER = Regex("(?m)^\\s*014\\s*$")

    val transportName: String get() = transport.displayName
    val kind: TransportKind get() = transport.kind
    val isConnected: Boolean get() = transport.isConnected

    fun connect() {
        transport.connect()
        log.add(RingLog.Kind.INFO, "연결됨: ${transport.displayName}")
    }

    fun disconnect() {
        try { transport.disconnect() } catch (_: Exception) {}
        initialized = false
        log.add(RingLog.Kind.INFO, "연결 해제")
    }

    /** Sends one command and returns the cleaned reply (may be empty). */
    fun command(cmd: String, timeoutMs: Long = config.commandTimeoutMs): String {
        synchronized(lock) {
            if (!transport.isConnected) throw IllegalStateException("어댑터에 연결되어 있지 않습니다")
            val now = System.currentTimeMillis()
            val gap = config.minGapMs - (now - lastSendAt)
            if (gap > 0) {
                try { Thread.sleep(gap) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
            }
            log.add(RingLog.Kind.TX, cmd)
            transport.write((cmd + "\r").toByteArray(Charsets.US_ASCII))
            lastSendAt = System.currentTimeMillis()
            val raw = readReply(timeoutMs)
            val cleaned = ElmResponse.clean(cmd, raw)
            if (cleaned.isEmpty()) {
                log.add(RingLog.Kind.RX, "(응답 없음)")
            } else {
                log.add(RingLog.Kind.RX, cleaned.replace("\n", " | "))
            }
            return cleaned
        }
    }

    /**
     * 여러 명령을 끊김 없이 보낼 때 쓴다(예: 계기판 헤더 `7C6` 전환 → 조회 → `7DF` 복구).
     * 잠금은 재진입 가능하므로 안에서 [command]를 그대로 부를 수 있고, 폴링 스레드가
     * 명령 사이에 끼어들어 엉뚱한 헤더로 센서를 읽는 일을 막는다.
     */
    fun <T> exclusive(block: () -> T): T = synchronized(lock) { block() }

    private fun readReply(timeoutMs: Long): String {
        val deadline = System.currentTimeMillis() + timeoutMs
        val buffer = ByteArrayOutputStream()
        var sawData = false
        var dataDeadline = 0L
        while (System.currentTimeMillis() < deadline) {
            val remaining = deadline - System.currentTimeMillis()
            val chunk = try {
                transport.read(minOf(remaining, 250L).coerceAtLeast(1L))
            } catch (e: Exception) {
                log.add(RingLog.Kind.ERROR, "읽기 실패: ${e.message}")
                break
            }
            if (chunk.isNotEmpty()) {
                buffer.write(chunk)
                sawData = true
                val text = buffer.toString(Charsets.US_ASCII.name())
                if (text.contains('>')) break
                val upper = text.uppercase()
                // A clone prints "SEARCHING..." immediately and the real reply seconds later,
                // so that progress line must not end the read.
                if (upper.contains("SEARCHING") || upper.contains("BUS INIT")) {
                    dataDeadline = 0L
                    continue
                }
                // Multi-frame replies (VIN, long DTC lists) arrive as several lines with gaps.
                val window = if (looksMultiFrame(text)) 400L else 60L
                dataDeadline = System.currentTimeMillis() + window
                if (System.currentTimeMillis() >= dataDeadline) break
            } else if (sawData && dataDeadline > 0 && System.currentTimeMillis() >= dataDeadline) {
                break
            }
        }
        return buffer.toString(Charsets.US_ASCII.name())
    }

    private fun looksMultiFrame(text: String): Boolean {
        val upper = text.uppercase()
        return MULTI_FRAME_ISO.containsMatchIn(upper) || MULTI_FRAME_COUNTER.containsMatchIn(upper) ||
            upper.contains("\n0:") || upper.startsWith("0:") || upper.contains("\n1:")
    }

    /** Full ELM327 setup for a clone; returns false only when every ATZ attempt fails. */
    fun initialize(): Boolean {
        var ok = true
        if (!config.skipAtz) {
            var reply = command("ATZ", config.longTimeoutMs)
            if (ElmResponse.isError(reply)) {
                log.add(RingLog.Kind.INFO, "ATZ 실패 · 재시도")
                reply = command("ATZ", config.longTimeoutMs)
            }
            if (ElmResponse.isError(reply)) {
                log.add(RingLog.Kind.ERROR, "ATZ 응답 없음 — ATZ 생략 모드로 계속 진행합니다")
                ok = false
            } else {
                // Clones need a moment after the reset before they accept the next AT command.
                try { Thread.sleep(300) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
            }
        }
        // '?' here is normal on clones that do not implement the command; never abort setup.
        for (cmd in listOf("ATE0", "ATL0", "ATS0", "ATH0", "ATAT1", "ATSP0")) {
            val reply = command(cmd, 1600)
            if (reply.trim() == "?") log.add(RingLog.Kind.INFO, "$cmd 미지원 (무시)")
        }
        adapterId = command("ATI", 1600).lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        if (adapterId.isEmpty()) adapterId = "ELM327"
        readVoltage()
        supportedPids = scanSupportedPids()
        protocolCode = command("ATDPN", 1600).trim()
        protocolName = describeProtocol(protocolCode)
        initialized = true
        log.add(RingLog.Kind.INFO, "초기화 완료 · $adapterId · $protocolName · PID ${supportedPids.size}개")
        return ok
    }

    fun describeProtocol(code: String): String {
        val text = code.trim().uppercase()
        if (text.isEmpty() || text == "?") return "프로토콜 확인 불가"
        val automatic = text.startsWith("A")
        val key = if (automatic) text.substring(1) else text
        val name = when (key) {
            "0" -> "OBD-II 자동 선택"
            "1" -> "SAE J1850 PWM"
            "2" -> "SAE J1850 VPW"
            "3" -> "ISO 9141-2"
            "4" -> "ISO 14230-4 (KWP, 5보드)"
            "5" -> "ISO 14230-4 (KWP, 고속)"
            "6" -> "ISO 15765-4 CAN (11비트, 500k)"
            "7" -> "ISO 15765-4 CAN (29비트, 500k)"
            "8" -> "ISO 15765-4 CAN (11비트, 250k)"
            "9" -> "ISO 15765-4 CAN (29비트, 250k)"
            "A" -> "SAE J1939 CAN"
            "B" -> "USER1 CAN"
            "C" -> "USER2 CAN"
            else -> "프로토콜 $text"
        }
        return if (automatic) "$name · 자동" else name
    }

    fun readVoltage(): Double? {
        val reply = command("ATRV", 1600)
        val parsed = ElmResponse.parseVoltage(reply)
        if (parsed != null) voltage = parsed
        return parsed
    }

    fun scanSupportedPids(): Set<Int> {
        val result = LinkedHashSet<Int>()
        var base = 0x00
        while (base <= 0x60) {
            val bytes = readPidBytes(base) ?: break
            val block = PidRegistry.supportedFromBitmap(base, bytes)
            if (block.isEmpty()) break
            result.addAll(block)
            if ((base + 0x20) !in block) break
            base += 0x20
        }
        return result
    }

    fun readPidBytes(pid: Int): IntArray? {
        // The first 0100 makes a clone search the bus, which can take several seconds.
        val timeout = if (!initialized || pid == 0x00 || pid == 0x20 || pid == 0x40 || pid == 0x60) {
            config.longTimeoutMs
        } else {
            config.commandTimeoutMs
        }
        val reply = try {
            command("01" + "%02X".format(pid), timeout)
        } catch (e: Exception) {
            log.add(RingLog.Kind.ERROR, "PID %02X 읽기 실패: ${e.message}".format(pid))
            return null
        }
        if (reply.isBlank() || reply.trim() == "?" || ElmResponse.isNoData(reply) || ElmResponse.isError(reply)) return null
        return ObdFrame.firstPayload(reply, 0x01, pid)
    }

    fun readPid(pid: Int): Double? {
        val bytes = readPidBytes(pid) ?: return null
        return PidRegistry.def(pid)?.decode?.invoke(bytes)
    }

    fun readMonitorStatus(): MonitorStatus.Report? {
        val bytes = readPidBytes(0x01) ?: return null
        return MonitorStatus.parse(bytes)
    }

    fun readDtcBlock(mode: Int): List<String> {
        val request = when (mode) {
            3 -> "03"
            7 -> "07"
            10 -> "0A"
            else -> return emptyList()
        }
        val reply = command(request, config.longTimeoutMs)
        if (reply.isBlank() || reply.trim() == "?" || ElmResponse.isNoData(reply)) return emptyList()
        val payload = ObdFrame.dtcPayload(reply, mode) ?: return emptyList()
        return DtcDatabase.decodeAll(payload)
    }

    fun clearDtcs(): Boolean {
        val reply = command("04", config.longTimeoutMs)
        val ok = reply.uppercase().contains("44")
        log.add(RingLog.Kind.INFO, if (ok) "고장 코드 삭제 요청 성공 (Mode 04)" else "고장 코드 삭제 실패: $reply")
        return ok
    }

    fun readVin(timeoutMs: Long = 6000): String? {
        val reply = try {
            command("0902", timeoutMs)
        } catch (_: Exception) {
            return null
        }
        if (reply.isBlank() || ElmResponse.isNoData(reply)) return null
        val payload = ObdFrame.firstPayload(reply, 0x09, 0x02) ?: return null
        if (payload.size < 4) return null
        // Mode 09 PID 02 carries one message-count byte before the 17 VIN characters.
        val body = if (payload[0] == 0x01) payload.copyOfRange(1, payload.size) else payload
        val vin = StringBuilder()
        for (c in body) {
            if (c in 0x30..0x39 || c in 0x41..0x5A) vin.append(c.toChar())
        }
        val text = vin.toString()
        return if (text.length >= 11) text.take(17) else null
    }

    fun readFreezeFramePids(): Set<Int> {
        val reply = command("0200", config.longTimeoutMs)
        val payload = ObdFrame.firstPayload(reply, 0x02, 0x00) ?: return emptySet()
        return PidRegistry.supportedFromBitmap(0x00, payload)
    }

    /** Mode 02 snapshot for one PID; drops the frame-number byte. */
    fun readFreezeFrame(pid: Int): IntArray? {
        val reply = command("02" + "%02X".format(pid) + "00", config.commandTimeoutMs)
        if (reply.isBlank() || ElmResponse.isNoData(reply)) return null
        val payload = ObdFrame.firstPayload(reply, 0x02, pid) ?: return null
        if (payload.isEmpty()) return null
        return payload.copyOfRange(1, payload.size)
    }

    fun diagnostics(): String = buildString {
        appendLine("어댑터: ${adapterId.ifBlank { "-" }}")
        appendLine("연결 방식: ${transport.kind.label}")
        appendLine("장치: $transportName")
        appendLine("프로토콜: ${protocolCode.ifBlank { "-" }} · $protocolName")
        appendLine("배터리: ${voltage?.let { "%.1f V".format(it) } ?: "-"}")
        appendLine("지원 PID: ${supportedPids.size}개")
        appendLine("계기판(7C6) 총주행거리: ${ClusterOdometer.lastResult.ifBlank { "아직 조회 안 함" }}")
        if (ClusterOdometer.lastRawReply.isNotBlank()) {
            appendLine("총주행거리 원본 응답: ${ClusterOdometer.lastRawReply}")
        }
        append("ATZ 생략: ${if (config.skipAtz) "예" else "아니오"} · 명령 간격: ${config.minGapMs}ms")
    }
}
