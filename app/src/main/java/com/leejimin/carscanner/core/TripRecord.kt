package com.leejimin.carscanner.core

/**
 * 이 기기에 남기는 주행 한 건. 가계부(서버) 전송 형식과 별개로, 출발·도착 지명과 최고·평균 속도까지
 * 함께 보관한다. 서버 `tools_car_sync` JSON 스펙은 건드리지 않는다.
 *
 * `demo`는 데모 주행으로 만든 기록이라는 표시다. 데모 기록도 지도로 볼 수 있게 이 기기에 남기지만,
 * 가계부(서버)에는 올리지 않고 목록에서도 배지로 구분한다.
 */
data class TripRecord(
    val startedAtMs: Long,
    val endedAtMs: Long,
    val distanceKm: Double,
    val odometerKm: Int? = null,
    val avgFuelKmL: Double? = null,
    val startPlace: String? = null,
    val endPlace: String? = null,
    val maxSpeedKmh: Double? = null,
    val avgSpeedKmh: Double? = null,
    val demo: Boolean = false,
    /** 서버·외부 DB와 맞추는 UUID. 비어 있으면 시작 시각으로 만든다([TripIds]). */
    val clientId: String? = null,
    /** 경로 점을 서버로 올렸는지(`trips.route_synced`). */
    val routeSynced: Boolean = false
) {
    fun payload(): Map<String, Any?> = linkedMapOf(
        "clientId" to (clientId ?: TripIds.forTrip(startedAtMs)),
        "startedAtMs" to startedAtMs,
        "endedAtMs" to endedAtMs,
        "distanceKm" to round(distanceKm, 2),
        "odometerKm" to odometerKm,
        "avgFuelKmL" to avgFuelKmL?.let { round(it, 2) },
        "startPlace" to startPlace,
        "endPlace" to endPlace,
        "maxSpeedKmh" to maxSpeedKmh?.let { round(it, 1) },
        "avgSpeedKmh" to avgSpeedKmh?.let { round(it, 1) },
        "demo" to demo,
        "routeSynced" to routeSynced
    )

    /** 차계부 주행 기록 목록의 제목. 지명을 못 받았으면 아는 쪽만 쓴다. */
    val title: String
        get() {
            val start = startPlace?.takeIf { it.isNotBlank() }
            val end = endPlace?.takeIf { it.isNotBlank() }
            return when {
                start != null && end != null && start == end -> "$start"
                start != null && end != null -> "$start → $end"
                start != null -> "$start 출발"
                end != null -> "$end 도착"
                else -> "주행 기록"
            }
        }

    /** 주행 시간(초). 시계가 거꾸로 가도 0 아래로 내려가지 않는다. */
    val seconds: Long
        get() = ((endedAtMs - startedAtMs) / 1000L).coerceAtLeast(0L)

    companion object {
        fun from(source: Map<String, Any?>): TripRecord? {
            val started = Values.long(source, "startedAtMs") ?: return null
            val ended = Values.long(source, "endedAtMs") ?: started
            return TripRecord(
                startedAtMs = started,
                endedAtMs = ended,
                distanceKm = Values.double(source, "distanceKm") ?: 0.0,
                odometerKm = Values.int(source, "odometerKm"),
                avgFuelKmL = Values.double(source, "avgFuelKmL"),
                startPlace = Values.string(source, "startPlace"),
                endPlace = Values.string(source, "endPlace"),
                maxSpeedKmh = Values.double(source, "maxSpeedKmh"),
                avgSpeedKmh = Values.double(source, "avgSpeedKmh"),
                demo = Values.bool(source, "demo") ?: false,
                clientId = Values.string(source, "clientId"),
                routeSynced = Values.bool(source, "routeSynced") ?: false
            )
        }
    }
}

/**
 * 1.2.0까지 이 기기의 주행 기록을 담던 `SharedPreferences` JSON(`car-scanner-trips`)의 변환.
 * 지금은 [TripStore]가 처음 열릴 때 한 번 옮겨 오는 용도로만 쓴다.
 */
object TripHistoryCodec {

    fun decode(raw: String?): List<TripRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        val root = runCatching { Json.parse(raw) }.getOrNull() ?: return emptyList()
        val list = root as? List<*> ?: return emptyList()
        return list.mapNotNull { entry ->
            (entry as? Map<*, *>)?.let { map ->
                @Suppress("UNCHECKED_CAST")
                TripRecord.from(map as Map<String, Any?>)
            }
        }.sortedByDescending { it.startedAtMs }
    }

    fun encode(records: List<TripRecord>): String = Json.write(records.map { it.payload() })
}
