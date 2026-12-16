package com.leejimin.carscanner.core

/**
 * 주행 경로로 남길 좌표를 고르는 규칙. Android 없이 시험할 수 있게 따로 둔다.
 *
 * 위치 갱신 자체는 5초·30m 간격으로 받고([LocationPolicy]), 그중 **15m 이상 움직인 좌표만** 점으로
 * 남긴다. 신호 대기처럼 같은 자리에 서 있으면 5초마다 같은 좌표가 들어오는데, 그걸 다 쌓으면
 * 경로가 한 점에 뭉치고 속도 색도 의미가 없어지기 때문이다.
 */
object TripRoute {

    /** 점을 남기는 최소 간격(시간). */
    const val SAMPLE_INTERVAL_MS = 5_000L

    /** 이만큼 움직였으면 시간과 상관없이 점을 남긴다. */
    const val SAMPLE_DISTANCE_M = 30.0

    /** 이보다 덜 움직였으면 같은 자리로 보고 남기지 않는다(첫·마지막 점은 예외). */
    const val MIN_MOVE_M = 15.0

    /** 데모 주행은 짧아서 지도가 성겨 보이지 않게 2초 간격으로 남긴다. */
    const val DEMO_INTERVAL_MS = 2_000L

    /** 한 주행이 아무리 길어도 메모리에 들고 있는 점 수 상한(5초 간격이면 약 27시간). */
    const val MAX_POINTS = 20_000

    /**
     * 이번 좌표를 경로 점으로 남길지.
     * @param last 마지막으로 **남긴** 점(없으면 첫 좌표다)
     */
    fun shouldRecord(
        last: TripPoint?,
        lat: Double,
        lon: Double,
        tsMs: Long,
        intervalMs: Long = SAMPLE_INTERVAL_MS,
        distanceM: Double = SAMPLE_DISTANCE_M,
        minMoveM: Double = MIN_MOVE_M
    ): Boolean {
        if (last == null) return true
        val moved = LocationPolicy.distanceMeters(last.lat, last.lon, lat, lon)
        // 같은 자리(정차·신호 대기): 시간이 지나도 쌓지 않는다.
        if (moved < minMoveM) return false
        if (moved >= distanceM) return true
        return tsMs - last.tsMs >= intervalMs
    }
}

/**
 * 한 주행 동안 모은 경로 점. 위치 콜백(메인 스레드)과 주행 마감(폴링 스레드·화면 스레드)이
 * 같이 건드리므로 모든 접근을 잠근다.
 */
class TripPathRecorder(
    private val intervalMs: Long = TripRoute.SAMPLE_INTERVAL_MS,
    private val distanceM: Double = TripRoute.SAMPLE_DISTANCE_M,
    private val minMoveM: Double = TripRoute.MIN_MOVE_M,
    private val maxPoints: Int = TripRoute.MAX_POINTS
) {

    private val points = ArrayList<TripPoint>()
    private var seq = 0
    private var lastLat: Double? = null
    private var lastLon: Double? = null
    private var lastSpeed = 0.0
    private var lastTs = 0L

    @Synchronized
    fun clear() {
        points.clear()
        seq = 0
        lastLat = null
        lastLon = null
        lastSpeed = 0.0
        lastTs = 0L
    }

    /** 좌표 하나를 받는다. 규칙에 맞을 때만 점으로 남기고, 남겼으면 그 점을 돌려준다. */
    @Synchronized
    fun offer(lat: Double, lon: Double, speedKmh: Double, tsMs: Long): TripPoint? {
        val speed = if (speedKmh.isFinite()) speedKmh.coerceAtLeast(0.0) else 0.0
        lastLat = lat
        lastLon = lon
        lastSpeed = speed
        lastTs = tsMs
        if (!TripRoute.shouldRecord(points.lastOrNull(), lat, lon, tsMs, intervalMs, distanceM, minMoveM)) {
            return null
        }
        val point = TripPoint(seq++, lat, lon, speed, tsMs)
        points.add(point)
        while (points.size > maxPoints) points.removeAt(0)
        return point
    }

    /** 지금까지 남긴 점. */
    @Synchronized
    fun snapshot(): List<TripPoint> = ArrayList(points)

    /**
     * 지도에 넘길 점 목록. 마지막으로 받은 좌표가 아직 점으로 남지 않았으면 도착 지점으로 덧붙인다
     * (주행을 마감할 때 경로가 출발~도착까지 이어지게).
     */
    @Synchronized
    fun snapshotWithLast(): List<TripPoint> {
        val result = ArrayList(points)
        val lat = lastLat ?: return result
        val lon = lastLon ?: return result
        val tail = result.lastOrNull()
        if (tail != null && LocationPolicy.distanceMeters(tail.lat, tail.lon, lat, lon) < 1.0) return result
        if (tail == null) return result
        result.add(TripPoint(seq++, lat, lon, lastSpeed, if (lastTs > 0) lastTs else tail.tsMs))
        return result
    }
}

