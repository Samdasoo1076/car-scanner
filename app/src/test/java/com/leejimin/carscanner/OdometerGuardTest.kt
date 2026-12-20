package com.leejimin.carscanner

import com.leejimin.carscanner.core.ClusterOdometer
import com.leejimin.carscanner.core.DemoVehicle
import com.leejimin.carscanner.core.HealthSnapshot
import com.leejimin.carscanner.core.OdometerGuard
import com.leejimin.carscanner.core.OdometerGuard.Stored
import com.leejimin.carscanner.core.TripSnapshots
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 총 주행거리 데모 값(92,810km) 오염 방지 규칙 시험.
 *
 * 1.2.4 이하에서 데모 주행 스냅샷이 `odometerBase`에 92,810을 저장했고, 그 뒤 실차 OBD에서
 * 82,405를 읽어도 "더 클 때만 갱신" 규칙 때문에 92,810이 그대로 남았다.
 */
class OdometerGuardTest {

    private val seoul = ZoneId.of("Asia/Seoul")
    private fun at(hour: Int, minute: Int): Long =
        ZonedDateTime.of(2026, 12, 20, hour, minute, 0, 0, seoul).toInstant().toEpochMilli()

    // ------------------------------------------------------------------ 데모 모드 차단

    @Test
    fun demoModeBlocksMeasuredUpdate() {
        val before = Stored(base = 82_405, synced = 82_405)
        assertEquals(before, OdometerGuard.applyMeasured(before, 82_500, demo = true))
        assertEquals(before, OdometerGuard.applyMeasured(before, 92_810, demo = true))
        val empty = Stored()
        assertEquals(empty, OdometerGuard.applyMeasured(empty, 82_405, demo = true))
    }

    @Test
    fun demoModeNeverTouchesEvenPollutedStore() {
        val polluted = Stored(base = 92_810, synced = 92_810)
        assertEquals(polluted, OdometerGuard.applyMeasured(polluted, 82_405, demo = true))
        assertEquals(polluted, OdometerGuard.applyTripSnapshot(polluted, 82_405, demo = true))
        assertEquals(polluted, OdometerGuard.cleanPollutedOnStartup(polluted, demo = true))
    }

    @Test
    fun demoValueIsTheDemoVehicleClusterConstant() {
        // DemoVehicle 계기판(7C6 · 22 B0 02)이 돌려주는 값과 가드 상수가 같아야 한다.
        val vehicle = DemoVehicle()
        assertEquals("OK", vehicle.respond("ATSH 7C6"))
        val reading = ClusterOdometer.parse(vehicle.respond("22B002"))
        assertNotNull(reading)
        assertEquals(OdometerGuard.DEMO_ODOMETER_KM, reading!!.km)
        assertEquals(92_810, OdometerGuard.DEMO_ODOMETER_KM)
    }

    // ------------------------------------------------------------------ 92,810 오염 교체

    @Test
    fun pollutedBaseIsReplacedBySmallerRealMeasurement() {
        val polluted = Stored(base = 92_810, synced = -1)
        val next = OdometerGuard.applyMeasured(polluted, 82_405, demo = false)
        assertEquals(82_405, next.base)
        assertEquals(-1, next.synced)
        assertTrue(next.obdMeasured)
    }

    @Test
    fun pollutedBaseAndSyncedAreResetTogether() {
        val polluted = Stored(base = 92_810, synced = 92_810)
        val next = OdometerGuard.applyMeasured(polluted, 82_405, demo = false)
        assertEquals(82_405, next.base)
        // 서버 반영값에 박힌 데모값도 비워, 실측값이 다시 가계부로 올라가게 한다.
        assertEquals(-1, next.synced)
        assertTrue(next.obdMeasured)
        assertTrue(OdometerGuard.needsSync(next))
    }

    @Test
    fun realOdometerCoincidentallyEqualToDemoValueIsTrusted() {
        // 진짜 차가 92,810km일 수도 있다. 실차 OBD에서 읽은 값이면 오염이 아니라고 표시한다.
        val polluted = Stored(base = 92_810)
        val measured = OdometerGuard.applyMeasured(polluted, 92_810, demo = false)
        assertTrue(measured.obdMeasured)
        assertEquals(92_810, measured.base)
        // 앱을 다시 열어도 실차 OBD 확인 값이므로 지워지지 않는다.
        assertEquals(measured, OdometerGuard.cleanPollutedOnStartup(measured, demo = false))
    }

    // ------------------------------------------------------------------ 정상 기준값 규칙

    @Test
    fun normalBaseAcceptsHigherMeasurement() {
        val current = Stored(base = 82_405, synced = 82_000)
        val next = OdometerGuard.applyMeasured(current, 82_450, demo = false)
        assertEquals(82_450, next.base)
        assertEquals(82_000, next.synced)
        assertTrue(next.obdMeasured)
    }

    @Test
    fun normalBaseIgnoresLowerOutlier() {
        val current = Stored(base = 82_405, synced = 82_405, obdMeasured = true)
        assertEquals(current, OdometerGuard.applyMeasured(current, 80_000, demo = false))
    }

