package com.leejimin.carscanner.core

import com.leejimin.carscanner.core.VinDecoder.Manufacturer

/**
 * 현대/기아 계기판 클러스터(11비트 CAN 헤더 `7C6`)에 `22 B0 02`를 보내 총 주행거리(ODO)를 읽는다.
 * 계기판에서 못 읽으면 엔진 ECU(`7E0`)에 `22 ED 03`·`2103`을 묻는 폴백을 한 번 더 시도한다.
 * 이 프로브는 **현대/기아/제네시스 전용**이라 [read]에 넘긴 제조사가 다르면 보내지 않는다.
 *
 * 표준 Mode 01 `A6`(주행 거리계)는 2019년 이후 차량 위주라 2016년식 모닝(TA)에서는 `NO DATA`가
 * 나오기 쉽다. 그런 차는 계기판 모듈에만 총 주행거리가 있어서, 헤더를 `7C6`으로 바꿔
 * `22 B0 02`(ReadDataByIdentifier)를 묻는다.
 *
 * 응답은 12바이트 전후라 ISO-TP 멀티프레임(`10 0F 62 B0 02 …` / `21 …` / `22 …`)으로 오고,
 * ELM327 클론에 따라 헤더가 붙어(`7CE 10 0F …`) 오기도 한다. 두 경우 모두 여기서 풀어 낸다.
 *
 * **저가 클론의 Flow Control**: `ATSH 7C6`만 바꾸면 클론이 멀티프레임 응답에 보낼
 * Flow Control(`30 00 00`)을 기본 헤더(`7DF`)로 내보내 `NO DATA`로 끊기는 경우가 많다.
 * 그래서 헤더를 바꾼 뒤 `ATFCSH <헤더>` · `ATFCSD 300000` · `ATFCSM 1`을 명시로 보낸다.
 * 클론이 `?`를 돌려줘도 무시하고 진행하고, 그래도 응답이 없으면 `ATFCSM 0`으로 되돌려
 * 한 번 더 묻는다.
 *
 * **헤더·FC 복구**: 요청이 끝나면 성공/실패와 무관하게 반드시 `ATFCSM 0`과 `ATSH 7DF`로
 * 기본 상태를 되돌린다. 헤더가 `7C6`/`7E0`에 남으면 이후 모든 Mode 01 센서 조회가 엉뚱한
 * 모듈로 가서 실패한다. 이 클래스는 세션의 명령 잠금을 잡은 채로 명령을 연달아 보내,
 * 폴링 스레드가 그 사이에 끼어들어 엉뚱한 헤더로 센서를 읽는 일도 막는다.
 */
object ClusterOdometer {

    /** `62 B0 02` 요청 응답 대기 한도. 클론이 버려도 화면이 오래 얼지 않게 짧게 둔다. */
    const val READ_TIMEOUT_MS = 2500L

    /** 7E0 폴백 요청 응답 대기 한도. 폴백까지 길게 붙잡지 않는다. */
    const val FALLBACK_TIMEOUT_MS = 1200L

    const val CLUSTER_HEADER = "7C6"
    const val ENGINE_HEADER = "7E0"
    const val DEFAULT_HEADER = "7DF"
    const val REQUEST = "22B002"
    const val ENGINE_DATA_REQUEST = "22ED03"
    const val ENGINE_MEMORY_REQUEST = "2103"
    const val FLOW_CONTROL_DATA = "300000"

    /** 정상으로 볼 총 주행거리 범위(km). 계기판은 0을 표시하지 않으므로 1부터 본다. */
    const val KM_MIN = 1
    const val KM_MAX = 2_000_000

    /** `62 B0 02` 뒤 payload에서 총 주행거리가 놓이는 3바이트 위치(0부터). */
    const val PRIMARY_OFFSET = 6

    /** `62 ED 03` 뒤 payload의 32-bit big-endian 오프셋(÷1000 km). */
    const val ENGINE_DATA_OFFSET = 49

