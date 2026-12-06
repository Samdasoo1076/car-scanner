package com.leejimin.carscanner.core

/**
 * Mode 01 PID table with the standard SAE J1979 formulas.
 *
 * The list covers every sensor this app polls; unknown PIDs still get a generic name so "모든 센서"
 * can show anything the car advertises.
 */
class PidDef(
    val pid: Int,
    val name: String,
    val unit: String,
    val min: Double,
    val max: Double,
    val decimals: Int,
    val bytes: Int,
    val group: String,
    val decode: (IntArray) -> Double?,
    val text: ((Double) -> String)? = null
) {
    fun display(value: Double): String {
        text?.let { return it(value) }
        val number = if (decimals == 0) value.toLong().toString() else "%.${decimals}f".format(value)
        return if (unit.isEmpty()) number else "$number $unit"
    }
}

object PidRegistry {

    private fun ok(b: IntArray, n: Int) = b.size >= n

    private fun a(b: IntArray) = b[0]
    private fun ab(b: IntArray) = (b[0] shl 8) or b[1]
    private fun abcd(b: IntArray) = ((b[0].toLong() shl 24) or (b[1].toLong() shl 16) or (b[2].toLong() shl 8) or b[3].toLong())

    val all: List<PidDef> = listOf(
        PidDef(0x03, "연료 시스템 상태", "", 0.0, 1.0, 0, 1, "연료",
            { b -> if (ok(b, 1)) a(b).toDouble() else null },
            { v ->
                when (v.toInt() and 0x03) {
                    1 -> "개방 루프"
                    2 -> "폐쇄 루프"
                    4 -> "개방 루프 (부하)"
                    8 -> "폐쇄 루프 (고장)"
                    else -> "비활성"
                }
            }),
        PidDef(0x04, "엔진 부하", "%", 0.0, 100.0, 1, 1, "엔진",
            { b -> if (ok(b, 1)) a(b) * 100.0 / 255.0 else null }),
        PidDef(0x05, "냉각수 온도", "°C", -40.0, 130.0, 0, 1, "냉각",
            { b -> if (ok(b, 1)) (a(b) - 40).toDouble() else null }),
        PidDef(0x06, "단기 연료 트림 (Bank 1)", "%", -100.0, 99.2, 1, 1, "연료",
            { b -> if (ok(b, 1)) a(b) / 1.28 - 100.0 else null }),
        PidDef(0x07, "장기 연료 트림 (Bank 1)", "%", -100.0, 99.2, 1, 1, "연료",
            { b -> if (ok(b, 1)) a(b) / 1.28 - 100.0 else null }),
        PidDef(0x08, "단기 연료 트림 (Bank 2)", "%", -100.0, 99.2, 1, 1, "연료",
            { b -> if (ok(b, 1)) a(b) / 1.28 - 100.0 else null }),
        PidDef(0x09, "장기 연료 트림 (Bank 2)", "%", -100.0, 99.2, 1, 1, "연료",
            { b -> if (ok(b, 1)) a(b) / 1.28 - 100.0 else null }),
        PidDef(0x0A, "연료 압력", "kPa", 0.0, 765.0, 0, 1, "연료",
            { b -> if (ok(b, 1)) a(b) * 3.0 else null }),
        PidDef(0x0B, "흡기 매니폴드 압력 (MAP)", "kPa", 0.0, 255.0, 0, 1, "흡기",
            { b -> if (ok(b, 1)) a(b).toDouble() else null }),
        PidDef(0x0C, "엔진 회전수", "RPM", 0.0, 8000.0, 0, 2, "엔진",
            { b -> if (ok(b, 2)) ab(b) / 4.0 else null }),
        PidDef(0x0D, "차속", "km/h", 0.0, 255.0, 0, 1, "주행",
            { b -> if (ok(b, 1)) a(b).toDouble() else null }),
        PidDef(0x0E, "점화 시기 진각", "°", -64.0, 63.5, 1, 1, "엔진",
            { b -> if (ok(b, 1)) a(b) / 2.0 - 64.0 else null }),
        PidDef(0x0F, "흡기 온도", "°C", -40.0, 215.0, 0, 1, "흡기",
            { b -> if (ok(b, 1)) (a(b) - 40).toDouble() else null }),
        PidDef(0x10, "공기 유량 (MAF)", "g/s", 0.0, 655.35, 2, 2, "흡기",
            { b -> if (ok(b, 2)) ab(b) / 100.0 else null }),
        PidDef(0x11, "스로틀 위치", "%", 0.0, 100.0, 1, 1, "엔진",
            { b -> if (ok(b, 1)) a(b) * 100.0 / 255.0 else null }),
        PidDef(0x14, "O2 센서 1 전압 (Bank 1)", "V", 0.0, 1.275, 3, 2, "배출가스",
            { b -> if (ok(b, 1)) a(b) / 200.0 else null }),
        PidDef(0x15, "O2 센서 2 전압 (Bank 1)", "V", 0.0, 1.275, 3, 2, "배출가스",
            { b -> if (ok(b, 1)) a(b) / 200.0 else null }),
        PidDef(0x1C, "OBD 규격", "", 0.0, 40.0, 0, 1, "정보",
            { b -> if (ok(b, 1)) a(b).toDouble() else null },
            { v ->
                when (v.toInt()) {
                    1 -> "OBD-II (CARB)"
                    2 -> "OBD-II (EPA)"
                    3 -> "OBD + OBD-II"
                    6 -> "EOBD"
                    7 -> "EOBD + OBD-II"
                    8 -> "EOBD + OBD"
                    17 -> "JOBD"
                    else -> "규격 ${v.toInt()}"
                }
            }),
        PidDef(0x1F, "시동 후 경과 시간", "s", 0.0, 65535.0, 0, 2, "주행",
            { b -> if (ok(b, 2)) ab(b).toDouble() else null }),
        PidDef(0x21, "MIL 점등 후 주행 거리", "km", 0.0, 65535.0, 0, 2, "진단",
            { b -> if (ok(b, 2)) ab(b).toDouble() else null }),
        PidDef(0x23, "연료 레일 압력", "kPa", 0.0, 655350.0, 0, 2, "연료",
            { b -> if (ok(b, 2)) ab(b) * 10.0 else null }),
        PidDef(0x2F, "연료 탱크 잔량", "%", 0.0, 100.0, 1, 1, "연료",
            { b -> if (ok(b, 1)) a(b) * 100.0 / 255.0 else null }),
        PidDef(0x30, "코드 삭제 후 워밍업 횟수", "회", 0.0, 255.0, 0, 1, "진단",
            { b -> if (ok(b, 1)) a(b).toDouble() else null }),
        PidDef(0x31, "코드 삭제 후 주행 거리", "km", 0.0, 65535.0, 0, 2, "진단",
            { b -> if (ok(b, 2)) ab(b).toDouble() else null }),
        PidDef(0x33, "대기압", "kPa", 0.0, 255.0, 0, 1, "흡기",
            { b -> if (ok(b, 1)) a(b).toDouble() else null }),
        PidDef(0x3C, "촉매 온도 (Bank 1, 센서 1)", "°C", -40.0, 6513.5, 1, 2, "배출가스",
            { b -> if (ok(b, 2)) ab(b) / 10.0 - 40.0 else null }),
        PidDef(0x3D, "촉매 온도 (Bank 1, 센서 2)", "°C", -40.0, 6513.5, 1, 2, "배출가스",
            { b -> if (ok(b, 2)) ab(b) / 10.0 - 40.0 else null }),
        PidDef(0x42, "모듈 전압", "V", 0.0, 65.535, 3, 2, "전기",
            { b -> if (ok(b, 2)) ab(b) / 1000.0 else null }),
        PidDef(0x43, "절대 엔진 부하", "%", 0.0, 25700.0, 1, 2, "엔진",
            { b -> if (ok(b, 2)) ab(b) * 100.0 / 255.0 else null }),
        PidDef(0x44, "명령 공연비", ":1", 0.0, 29.4, 2, 2, "연료",
            { b -> if (ok(b, 2)) ab(b) / 32768.0 * 14.7 else null }),
        PidDef(0x45, "상대 스로틀 위치", "%", 0.0, 100.0, 1, 1, "엔진",
            { b -> if (ok(b, 1)) a(b) * 100.0 / 255.0 else null }),
        PidDef(0x46, "외기 온도", "°C", -40.0, 215.0, 0, 1, "환경",
            { b -> if (ok(b, 1)) (a(b) - 40).toDouble() else null }),
        PidDef(0x47, "스로틀 위치 B", "%", 0.0, 100.0, 1, 1, "엔진",
            { b -> if (ok(b, 1)) a(b) * 100.0 / 255.0 else null }),
        PidDef(0x49, "가속 페달 D", "%", 0.0, 100.0, 1, 1, "엔진",
            { b -> if (ok(b, 1)) a(b) * 100.0 / 255.0 else null }),
        PidDef(0x4A, "가속 페달 E", "%", 0.0, 100.0, 1, 1, "엔진",
            { b -> if (ok(b, 1)) a(b) * 100.0 / 255.0 else null }),
        PidDef(0x4C, "명령 스로틀 액추에이터", "%", 0.0, 100.0, 1, 1, "엔진",
            { b -> if (ok(b, 1)) a(b) * 100.0 / 255.0 else null }),
        PidDef(0x51, "연료 종류", "", 0.0, 30.0, 0, 1, "정보",
            { b -> if (ok(b, 1)) a(b).toDouble() else null },
            { v ->
                when (v.toInt()) {
                    1 -> "가솔린"
                    2 -> "메탄올"
                    3 -> "에탄올"
                    4 -> "디젤"
                    5 -> "LPG"
                    6 -> "CNG"
                    7 -> "프로판"
                    else -> "기타 (${v.toInt()})"
                }
            }),
        PidDef(0x5C, "엔진 오일 온도", "°C", -40.0, 210.0, 0, 1, "엔진",
            { b -> if (ok(b, 1)) (a(b) - 40).toDouble() else null }),
        PidDef(0x5E, "연료 소모율", "L/h", 0.0, 3276.75, 2, 2, "연료",
            { b -> if (ok(b, 2)) ab(b) / 20.0 else null }),
        PidDef(0x61, "운전자 요구 토크", "%", -125.0, 130.0, 0, 1, "엔진",
            { b -> if (ok(b, 1)) (a(b) - 125).toDouble() else null }),
        PidDef(0x62, "실제 엔진 토크", "%", -125.0, 130.0, 0, 1, "엔진",
            { b -> if (ok(b, 1)) (a(b) - 125).toDouble() else null }),
        PidDef(0x63, "기준 토크", "Nm", 0.0, 65535.0, 0, 2, "엔진",
            { b -> if (ok(b, 2)) ab(b).toDouble() else null }),
        PidDef(0x64, "엔진 토크 비율", "%", -125.0, 130.0, 0, 1, "엔진",
            { b -> if (ok(b, 1)) (a(b) - 125).toDouble() else null }),
        PidDef(0xA6, "주행 거리계", "km", 0.0, 4294967295.0, 1, 4, "주행",
            { b -> if (ok(b, 4)) abcd(b) / 10.0 else null })
    ).sortedBy { it.pid }

