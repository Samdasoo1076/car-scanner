package com.leejimin.carscanner.core

import java.util.UUID

/**
 * 주행 한 건을 서버(가계부 `car-api.php`)나 다른 DB로 옮길 때 쓰는 id.
 *
 * 시작 시각으로 만든 고정 UUID라, 같은 주행을 다시 계산하거나 다시 올려도 같은 id가 나온다
 * (`CarSync`의 주행 대기열 `clientId`와 같은 형식). 시작 시각이 UNIQUE라 1:1로 맞는다.
 */
object TripIds {

    fun forTrip(startedAtMs: Long): String =
        UUID.nameUUIDFromBytes("car-scanner-trip:$startedAtMs".toByteArray(Charsets.UTF_8)).toString()
}

/**
 * 주행 한 건 + 경로 점을 그대로 JSON으로 만들 수 있게 펴 놓은 형태.
 *
 * `trips` 한 행이 머리, `trip_points`가 `points` 배열로 들어간다. `clientId`·`startedAtMs`로
 * 서버 테이블과 조인하고, 이 JSON을 그대로 올리면 경로까지 한 번에 옮길 수 있다.
 */
object TripExport {

    fun pointPayload(point: TripPoint): Map<String, Any?> = linkedMapOf(
        "seq" to point.seq,
        "lat" to round(point.lat, 6),
        "lon" to round(point.lon, 6),
        "speedKmh" to round(point.speedKmh, 1),
        "tsMs" to point.tsMs
    )

    fun payload(record: TripRecord, points: List<TripPoint> = emptyList()): Map<String, Any?> = linkedMapOf(
        "clientId" to (record.clientId ?: TripIds.forTrip(record.startedAtMs)),
        "startedAtMs" to record.startedAtMs,
        "endedAtMs" to record.endedAtMs,
        "distanceKm" to round(record.distanceKm, 2),
        "odometerKm" to record.odometerKm,
        "avgFuelKmL" to record.avgFuelKmL?.let { round(it, 2) },
        "maxSpeedKmh" to record.maxSpeedKmh?.let { round(it, 1) },
        "avgSpeedKmh" to record.avgSpeedKmh?.let { round(it, 1) },
        "startPlace" to record.startPlace,
        "endPlace" to record.endPlace,
        "demo" to record.demo,
        "routeSynced" to record.routeSynced,
        "points" to points.map { pointPayload(it) }
    )

    fun json(record: TripRecord, points: List<TripPoint> = emptyList()): String =
        Json.write(payload(record, points))
}