    @Test
    fun sameMeasurementChangesNothing() {
        val current = Stored(base = 82_405, synced = 82_405)
        assertEquals(current, OdometerGuard.applyMeasured(current, 82_405, demo = false))
    }

    @Test
    fun firstMeasurementFillsEmptyBase() {
        val next = OdometerGuard.applyMeasured(Stored(), 82_405, demo = false)
        assertEquals(82_405, next.base)
        assertEquals(-1, next.synced)
        assertTrue(next.obdMeasured)
    }

    @Test
    fun implausibleMeasurementsAreIgnored() {
        val current = Stored(base = 82_405, synced = -1)
        assertEquals(current, OdometerGuard.applyMeasured(current, 0, demo = false))
        assertEquals(current, OdometerGuard.applyMeasured(current, -3, demo = false))
        assertEquals(current, OdometerGuard.applyMeasured(current, 3_000_000, demo = false))
        assertEquals(current, OdometerGuard.applyMeasured(current, null, demo = false))
    }

    // ------------------------------------------------------------------ 사용자 직접 저장

    @Test
    fun userSaveOverwritesEvenWithSmallerValue() {
        val current = Stored(base = 82_405, synced = 82_405, obdMeasured = true)
        val next = OdometerGuard.applyUserSave(current, 80_000)
        assertEquals(80_000, next.base)
        assertEquals(80_000, next.synced)
        assertTrue(next.userSaved)
    }

    @Test
    fun manualServerSaveAllowsSmallerValue() {
        val current = Stored(base = 82_405, synced = 82_405)
        val next = OdometerGuard.afterSave(current, 80_000, manual = true)
        assertEquals(80_000, next.base)
        assertEquals(80_000, next.synced)
        assertTrue(next.userSaved)
    }

    @Test
    fun autoServerSaveDoesNotLowerNormalBase() {
        // OBD 자동 반영은 오염값이 아니면 작은 값으로 기준값을 낮추지 않는다.
        val current = Stored(base = 82_405, synced = -1, obdMeasured = true)
        val next = OdometerGuard.afterSave(current, 80_000, manual = false)
        assertEquals(82_405, next.base)
        assertEquals(80_000, next.synced)
    }

    @Test
    fun autoServerSaveReplacesPollutedBase() {
        val polluted = Stored(base = 92_810, synced = 92_810)
        val next = OdometerGuard.afterSave(polluted, 82_405, manual = false)
        assertEquals(82_405, next.base)
        assertEquals(82_405, next.synced)
        assertTrue(next.obdMeasured)
    }

    // ------------------------------------------------------------------ 앱 시작·연결 시 오염 정리

    @Test
    fun startupCleanupClearsPollutedSentinel() {
        val cleaned = OdometerGuard.cleanPollutedOnStartup(Stored(base = 92_810, synced = 92_810), demo = false)
        assertEquals(-1, cleaned.base)
        assertEquals(-1, cleaned.synced)
    }

    @Test
    fun startupCleanupKeepsNormalBase() {
        val current = Stored(base = 82_405, synced = -1)
        assertEquals(current, OdometerGuard.cleanPollutedOnStartup(current, demo = false))
    }

    @Test
    fun startupCleanupResetsOnlyPollutedSynced() {
        val cleaned = OdometerGuard.cleanPollutedOnStartup(Stored(base = 82_405, synced = 92_810), demo = false)
        assertEquals(82_405, cleaned.base)
        assertEquals(-1, cleaned.synced)
    }

    @Test
    fun startupCleanupKeepsSentinelSavedByUser() {
        val saved = Stored(base = 92_810, synced = 92_810, userSaved = true)
        assertEquals(saved, OdometerGuard.cleanPollutedOnStartup(saved, demo = false))
    }

    @Test
    fun startupCleanupKeepsSentinelMeasuredFromRealObd() {
        val measured = Stored(base = 92_810, synced = 92_810, obdMeasured = true)
        assertEquals(measured, OdometerGuard.cleanPollutedOnStartup(measured, demo = false))
    }

    // ------------------------------------------------------------------ 스냅샷·대기열(데모 차단)

    @Test
    fun demoSnapshotCarriesNoOdometerAtAll() {
        val stored = Stored(base = 82_405, synced = 82_405)
        val odo = OdometerGuard.snapshotOdometer(demo = true, stored = stored, measuredKm = 92_810)
        assertNull(odo.startKm)
        assertNull(odo.measuredKm)
        // 실제 TripSnapshots.build에 넣어도 가짜 92,810이 실리지 않는다.
        val snapshot = TripSnapshots.build(
            startedAtMs = at(9, 0),
            endedAtMs = at(9, 10),
            distanceKm = 2.4,
            drivingSeconds = 600,
            maxSpeedKmh = 60.0,
            fuelLiters = 0.2,
            odometerStartKm = odo.startKm,
            measuredOdometerKm = odo.measuredKm,
            health = HealthSnapshot(),
            source = "demo",
            zone = seoul
        )
        assertNull(snapshot.odometerKm)
        assertNull(snapshot.payload()["odometerKm"])
    }

