package com.leejimin.carscanner

import com.leejimin.carscanner.core.DemoRoute
import com.leejimin.carscanner.core.LocationPolicy
import com.leejimin.carscanner.core.TripPathRecorder
import com.leejimin.carscanner.core.TripPoint
import com.leejimin.carscanner.core.TripRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 주행 경로 점 고르기:
 * - 5초 또는 30m 간격으로 남기되, 같은 자리(15m 미만 이동)에서는 쌓지 않는다.
 * - 첫 점과 마지막 점(도착)은 항상 남는다.
 * - 데모 주행은 가락동 → 잠실 가상 경로 위를 실제 속도대로 움직인다.
 */
class TripRouteTest {

    /** 위도 0.0001도 ≈ 11.1m. 시험 좌표는 이 배수로 만든다. */
    private fun point(seq: Int, lat: Double, speed: Double = 30.0, tsMs: Long = 0L) =
        TripPoint(seq, lat, 127.0, speed, tsMs)

    @Test
    fun `첫 좌표는 항상 남긴다`() {
        assertTrue(TripRoute.shouldRecord(null, 37.5, 127.1, 1_000L))
    }

    @Test
    fun `같은 자리에서 시간이 지나도 쌓지 않는다`() {
        val last = point(0, 37.5000, tsMs = 1_000L)
        // 5m 이동(15m 미만) + 60초 경과 -> 정차 중이다.
        assertTrue(!TripRoute.shouldRecord(last, 37.50004, 127.0, 61_000L))
        // 0m, 5초 경과
        assertTrue(!TripRoute.shouldRecord(last, 37.5000, 127.0, 6_000L))
    }

    @Test
    fun `30m 이상 움직이면 시간과 상관없이 남긴다`() {
        val last = point(0, 37.5000, tsMs = 1_000L)
        // 0.0004도 ≈ 44m
        assertTrue(TripRoute.shouldRecord(last, 37.5004, 127.0, 2_000L))
    }

    @Test
    fun `30m 미만이면 5초가 지나야 남긴다`() {
        val last = point(0, 37.5000, tsMs = 1_000L)
        // 0.0002도 ≈ 22m
        assertTrue(!TripRoute.shouldRecord(last, 37.5002, 127.0, 3_000L))
        assertTrue(TripRoute.shouldRecord(last, 37.5002, 127.0, 6_000L))
    }

    @Test
    fun `기록기는 남긴 점만 세고 순서를 매긴다`() {
        val recorder = TripPathRecorder()
        assertEquals(0, recorder.offer(37.5000, 127.0, 0.0, 1_000L)?.seq)
        assertNull(recorder.offer(37.5000, 127.0, 0.0, 3_000L))
        assertEquals(1, recorder.offer(37.5004, 127.0, 40.0, 4_000L)?.seq)
        assertEquals(2, recorder.snapshot().size)
    }

    @Test
    fun `마지막 좌표는 도착 점으로 덧붙인다`() {
        val recorder = TripPathRecorder()
        recorder.offer(37.5000, 127.0, 20.0, 1_000L)
        recorder.offer(37.5001, 127.0, 20.0, 6_000L) // 11m: 아직 점이 아님
        val points = recorder.snapshotWithLast()
        assertEquals(2, points.size)
        assertEquals(37.5001, points.last().lat, 1e-9)
    }

    @Test
    fun `같은 자리에서 끝나면 도착 점을 겹쳐 넣지 않는다`() {
        val recorder = TripPathRecorder()
        recorder.offer(37.5000, 127.0, 20.0, 1_000L)
        val points = recorder.snapshotWithLast()
        assertEquals(1, points.size)
    }

    @Test
    fun `속도가 음수나 NaN이면 0으로 둔다`() {
        val recorder = TripPathRecorder()
        val first = recorder.offer(37.5, 127.0, -5.0, 1_000L)
        assertEquals(0.0, first!!.speedKmh, 1e-9)
        val second = recorder.offer(37.5004, 127.0, Double.NaN, 2_000L)
        assertEquals(0.0, second!!.speedKmh, 1e-9)
    }

    @Test
    fun `위치 갱신은 5초 30m 간격이다`() {
        assertEquals(5_000L, LocationPolicy.UPDATE_INTERVAL_MS)
        assertEquals(30f, LocationPolicy.UPDATE_DISTANCE_M)
        assertEquals(LocationPolicy.UPDATE_INTERVAL_MS, TripRoute.SAMPLE_INTERVAL_MS)
    }

    @Test
    fun `데모 경로는 가락동에서 잠실까지 이어진다`() {
        val start = DemoRoute.at(0.0)
        assertEquals(DemoRoute.PATH.first().first, start.first, 1e-9)
        assertEquals(DemoRoute.PATH.first().second, start.second, 1e-9)
        assertTrue("경로 길이: ${DemoRoute.lengthKm}", DemoRoute.lengthKm in 1.0..4.0)
        val middle = DemoRoute.at(DemoRoute.lengthKm / 2)
        assertTrue(middle.first in 37.49..37.52)
        assertTrue(middle.second in 127.09..127.12)
        // 끝을 넘어가면 처음으로 돌아온다(데모 루프가 반복돼도 경로가 끊기지 않게).
        val wrapped = DemoRoute.at(DemoRoute.lengthKm)
        assertEquals(start.first, wrapped.first, 1e-6)
        assertEquals(start.second, wrapped.second, 1e-6)
    }

    @Test
    fun `데모 주행은 속도대로 경로 점을 만든다`() {
        val route = DemoRoute()
        route.reset(1_000_000L)
        var now = 1_000_000L
        // 60 km/h 로 1초씩 10번 = 167m. 2초 간격 규칙으로 점이 5개 안팎 생긴다.
        for (step in 1..10) {
            now += 1_000L
            route.onSample(60.0, 1.0, now)
        }
        val points = route.points()
        assertTrue("점 ${points.size}개", points.size in 3..7)
        assertTrue(points[1].seq > points[0].seq)
        // 첫 점(리셋 시점)만 정지 상태고, 나머지는 데모 속도 그대로다.
        assertTrue(points.all { it.speedKmh == 60.0 || it.seq == 0 })
        // 진행 방향으로 실제로 움직였다.
        assertNotNull(points.last())
        assertTrue(LocationPolicy.distanceMeters(
            points.first().lat, points.first().lon,
            points.last().lat, points.last().lon
        ) > 50.0)
    }
}