    /** `61 03` 뒤 payload의 32-bit big-endian 오프셋(÷1000 km). */
    const val ENGINE_MEMORY_OFFSET = 57

    const val SOURCE_CLUSTER = "계기판 7C6"
    const val SOURCE_ENGINE_DATA = "엔진 ECU 7E0 · 22ED03"
    const val SOURCE_ENGINE_MEMORY = "엔진 ECU 7E0 · 2103"

    /** 7E0 폴백 응답으로 받아들이는 최대 payload 길이. 이보다 길면 다른 응답으로 본다. */
    private const val ENGINE_PAYLOAD_MAX = 128

    data class Reading(val km: Int, val offset: Int, val payload: IntArray, val source: String = SOURCE_CLUSTER) {
        val formatted: String get() = "%,d".format(km)
    }

    /**
     * 마지막 총 주행거리 조회 결과(연결 설정의 진단 정보·RAW 터미널에서 본다).
     * 세션 로그는 폴링 때문에 금방 밀리므로 따로 남긴다. 7C6과 7E0 폴백 시도를 모두 적는다.
     */
    @Volatile var lastResult: String = ""
        private set

    /** 마지막 조회의 원본 응답들(정리 전 바이트, 시도별 라벨). 오프셋을 맞출 때 쓴다. */
    @Volatile var lastRawReply: String = ""
        private set

    /**
     * `ATSH 7C6`(+Flow Control) → `22 B0 02` → 실패 시 `7E0` 폴백 → `ATFCSM 0`·`ATSH 7DF` 복구까지
     * 한 묶음으로 보내고, 성공하면 총 주행거리를 돌려준다. 응답이 없거나 `NO DATA`/`?`/오류/타임아웃이면
     * null. 어떤 경우에도 예외를 밖으로 던지지 않고, 헤더·FC는 복구한 뒤 돌아온다.
     *
     * `7C6`·`7E0` 프로브는 현대/기아/제네시스 전용이다. VIN을 못 읽어 제조사를 모르는 경우([Manufacturer.UNKNOWN])만
     * 지민님 모닝 호환을 위해 프로브를 허용하고, 타 제조사가 판별되면 표준 OBD `01 A6`만 쓰게 프로브를 보내지 않는다.
     */
    fun read(session: Elm327Session, manufacturer: Manufacturer = Manufacturer.UNKNOWN): Reading? {
        if (!usesHyundaiProbes(manufacturer)) {
            val message = "타 제조사(${manufacturer.label}) — 표준 OBD 01 A6만 조회"
            lastRawReply = "(현대/기아 전용 7C6·7E0 프로브 생략)"
            lastResult = message
            session.log.add(RingLog.Kind.INFO, message)
            return null
        }
        return session.exclusive {
            val log = session.log
            val attempts = ArrayList<String>()
            val rawParts = ArrayList<String>()
            var reading: Reading? = null
            try {
                reading = readCluster(session, attempts, rawParts)
                if (reading == null) reading = readEngineEcu(session, attempts, rawParts)
            } catch (e: Exception) {
                log.add(RingLog.Kind.ERROR, "총주행거리 조회 실패: ${e.message ?: e.javaClass.simpleName}")
                attempts.add("오류 ${e.message ?: e.javaClass.simpleName}")
            } finally {
                restoreFlowControlAndHeader(session)
            }
            lastRawReply = if (rawParts.isEmpty()) "(원본 응답 없음)" else rawParts.joinToString(" | ")
            lastResult = formatResult(reading, attempts)
            if (reading != null) {
                val width = if (reading.source == SOURCE_CLUSTER) 3 else 4
                log.add(
                    RingLog.Kind.INFO,
                    "총주행거리 ${reading.formatted} km · ${reading.source} " +
                        "(payload[${reading.offset}..${reading.offset + width - 1}] ${Hex.fromBytes(reading.payload)})"
                )
            } else {
                log.add(RingLog.Kind.INFO, "총주행거리 응답 없음 — $lastResult")
            }
            reading
        }
    }

