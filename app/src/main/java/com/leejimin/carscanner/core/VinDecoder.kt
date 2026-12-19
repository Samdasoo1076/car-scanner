package com.leejimin.carscanner.core

/**
 * 17자리 차대번호(VIN)를 읽어 제조사·차종·연식·배기량 힌트를 돌려주는 순수 Kotlin 해석기.
 *
 * WMI(1~3번째)는 공개 WMI 목록(제조사·국가)으로, VDS(4~8번째)는 실제 국내 판매 차량의 VIN 예시를
 * 확인한 패턴만 매핑한다. 확실하지 않은 모델 코드는 지어내지 않고, WMI로 아는 제조사 + 10번째
 * 글자의 연식만 보여 준다("기아 · 2018년식"). 그래서 다른 차(티볼리)를 지민님 모닝 이름으로
 * 잘못 표시하는 일이 없다.
 *
 * 근거 예시(2026-12 검색 확인):
 * - 기아 모닝(TA): KNAB2511BGT…, KNABX511AET…, KNAB.512B… (KNA + 4번째 B) · 998cc
 * - 기아 레이: KNACH811BJT…, KNACJ811BMT… (KNA + 4번째 C) · 998cc
 * - 기아 K3: KNAF141BEKA…, KNAF241BEMA… (KNA + 4번째 F) · 1598cc
 * - 기아 K5: KNAG241ABNA… (2.0·1999cc), KNAG6412BLA… (1.6터보·1598cc) (KNA + G)
 * - 기아 스포티지(NQ5): KNAPU81B…, KNAPV81B…, KNAPW81G… (KNA + PU/PV/PW) · 1598cc
 * - 기아 쏘렌토: KNAPK81BDGA… (UM 2.2디젤·2199cc), KNARH81GD…/KNARJ81BG… (MQ4 하이브리드 1598 / 디젤 2151)
 * - 현대 아반떼(CN7): KMHLL41EE…, KMHLM41EE… (KMH + LL/LM) · 1598cc(하이브리드 1580)
 * - 현대 쏘나타(DN8): KMHL141EB… (2.0·1999cc), KMHL3412B… (1.6T·1598cc), KMHL341JB… (하이브리드·1999cc)
 * - 현대 그랜저 IG: KMHF141CB… (2.4·2359), KMHF141DB… (2.5·2497), KMHF341EB… (3.0·2999)
 * - 현대 캐스퍼: KMHB3518BP…, KMHB5518BR… (KMH + B) · 998cc
 * - 현대 투싼: KM8J3CA4…, 5NMJB3DE… (KM8/5NM + J) · 현대 싼타페: KM8S5DA1…, 5NMS4DAL…, 5NMP34G1…
 * - KGM(쌍용) 티볼리: KPBXH3AR1G… (KPB + X·1597cc), KPT26B1V… (KPT26·1598cc)
 * - KGM(쌍용) 코란도: KPBBA3AK…/KPBAA3AT…/KPBAH3AP… (KPB + B)
 * - KGM(쌍용) 렉스턴(G4): KPBGA2AE1J… (KPB + G) · 2157cc
 * - 쉐보레 트랙스: KLABA76BDJ… (KLA + B·1362cc), 크루즈: KLANA69MDH… (KLA + N·1399cc),
 *   말리부: KLAZA69SDH… (KLA + Z), 스파크: KLYDC487DH… (KLY + D·999cc), KL8CD6SA… (KL8 + C)
 * - 르노코리아 SM6: KNMA4B2RMP… (KNM + A), QM6: KNME5C2M9H… (KNM + E)
 */
object VinDecoder {

    /** 차대번호에 쓰지 않는 글자(I·O·Q)를 막고 17자리만 받는다. */
    private val VIN_PATTERN = Regex("^[A-HJ-NPR-Z0-9]{17}$")

