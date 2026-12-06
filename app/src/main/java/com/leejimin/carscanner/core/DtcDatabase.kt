package com.leejimin.carscanner.core

/**
 * Korean DTC dictionary for the codes a Korean-market car (Kia Morning TA here) most often shows,
 * plus the generic SAE families. Unknown codes still get a family-level explanation.
 */
object DtcDatabase {

    private val codes: Map<String, String> = mapOf(
        "P0010" to "캠축 위치 액추에이터 회로 (Bank 1)",
        "P0011" to "캠축 타이밍 과도 진각 (Bank 1)",
        "P0012" to "캠축 타이밍 과도 지각 (Bank 1)",
        "P0016" to "크랭크축/캠축 위치 상관 오류 (Bank 1)",
        "P0030" to "O2 센서 히터 회로 (Bank 1, 센서 1)",
        "P0031" to "O2 센서 히터 회로 입력 낮음 (Bank 1, 센서 1)",
        "P0032" to "O2 센서 히터 회로 입력 높음 (Bank 1, 센서 1)",
        "P0036" to "O2 센서 히터 회로 (Bank 1, 센서 2)",
        "P0037" to "O2 센서 히터 회로 입력 낮음 (Bank 1, 센서 2)",
        "P0038" to "O2 센서 히터 회로 입력 높음 (Bank 1, 센서 2)",
        "P0100" to "공기 유량(MAF) 센서 회로",
        "P0101" to "공기 유량(MAF) 센서 범위/성능 오류",
        "P0102" to "공기 유량(MAF) 센서 회로 입력 낮음",
        "P0103" to "공기 유량(MAF) 센서 회로 입력 높음",
        "P0105" to "매니폴드 압력(MAP) 센서 회로",
        "P0106" to "매니폴드 압력(MAP) 센서 범위/성능 오류",
        "P0107" to "매니폴드 압력(MAP) 센서 회로 입력 낮음",
        "P0108" to "매니폴드 압력(MAP) 센서 회로 입력 높음",
        "P0110" to "흡기 온도 센서 회로",
        "P0111" to "흡기 온도 센서 범위/성능 오류",
        "P0112" to "흡기 온도 센서 회로 입력 낮음",
        "P0113" to "흡기 온도 센서 회로 입력 높음",
        "P0115" to "냉각수 온도 센서 회로",
        "P0116" to "냉각수 온도 센서 범위/성능 오류",
        "P0117" to "냉각수 온도 센서 회로 입력 낮음",
        "P0118" to "냉각수 온도 센서 회로 입력 높음",
        "P0120" to "스로틀 위치 센서 A 회로",
        "P0121" to "스로틀 위치 센서 A 범위/성능 오류",
        "P0122" to "스로틀 위치 센서 A 회로 입력 낮음",
        "P0123" to "스로틀 위치 센서 A 회로 입력 높음",
        "P0130" to "O2 센서 회로 (Bank 1, 센서 1)",
        "P0131" to "O2 센서 회로 낮은 전압 (Bank 1, 센서 1)",
        "P0132" to "O2 센서 회로 높은 전압 (Bank 1, 센서 1)",
        "P0133" to "O2 센서 응답 느림 (Bank 1, 센서 1)",
        "P0134" to "O2 센서 회로 무응답 (Bank 1, 센서 1)",
        "P0135" to "O2 센서 히터 회로 (Bank 1, 센서 1)",
        "P0136" to "O2 센서 회로 (Bank 1, 센서 2)",
        "P0137" to "O2 센서 회로 낮은 전압 (Bank 1, 센서 2)",
        "P0138" to "O2 센서 회로 높은 전압 (Bank 1, 센서 2)",
        "P0140" to "O2 센서 회로 무응답 (Bank 1, 센서 2)",
        "P0141" to "O2 센서 히터 회로 (Bank 1, 센서 2)",
        "P0170" to "연료 트림 오류 (Bank 1)",
        "P0171" to "연료 시스템 희박 (Bank 1) — 흡기 누설 또는 연료 부족",
        "P0172" to "연료 시스템 농후 (Bank 1) — 인젝터 또는 센서 이상",
        "P0201" to "1번 실린더 연료 인젝터 회로",
        "P0202" to "2번 실린더 연료 인젝터 회로",
        "P0203" to "3번 실린더 연료 인젝터 회로",
        "P0204" to "4번 실린더 연료 인젝터 회로",
        "P0218" to "변속기 과열 상태",
        "P0230" to "연료 펌프 1차 회로",
        "P0231" to "연료 펌프 2차 회로 입력 낮음",
        "P0232" to "연료 펌프 2차 회로 입력 높음",
        "P0261" to "1번 실린더 인젝터 회로 입력 낮음",
        "P0262" to "1번 실린더 인젝터 회로 입력 높음",
        "P0300" to "여러 실린더 실화 감지 — 점화계·연료계 점검",
        "P0301" to "1번 실린더 실화 감지",
        "P0302" to "2번 실린더 실화 감지",
        "P0303" to "3번 실린더 실화 감지",
        "P0304" to "4번 실린더 실화 감지",
        "P0325" to "노크 센서 회로 (Bank 1)",
        "P0335" to "크랭크축 위치 센서 A 회로",
        "P0340" to "캠축 위치 센서 A 회로",
        "P0350" to "점화 코일 1차/2차 회로",
        "P0401" to "EGR 유량 부족",
        "P0402" to "EGR 유량 과다",
        "P0403" to "EGR 제어 회로",
        "P0420" to "촉매 정화 효율 저하 (Bank 1)",
        "P0430" to "촉매 정화 효율 저하 (Bank 2)",
        "P0441" to "증발가스 퍼지 유량 오류",
        "P0442" to "증발가스 시스템 소량 누설",
        "P0446" to "증발가스 통기 밸브 회로",
        "P0455" to "증발가스 시스템 대량 누설 — 주유 캡 확인",
        "P0456" to "증발가스 시스템 미세 누설",
        "P0500" to "차속 센서 회로",
        "P0505" to "아이들 제어 시스템 오류",
        "P0506" to "아이들 회전수 낮음",
        "P0507" to "아이들 회전수 높음",
        "P0562" to "시스템 전압 낮음 — 배터리·발전기 점검",
        "P0563" to "시스템 전압 높음 — 발전기 조정기 점검",
        "P0600" to "CAN 통신 버스 오류",
        "P0601" to "ECU 내부 메모리 체크섬 오류",
        "P0602" to "ECU 프로그래밍 오류",
        "P0603" to "ECU 내부 메모리(KAM) 오류",
        "P0605" to "ECU ROM 오류",
        "P0700" to "변속기 제어 시스템 이상 (MIL 점등 요청)",
        "P0705" to "변속 레인지 센서 회로",
        "P0715" to "변속기 입력 속도 센서 회로",
        "P0720" to "변속기 출력 속도 센서 회로",
        "P0730" to "기어비 오류",
        "P0740" to "토크 컨버터 클러치 회로",
        "P0750" to "시프트 솔레노이드 A 회로",
        "P0755" to "시프트 솔레노이드 B 회로",
        "P1000" to "OBD 준비 상태 미완료 (제조사 전용)",
        "P1100" to "공기 유량(MAF) 회로 간헐 고장 (제조사 전용)",
        "P1110" to "흡기 온도 센서 회로 (제조사 전용)",
        "P1120" to "스로틀 위치 센서 회로 (제조사 전용)",
        "P1130" to "O2 센서 회로 (제조사 전용)",
        "P1150" to "O2 센서 회로 (제조사 전용)",
        "P1180" to "연료 시스템 (제조사 전용)",
        "P1200" to "연료 인젝터 회로 (제조사 전용)",
        "P1300" to "점화 시스템 (제조사 전용)",
        "P1500" to "차속 센서 (제조사 전용)",
        "P1600" to "ECU 전원 회로 (제조사 전용)",
        "P1670" to "ECU 출력 회로 (제조사 전용)",
        "P2000" to "NOx 트랩 효율 저하 (Bank 1)",
        "P2002" to "디젤 미립자 필터(DPF) 효율 저하",
        "P2010" to "흡기 매니폴드 러너 제어 회로",
        "P2100" to "스로틀 액추에이터 제어 회로",
        "P2101" to "스로틀 액추에이터 범위/성능 오류",
        "P2110" to "스로틀 액추에이터 강제 제한",
        "P2120" to "가속 페달 위치 센서 D 회로",
        "P2122" to "가속 페달 위치 센서 D 입력 낮음",
        "P2123" to "가속 페달 위치 센서 D 입력 높음",
        "P2135" to "스로틀 위치 센서 A/B 전압 상관 오류",
        "P2187" to "아이들 시 연료 희박 (Bank 1)",
        "P2188" to "아이들 시 연료 농후 (Bank 1)",
        "P2195" to "O2 센서 신호 고착 희박 (Bank 1, 센서 1)",
        "P2196" to "O2 센서 신호 고착 농후 (Bank 1, 센서 1)",
        "P2237" to "O2 센서 펌프 전류 회로",
        "P2270" to "O2 센서 신호 고착 희박 (Bank 1, 센서 2)",
        "P2450" to "증발가스 퍼지 밸브 (제조사 전용)",
        "P2610" to "ECU 내부 엔진 오프 타이머",
        "C0035" to "휠 속도 센서 회로 (앞 왼쪽)",
        "C0040" to "휠 속도 센서 회로 (앞 오른쪽)",
        "C0045" to "휠 속도 센서 회로 (뒤 왼쪽)",
        "C0050" to "휠 속도 센서 회로 (뒤 오른쪽)",
        "C0561" to "ABS 시스템 비활성화",
        "C1200" to "ABS ECU 오류 (제조사 전용)",
        "C1201" to "ABS/ESC 시스템 오류",
        "B0001" to "운전석 에어백 회로",
        "B0010" to "조수석 에어백 회로",
        "B1000" to "에어백 ECU 내부 오류",
        "B1200" to "에어백 시스템 (제조사 전용)",
        "U0001" to "고속 CAN 통신 버스 오류",
        "U0100" to "엔진 ECU와 통신 없음",
        "U0101" to "변속기 ECU와 통신 없음",
        "U0121" to "ABS ECU와 통신 없음",
        "U0140" to "차체 제어 모듈(BCM)과 통신 없음",
        "U0155" to "계기판과 통신 없음",
        "U0164" to "공조 장치와 통신 없음",
        "U1000" to "CAN 통신 오류 (제조사 전용)"
    )