    /** 현대/기아/제네시스만 7C6·7E0 프로브를 쓴다. VIN을 못 읽은 UNKNOWN은 지민님 모닝 호환으로 허용. */
    fun usesHyundaiProbes(manufacturer: Manufacturer): Boolean = when (manufacturer) {
        Manufacturer.HYUNDAI, Manufacturer.KIA, Manufacturer.GENESIS, Manufacturer.UNKNOWN -> true
        else -> false
    }

    // ------------------------------------------------------------------ session sequence

    /** 계기판 7C6에 Flow Control을 명시해 `22 B0 02`를 묻는다. 실패하면 FCSM 0으로 한 번 더 묻는다. */
    private fun readCluster(
        session: Elm327Session,
        attempts: MutableList<String>,
        rawParts: MutableList<String>
    ): Reading? {
        val log = session.log
        if (!selectHeader(session, CLUSTER_HEADER)) {
            attempts.add("7C6 ATSH 거절")
            rawParts.add("7C6: ATSH $CLUSTER_HEADER 거절")
            log.add(RingLog.Kind.INFO, "계기판 헤더(ATSH $CLUSTER_HEADER) 선택 실패 — 엔진 ECU 7E0 폴백을 시도합니다")
            return null
        }
        applyFlowControl(session, CLUSTER_HEADER)
        val timeout = minOf(session.config.longTimeoutMs, READ_TIMEOUT_MS)
        var reply = session.command(REQUEST, timeout)
        rawParts.add("7C6 $REQUEST: ${summarize(reply, 400)}")
        var parsed = parse(reply)
        if (parsed == null) {
            // 클론이 ATFCSM 1 자동 Flow Control을 처리하지 못하는 경우를 위해 FCSM 0으로 한 번 더 시도한다.
            sendQuietly(session, "ATFCSM 0")
            log.add(RingLog.Kind.INFO, "7C6 응답 없음 → ATFCSM 0 후 $REQUEST 재시도")
            reply = session.command(REQUEST, timeout)
            rawParts.add("7C6 $REQUEST 재시도(FCSM 0): ${summarize(reply, 400)}")
            parsed = parse(reply)
        }
        if (parsed != null) {
            val reading = parsed.copy(source = SOURCE_CLUSTER)
            attempts.add("7C6 성공 ${reading.formatted}km")
            return reading
        }
        attempts.add("7C6 응답 없음")
        return null
    }

    /** 7C6에서 못 읽었을 때만 엔진 ECU 7E0에 `22 ED 03`·`2103`을 묻는다. */
    private fun readEngineEcu(
        session: Elm327Session,
        attempts: MutableList<String>,
        rawParts: MutableList<String>
    ): Reading? {
        val log = session.log
        if (!selectHeader(session, ENGINE_HEADER)) {
            attempts.add("7E0 ATSH 거절")
            rawParts.add("7E0: ATSH $ENGINE_HEADER 거절")
            return null
        }
        applyFlowControl(session, ENGINE_HEADER)
        val timeout = minOf(session.config.longTimeoutMs, FALLBACK_TIMEOUT_MS)
        var reading = tryEngineRequests(session, timeout, rawParts, "7E0")
        if (reading == null) {
            sendQuietly(session, "ATFCSM 0")
            log.add(RingLog.Kind.INFO, "7E0 응답 없음 → ATFCSM 0 후 $ENGINE_DATA_REQUEST·$ENGINE_MEMORY_REQUEST 재시도")
            reading = tryEngineRequests(session, timeout, rawParts, "7E0 재시도(FCSM 0)")
        }
        if (reading == null) {
            attempts.add("7E0 $ENGINE_DATA_REQUEST·$ENGINE_MEMORY_REQUEST 응답 없음")
        } else {
            attempts.add("${reading.source} 성공 ${reading.formatted}km")
        }
        return reading
    }