    enum class Manufacturer(val label: String) {
        HYUNDAI("현대"),
        KIA("기아"),
        GENESIS("제네시스"),
        KGM_SSANGYONG("KGM(쌍용)"),
        CHEVROLET_GM("쉐보레(GM)"),
        RENAULT_KOREA("르노코리아"),
        BMW("BMW"),
        MERCEDES("메르세데스-벤츠"),
        VOLKSWAGEN("폭스바겐"),
        AUDI("아우디"),
        TOYOTA("토요타"),
        HONDA("혼다"),
        NISSAN("닛산"),
        VOLVO("볼보"),
        FORD("포드"),
        TESLA("테슬라"),
        UNKNOWN("알 수 없는 제조사")
    }

    /**
     * VIN 하나로 판별한 차량 정보.
     * @property model 매핑된 차종 이름(확실치 않으면 null)
     * @property modelYear 10번째 글자의 모델 연식(읽지 못하면 null)
     * @property displacementCc 근거 있는 차종 코드에서만 채운다. 불확실하면 null.
     * @property fuelTypeHint 하이브리드·디젤 등 확인된 경우만.
     */
    data class VehicleIdentity(
        val vin: String,
        val manufacturer: Manufacturer,
        val model: String? = null,
        val modelYear: Int? = null,
        val displacementCc: Int? = null,
        val fuelTypeHint: String? = null,
        val displayName: String
    )

    private data class ModelSpec(val model: String?, val displacementCc: Int?, val fuelTypeHint: String?)

    private val NO_MODEL = ModelSpec(null, null, null)

    /** VIN 형식이 17자리이고 I·O·Q·공백이 없는지. */
    fun isValid(vin: String?): Boolean {
        if (vin == null) return false
        return VIN_PATTERN.matches(vin.uppercase())
    }

    /**
     * VIN을 해석한다. 형식이 깨졌거나(17자 아님, I/O/Q, 공백, 빈 값) null 이면 null.
     * WMI를 모르는 차라도 형식이 맞으면 [Manufacturer.UNKNOWN] + 연식으로 돌려준다.
     */
    fun decode(raw: String?): VehicleIdentity? {
        if (raw == null || raw.isEmpty()) return null
        val vin = raw.uppercase()
        if (!VIN_PATTERN.matches(vin)) return null
        val wmi = vin.substring(0, 3)
        val vds = vin.substring(3, 8)
        val manufacturer = manufacturer(wmi, vds)
        val year = modelYear(vin[9])
        val spec = modelSpec(manufacturer, wmi, vds)
        val display = displayName(manufacturer, spec.model, year)
        return VehicleIdentity(
            vin = vin,
            manufacturer = manufacturer,
            model = spec.model,
            modelYear = year,
            displacementCc = spec.displacementCc,
            fuelTypeHint = spec.fuelTypeHint,
            displayName = display
        )
    }

    /** 10번째 글자 → 모델 연식. 2010=A … 2026=T … 2030=Y, 2001~2009=1~9. */
    fun modelYear(char: Char): Int? = when (val c = char.uppercaseChar()) {
        in '1'..'9' -> 2000 + (c - '0')
        'A' -> 2010
        'B' -> 2011
        'C' -> 2012
        'D' -> 2013
        'E' -> 2014
        'F' -> 2015
        'G' -> 2016
        'H' -> 2017
        'J' -> 2018
        'K' -> 2019
        'L' -> 2020
        'M' -> 2021
        'N' -> 2022
        'P' -> 2023
        'R' -> 2024
        'S' -> 2025
        'T' -> 2026
        'V' -> 2027
        'W' -> 2028
        'X' -> 2029
        'Y' -> 2030
        else -> null
    }

