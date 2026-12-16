package com.leejimin.carscanner.core

import java.util.Locale

/**
 * 역지오코딩 결과(주소 구성 요소)에서 화면에 넣을 짧은 지명을 만든다.
 *
 * 안드로이드 Geocoder가 주는 값은 기기·지역마다 달라서(동/구/시가 서로 다른 필드에 온다)
 * 접미사로 종류를 알아보고 "구 + 동" 순서로만 모은다. 예: 송파구 가락동, 역삼동.
 * Android 클래스에 기대지 않으므로 단위 테스트로 그대로 확인할 수 있다.
 */
object PlaceName {

    private val DONG = Regex("^\\S{1,12}(동|읍|면|리)$")
    private val GU = Regex("^\\S{1,12}(구|군)$")
    private val CITY = Regex("^\\S{1,12}시$")
    private val ROAD = Regex("^\\S{1,14}(로|길|대로)$")

    private val SKIP = setOf("대한민국", "한국", "Korea", "South Korea", "Rep. of Korea")

    fun fromParts(vararg parts: String?): String? = fromList(parts.toList())

    /** 주소 필드 여러 개를 받아 지명 하나를 고른다. 못 고르면 null. */
    fun fromList(parts: List<String?>): String? {
        val tokens = parts.filterNotNull()
            .flatMap { it.split(' ', ',', '\n', '\t') }
            .map { it.trim().trimEnd('.', '·', ',') }
            .filter { it.isNotEmpty() && it !in SKIP }
            .filter { token -> token.none { it.isDigit() } }
            .distinct()
        if (tokens.isEmpty()) return null
        val dong = tokens.firstOrNull { DONG.matches(it) }
        val gu = tokens.firstOrNull { GU.matches(it) }
        val road = tokens.firstOrNull { ROAD.matches(it) }
        val city = tokens.firstOrNull { CITY.matches(it) }
        return when {
            gu != null && dong != null -> "$gu $dong"
            dong != null -> dong
            gu != null -> gu
            road != null -> road
            city != null -> city
            else -> tokens.first()
        }
    }

    /** 지오코딩이 실패했을 때 쓰는 좌표 요약(소수 3자리 ≈ 100m). */
    fun coordinate(latitude: Double, longitude: Double): String =
        String.format(Locale.KOREA, "%.3f,%.3f", latitude, longitude)

    fun isUsable(place: String?): Boolean = !place.isNullOrBlank()
}