    private fun tryEngineRequests(
        session: Elm327Session,
        timeout: Long,
        rawParts: MutableList<String>,
        label: String
    ): Reading? {
        val dataReply = session.command(ENGINE_DATA_REQUEST, timeout)
        rawParts.add("$label $ENGINE_DATA_REQUEST: ${summarize(dataReply, 400)}")
        parseEngineData(dataReply)?.let { return it }
        val memoryReply = session.command(ENGINE_MEMORY_REQUEST, timeout)
        rawParts.add("$label $ENGINE_MEMORY_REQUEST: ${summarize(memoryReply, 400)}")
        return parseEngineMemory(memoryReply)
    }

    private fun applyFlowControl(session: Elm327Session, header: String) {
        // 저가 클론은 ATFCSH/ATFCSD/ATFCSM에 `?`를 돌려주기도 한다. 무시하고 계속 진행한다.
        val commands = listOf("ATFCSH $header", "ATFCSD $FLOW_CONTROL_DATA", "ATFCSM 1")
        for (cmd in commands) {
            val reply = try {
                session.command(cmd, 1600)
            } catch (_: Exception) {
                ""
            }
            if (reply.trim() == "?") session.log.add(RingLog.Kind.INFO, "$cmd 미지원 (무시)")
        }
        session.log.add(RingLog.Kind.INFO, "플로우 컨트롤 명시 설정 → 헤더 $header · 데이터 $FLOW_CONTROL_DATA")
    }

    private fun sendQuietly(session: Elm327Session, command: String) {
        try {
            session.command(command, 1600)
        } catch (_: Exception) {
        }
    }

    // ------------------------------------------------------------------ parsing

    /** ELM327 응답 문자열에서 계기판(`62 B0 02`) 총 주행거리를 뽑는다. 헤더 표시 ON/OFF, 멀티프레임 모두 처리. */
    fun parse(response: String): Reading? {
        val bytes = toBytes(response) ?: return null
        val payload = findPayload(ObdFrame.reassemble(bytes)) ?: return null
        return fromPayload(payload)
    }

    /**
     * 엔진 ECU `22 ED 03` 응답(`62 ED 03` 뒤의 32-bit big-endian ÷ 1000 km, 오프셋 49..52)을 뽑는다.
     * 응답 길이나 값이 조금이라도 이상하면 엉뚱한 값을 주행거리로 쓰지 않도록 null을 돌려준다.
     */
    fun parseEngineData(response: String): Reading? {
        val data = reassembled(response) ?: return null
        val payload = findPayloadAfter(data, intArrayOf(0x62, 0xED, 0x03)) ?: return null
        val km = scaledValueAt(payload, ENGINE_DATA_OFFSET, 1000.0) ?: return null
        return Reading(km, ENGINE_DATA_OFFSET, payload, SOURCE_ENGINE_DATA)
    }

    /** 엔진 ECU `21 03` 응답(`61 03` 뒤의 32-bit big-endian ÷ 1000 km, 오프셋 57..60)을 뽑는다. */
    fun parseEngineMemory(response: String): Reading? {
        val data = reassembled(response) ?: return null
        val payload = findPayloadAfter(data, intArrayOf(0x61, 0x03)) ?: return null
        val km = scaledValueAt(payload, ENGINE_MEMORY_OFFSET, 1000.0) ?: return null
        return Reading(km, ENGINE_MEMORY_OFFSET, payload, SOURCE_ENGINE_MEMORY)
    }

    private fun reassembled(response: String): IntArray? {
        val bytes = toBytes(response) ?: return null
        return ObdFrame.reassemble(bytes)
    }

