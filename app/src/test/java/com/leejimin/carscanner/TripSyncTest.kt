package com.leejimin.carscanner

import com.leejimin.carscanner.core.HealthSnapshot
import com.leejimin.carscanner.core.TripOdometerSync
import com.leejimin.carscanner.core.TripSnapshots
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 주행 종료 때 가계부로 올라가는 총 주행거리:
 * - 이번 주행 중 OBD로 실측한 총 주행거리는 시작값+주행거리보다 우선한다.
 * - 못 읽었을 때만 시작값+주행거리로 계산한다.
 * - 주행 기록 없이 짧게 붙였다 뗀 연결에서도 서버에 반영 안 된 총 주행거리면 올린다.
 */
class TripSyncTest {

    private val seoul = ZoneId.of("Asia/Seoul")
    private fun at(hour: Int, minute: Int): Long =
        ZonedDateTime.of(2026, 12, 16, hour, minute, 0, 0, seoul).toInstant().toEpochMilli()

    private fun build(
        odometerStartKm: Int? = 50_000,
        measuredOdometerKm: Int? = null,
        distanceKm: Double = 12.44
    ) = TripSnapshots.build(
        clientId = "00000000-0000-0000-0000-000000000001",
        startedAtMs = at(9, 0),
        endedAtMs = at(9, 26),
        distanceKm = distanceKm,
        drivingSeconds = 1560,
        maxSpeedKmh = 72.4,
        fuelLiters = 1.111,
        odometerStartKm = odometerStartKm,
        measuredOdometerKm = measuredOdometerKm,
        health = HealthSnapshot(),
        zone = seoul
    )

    @Test
    fun measuredOdometerOverridesStartPlusDistance() {
        val trip = build(odometerStartKm = 50_000, measuredOdometerKm = 92_810)
        assertEquals(92_810, trip.odometerKm)
        assertEquals(92_810, trip.payload()["odometerKm"])
    }

    @Test
    fun fallsBackToStartPlusDistanceWithoutMeasuredOdometer() {
        val trip = build(odometerStartKm = 50_000, measuredOdometerKm = null)
        assertEquals(50_012, trip.odometerKm)
    }

    @Test
    fun ignoresImplausibleMeasuredOdometer() {
        assertEquals(50_012, build(measuredOdometerKm = 0).odometerKm)
        assertEquals(50_012, build(measuredOdometerKm = 3_000_000).odometerKm)
    }

    @Test
    fun keepsNullOdometerWhenNothingIsKnown() {
        val trip = build(odometerStartKm = null, measuredOdometerKm = null)
        assertNull(trip.odometerKm)
    }

    @Test
    fun measuredTripPayloadCarriesDistanceAndOdometerTogether() {
        val payload = build(measuredOdometerKm = 92_810).payload()
        assertEquals(12.44, payload["distanceKm"])
        assertEquals(92_810, payload["odometerKm"])
        assertEquals(1560, payload["drivingSeconds"])
        assertEquals(true, payload["avgFuelKmL"] != null)
    }

    @Test
    fun measuredOdometerWinsEvenWhenStartIsUnknown() {
        assertEquals(92_810, build(odometerStartKm = null, measuredOdometerKm = 92_810).odometerKm)
    }

    @Test
    fun odometerOnlyUploadWhenServerHasNeverReceivedIt() {
        assertTrue(TripOdometerSync.shouldUpload(92_810, -1, true, true, 7, false))
    }

    @Test
    fun odometerOnlyUploadWhenMeasuredIsHigherThanSynced() {
        assertTrue(TripOdometerSync.shouldUpload(92_811, 92_810, true, true, 7, false))
    }

    @Test
    fun odometerOnlyUploadSkipsWhenAlreadySyncedOrLower() {
        assertFalse(TripOdometerSync.shouldUpload(92_810, 92_810, true, true, 7, false))
        assertFalse(TripOdometerSync.shouldUpload(92_800, 92_810, true, true, 7, false))
    }

    @Test
    fun odometerOnlyUploadRequiresLinkSettingsAndNonDemo() {
        assertFalse(TripOdometerSync.shouldUpload(92_810, -1, false, true, 7, false))  // 자동 업로드 꺼짐
        assertFalse(TripOdometerSync.shouldUpload(92_810, -1, true, false, 7, false))  // 가계부 미연결
        assertFalse(TripOdometerSync.shouldUpload(92_810, -1, true, true, 0, false))   // 차량 미선택
        assertFalse(TripOdometerSync.shouldUpload(92_810, -1, true, true, 7, true))    // 데모
        assertFalse(TripOdometerSync.shouldUpload(null, -1, true, true, 7, false))     // 못 읽음
        assertFalse(TripOdometerSync.shouldUpload(0, -1, true, true, 7, false))        // 범위 밖
        assertFalse(TripOdometerSync.shouldUpload(3_000_000, -1, true, true, 7, false))
    }
}
