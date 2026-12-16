package com.leejimin.carscanner

import com.leejimin.carscanner.core.TripFormat
import com.leejimin.carscanner.core.TripPath
import com.leejimin.carscanner.core.TripPoint
import com.leejimin.carscanner.core.TripSpeeds
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 주행 지도에 쓰는 계산:
 * - 속도 → 5단계 색(0~20 빨강, 20~40 주황, 40~60 노랑, 60~80 초록, 80+ 시안)
 * - 경로 점 → 구간(선분)과 지도 범위, 긴 주행 솎아 내기
 * - 차계부 줄에 쓰는 시각 문구
 */
class TripMapTest {

    private fun point(seq: Int, lat: Double, lon: Double = 127.0, speed: Double = 0.0) =
        TripPoint(seq, lat, lon, speed, seq * 5_000L)

    private fun at(hour: Int, minute: Int, day: Int = 16): Long =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, TripFormat.ZONE).toInstant().toEpochMilli()

    // ------------------------------------------------------------------ 속도 색

    @Test
    fun `속도 다섯 단계 색`() {
        assertEquals(0xFFF87171.toInt(), TripSpeeds.colorFor(0.0))
        assertEquals(0xFFF87171.toInt(), TripSpeeds.colorFor(19.9))
        assertEquals(0xFFFB923C.toInt(), TripSpeeds.colorFor(20.0))
        assertEquals(0xFFFBBF24.toInt(), TripSpeeds.colorFor(45.0))
        assertEquals(0xFF34D399.toInt(), TripSpeeds.colorFor(60.0))
        assertEquals(0xFF34D399.toInt(), TripSpeeds.colorFor(79.9))
        assertEquals(0xFF38BDF8.toInt(), TripSpeeds.colorFor(80.0))
        assertEquals(0xFF38BDF8.toInt(), TripSpeeds.colorFor(160.0))
    }

    @Test
    fun `범례는 다섯 구간이고 순서대로다`() {
        val bands = TripSpeeds.legend()
        assertEquals(5, bands.size)
        assertEquals(listOf("0~20", "20~40", "40~60", "60~80", "80+"), bands.map { it.label })
        assertEquals(0, TripSpeeds.bandIndex(0.0))
        assertEquals(4, TripSpeeds.bandIndex(140.0))
    }

    @Test
    fun `음수나 NaN 속도는 가장 느린 단계로 둔다`() {
        assertEquals(0, TripSpeeds.bandIndex(-10.0))
        assertEquals(0, TripSpeeds.bandIndex(Double.NaN))
    }

    // ------------------------------------------------------------------ 경로

    @Test
    fun `점이 하나면 선분이 없다`() {
        assertTrue(TripPath.segments(emptyList()).isEmpty())
        assertTrue(TripPath.segments(listOf(point(0, 37.5))).isEmpty())
    }

    @Test
    fun `구간 색은 두 점 속도의 평균으로 정한다`() {
        val points = listOf(
            point(0, 37.5000, speed = 10.0),
            point(1, 37.5010, speed = 30.0), // 평균 20 -> 주황
            point(2, 37.5020, speed = 90.0)  // 평균 60 -> 초록
        )
        val segments = TripPath.segments(points)
        assertEquals(2, segments.size)
        assertEquals(20.0, segments[0].speedKmh, 1e-9)
        assertEquals(0xFFFB923C.toInt(), segments[0].color)
        assertEquals(60.0, segments[1].speedKmh, 1e-9)
        assertEquals(0xFF34D399.toInt(), segments[1].color)
    }

    @Test
    fun `지도 범위는 위경도 최소 최대`() {
        val bounds = TripPath.bounds(
            listOf(point(0, 37.50, 127.10), point(1, 37.52, 127.12), point(2, 37.51, 127.09))
        )!!
        assertEquals(37.50, bounds.minLat, 1e-9)
        assertEquals(37.52, bounds.maxLat, 1e-9)
        assertEquals(127.09, bounds.minLon, 1e-9)
        assertEquals(127.12, bounds.maxLon, 1e-9)
        assertNull(TripPath.bounds(emptyList()))
    }

    @Test
    fun `한 점뿐이면 지도 범위에 최소 폭을 준다`() {
        val padded = TripPath.bounds(listOf(point(0, 37.5, 127.0)))!!.padded(0.002)
        assertTrue(padded.maxLat - padded.minLat >= 0.002 - 1e-9)
        assertTrue(padded.maxLon - padded.minLon >= 0.002 - 1e-9)
        assertEquals(37.5, (padded.minLat + padded.maxLat) / 2, 1e-9)
    }

    @Test
    fun `긴 주행은 지도에 넘길 점 수를 줄인다`() {
        val points = (0 until 5_000).map { point(it, 37.5 + it * 0.00001) }
        val thin = TripPath.decimate(points, 1_000)
        assertTrue("${thin.size}", thin.size in 900..1_001)
        assertEquals(points.first().seq, thin.first().seq)
        assertEquals(points.last().seq, thin.last().seq)
        // 솎아 내도 순서는 그대로다.
        assertTrue(thin.zipWithNext().all { (a, b) -> a.seq < b.seq })
    }

    @Test
    fun `점이 적으면 그대로 쓴다`() {
        val points = (0 until 10).map { point(it, 37.5 + it * 0.001) }
        assertEquals(points, TripPath.decimate(points, 1_500))
    }

    // ------------------------------------------------------------------ 시각 문구

    @Test
    fun `출발과 도착 시각을 함께 쓴다`() {
        assertEquals(
            "오늘 08:42 ~ 09:06 (24분)",
            TripFormat.range(at(8, 42), at(9, 6), nowMs = at(14, 0))
        )
    }

    @Test
    fun `자정을 넘긴 주행은 날짜를 각각 쓴다`() {
        assertEquals(
            "어제 23:50 ~ 오늘 00:12 (22분)",
            TripFormat.range(at(23, 50, day = 15), at(0, 12, day = 16), nowMs = at(14, 0))
        )
    }

    @Test
    fun `그저께 이전은 월일로 쓴다`() {
        assertEquals(
            "12.10 10:00 ~ 10:30 (30분)",
            TripFormat.range(at(10, 0, day = 10), at(10, 30, day = 10), nowMs = at(14, 0))
        )
    }

    @Test
    fun `걸린 시간 문구`() {
        assertEquals("48초", TripFormat.duration(48))
        assertEquals("1분", TripFormat.duration(60))
        assertEquals("24분", TripFormat.duration(24 * 60))
        assertEquals("1시간", TripFormat.duration(3_600))
        assertEquals("1시간 5분", TripFormat.duration(3_900))
        assertEquals("0초", TripFormat.duration(-10))
    }
}