    /**
     * 응답 문자열을 바이트 하나로 이어 붙인다.
     * `SEARCHING...`·`NO DATA`·`?`·`OK`·`STOPPED`·`ERROR`, `0:`/`1:` 줄 번호, `7CE` 같은 CAN 헤더를 걷어 낸다.
     */
    fun toBytes(response: String): IntArray? {
        if (response.isBlank()) return null
        val collected = ArrayList<Int>()
        for (line in response.split('\r', '\n')) {
            var text = line.trim()
            if (text.isEmpty()) continue
            if (text == "?") continue
            val flat = text.uppercase().replace(" ", "").replace("\u0000", "")
            if (flat.isEmpty()) continue
            if (flat.startsWith("SEARCHING") || flat.startsWith("BUSINIT") || flat == "STOPPED" || flat == "OK") continue
            if (flat.contains("NODATA")) continue
            if (flat.contains("ERROR") || flat.contains("UNABLETOCONNECT") || flat.contains("BUFFERFULL")) continue
            text = text.replace(Regex("^[0-9A-Fa-f]{1,2}:"), "").trim()
            var compact = Hex.compact(text)
            if (compact.isEmpty()) continue
            // ATH1 상태: `7CE 22 00 00` 처럼 응답 주소 3자리가 앞에 붙는다.
            if (compact.length > 3 && isResponseHeader(compact.take(3))) {
                val rest = compact.substring(3)
                if (rest.length >= 2 && rest.length % 2 == 0) compact = rest
            }
            if (compact.length % 2 != 0) continue
            val bytes = Hex.toBytes(compact) ?: continue
            for (b in bytes) collected.add(b)
        }
        if (collected.isEmpty()) return null
        return collected.toIntArray()
    }

    /** 11비트 CAN 응답 주소(7C0~7FF, 7E0~7FF). 데이터 첫 바이트가 우연히 여기 걸리는 일은 드물다. */
    private fun isResponseHeader(text: String): Boolean {
        val value = text.toIntOrNull(16) ?: return false
        return value in 0x7C0..0x7FF || value in 0x7E0..0x7FF
    }

    /** 조립된 바이트에서 `62 B0 02` 를 찾아 그 뒤 payload를 잘라 낸다. */
    fun findPayload(data: IntArray, mode: Int = 0x62, high: Int = 0xB0, low: Int = 0x02): IntArray? {
        var start = -1
        var i = 0
        while (i <= data.size - 3) {
            if (data[i] == mode && data[i + 1] == high && data[i + 2] == low) {
                start = i
                break
            }
            i++
        }
        if (start < 0) return null
        var end = data.size
        var j = start + 3
        while (j <= data.size - 3) {
            if (data[j] == mode && data[j + 1] == high && data[j + 2] == low) {
                end = j
                break
            }
            j++
        }
        return data.copyOfRange(start + 3, end)
    }

    /** 조립된 바이트에서 지정한 접두 바이트열 뒤의 payload를 잘라 낸다(7E0 폴백 응답용). */
    private fun findPayloadAfter(data: IntArray, prefix: IntArray): IntArray? {
        if (data.size < prefix.size + 4) return null
        var start = -1
        loop@ for (i in 0..data.size - prefix.size) {
            for (j in prefix.indices) {
                if (data[i + j] != prefix[j]) continue@loop
            }
            start = i
            break
        }
        if (start < 0) return null
        return data.copyOfRange(start + prefix.size, data.size)
    }

    /**
     * payload에서 24비트 big-endian km를 읽는다. 기본 위치는 [PRIMARY_OFFSET](6)이고,
     * 차종에 따라 조금 다르면 기본 위치 가까운 칸(4~8)만 대신 살핀다.
     * 엉뚱한 바이트를 주행거리로 읽어 차계부에 남기지 않도록 범위를 좁게 둔다.
     */
    fun fromPayload(payload: IntArray): Reading? {
        valueAt(payload, PRIMARY_OFFSET)?.let { return Reading(it, PRIMARY_OFFSET, payload) }
        for (offset in FALLBACK_OFFSETS) {
            valueAt(payload, offset)?.let { return Reading(it, offset, payload) }
        }
        return null
    }

    /** 기본 위치에서 가까운 순서. */
    private val FALLBACK_OFFSETS = listOf(7, 5, 8, 4)

    private fun valueAt(payload: IntArray, offset: Int): Int? {
        if (offset < 0 || offset + 3 > payload.size) return null
        val km = (payload[offset] shl 16) or (payload[offset + 1] shl 8) or payload[offset + 2]
        if (km < KM_MIN || km > KM_MAX) return null
        return km
    }

