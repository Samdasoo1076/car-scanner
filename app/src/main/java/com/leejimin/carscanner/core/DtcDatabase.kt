package com.leejimin.carscanner.core

/**
 * Korean DTC dictionary.
 *
 * - 표준 OBD-II 코드(P0xxx·P2xxx·C0xxx·B0xxx·U0xxx)는 제조사와 무관한 공통 사전([common])을 쓴다.
 * - 제조사 고유 코드(P1xxx·P3xxx·C1xxx·B1xxx·U1xxx)는 [describe]에 [VinDecoder.Manufacturer]를
 *   넘겨 제조사별 사전([manufacturerCodes])에서 해석한다. 매핑이 없으면 그 제조사의 이름으로
 *   "○○ 고유 고장 코드 — 정비소/제조사 매뉴얼 확인 필요"를 돌려주고, 절대 다른 제조사(현대/기아)
 *   설명을 대신 보여 주지 않는다.
 *
 * 제조사별 코드 근거(2026-12 검색 확인):
 * - HYUNDAI: OBD Advisor Hyundai manufacturer-specific 목록(P1100 MAP, P1110 ETS, P1118 ETS 모터 …)
 * - KIA: Kia Factory Code Definitions / OBD Advisor Kia 목록(P1000, P1100 MAP(EGR), P1102 HO2S 히터 …)
 * - GENESIS: 현대 계열 코드(P1100·P1110·P1118 …)를 같은 현대차 코드로 본다.
 * - KGM_SSANGYONG: 쌍용 Rexton/Kyron 정비 매뉴얼 PDF(P1105~P1109 부스트/기압, P1115 냉각수,
 *   P1120~P1124 가속 페달 센서, P1149 연료필터 수분, P1170~P1175 인젝터 MDP, P1190~P1193 레일압,
 *   P1201~P1205 인젝터 쇼트, P1235 VGT, P1253/P1254 IMV 레일압, P1500 차속, P1678 예열플러그,
 *   ABS/ESP C1051·C1061·C1101·C1102·C1201·C1202·C1301·C1302·C1401·C1501)
 * - CHEVROLET_GM: GM/Chevrolet DTC 목록(P1105 2차 진공, P1106/P1107 MAP 간헐, P1108 BARO-MAP 비교,
 *   P1111~P1115 IAT/ECT 간헐, P1120~P1122 TP, P1125 APP, P1130~P1134 HO2S, P1171 가속 시 희박, P1200 인젝터)
 * - RENAULT_KOREA: Renault DTC 목록(P1205 DPF 인젝터 제어, P1641~P1646 히터 릴레이, P1650 히터 박스,
 *   P1683 배터리 전류 센서, P17F0/P17F1 CVT 저더 — SM6·QM6가 쓰는 르노 플랫폼 코드)
 */
object DtcDatabase {

    /** 표준(제조사 공통) OBD-II 코드. P0/P2/C0/B0/U0 계열만 둔다. */
    private val common: Map<String, String> = mapOf(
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
        "B0001" to "운전석 에어백 회로",
        "B0010" to "조수석 에어백 회로",
        "B1000" to "에어백 ECU 내부 오류",
        "U0001" to "고속 CAN 통신 버스 오류",
        "U0100" to "엔진 ECU와 통신 없음",
        "U0101" to "변속기 ECU와 통신 없음",
        "U0121" to "ABS ECU와 통신 없음",
        "U0140" to "차체 제어 모듈(BCM)과 통신 없음",
        "U0155" to "계기판과 통신 없음",
        "U0164" to "공조 장치와 통신 없음"
    )

    // ------------------------------------------------------------------ 제조사 고유 코드

    /** 현대·제네시스 공통(현대 계열). OBD Advisor Hyundai manufacturer-specific 기준. */
    private val HYUNDAI_CODES: Map<String, String> = mapOf(
        "P1100" to "맵 센서(MAP) 성능/회로 이상",
        "P1101" to "맵 센서(MAP) 비정상",
        "P1102" to "맵 센서(MAP) 회로 입력 낮음",
        "P1103" to "맵 센서(MAP) 회로 입력 높음",
        "P1106" to "맵 센서(MAP) 회로 간헐 높음",
        "P1107" to "맵 센서(MAP) 회로 간헐 낮음",
        "P1110" to "전자식 스로틀 시스템(ETS) 이상",
        "P1111" to "흡기 온도 센서(IAT) 회로 간헐 높음",
        "P1112" to "흡기 온도 센서(IAT) 회로 간헐 낮음",
        "P1114" to "냉각수 온도 센서(ECT) 회로 간헐 낮음",
        "P1115" to "냉각수 온도 센서(ECT) 회로 간헐 높음",
        "P1118" to "전자식 스로틀 시스템(ETS) 모터 회로 이상",
        "P1123" to "연료 트림 적응 보정 — 아이들 농후",
        "P1124" to "연료 트림 적응 보정 — 아이들 희박",
        "P1127" to "장기 연료 트림 배수 보정 — 농후",
        "P1128" to "장기 연료 트림 배수 보정 — 희박",
        "P1134" to "O2 센서(Bank 1, 센서 1) 전환 시간 이상",
        "P1154" to "O2 센서(Bank 2, 센서 1) 전환 시간 이상",
        "P1171" to "전자식 스로틀 시스템(ETS) 회로 이상(열림)",
        "P1172" to "전자식 스로틀 시스템(ETS) 모터 전류 이상",
        "P1173" to "전자식 스로틀 시스템(ETS) 정합성 이상",
        "P1174" to "전자식 스로틀 시스템(ETS) 1 닫힘 이상"
    )

