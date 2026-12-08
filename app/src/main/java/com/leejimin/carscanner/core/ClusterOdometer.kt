package com.leejimin.carscanner.core

/**
 * 현대/기아 계기판 클러스터(11비트 CAN 헤더 `7C6`)에 `22 B0 02`를 보내 총 주행거리(ODO)를 읽는다.
 *
 * 표준 Mode 01 `A6`(주행 거리계)는 2019년 이후 차량 위주라 2016년식 모닝(TA)에서는 `NO DATA`가
 * 나오기 쉽다. 그런 차는 계기판 모듈에만 총 주행거리가 있어서, 헤더를 `7C6`으로 바꿔
 * `22 B0 02`(ReadDataByIdentifier)를 묻는다.
 *
 * 응답은 12바이트 전후라 ISO-TP 멀티프레임(`10 0F 62 B0 02 …` / `21 …` / `22 …`)으로 오고,
 * ELM327 클론에 따라 헤더가 붙어(`7CE 10 0F …`) 오기도 한다. 두 경우 모두 여기서 풀어 낸다.
 *
 * **헤더 복구**: 요청이 끝나면 성공/실패와 무관하게 반드시 `ATSH 7DF`로 기본 OBD 헤더를
 * 되돌린다. 헤더가 `7C6`에 남으면 이후 모든 Mode 01 센서 조회가 계기판 모듈로 가서 실패한다.
 * 이 클래스는 세션의 명령 잠금을 잡은 채로 세 명령을 연달아 보내, 폴링 스레드가 그 사이에
 * 끼어들어 엉뚱한 헤더로 센서를 읽는 일도 막는다.
 */
object ClusterOdometer {

    /** `62 B0 02` 요청 응답 대기 한도. 클론이 버려도 화면이 오래 얼지 않게 짧게 둔다. */
    const val READ_TIMEOUT_MS = 2500L

    const val CLUSTER_HEADER = "7C6"
    const val DEFAULT_HEADER = "7DF"
    const val REQUEST = "22B002"

    /** 정상으로 볼 총 주행거리 범위(km). 계기판은 0을 표시하지 않으므로 1부터 본다. */
    const val KM_MIN = 1
    const val KM_MAX = 2_000_000

    /** `62 B0 02` 뒤 payload에서 총 주행거리가 놓이는 3바이트 위치(0부터). */
    const val PRIMARY_OFFSET = 6

    data class Reading(val km: Int, val offset: Int, val payload: IntArray) {
        val formatted: String get() = "%,d".format(km)
    }

    /**
     * 마지막 계기판 조회 결과(연결 설정의 진단 정보·RAW 터미널에서 본다).
     * 세션 로그는 폴링 때문에 금방 밀리므로 따로 남긴다.
     */
    @Volatile var lastResult: String = ""
        private set

    /** 마지막 `22 B0 02` 원본 응답(정리 전 바이트). 오프셋을 맞출 때 쓴다. */
    @Volatile var lastRawReply: String = ""
        private set

    /**
     * `ATSH 7C6` → `22 B0 02` → `ATSH 7DF`를 한 묶음으로 보내고, 성공하면 총 주행거리를 돌려준다.
     * 응답이 없거나 `NO DATA`/`?`/오류/타임아웃이면 null. 어떤 경우에도 예외를 밖으로 던지지 않고,
     * 기본 헤더는 복구한 뒤 돌아온다.
     */
    fun read(session: Elm327Session): Reading? = session.exclusive {
        val log = session.log
        if (!selectHeader(session, CLUSTER_HEADER)) {
            log.add(RingLog.Kind.INFO, "계기판 헤더(ATSH $CLUSTER_HEADER) 선택 실패 — 조회를 건너뜁니다")
            return@exclusive null
        }
        var reading: Reading? = null
        try {
            val timeout = minOf(session.config.longTimeoutMs, READ_TIMEOUT_MS)
            val reply = session.command(REQUEST, timeout)
            reading = parse(reply)
            lastRawReply = summarize(reply)
            if (reading == null) {
                lastResult = "응답 없음: $lastRawReply"
                log.add(RingLog.Kind.INFO, "계기판 총주행거리 응답 없음: $lastRawReply")
            } else {
                lastResult = "${reading.formatted} km (payload[${reading.offset}..${reading.offset + 2}])"
                log.add(
                    RingLog.Kind.INFO,
                    "계기판 총주행거리 ${reading.formatted} km " +
                        "(payload[${reading.offset}..${reading.offset + 2}] ${Hex.fromBytes(reading.payload)})"
                )
            }
        } catch (e: Exception) {
            log.add(RingLog.Kind.ERROR, "계기판 조회 실패: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            restoreHeader(session)
        }
        reading
    }

    // ------------------------------------------------------------------ parsing

    /** ELM327 응답 문자열에서 총 주행거리를 뽑는다. 헤더 표시 ON/OFF, 멀티프레임 모두 처리. */
    fun parse(response: String): Reading? {
        val bytes = toBytes(response) ?: return null
        val payload = findPayload(ObdFrame.reassemble(bytes)) ?: return null
        return fromPayload(payload)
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

    private fun summarize(reply: String): String {
        if (reply.isBlank()) return "(빈 응답)"
        return reply.replace("\n", " | ").take(120)
    }
}
