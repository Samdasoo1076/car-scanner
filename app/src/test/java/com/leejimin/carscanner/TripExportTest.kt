package com.leejimin.carscanner

import com.leejimin.carscanner.core.Json
import com.leejimin.carscanner.core.TripExport
import com.leejimin.carscanner.core.TripIds
import com.leejimin.carscanner.core.TripPoint
import com.leejimin.carscanner.core.TripRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 나중에 가계부 서버 DB나 다른 테이블로 주행·경로를 넣을 때 쓰는 형태:
 * - `client_id`: 시작 시각으로 만든 고정 UUID(다시 계산해도 같은 값) — 서버 쪽 주행 행과 1:1
 * - `trip_points.trip_started_at_ms` → `trips.started_at_ms` 조인
 * - 한 건을 JSON으로 펴면 `points` 배열까지 그대로 담긴다
 */
class TripExportTest {

    private fun record(startedAtMs: Long = 1_700_000_000_000) = TripRecord(
        startedAtMs = startedAtMs,
        endedAtMs = startedAtMs + 24 * 60_000,
        distanceKm = 12.4,
        odometerKm = 64_230,
        avgFuelKmL = 14.1,
        startPlace = "송파구 가락동",
        endPlace = "잠실역",
        maxSpeedKmh = 84.0,
        avgSpeedKmh = 31.0
    )

    private val points = listOf(
        TripPoint(0, 37.49300, 127.11800, 0.0, 1_700_000_000_000),
        TripPoint(1, 37.49760, 127.11610, 34.0, 1_700_000_005_000),
        TripPoint(2, 37.50040, 127.11350, 61.0, 1_700_000_010_000)
    )

    @Test
    fun `주행 id는 시작 시각으로 만든 고정 UUID`() {
        val first = TripIds.forTrip(1_700_000_000_000)
        assertEquals(first, TripIds.forTrip(1_700_000_000_000))
        assertNotEquals(first, TripIds.forTrip(1_700_000_000_001))
        assertEquals(36, first.length)
        assertEquals('-', first[8])
        assertEquals('-', first[13])
    }

    @Test
    fun `JSON 한 건에 머리와 경로가 함께 들어간다`() {
        val map = TripExport.payload(record(), points)
        assertEquals(TripIds.forTrip(1_700_000_000_000), map["clientId"])
        assertEquals("잠실역", map["endPlace"])
        assertEquals(false, map["routeSynced"])
        val rows = map["points"] as List<*>
        assertEquals(3, rows.size)
        val first = rows[0] as Map<*, *>
        assertEquals(0, first["seq"])
        assertEquals(37.493, first["lat"])
        assertEquals(127.118, first["lon"])
        assertEquals(0.0, first["speedKmh"])
    }

    @Test
    fun `JSON으로 썼다가 다시 읽어도 그대로다`() {
        val raw = TripExport.json(record(), points)
        val parsed = Json.parse(raw) as Map<*, *>
        assertEquals(TripIds.forTrip(1_700_000_000_000), parsed["clientId"])
        assertEquals(1_700_000_000_000L, parsed["startedAtMs"])
        assertEquals(3, (parsed["points"] as List<*>).size)
        val last = (parsed["points"] as List<*>).last() as Map<*, *>
        assertEquals(61.0, (last["speedKmh"] as Number).toDouble(), 1e-9)
    }

    @Test
    fun `이미 정해진 id와 동기화 표시는 그대로 쓴다`() {
        val synced = record().copy(clientId = "6f1c2f9e-0000-4000-8000-000000000000", routeSynced = true)
        val map = TripExport.payload(synced)
        assertEquals("6f1c2f9e-0000-4000-8000-000000000000", map["clientId"])
        assertEquals(true, map["routeSynced"])
        assertTrue((map["points"] as List<*>).isEmpty())
    }

    @Test
    fun `저장 형식에도 client_id 와 동기화 표시가 실린다`() {
        val payload = record().payload()
        assertEquals(TripIds.forTrip(1_700_000_000_000), payload["clientId"])
        assertEquals(false, payload["routeSynced"])
    }
}