    /** 기아 고유. 같은 번호라도 현대와 뜻이 다른 코드가 있어 따로 둔다. */
    private val KIA_CODES: Map<String, String> = mapOf(
        "P1000" to "시스템 자가진단 미완료",
        "P1100" to "맵 센서(MAP, EGR용) 회로 이상",
        "P1102" to "O2 센서(Bank 1, 센서 1) 히터 회로 높은 입력",
        "P1105" to "O2 센서(Bank 1, 센서 2) 히터 회로 높은 입력",
        "P1106" to "맵 센서(MAP) 회로 간헐 높음",
        "P1107" to "맵 센서(MAP) 회로 간헐 낮음",
        "P1110" to "전자식 스로틀 시스템(ETS) 이상",
        "P1111" to "흡기 온도 센서(IAT) 회로 간헐 높음",
        "P1112" to "흡기 온도 센서(IAT) 회로 간헐 낮음",
        "P1114" to "냉각수 온도 센서(ECT) 회로 간헐 낮음",
        "P1115" to "냉각수 온도 센서(ECT) 회로 간헐 높음",
        "P1118" to "전자식 스로틀 시스템(ETS) 모터 이상",
        "P1121" to "스로틀 위치 신호 회로 이상",
        "P1123" to "장기 연료 트림 적응 보정 — 희박",
        "P1124" to "장기 연료 트림 적응 보정 — 농후",
        "P1134" to "O2 센서(Bank 1, 센서 1) 신호 이상",
        "P1151" to "가속 페달 위치 센서(APP) 회로 이상",
        "P1152" to "가속 페달 위치 센서(APP) 입력 낮음",
        "P1153" to "가속 페달 위치 센서(APP) 입력 높음",
        "P1170" to "O2 센서(Bank 1, 센서 1) 중간값 고착"
    )

    /** KGM(쌍용) 고유. Rexton/Kyron 정비 매뉴얼과 ABS/ESP 자가진단 목록 기준. */
    private val KGM_CODES: Map<String, String> = mapOf(
        "P1105" to "대기압 센서 회로 쇼트",
        "P1106" to "부스트 압력 센서 이상",
        "P1107" to "대기압 센서 회로 쇼트(접지 쇼트)",
        "P1109" to "부스트 압력 센서 초기 점검 불량",
        "P1115" to "냉각수 온도 센서 이상",
        "P1120" to "가속 페달 센서 #1 이상",
        "P1121" to "가속 페달 센서 #2 이상",
        "P1122" to "가속 페달 센서 이상(림프 홈 모드)",
        "P1123" to "가속 페달 센서 이상(토크 제한 모드)",
        "P1124" to "가속 페달 센서 고착",
        "P1149" to "연료 필터 수분 과다",
        "P1170" to "토크 보정 상한 초과",
        "P1171" to "1번 인젝터 MDP 이상",
        "P1172" to "2번 인젝터 MDP 이상",
        "P1190" to "연료 레일 압력 센서 초기 신호 이상",
        "P1191" to "연료 레일 압력 상승 너무 느림",
        "P1192" to "연료 레일 압력 센서 초기 신호 낮음",
        "P1193" to "연료 레일 압력 센서 초기 신호 높음",
        "P1201" to "1번 인젝터 회로 쇼트",
        "P1202" to "2번 인젝터 회로 쇼트",
        "P1203" to "3번 인젝터 회로 쇼트",
        "P1235" to "VGT(가변 터보) 작동 이상",
        "P1253" to "최소 레일 압력 제어 이상(IMV)",
        "P1254" to "최대 레일 압력 제어 이상(IMV)",
        "P1500" to "차속 신호 이상",
        "P1678" to "예열 플러그 단선",
        "C1051" to "브레이크 압력 센서 입력 이상",
        "C1061" to "조향각 센서 이상",
        "C1101" to "배터리 저전압(ABS/ESP)",
        "C1102" to "배터리 과전압(ABS/ESP)",
        "C1201" to "브레이크 램프 스위치 이상",
        "C1202" to "ESP OFF 스위치 이상",
        "C1301" to "HECU 밸브·밸브 릴레이 이상",
        "C1302" to "ABS 모터 펌프 이상",
        "C1401" to "HECU 하드웨어 이상",
        "C1501" to "센서 초기화 이상"
    )

