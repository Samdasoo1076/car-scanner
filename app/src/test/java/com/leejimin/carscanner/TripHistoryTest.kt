package com.leejimin.carscanner

import com.leejimin.carscanner.core.TripHistoryCodec
import com.leejimin.carscanner.core.TripRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 이 기기에 남기는 주행 기록(출발지 → 도착지):
 * - 최신이 앞에 오고, 같은 시작 시각은 한 번만 남는다.
 * - 60건까지만 보관한다.
 * - JSON으로 저장했다가 읽어도 값이 그대로다.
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
        endPlace = end
    )

    @Test
    fun `빈 값과 깨진 값은 빈 목록`() {
        assertTrue(TripHistoryCodec.decode(null).isEmpty())
        assertTrue(TripHistoryCodec.decode("").isEmpty())
        assertTrue(TripHistoryCodec.decode("not json").isEmpty())
        assertTrue(TripHistoryCodec.decode("""{"a":1}""").isEmpty())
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
    }

    @Test
    fun `새 기록이 앞에 오고 오래된 것도 남는다`() {
        val list = TripHistoryCodec.add(emptyList(), record(1_000))
        val next = TripHistoryCodec.add(list, record(2_000))
        assertEquals(listOf(2_000L, 1_000L), next.map { it.startedAtMs })
    }

    @Test
    fun `같은 시작 시각은 새 값으로 바뀐다`() {
        val list = TripHistoryCodec.add(emptyList(), record(1_000, distance = 3.0))
        val next = TripHistoryCodec.add(list, record(1_000, distance = 9.9))
        assertEquals(1, next.size)
        assertEquals(9.9, next[0].distanceKm, 0.001)
    }

    @Test
    fun `60건까지만 보관한다`() {
        var list = emptyList<TripRecord>()
        for (i in 1..(TripHistoryCodec.MAX_RECORDS + 5)) {
            list = TripHistoryCodec.add(list, record(i * 1_000L))
        }
        assertEquals(TripHistoryCodec.MAX_RECORDS, list.size)
        assertEquals((TripHistoryCodec.MAX_RECORDS + 5) * 1_000L, list.first().startedAtMs)
        assertEquals(6 * 1_000L, list.last().startedAtMs)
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
        // 서버 tools_car_sync 스펙과 섞이지 않게 로컬 전용 필드만 쓴다.
        assertTrue(payload.containsKey("startedAtMs"))
        assertTrue(!payload.containsKey("startedAt"))
    }
}