    private val byPid: Map<Int, PidDef> = all.associateBy { it.pid }

    fun def(pid: Int): PidDef? = byPid[pid]

    fun name(pid: Int): String = byPid[pid]?.name ?: "PID 0x%02X".format(pid)

    fun unit(pid: Int): String = byPid[pid]?.unit ?: ""

    fun display(pid: Int, value: Double): String = byPid[pid]?.display(value) ?: "%.2f".format(value)

    /** PIDs advertised by a 4-byte support bitmap for base 0x00/0x20/0x40/0x60. */
    fun supportedFromBitmap(base: Int, bitmap: IntArray): Set<Int> {
        if (bitmap.size < 4) return emptySet()
        val result = LinkedHashSet<Int>()
        for (i in 0 until 32) {
            val byte = bitmap[i / 8]
            val bit = 7 - (i % 8)
            if ((byte shr bit) and 1 == 1) result.add(base + 1 + i)
        }
        return result
    }

    /** Inverse of [supportedFromBitmap], used by the demo vehicle. */
    fun encodeBitmap(base: Int, supported: Set<Int>): IntArray {
        val out = IntArray(4)
        for (i in 0 until 32) {
            val pid = base + 1 + i
            if (pid !in supported) continue
            out[i / 8] = out[i / 8] or (1 shl (7 - (i % 8)))
        }
        return out
    }

    fun format(value: Double, decimals: Int): String =
        if (decimals == 0) value.toLong().toString() else "%.${decimals}f".format(value)

}