    /** 32-bit big-endian 값을 divisor로 나눠 km로 바꾼다. 길이·범위를 엄격히 검증한다. */
    private fun scaledValueAt(payload: IntArray, offset: Int, divisor: Double): Int? {
        if (payload.size < offset + 4 || payload.size > ENGINE_PAYLOAD_MAX) return null
        val raw = (payload[offset].toLong() shl 24) or
            (payload[offset + 1].toLong() shl 16) or
            (payload[offset + 2].toLong() shl 8) or
            payload[offset + 3].toLong()
        if (raw <= 0L) return null
        val km = Math.round(raw / divisor).toDouble()
        if (km < KM_MIN || km > KM_MAX) return null
        return km.toInt()
    }

    // ------------------------------------------------------------------ headers

    private fun selectHeader(session: Elm327Session, header: String): Boolean {
        val reply = try {
            session.command("ATSH $header", 1600)
        } catch (_: Exception) {
            return false
        }
        if (isRefused(reply)) return false
        session.log.add(RingLog.Kind.INFO, "OBD 헤더 → $header")
        return true
    }

    /** 언제나 `ATFCSM 0` → `ATSH 7DF` 순서로 복구한다. 실패 시 ATD로 어댑터를 초기화한다. */
    private fun restoreFlowControlAndHeader(session: Elm327Session) {
        sendQuietly(session, "ATFCSM 0")
        restoreHeader(session)
    }

    /**
     * 기본 헤더 복구. `OK`가 오지 않으면 한 번 더 시도하고, 그래도 안 되면
     * 어댑터를 기본값으로 되돌린(ATD) 뒤 화면 설정(에코·줄바꿈·공백·헤더 숨김)을 다시 맞춘다.
     */
    private fun restoreHeader(session: Elm327Session) {
        val log = session.log
        repeat(2) {
            val reply = try {
                session.command("ATSH $DEFAULT_HEADER", 1600)
            } catch (e: Exception) {
                log.add(RingLog.Kind.ERROR, "기본 헤더 복구 중 오류: ${e.message ?: e.javaClass.simpleName}")
                return
            }
            if (!isRefused(reply)) {
                log.add(RingLog.Kind.INFO, "OBD 헤더 복구 → $DEFAULT_HEADER")
                return
            }
        }
        log.add(RingLog.Kind.ERROR, "기본 헤더($DEFAULT_HEADER) 복구 실패 — ATD로 어댑터를 초기 상태로 되돌립니다")
        for (cmd in listOf("ATD", "ATE0", "ATL0", "ATS0", "ATH0")) {
            try { session.command(cmd, 1600) } catch (_: Exception) { }
        }
    }

    /** `?`, `UNABLE TO CONNECT`, `ERROR` 처럼 어댑터가 거절한 응답만 실패로 본다. 빈 응답은 통과. */
    private fun isRefused(reply: String): Boolean {
        val upper = reply.uppercase()
        if (reply.trim() == "?") return true
        return upper.contains("UNABLE") || upper.contains("ERROR") || upper.contains("BUFFER FULL")
    }

    private fun formatResult(reading: Reading?, attempts: List<String>): String {
        if (reading != null) {
            val width = if (reading.source == SOURCE_CLUSTER) 3 else 4
            val detail = "payload[${reading.offset}..${reading.offset + width - 1}]"
            val prefix = if (reading.source == SOURCE_CLUSTER) "" else "7C6 실패 → "
            return "${prefix}${reading.source} 성공: ${reading.formatted} km ($detail)"
        }
        return "응답 없음 — ${attempts.joinToString(" · ").ifBlank { "원인 없음" }}"
    }

    private fun summarize(reply: String, limit: Int = 120): String {
        if (reply.isBlank()) return "(빈 응답)"
        return reply.replace("\n", " | ").take(limit)
    }
}