    @Test
    fun realSnapshotUsesMeasurementAndTrustedStart() {
        val stored = Stored(base = 82_405, synced = 82_405)
        val odo = OdometerGuard.snapshotOdometer(demo = false, stored = stored, measuredKm = 82_450)
        assertEquals(82_405, odo.startKm)
        assertEquals(82_450, odo.measuredKm)
        // 실측값이 있으면 시작값+거리보다 실측값이 우선한다.
        val snapshot = TripSnapshots.build(
            startedAtMs = at(9, 0),
            endedAtMs = at(9, 10),
            distanceKm = 2.4,
            drivingSeconds = 600,
            maxSpeedKmh = 60.0,
            fuelLiters = 0.2,
            odometerStartKm = odo.startKm,
            measuredOdometerKm = odo.measuredKm,
            health = HealthSnapshot(),
            zone = seoul
        )
        assertEquals(82_450, snapshot.odometerKm)
    }

    @Test
    fun realSnapshotIgnoresPollutedStoredStart() {
        // 저장값이 92,810 오염이면 시작값으로 쓰지 않는다(거리를 더해 92,822로 번지지 않게).
        val polluted = Stored(base = 92_810, synced = 92_810)
        val noMeasurement = OdometerGuard.snapshotOdometer(demo = false, stored = polluted, measuredKm = null)
        assertNull(noMeasurement.startKm)
        assertNull(noMeasurement.measuredKm)
        val measured = OdometerGuard.snapshotOdometer(demo = false, stored = polluted, measuredKm = 82_405)
        assertNull(measured.startKm)
        assertEquals(82_405, measured.measuredKm)
    }

    @Test
    fun demoEnqueueTripDoesNotWritePrefs() {
        val before = Stored(base = 82_405, synced = 82_405)
        assertEquals(before, OdometerGuard.applyTripSnapshot(before, 92_810, demo = true))
        val empty = Stored()
        assertEquals(empty, OdometerGuard.applyTripSnapshot(empty, 92_810, demo = true))
    }

    @Test
    fun realEnqueueTripReplacesPollutedBase() {
        val polluted = Stored(base = 92_810, synced = 92_810)
        val next = OdometerGuard.applyTripSnapshot(polluted, 82_405, demo = false)
        assertEquals(82_405, next.base)
        assertEquals(-1, next.synced)
    }

    // ------------------------------------------------------------------ 화면 표시

    @Test
    fun demoDisplayShowsOnlyTheDemoValue() {
        val stored = Stored(base = 82_405, synced = 82_405)
        assertEquals(92_810, OdometerGuard.displayKm(demo = true, measuredKm = 92_810, stored = stored))
        // 데모에서 아직 값을 못 읽었으면 저장값으로 대체하지 않는다.
        assertNull(OdometerGuard.displayKm(demo = true, measuredKm = null, stored = stored))
    }

    @Test
    fun realDisplayPrefersMeasurementThenTrustedStored() {
        val stored = Stored(base = 82_405, synced = 82_405)
        assertEquals(82_450, OdometerGuard.displayKm(demo = false, measuredKm = 82_450, stored = stored))
        assertEquals(82_405, OdometerGuard.displayKm(demo = false, measuredKm = null, stored = stored))
    }

    @Test
    fun realDisplayHidesPollutedStoredAndDashboardValues() {
        val polluted = Stored(base = 92_810, synced = 92_810)
        assertNull(OdometerGuard.displayKm(demo = false, measuredKm = null, stored = polluted))
        // 로컬 저장값이 없어도 서버 대시보드가 준 오염값 92,810은 보여 주지 않는다.
        assertNull(OdometerGuard.displayKm(demo = false, measuredKm = null, stored = Stored(), dashboardKm = 92_810))
        // 화면에 보여 줄 값이 실측 82,405면 그대로 보인다.
        assertEquals(82_405, OdometerGuard.displayKm(demo = false, measuredKm = 82_405, stored = polluted))
    }

    // ------------------------------------------------------------------ 서버 값·업로드 반영 값

    @Test
    fun pollutedServerValuesAreNotCopiedToPrefs() {
        val empty = Stored()
        assertEquals(empty, OdometerGuard.applyServerReported(empty, 92_810))
        assertEquals(empty, OdometerGuard.applyUploaded(empty, 92_810))
        val normal = OdometerGuard.applyServerReported(empty, 82_405)
        assertEquals(82_405, normal.base)
        assertEquals(82_405, normal.synced)
        val uploaded = OdometerGuard.applyUploaded(Stored(base = 82_405, synced = -1), 82_405)
        assertEquals(82_405, uploaded.synced)
    }

    @Test
    fun uploadedPollutedOdometerDoesNotLockSynced() {
        val current = Stored(base = 82_405, synced = -1)
        val after = OdometerGuard.applyUploaded(current, 92_810)
        assertEquals(-1, after.synced)
        assertTrue(OdometerGuard.needsSync(after))
        assertFalse(OdometerGuard.needsSync(Stored(base = 82_405, synced = 82_405)))
    }
}