    /** WMI(앞 3자리)로 제조사를 가린다. 국내 공장 외 해외 공장 WMI도 함께 둔다. */
    fun manufacturer(wmi: String, vds: String = ""): Manufacturer = when {
        wmi in setOf("KMH", "KM8", "KMF", "KMC", "KME", "5NM", "5NP", "7YA") -> Manufacturer.HYUNDAI
        wmi in setOf("KMT", "KMU") -> Manufacturer.GENESIS
        // 5XY는 조지아 공장의 기아 SUV지만, 2011~2018 싼타페(4번째 Z)도 같은 코드를 썼다.
        wmi in setOf("KNA", "KNB", "KNC", "KND", "KNE", "5XX", "5XY", "3KP", "3KM", "U5Y", "KNJ") ->
            if (wmi == "5XY" && vds.startsWith("Z")) Manufacturer.HYUNDAI else Manufacturer.KIA
        wmi.startsWith("KP") || wmi == "KRA" -> Manufacturer.KGM_SSANGYONG
        wmi in setOf("KLA", "KL1", "KL2", "KL3", "KL7", "KL8", "KLY") -> Manufacturer.CHEVROLET_GM
        wmi == "KNM" -> Manufacturer.RENAULT_KOREA
        wmi == "JTD" || wmi.startsWith("JT") -> Manufacturer.TOYOTA
        wmi.startsWith("JH") || wmi in setOf("1HG", "2HG", "5FN", "SHH") -> Manufacturer.HONDA
        wmi.startsWith("JN") || wmi in setOf("1N4", "3N1", "5N1") -> Manufacturer.NISSAN
        wmi in setOf("WBA", "WBS", "WBY", "WMW", "5UX", "4US", "WBX") -> Manufacturer.BMW
        wmi in setOf("WDB", "WDD", "W1K", "W1N", "WDC", "4JG") -> Manufacturer.MERCEDES
        wmi in setOf("WVW", "WV1", "WV2", "3VW", "1VW") -> Manufacturer.VOLKSWAGEN
        wmi in setOf("WAU", "WUA", "TRU", "WA1") -> Manufacturer.AUDI
        wmi.startsWith("YV") -> Manufacturer.VOLVO
        wmi in setOf("1FA", "1FM", "1FT", "2FA", "3FA", "WF0", "MAJ") -> Manufacturer.FORD
        wmi in setOf("5YJ", "7SA", "LRW", "XP7", "SFZ") -> Manufacturer.TESLA
        wmi.startsWith("1G") || wmi.startsWith("2G") || wmi.startsWith("3G") -> Manufacturer.CHEVROLET_GM
        else -> Manufacturer.UNKNOWN
    }

