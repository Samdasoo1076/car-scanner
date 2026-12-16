package com.leejimin.carscanner.core

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * 주행 중 차량 컨디션 누적.
 *
 * 냉각수는 PID 05, 배터리는 주행 중 본 전압(최저=시동, 최고=충전)을 쓴다. 경고등·준비 상태는
 * 모니터 상태를 받은 그대로 남기고, 고장 코드는 화면에서 읽었을 때 목록으로 채운다.
 */
class TripHealth {

    @Volatile var batteryMinV: Double? = null; private set
    @Volatile var batteryChargeV: Double? = null; private set
    @Volatile var coolantMaxC: Double? = null; private set
    @Volatile var milOn: Boolean? = null; private set
    @Volatile var incompleteCount: Int? = null; private set
    @Volatile var reportedCount: Int = 0; private set

    private val codes = LinkedHashSet<String>()

    @Synchronized
    fun reset() {
        batteryMinV = null
        batteryChargeV = null
        coolantMaxC = null
        milOn = null
        incompleteCount = null
        reportedCount = 0
        codes.clear()
    }

    @Synchronized
    fun onSample(voltage: Double?, coolantC: Double?, monitor: MonitorStatus.Report?) {
        if (voltage != null && voltage in 6.0..20.0) {
            batteryMinV = batteryMinV?.let { minOf(it, voltage) } ?: voltage
            batteryChargeV = batteryChargeV?.let { maxOf(it, voltage) } ?: voltage
        }
        if (coolantC != null && coolantC in -40.0..150.0) {
            coolantMaxC = coolantMaxC?.let { maxOf(it, coolantC) } ?: coolantC
        }
        if (monitor != null) {
            milOn = monitor.milOn
            incompleteCount = monitor.incompleteCount
            if (monitor.dtcCount > reportedCount) reportedCount = monitor.dtcCount
        }
    }

    /** 고장 코드 화면이 읽은 목록. 삭제 뒤에는 비운다. */
    @Synchronized
    fun recordCodes(list: List<String>) {
        codes.clear()
        for (code in list) {
            val clean = code.trim().uppercase()
            if (clean.length == 5 && clean[0] in "PBCU" && clean.drop(1).all { it in "0123456789ABCDEF" }) codes.add(clean)
            if (codes.size >= 20) break
        }
        if (codes.size > reportedCount) reportedCount = codes.size
    }

    @Synchronized
    fun snapshot(): HealthSnapshot = HealthSnapshot(
        batteryMinV = batteryMinV?.let { round(it, 2) },
        batteryChargeV = batteryChargeV?.let { round(it, 2) },
        coolantMaxC = coolantMaxC?.let { round(it, 1) },
        milOn = milOn,
        incompleteCount = incompleteCount,
        dtcCount = maxOf(reportedCount, codes.size),
        dtcCodes = codes.toList()
    )
}

/**
 * 연결이 끝난 주행을 서버가 받는 모양으로 만든다. 화면·시험 양쪽에서 같은 규칙을 쓴다.
 */