    /** 쉐보레(GM Korea 포함) 고유. GM/Chevrolet DTC 목록 기준. */
    private val GM_CODES: Map<String, String> = mapOf(
        "P1105" to "2차 진공 센서 회로",
        "P1106" to "맵 센서(MAP) 회로 간헐 높은 전압",
        "P1107" to "맵 센서(MAP) 회로 간헐 낮은 전압",
        "P1108" to "BARO-MAP 센서 비교 값 높음",
        "P1111" to "흡기 온도 센서(IAT) 회로 간헐 높은 전압",
        "P1112" to "흡기 온도 센서(IAT) 회로 간헐 낮은 전압",
        "P1114" to "냉각수 온도 센서(ECT) 회로 간헐 낮은 전압",
        "P1115" to "냉각수 온도 센서(ECT) 회로 간헐 높은 전압",
        "P1120" to "스로틀 위치 센서(TP) 1 회로",
        "P1121" to "스로틀 위치 센서(TP) 회로 간헐 높은 전압",
        "P1122" to "스로틀 위치 센서(TP) 회로 간헐 낮은 전압",
        "P1125" to "가속 페달 위치(APP) 시스템",
        "P1130" to "O2 센서(Bank 1, 센서 1) 회로 낮은 변동",
        "P1133" to "O2 센서(Bank 1, 센서 1) 스위칭 부족",
        "P1134" to "O2 센서(Bank 1, 센서 1) 전환 시간 비율 이상",
        "P1171" to "가속 시 연료 시스템 희박",
        "P1200" to "인젝터 제어 회로"
    )

    /** 르노코리아(SM6·QM6가 쓰는 르노 플랫폼) 고유. Renault DTC 목록 기준. */
    private val RENAULT_CODES: Map<String, String> = mapOf(
        "P1205" to "DPF(매연 필터) 인젝터 제어 회로",
        "P1641" to "예열/부가 히터 릴레이 제어 회로 1",
        "P1642" to "예열/부가 히터 릴레이 제어 회로 2",
        "P1643" to "예열/부가 히터 릴레이 제어 회로 3",
        "P1650" to "히터 제어 박스 연결",
        "P1683" to "배터리 전류 센서",
        "P17F0" to "CVT 저더(변속기 점검)",
        "P17F1" to "CVT 저더(제어 밸브 점검)"
    )

    private val manufacturerCodes: Map<VinDecoder.Manufacturer, Map<String, String>> = mapOf(
        VinDecoder.Manufacturer.HYUNDAI to HYUNDAI_CODES,
        VinDecoder.Manufacturer.KIA to KIA_CODES,
        VinDecoder.Manufacturer.GENESIS to HYUNDAI_CODES,
        VinDecoder.Manufacturer.KGM_SSANGYONG to KGM_CODES,
        VinDecoder.Manufacturer.CHEVROLET_GM to GM_CODES,
        VinDecoder.Manufacturer.RENAULT_KOREA to RENAULT_CODES
    )

    /** 공통 사전 항목 수(제조사 코드 제외). 기존 호출부·테스트 호환. */
    fun size(): Int = common.size + manufacturerCodes.values.sumOf { it.size }

    /** 제조사를 모르는 기본 해석. 제조사 고유 코드는 특정 브랜드 설명을 붙이지 않는다. */
    fun describe(code: String): String = describe(code, VinDecoder.Manufacturer.UNKNOWN)

    /** 제조사를 반영한 고장 코드 설명. */
    fun describe(code: String, manufacturer: VinDecoder.Manufacturer): String {
        val key = code.uppercase().trim()
        common[key]?.let { return it }
        if (isManufacturerSpecific(key)) {
            manufacturerCodes[manufacturer]?.get(key)?.let { return it }
            return if (manufacturer == VinDecoder.Manufacturer.UNKNOWN) {
                "${family(key)} 제조사 고유 고장 코드 — 차종을 확인하거나 제조사 정비 매뉴얼 확인 필요"
            } else {
                "${manufacturer.label} 고유 고장 코드 — 정비소/제조사 매뉴얼 확인 필요"
            }
        }
        return "${family(key)} 코드 — 제조사 정비 매뉴얼 확인 필요"
    }

    fun known(code: String): Boolean = common.containsKey(code.uppercase().trim())

    /** 공통 사전 또는 해당 제조사 고유 사전에 있는지. */
    fun known(code: String, manufacturer: VinDecoder.Manufacturer): Boolean {
        val key = code.uppercase().trim()
        if (common.containsKey(key)) return true
        return isManufacturerSpecific(key) && manufacturerCodes[manufacturer]?.containsKey(key) == true
    }

    /**
     * 제조사 고유 코드인지. 두 번째 글자가 1 또는 3이면 제조사 고유(P1xxx·P3xxx·C1xxx·B1xxx·U1xxx),
     * 0 또는 2면 SAE 공통 코드다.
     */
    fun isManufacturerSpecific(code: String): Boolean {
        val key = code.uppercase().trim()
        if (key.length != 5) return false
        if (key[0] !in "PCBU") return false
        return key[1] == '1' || key[1] == '3'
    }

    private fun family(key: String): String = when (key.firstOrNull()) {
        'P' -> "동력계통"
        'C' -> "섀시(주행/제동)"
        'B' -> "차체(에어백·전장)"
        'U' -> "차량 네트워크"
        else -> "알 수 없는 계통"
    }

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