    private fun modelSpec(manufacturer: Manufacturer, wmi: String, vds: String): ModelSpec {
        val p4 = vds.getOrNull(0)
        val p5 = vds.getOrNull(1)
        val p8 = vds.getOrNull(4)
        return when (manufacturer) {
            Manufacturer.KIA -> when {
                wmi.startsWith("KNA") && p4 == 'B' -> ModelSpec("모닝 (TA) 1.0", 998, "가솔린")
                wmi.startsWith("KNA") && p4 == 'C' -> ModelSpec("레이 1.0", 998, "가솔린")
                wmi.startsWith("KNA") && p4 == 'F' -> ModelSpec("K3 1.6", 1598, "가솔린")
                wmi.startsWith("KNA") && p4 == 'G' -> when (p5) {
                    '6' -> ModelSpec("K5 1.6 터보", 1598, "가솔린 터보")
                    '2', '5' -> ModelSpec("K5 2.0", 1999, "가솔린")
                    else -> ModelSpec("K5", null, null)
                }
                wmi.startsWith("KNA") && p4 == 'P' && p5 == 'K' -> ModelSpec("쏘렌토 (UM) 2.2 디젤", 2199, "디젤")
                (wmi.startsWith("KNA") || wmi.startsWith("KND")) && p4 == 'P' && p5 in listOf('U', 'V', 'W') -> {
                    val hybrid = p8 == 'G'
                    ModelSpec(
                        if (hybrid) "스포티지 (NQ5) 1.6 하이브리드" else "스포티지 (NQ5) 1.6 터보",
                        1598,
                        if (hybrid) "하이브리드" else "가솔린 터보"
                    )
                }
                (wmi.startsWith("KNA") || wmi.startsWith("KND")) && p4 == 'R' -> when (p8) {
                    'G' -> ModelSpec("쏘렌토 (MQ4) 1.6 하이브리드", 1598, "하이브리드")
                    'B' -> ModelSpec("쏘렌토 (MQ4) 2.2 디젤", 2151, "디젤")
                    else -> ModelSpec("쏘렌토 (MQ4)", null, null)
                }
                else -> NO_MODEL
            }
            Manufacturer.HYUNDAI -> when {
                wmi == "KMH" && p4 == 'B' -> ModelSpec("캐스퍼 1.0", 998, "가솔린")
                wmi == "KMH" && p4 == 'L' && p5 in listOf('L', 'M') -> {
                    val hybrid = p8 == 'J'
                    ModelSpec(
                        if (hybrid) "아반떼 (CN7) 하이브리드" else "아반떼 (CN7) 1.6",
                        if (hybrid) 1580 else 1598,
                        if (hybrid) "하이브리드" else "가솔린"
                    )
                }
                wmi == "KMH" && p4 == 'L' && p5 in listOf('1', '3', '6') -> when {
                    p5 == '1' -> ModelSpec("쏘나타 (DN8) 2.0", 1999, "가솔린")
                    p8 == 'J' -> ModelSpec("쏘나타 (DN8) 하이브리드", 1999, "하이브리드")
                    p5 == '6' || p8 == '2' -> ModelSpec("쏘나타 (DN8) 1.6 터보", 1598, "가솔린 터보")
                    else -> ModelSpec("쏘나타 (DN8)", null, null)
                }
                wmi == "KMH" && p4 == 'F' -> when (p8) {
                    'C' -> ModelSpec("그랜저 IG 2.4", 2359, "가솔린")
                    'D' -> ModelSpec("그랜저 IG 2.5", 2497, "가솔린")
                    'E' -> ModelSpec("그랜저 IG 3.0", 2999, "가솔린")
                    'N' -> ModelSpec("그랜저 IG 3.0 LPG", 2999, "LPG")
                    else -> ModelSpec("그랜저 IG", null, null)
                }
                (wmi == "KM8" || wmi == "KMH" || wmi == "5NM") && p4 == 'J' -> ModelSpec("투싼", null, null)
                (wmi == "KM8" || wmi == "5NM") && (p4 == 'S' || (wmi == "5NM" && p4 == 'P')) ->
                    ModelSpec("싼타페", null, null)
                else -> NO_MODEL
            }
            Manufacturer.KGM_SSANGYONG -> when {
                wmi == "KPB" && p4 == 'X' -> ModelSpec("티볼리 1.6", 1597, "가솔린")
                wmi == "KPT" && vds.startsWith("26") -> ModelSpec("티볼리 1.6", 1598, "가솔린")
                wmi == "KPB" && p4 == 'B' -> ModelSpec("코란도", null, null)
                wmi == "KPB" && p4 == 'G' -> ModelSpec("렉스턴 (G4) 2.2 디젤", 2157, "디젤")
                else -> NO_MODEL
            }
            Manufacturer.CHEVROLET_GM -> when {
                wmi == "KLA" && p4 == 'B' -> ModelSpec("트랙스 1.4 터보", 1362, "가솔린 터보")
                wmi == "KLA" && p4 == 'Z' -> ModelSpec("말리부", null, "가솔린")
                wmi == "KLA" && p4 == 'N' -> ModelSpec("크루즈 1.4 터보", 1399, "가솔린 터보")
                wmi == "KLY" && p4 == 'D' -> ModelSpec("스파크 1.0", 999, "가솔린")
                wmi == "KL8" && p4 == 'C' -> ModelSpec("스파크", null, "가솔린")
                wmi == "KL7" -> ModelSpec("트랙스", null, null)
                else -> NO_MODEL
            }
            Manufacturer.RENAULT_KOREA -> when {
                wmi == "KNM" && p4 == 'A' -> ModelSpec("SM6", null, null)
                wmi == "KNM" && p4 == 'E' -> ModelSpec("QM6", null, null)
                else -> NO_MODEL
            }
            else -> NO_MODEL
        }
    }

    private fun displayName(manufacturer: Manufacturer, model: String?, year: Int?): String {
        val base = if (model.isNullOrBlank()) manufacturer.label else "${manufacturer.label} $model"
        return if (year != null) "$base · ${year}년식" else base
    }
}