object TripSnapshots {

    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun build(
        clientId: String = UUID.randomUUID().toString(),
        startedAtMs: Long,
        endedAtMs: Long,
        distanceKm: Double,
        drivingSeconds: Int,
        maxSpeedKmh: Double?,
        fuelLiters: Double?,
        odometerStartKm: Int?,
        measuredOdometerKm: Int? = null,
        health: HealthSnapshot,
        source: String = "obd",
        zone: ZoneId = ZoneId.systemDefault()
    ): TripSnapshot {
        val seconds = drivingSeconds.coerceIn(0, 86_400)
        val distance = distanceKm.coerceIn(0.0, 2_000.0)
        val avgSpeed = if (seconds >= 60 && distance >= 0.1) round(distance / (seconds / 3600.0), 1) else null
        val avgFuel = if (distance >= 0.1 && (fuelLiters ?: 0.0) > 0.01) round(distance / fuelLiters!!, 2) else null
        // 이번 주행 중 OBD로 실측한 총 주행거리가 있으면 그 값을 우선 쓴다.
        // 못 읽었을 때만 마지막으로 알던 주행거리 + 이번 주행 거리로 계산한다.
        val measured = measuredOdometerKm?.takeIf { it in ClusterOdometer.KM_MIN..ClusterOdometer.KM_MAX }
        val odometerEnd = when {
            measured != null -> measured
            odometerStartKm != null -> (odometerStartKm + Math.round(distance).toInt()).coerceIn(0, 9_999_999)
            else -> null
        }
        return TripSnapshot(
            clientId = clientId,
            startedAt = format(startedAtMs, zone),
            endedAt = format(endedAtMs, zone),
            distanceKm = round(distance, 2),
            drivingSeconds = seconds,
            avgSpeedKmh = avgSpeed,
            maxSpeedKmh = maxSpeedKmh?.takeIf { it > 0 }?.let { round(it, 1) },
            avgFuelKmL = avgFuel,
            fuelLiters = fuelLiters?.takeIf { it > 0.01 }?.let { round(it, 3) },
            odometerKm = odometerEnd,
            source = source,
            health = health
        )
    }

    fun format(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        formatter.format(Instant.ofEpochMilli(epochMs).atZone(zone))

    /** 주행 한 줄 요약. 서버가 만든 summary와 같은 규칙(앱은 미리 보기용으로 쓴다). */
    fun summary(trip: TripSnapshot): String {
        val parts = ArrayList<String>()
        parts.add(if (trip.distanceKm >= 1.0) "${"%.1f".format(trip.distanceKm)}km" else "${Math.round(trip.distanceKm * 1000)}m")
        val seconds = trip.drivingSeconds
        parts.add(
            if (seconds >= 3600) "${seconds / 3600}시간 ${(seconds % 3600) / 60}분" else "${seconds / 60}분"
        )
        trip.avgSpeedKmh?.let { parts.add("평균 ${Math.round(it)}km/h") }
        trip.maxSpeedKmh?.let { if (it > 0) parts.add("최고 ${Math.round(it)}km/h") }
        trip.avgFuelKmL?.let { parts.add("%.1fkm/L".format(it)) }
        trip.fuelLiters?.let { parts.add("연료 %.1fL".format(it)) }
        val dtc = maxOf(trip.health.dtcCount, trip.health.dtcCodes.size)
        if (dtc > 0) parts.add("DTC ${dtc}건")
        return parts.joinToString(" · ")
    }
}

/**
 * 주행 종료(연결 해제) 때 이번 연결에서 읽은 총 주행거리만 가계부로 올릴지 판단하는 규칙.
 *
 * 주행 거리가 기준(0.05km) 이상이면 주행 기록(`tools_car_sync`)이 총 주행거리까지 함께 올리므로
 * 이 판단을 쓰지 않는다. 아주 짧게 붙였다 떼는 등 주행 기록이 안 남을 때도, 이번에 OBD로 읽은
 * 총 주행거리가 서버에 아직 반영되지 않았으면 가계부 차량 총 주행거리를 갱신하기 위해 쓴다.
 */
object TripOdometerSync {

    const val MIN_TRIP_KM = 0.05

    fun shouldUpload(
        odometerKm: Int?,
        syncedKm: Int,
        autoUpload: Boolean,
        linked: Boolean,
        vehicleId: Long,
        demo: Boolean
    ): Boolean {
        if (odometerKm == null) return false
        if (odometerKm !in ClusterOdometer.KM_MIN..ClusterOdometer.KM_MAX) return false
        if (!autoUpload || !linked || vehicleId <= 0 || demo) return false
        // syncedKm 은 서버(가계부)에 마지막으로 반영된 총 주행거리다. -1이면 아직 올린 적이 없다.
        return syncedKm < 0 || odometerKm > syncedKm
    }
}
