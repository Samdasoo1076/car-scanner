package com.leejimin.carscanner.core

import android.content.Context

/**
 * 이 기기에 남기는 주행 한 건. 가계부(서버) 전송 형식과 별개로, 출발·도착 지명까지 함께 보관한다.
 * 서버 `tools_car_sync` JSON 스펙은 건드리지 않는다.
 */
data class TripRecord(
    val startedAtMs: Long,
    val endedAtMs: Long,
    val distanceKm: Double,
    val odometerKm: Int? = null,
    val avgFuelKmL: Double? = null,
    val startPlace: String? = null,
    val endPlace: String? = null
) {
    fun payload(): Map<String, Any?> = linkedMapOf(
        "startedAtMs" to startedAtMs,
        "endedAtMs" to endedAtMs,
        "distanceKm" to round(distanceKm, 2),
        "odometerKm" to odometerKm,
        "avgFuelKmL" to avgFuelKmL?.let { round(it, 2) },
        "startPlace" to startPlace,
        "endPlace" to endPlace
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
                endPlace = Values.string(source, "endPlace")
            )
        }
    }
}

/**
 * 로컬 주행 기록의 JSON 변환. Android 없이 시험할 수 있게 저장소와 분리해 둔다.
 * 최신 기록이 앞에 오고, 같은 시작 시각은 한 번만 남는다.
 */
object TripHistoryCodec {

    const val MAX_RECORDS = 60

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

    /** 새 기록을 맨 앞에 넣고 오래된 것부터 잘라 낸다. 같은 시작 시각은 새 값으로 바꾼다. */
    fun add(existing: List<TripRecord>, record: TripRecord): List<TripRecord> {
        val merged = ArrayList<TripRecord>(existing.size + 1)
        merged.add(record)
        for (item in existing) {
            if (item.startedAtMs == record.startedAtMs) continue
            merged.add(item)
        }
        val sorted = merged.sortedByDescending { it.startedAtMs }
        return if (sorted.size > MAX_RECORDS) sorted.subList(0, MAX_RECORDS).toList() else sorted
    }
}

/** 이 기기에 최근 주행을 남겨 두는 곳(SharedPreferences JSON). */
class TripHistoryStore(context: Context) {

    private val sp = context.applicationContext.getSharedPreferences("car-scanner-trips", Context.MODE_PRIVATE)

    fun all(): List<TripRecord> = TripHistoryCodec.decode(sp.getString(KEY, null))

    fun add(record: TripRecord) {
        val next = TripHistoryCodec.add(all(), record)
        sp.edit().putString(KEY, TripHistoryCodec.encode(next)).apply()
    }

    fun clear() {
        sp.edit().remove(KEY).apply()
    }

    private companion object {
        const val KEY = "records"
    }
}
