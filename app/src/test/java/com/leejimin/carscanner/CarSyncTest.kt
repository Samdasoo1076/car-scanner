package com.leejimin.carscanner

import com.leejimin.carscanner.core.CarBookParser
import com.leejimin.carscanner.core.HealthSnapshot
import com.leejimin.carscanner.core.Json
import com.leejimin.carscanner.core.MemoryQueueStorage
import com.leejimin.carscanner.core.MonitorStatus
import com.leejimin.carscanner.core.ServerAddress
import com.leejimin.carscanner.core.SyncQueue
import com.leejimin.carscanner.core.TripHealth
import com.leejimin.carscanner.core.TripSnapshot
import com.leejimin.carscanner.core.TripSnapshots
import com.leejimin.carscanner.core.Values
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 가계부 동기화·차계부 모델·로컬 대기열 시험. Android 기기 없이 JVM 에서 돈다. */
class CarSyncTest {

    private val seoul = ZoneId.of("Asia/Seoul")
    private fun at(hour: Int, minute: Int, day: Int = 6): Long =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, seoul).toInstant().toEpochMilli()

    // ------------------------------------------------------------------ JSON

    @Test
    fun jsonRoundTripsNestedValues() {
        val source = linkedMapOf<String, Any?>(
            "name" to "주유\n\"소\"",
            "amount" to 45000.5,
            "count" to 3,
            "flag" to true,
            "none" to null,
            "list" to listOf(1, 2.5, "셋"),
            "nested" to linkedMapOf("a" to 1, "b" to listOf(linkedMapOf("c" to false)))
        )
        val text = Json.write(source)
        assertTrue(text.contains("\\n"))
        val parsed = Json.parseObject(text)
        assertEquals("주유\n\"소\"", Values.string(parsed, "name"))
        assertEquals(45000.5, Values.double(parsed, "amount")!!, 0.0001)
        assertEquals(3, Values.int(parsed, "count"))
        assertEquals(true, Values.bool(parsed, "flag"))
        assertNull(parsed["none"])
        assertEquals(listOf("1", "2.5", "셋"), Values.list(parsed["list"]).map { it.toString() })
        assertEquals(false, Values.bool(Values.map(Values.list(Values.map(parsed["nested"])["b"]).first()), "c"))
    }

    @Test
    fun jsonHandlesUnicodeEscapesAndRejectsTrailingText() {
        val parsed = Json.parseObject("{\"name\":\"\\uD55C\\uAE00\",\"n\":1e3}")
        assertEquals("한글", Values.string(parsed, "name"))
        assertEquals(1000.0, Values.double(parsed, "n")!!, 0.0001)
        var failed = false
        try {
            Json.parse("{\"a\":1} extra")
        } catch (e: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
    }

    // ------------------------------------------------------------------ 주행 스냅샷

    @Test
    fun tripSnapshotBuildsAverageFuelAndOdometer() {
        val health = HealthSnapshot(batteryMinV = 11.9, batteryChargeV = 14.3, coolantMaxC = 92.0, milOn = true, dtcCodes = listOf("P0133"))
        val trip = TripSnapshots.build(
            clientId = "00000000-0000-0000-0000-000000000001",
            startedAtMs = at(9, 0),
            endedAtMs = at(9, 26),
            distanceKm = 12.44,
            drivingSeconds = 1560,
            maxSpeedKmh = 72.4,
            fuelLiters = 1.111,
            odometerStartKm = 50000,
            health = health,
            zone = seoul
        )
        assertEquals("2026-12-06 09:00:00", trip.startedAt)
        assertEquals("2026-12-06 09:26:00", trip.endedAt)
        assertEquals(12.44, trip.distanceKm, 0.001)
        assertEquals(28.7, trip.avgSpeedKmh!!, 0.05)   // 12.44km / 26분
        assertEquals(11.2, trip.avgFuelKmL!!, 0.05)    // 12.44 / 1.111
        assertEquals(50012, trip.odometerKm)
        assertEquals(1, trip.payload()["dtcCount"])
        assertEquals("12.4km · 26분 · 평균 29km/h · 최고 72km/h · 11.2km/L · 연료 1.1L · DTC 1건", TripSnapshots.summary(trip))
    }

    @Test
    fun shortTripLeavesAveragesEmpty() {
        val trip = TripSnapshots.build(
            startedAtMs = at(9, 0),
            endedAtMs = at(9, 1),
            distanceKm = 0.3,
            drivingSeconds = 40,
            maxSpeedKmh = null,
            fuelLiters = 0.0,
            odometerStartKm = null,
            health = HealthSnapshot()
        )
        assertNull(trip.avgSpeedKmh)
        assertNull(trip.avgFuelKmL)
        assertNull(trip.fuelLiters)
        assertNull(trip.odometerKm)
        assertTrue(TripSnapshots.summary(trip).startsWith("300m · 0분"))
    }

    @Test
    fun payloadCarriesEverythingTheServerNeeds() {
        val trip = TripSnapshot(
            clientId = "abc",
            startedAt = "2026-12-06 09:00:00",
            endedAt = "2026-12-06 09:30:00",
            distanceKm = 10.0,
            drivingSeconds = 1800,
            avgSpeedKmh = 20.0,
            maxSpeedKmh = 55.0,
            avgFuelKmL = 12.0,
            fuelLiters = 0.833,
            odometerKm = 50100,
            source = "obd",
            health = HealthSnapshot(batteryMinV = 12.1, dtcCount = 2)
        )
        val payload = trip.payload()
        assertEquals("abc", payload["clientId"])
        assertEquals(10.0, payload["distanceKm"])
        assertEquals(50100, payload["odometerKm"])
        assertEquals(2, payload["dtcCount"])
        val health = Values.map(payload["health"])
        assertEquals(12.1, Values.double(health, "batteryMinV")!!, 0.001)
        // 되돌려 읽어도 같은 값이어야 한다(대기열에서 다시 보낼 때).
        val restored = TripSnapshot.from(Json.parseObject(Json.write(payload)))
        assertNotNull(restored)
        assertEquals(trip.clientId, restored!!.clientId)
        assertEquals(trip.odometerKm, restored.odometerKm)
        assertEquals(trip.health.batteryMinV, restored.health.batteryMinV)
    }

    // ------------------------------------------------------------------ 주행 컨디션

    @Test
    fun healthKeepsLowestAndHighestVoltage() {
        val health = TripHealth()
        health.onSample(12.0, 80.0, null)
        health.onSample(14.2, 91.5, null)
        health.onSample(13.6, 88.0, null)
        val snapshot = health.snapshot()
        assertEquals(12.0, snapshot.batteryMinV!!, 0.001)
        assertEquals(14.2, snapshot.batteryChargeV!!, 0.001)
        assertEquals(91.5, snapshot.coolantMaxC!!, 0.001)
        assertTrue(snapshot.batteryNote.contains("정상"))
        health.reset()
        assertNull(health.snapshot().batteryMinV)
    }

    @Test
    fun healthRecordsCodesAndMonitor() {
        val report = MonitorStatus.parse(intArrayOf(0x82, 0x07, 0x65, 0x00))
        assertNotNull(report)
        val health = TripHealth()
        health.onSample(null, null, report)
        assertEquals(true, health.snapshot().milOn)
        assertEquals(2, health.snapshot().dtcCount)          // PID 01 이 알려 준 확정 코드 수
        health.recordCodes(listOf("p0133", "P0171", "ZZ999", "P0133"))
        val snapshot = health.snapshot()
        assertEquals(listOf("P0133", "P0171"), snapshot.dtcCodes)
        assertEquals(2, snapshot.dtcCount)
        health.recordCodes(emptyList())
        assertEquals(0, health.snapshot().dtcCodes.size)
    }

    // ------------------------------------------------------------------ 로컬 대기열

    @Test
    fun queueKeepsOneEntryPerTripAndPersists() {
        val storage = MemoryQueueStorage()
        val queue = SyncQueue(storage)
        assertTrue(queue.add("a", "{\"clientId\":\"a\"}", 1))
        assertFalse(queue.add("a", "{\"clientId\":\"a\"}", 2))
        assertTrue(queue.add("b", "{\"clientId\":\"b\"}", 2))
        assertEquals(2, queue.size())
        val reopened = SyncQueue(storage)
        assertEquals(listOf("a", "b"), reopened.entries().map { it.clientId })
        reopened.remove("a")
        assertEquals(listOf("b"), SyncQueue(storage).entries().map { it.clientId })
    }

    @Test
    fun queueDropsOldestBeyondLimitAndGivesUpOnRepeatedFailure() {
        val queue = SyncQueue(MemoryQueueStorage(), limit = 3, maxAttempts = 2)
        for (index in 1..5) queue.add("t$index", "{}", index.toLong())
        assertEquals(listOf("t3", "t4", "t5"), queue.entries().map { it.clientId })
        queue.fail("t4", "서버 오류")
        assertEquals(1, queue.entries().first { it.clientId == "t4" }.attempts)
        queue.fail("t4", "서버 오류")
        assertFalse(queue.entries().any { it.clientId == "t4" })
    }

    @Test
    fun queueIgnoresUnreadableStorage() {
        val queue = SyncQueue(MemoryQueueStorage("깨진 값"))
        assertEquals(0, queue.size())
        assertTrue(queue.add("a", "{}", 1))
        assertEquals(1, queue.size())
    }

    // ------------------------------------------------------------------ 차계부 응답 해석

    private val dashboardJson = """
        {
          "vehicle": {"id": 7, "name": "테스트 모닝", "plate": "12가3456", "revision": "r1"},
          "month": "2026-11",
          "serverDate": "2026-12-06",
          "odometer": 50440,
          "settings": {"autoLink": true, "vehicleId": null, "revision": "s1"},
          "fuel": {
            "fills": [
              {"id": 9, "date": "2026-11-25", "amount": 52500, "liters": 35.0, "odometer": 50440, "distanceKm": 440, "kmL": 12.57, "wonPerKm": 119.3, "pricePerLiter": 1500.0},
              {"id": 8, "date": "2026-11-20", "amount": 60000, "liters": 40.0, "odometer": 50000, "distanceKm": null, "kmL": null, "wonPerKm": null, "pricePerLiter": 1500.0}
            ],
            "pairs": 1, "averageKmL": 12.57, "wonPerKm": 119.3, "totalLiters": 75.0, "totalAmount": 112500.0, "averagePricePerLiter": 1500.0
          },
          "expenses": {
            "month": "2026-11", "total": "112500.00", "yearTotal": "172500.00",
            "byKind": [{"kind": "fuel", "label": "주유", "total": "112500.00", "count": 2}],
            "series": [{"month": "2026-06", "total": "0.00"}, {"month": "2026-11", "total": "112500.00"}]
          },
          "maintenance": [
            {"id": 1, "item": "engine_oil", "name": "엔진오일", "intervalKm": 10000, "intervalMonths": 12,
             "lastReplacedOn": "2026-11-05", "lastOdometerKm": 50440, "note": "", "active": true,
             "revision": "m1", "state": "soon", "remainingKm": 980, "remainingDays": 330,
             "dueKm": 60440, "dueDate": "2027-11-05", "usedPercent": 90, "basis": "both"}
          ],
          "trips": {
            "items": [
              {"id": 3, "clientId": "c3", "startedAt": "2026-11-30 09:00:00", "endedAt": "2026-11-30 09:26:00",
               "distanceKm": 12.4, "drivingSeconds": 1560, "avgSpeedKmh": 28.6, "maxSpeedKmh": 72,
               "avgFuelKmL": 11.2, "fuelLiters": 1.11, "odometerKm": 50440, "dtcCount": 1, "dtcCodes": "P0133",
               "source": "obd", "summary": "12.4km · 26분 · 평균 29km/h · 최고 72km/h · 11.2km/L · 연료 1.1L · DTC 1건",
               "health": {"batteryMinV": 12.1, "batteryChargeV": 14.2, "coolantMaxC": 91, "milOn": true, "incompleteCount": 1, "dtcCount": 1, "dtcCodes": "P0133", "batteryNote": "배터리 전압이 정상 범위입니다."}}
            ],
            "month": {"count": 1, "distanceKm": 12.4, "drivingSeconds": 1560, "fuelLiters": 1.11}
          },
          "health": {"batteryMinV": 12.1, "batteryChargeV": 14.2, "coolantMaxC": 91, "milOn": true, "incompleteCount": 1, "dtcCount": 1, "dtcCodes": "P0133"}
        }
    """.trimIndent()

    @Test
    fun dashboardParsesServerPayload() {
        val dashboard = CarBookParser.parse(dashboardJson)
        assertEquals("테스트 모닝", dashboard.vehicle.name)
        assertEquals(7L, dashboard.vehicle.id)
        assertEquals(50440, dashboard.odometer)
        assertEquals(12.57, dashboard.fuel.averageKmL!!, 0.001)
        assertEquals(2, dashboard.fuel.fills.size)
        assertEquals(52500.0, dashboard.fuel.fills[0].amount, 0.001)
        assertNull(dashboard.fuel.fills[1].kmL)
        // 서버는 금액을 문자열로도 준다.
        assertEquals(112500.0, dashboard.expenses.total, 0.001)
        assertEquals("주유", dashboard.expenses.byKind[0].label)
        assertEquals(2, dashboard.expenses.byKind[0].count)
        assertEquals(2, dashboard.expenses.series.size)
        val oil = dashboard.maintenance.single()
        assertEquals("soon", oil.state)
        assertEquals("곧 교체", oil.stateLabel)
        assertEquals(980, oil.remainingKm)
        assertTrue(oil.detail().contains("남은 980km"))
        assertEquals(1, dashboard.trips.size)
        assertEquals(12.4, dashboard.trips[0].distanceKm, 0.001)
        assertEquals(true, dashboard.trips[0].health!!.milOn)
        assertEquals(1, dashboard.tripMonth.count)
        assertEquals(true, dashboard.autoLink)
        assertEquals("s1", dashboard.settingsRevision)
    }

    @Test
    fun dashboardRejectsPayloadWithoutVehicle() {
        var failed = false
        try {
            CarBookParser.parse("{\"month\":\"2026-11\"}")
        } catch (e: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
    }

    // ------------------------------------------------------------------ 서버 주소

    @Test
    fun serverAddressNormalizesInput() {
        assertEquals("https://money.leejimin.kr", ServerAddress.normalize(""))
        assertEquals("https://money.leejimin.kr", ServerAddress.normalize("money.leejimin.kr/"))
        assertEquals("http://192.168.0.10:8080", ServerAddress.normalize("http://192.168.0.10:8080/"))
        assertEquals("https://money.leejimin.kr", ServerAddress.normalize("https://money.leejimin.kr/mobile/api.php"))
        assertEquals("https://money.leejimin.kr/mobile/api.php", ServerAddress.endpoint("money.leejimin.kr"))
    }
}
