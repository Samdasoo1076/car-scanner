package com.leejimin.carscanner

import com.leejimin.carscanner.core.TripHistoryCodec
import com.leejimin.carscanner.core.TripRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.2.0까지 이 기기 기록을 담던 `SharedPreferences` JSON의 읽기(1회 이전용)와
 * 주행 한 건의 값·제목·저장 형식.
 *
 * 1.2.1부터 주행 기록은 SQLite(`car-scanner.db`)에 개수 제한 없이 쌓이므로 60건 제한 규칙은 없어졌다.
 * DB 자체는 Android 클래스라 JVM 테스트에서 못 열고, 스키마·필터·색·경로 계산을 각각 따로 시험한다
 * ([TripDatabaseTest], [TripRouteTest], [TripMapTest]).
 */
class TripHistoryTest {

    private fun record(
        startMs: Long,
        distance: Double = 12.4,
        start: String? = "송파구 가락동",
        end: String? = "강남구 역삼동"
    ) = TripRecord(
        startedAtMs = startMs,
        endedAtMs = startMs + 24 * 60_000,
        distanceKm = distance,
        odometerKm = 64_230,
        avgFuelKmL = 14.1,
        startPlace = start,
        endPlace = end,
        maxSpeedKmh = 84.0,
        avgSpeedKmh = 31.0
    )

    @Test
    fun `빈 값과 깨진 값은 빈 목록`() {
        assertTrue(TripHistoryCodec.decode(null).isEmpty())
        assertTrue(TripHistoryCodec.decode("").isEmpty())
        assertTrue(TripHistoryCodec.decode("not json").isEmpty())
        assertTrue(TripHistoryCodec.decode("""{"a":1}""").isEmpty())
    }

    @Test
    fun `옛 JSON을 그대로 읽어 최신이 앞에 온다`() {
        val decoded = TripHistoryCodec.decode(
            TripHistoryCodec.encode(listOf(record(1_000), record(2_000), record(3_000)))
        )
        assertEquals(listOf(3_000L, 2_000L, 1_000L), decoded.map { it.startedAtMs })
    }

    @Test
    fun `저장했다 읽으면 값이 그대로다`() {
        val original = record(1_700_000_000_000)
        val restored = TripHistoryCodec.decode(TripHistoryCodec.encode(listOf(original)))
        assertEquals(1, restored.size)
        assertEquals(original.startedAtMs, restored[0].startedAtMs)
        assertEquals(original.endedAtMs, restored[0].endedAtMs)
        assertEquals(original.distanceKm, restored[0].distanceKm, 0.001)
        assertEquals(original.odometerKm, restored[0].odometerKm)
        assertEquals(original.avgFuelKmL!!, restored[0].avgFuelKmL!!, 0.001)
        assertEquals("송파구 가락동", restored[0].startPlace)
        assertEquals("강남구 역삼동", restored[0].endPlace)
        assertEquals(84.0, restored[0].maxSpeedKmh!!, 0.001)
    }

    @Test
    fun `지명이 있으면 출발지에서 도착지로 쓴다`() {
        assertEquals("송파구 가락동 → 강남구 역삼동", record(1_000).title)
    }

    @Test
    fun `한쪽 지명만 있으면 아는 쪽만 쓴다`() {
        assertEquals("가락동 출발", record(1_000, end = null, start = "가락동").title)
        assertEquals("역삼동 도착", record(1_000, start = null, end = "역삼동").title)
        assertEquals("가락동", record(1_000, start = "가락동", end = "가락동").title)
    }

    @Test
    fun `지명이 없으면 주행 기록으로 둔다`() {
        assertEquals("주행 기록", record(1_000, start = null, end = null).title)
    }

    @Test
    fun `시작 시각이 없으면 읽지 않는다`() {
        assertNull(TripRecord.from(mapOf("endedAtMs" to 2_000L)))
    }

    @Test
    fun `지명은 저장 형식에 그대로 실린다`() {
        val payload = record(1_000).payload()
        assertEquals("송파구 가락동", payload["startPlace"])
        assertEquals("강남구 역삼동", payload["endPlace"])
        assertTrue(payload.containsKey("odometerKm"))
        assertTrue(payload.containsKey("avgFuelKmL"))
        assertTrue(payload.containsKey("maxSpeedKmh"))
        assertTrue(payload.containsKey("demo"))
        // 서버 tools_car_sync 스펙과 섞이지 않게 로컬 전용 필드만 쓴다.
        assertTrue(payload.containsKey("startedAtMs"))
        assertTrue(!payload.containsKey("startedAt"))
    }

    @Test
    fun `주행 시간은 종료와 시작의 차이다`() {
        assertEquals(24 * 60L, record(1_000).seconds)
        assertEquals(0L, TripRecord(startedAtMs = 5_000, endedAtMs = 4_000, distanceKm = 0.0).seconds)
    }

    @Test
    fun `데모 표시는 저장했다 읽어도 남는다`() {
        val demo = TripRecord(
            startedAtMs = 9_000,
            endedAtMs = 10_000,
            distanceKm = 0.4,
            startPlace = "송파구 가락동",
            endPlace = "잠실역",
            demo = true
        )
        val restored = TripHistoryCodec.decode(TripHistoryCodec.encode(listOf(demo)))[0]
        assertTrue(restored.demo)
        assertFalse(record(1_000).demo)
    }
}
