package com.leejimin.carscanner.core

/**
 * 주행 구간 속도 → 색. 지도 다섯 단계 색과 하단 범례가 같은 값을 쓴다.
 *
 * 색은 목업(`work/car-scanner-mockup`)과 앱의 다크/라이트 토큰에서 가져온 값이라, 지도 위에서도
 * 계기판 색과 같은 톤으로 보인다. 밝기는 테마와 상관없이 그대로 쓴다(지도 배경 위에서 읽히게).
 */
data class SpeedBand(val fromKmh: Double, val toKmh: Double, val label: String, val color: Int)

object TripSpeeds {

    val BANDS: List<SpeedBand> = listOf(
        SpeedBand(0.0, 20.0, "0~20", 0xFFF87171.toInt()),
        SpeedBand(20.0, 40.0, "20~40", 0xFFFB923C.toInt()),
        SpeedBand(40.0, 60.0, "40~60", 0xFFFBBF24.toInt()),
        SpeedBand(60.0, 80.0, "60~80", 0xFF34D399.toInt()),
        SpeedBand(80.0, Double.MAX_VALUE, "80+", 0xFF38BDF8.toInt())
    )

    /** 이 속도가 속하는 단계(0~4). */
    fun bandIndex(speedKmh: Double): Int {
        val speed = if (speedKmh.isFinite()) speedKmh.coerceAtLeast(0.0) else 0.0
        for (index in BANDS.indices) {
            if (speed < BANDS[index].toKmh) return index
        }
        return BANDS.lastIndex
    }

    fun colorFor(speedKmh: Double): Int = BANDS[bandIndex(speedKmh)].color

    fun labelFor(speedKmh: Double): String = BANDS[bandIndex(speedKmh)].label

    /** 하단 범례(색 + 구간). */
    fun legend(): List<SpeedBand> = BANDS
}

/** 경로 위 연속 두 점 사이 한 구간. 색은 두 점 속도의 평균으로 정한다. */
data class PathSegment(val from: TripPoint, val to: TripPoint, val speedKmh: Double, val color: Int)

/** 경로의 위·경도 범위. 지도가 화면에 맞추는 데 쓴다. */
data class TripBounds(val minLat: Double, val maxLat: Double, val minLon: Double, val maxLon: Double) {
    /** 한 점뿐이거나 직선이라 범위가 0이면 최소 폭을 준다(지도가 확대되지 않게). */
    fun padded(minSpanDeg: Double = 0.002): TripBounds {
        val latSpan = (maxLat - minLat).coerceAtLeast(minSpanDeg)
        val lonSpan = (maxLon - minLon).coerceAtLeast(minSpanDeg)
        val latPad = (latSpan - (maxLat - minLat)) / 2.0
        val lonPad = (lonSpan - (maxLon - minLon)) / 2.0
        return TripBounds(minLat - latPad, maxLat + latPad, minLon - lonPad, maxLon + lonPad)
    }
}

/**
 * 경로 점 → 지도에 그릴 선분. Android 없이 시험할 수 있게 순수 계산만 둔다.
 */
object TripPath {

    /** 한 구간의 속도: 두 점 속도의 평균. 한쪽만 값이 있으면 그 값을 쓴다. */
    fun segmentSpeed(from: TripPoint, to: TripPoint): Double =
        ((from.speedKmh.coerceAtLeast(0.0)) + (to.speedKmh.coerceAtLeast(0.0))) / 2.0

    fun segments(points: List<TripPoint>): List<PathSegment> {
        if (points.size < 2) return emptyList()
        val result = ArrayList<PathSegment>(points.size - 1)
        for (index in 1 until points.size) {
            val from = points[index - 1]
            val to = points[index]
            val speed = segmentSpeed(from, to)
            result.add(PathSegment(from, to, speed, TripSpeeds.colorFor(speed)))
        }
        return result
    }

    fun bounds(points: List<TripPoint>): TripBounds? {
        if (points.isEmpty()) return null
        var minLat = points[0].lat
        var maxLat = points[0].lat
        var minLon = points[0].lon
        var maxLon = points[0].lon
        for (point in points) {
            if (point.lat < minLat) minLat = point.lat
            if (point.lat > maxLat) maxLat = point.lat
            if (point.lon < minLon) minLon = point.lon
            if (point.lon > maxLon) maxLon = point.lon
        }
        return TripBounds(minLat, maxLat, minLon, maxLon)
    }

    /**
     * 지도(WebView)에 넘길 점 수를 줄인다. 아주 긴 주행(수천 점)도 그리기 부담 없이 보이게,
     * 같은 간격으로 솎아 내되 첫 점과 마지막 점은 남긴다.
     */
    fun decimate(points: List<TripPoint>, maxPoints: Int = 1_500): List<TripPoint> {
        if (maxPoints < 2 || points.size <= maxPoints) return points
        val step = (points.size - 1).toDouble() / (maxPoints - 1).toDouble()
        val result = ArrayList<TripPoint>(maxPoints)
        for (index in 0 until maxPoints) {
            val at = Math.round(index * step).toInt().coerceIn(0, points.lastIndex)
            val point = points[at]
            if (result.lastOrNull()?.seq == point.seq) continue
            result.add(point)
        }
        if (result.last().seq != points.last().seq) result.add(points.last())
        return result
    }
}