/**
 * 데모 주행용 가상 경로: 송파구 가락동 → 잠실역 (약 2.4km).
 *
 * 차와 어댑터가 없어도 지도 화면을 그대로 확인할 수 있게, 데모 모드에서 실제 도로를 따라가는 것처럼
 * 좌표를 만든다. 속도는 데모 엔진이 주는 값(공회전 → 60 → 100 → 제동)을 그대로 쓴다.
 * 데모 기록은 가계부(서버)에 올리지 않는다.
 */
class DemoRoute {

    private val recorder = TripPathRecorder(TripRoute.DEMO_INTERVAL_MS)

    /** 경로를 따라간 누적 거리(km). */
    private var travelledKm = 0.0

    @Synchronized
    fun reset(nowMs: Long = System.currentTimeMillis()) {
        travelledKm = 0.0
        recorder.clear()
        val start = at(0.0)
        recorder.offer(start.first, start.second, 0.0, nowMs)
    }

    /** 폴링 한 주기마다 부른다. 데모 속도로 이동한 거리만큼 경로 위를 움직인다. */
    @Synchronized
    fun onSample(speedKmh: Double?, dtSeconds: Double, nowMs: Long): TripPoint? {
        val speed = (speedKmh ?: 0.0).coerceAtLeast(0.0)
        travelledKm += speed * dtSeconds.coerceIn(0.0, 10.0) / 3600.0
        val position = at(travelledKm)
        return recorder.offer(position.first, position.second, speed, nowMs)
    }

    @Synchronized
    fun points(): List<TripPoint> = recorder.snapshotWithLast()

    companion object {

        const val START_PLACE = "송파구 가락동"
        const val END_PLACE = "잠실역"

        /** 가락시장 → 송파대로 → 올림픽로 → 잠실역. (위도, 경도) */
        val PATH: List<Pair<Double, Double>> = listOf(
            37.49300 to 127.11800,
            37.49760 to 127.11610,
            37.50040 to 127.11350,
            37.50420 to 127.11120,
            37.50680 to 127.10750,
            37.50940 to 127.10410,
            37.51120 to 127.10190,
            37.51330 to 127.10030
        )

        /** 경로 전체 길이(km). */
        val lengthKm: Double by lazy {
            var total = 0.0
            for (index in 1 until PATH.size) {
                total += LocationPolicy.distanceMeters(
                    PATH[index - 1].first, PATH[index - 1].second,
                    PATH[index].first, PATH[index].second
                )
            }
            total / 1000.0
        }

        /**
         * 경로 위 [distanceKm] 지점의 좌표. 경로 끝을 넘어가면 처음으로 돌아온다
         * (데모 주행 루프가 반복돼도 지도가 끊기지 않게).
         */
        fun at(distanceKm: Double): Pair<Double, Double> {
            if (PATH.isEmpty()) return 0.0 to 0.0
            if (PATH.size == 1 || lengthKm <= 0.0) return PATH[0]
            var remaining = distanceKm % lengthKm
            if (remaining < 0) remaining += lengthKm
            for (index in 1 until PATH.size) {
                val from = PATH[index - 1]
                val to = PATH[index]
                val segment = LocationPolicy.distanceMeters(from.first, from.second, to.first, to.second) / 1000.0
                if (remaining <= segment && segment > 0.0) {
                    val ratio = remaining / segment
                    return (from.first + (to.first - from.first) * ratio) to
                        (from.second + (to.second - from.second) * ratio)
                }
                remaining -= segment
            }
            return PATH.last()
        }
    }
}