    fun size(): Int = codes.size

    fun describe(code: String): String {
        val key = code.uppercase().trim()
        codes[key]?.let { return it }
        val family = when (key.firstOrNull()) {
            'P' -> "동력계통"
            'C' -> "섀시(주행/제동)"
            'B' -> "차체(에어백·전장)"
            'U' -> "차량 네트워크"
            else -> "알 수 없는 계통"
        }
        return "$family 코드 — 제조사 정비 매뉴얼 확인 필요"
    }

    fun known(code: String): Boolean = codes.containsKey(code.uppercase().trim())

    /** Two bytes -> `P0133`. */
    fun decode(a: Int, b: Int): String {
        val letter = when ((a shr 6) and 0x03) {
            0 -> 'P'
            1 -> 'C'
            2 -> 'B'
            else -> 'U'
        }
        val d1 = (a shr 4) and 0x03
        val d2 = a and 0x0F
        return "$letter$d1${digit(d2)}${digit((b shr 4) and 0x0F)}${digit(b and 0x0F)}"
    }

    /** Splits a Mode 03/07/0A payload into DTC strings, stopping at the zero terminator. */
    fun decodeAll(payload: IntArray): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i + 1 < payload.size) {
            val a = payload[i]
            val b = payload[i + 1]
            if (a == 0 && b == 0) break
            out.add(decode(a, b))
            i += 2
        }
        return out
    }

    fun isDecodable(code: String): Boolean = code.matches(Regex("[PCBU][0-3][0-9A-F]{3}"))

    private fun digit(value: Int): Char = "0123456789ABCDEF"[value]
}
