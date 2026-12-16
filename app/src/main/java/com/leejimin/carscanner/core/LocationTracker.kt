package com.leejimin.carscanner.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 위치 수집 주기와 지오코딩 빈도. Android 없이 시험할 수 있게 따로 둔다.
 *
 * 경로를 그리려면 10초·50m로는 성기므로 **5초·30m** 간격으로 받는다. 받은 좌표를 모두 점으로
 * 남기지는 않고(정차 중 중복 방지) [TripRoute]가 15m 이상 움직인 것만 고른다.
 *
 * 역지오코딩은 250m 이상 움직였거나 45초가 지났을 때만 다시 한다(같은 자리에서 지명을 반복 조회하지 않는다).
 */
object LocationPolicy {

    /** 경로 점을 받는 간격. [TripRoute.SAMPLE_INTERVAL_MS]와 같은 5초. */
    const val UPDATE_INTERVAL_MS = 5_000L
    const val UPDATE_DISTANCE_M = 30f
    const val GEOCODE_MIN_MOVE_M = 250.0
    const val GEOCODE_MIN_INTERVAL_MS = 45_000L

    private const val EARTH_RADIUS_M = 6_371_000.0

    /** 두 좌표 사이 거리(m). 하버사인. */
    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_M * atan2(sqrt(a), sqrt(1 - a))
    }

    /** 지금 좌표로 지명을 다시 조회할지. 처음 받은 좌표면 항상 조회한다. */
    fun shouldGeocode(
        lastLat: Double?,
        lastLon: Double?,
        lastAtMs: Long,
        lat: Double,
        lon: Double,
        nowMs: Long
    ): Boolean {
        if (lastLat == null || lastLon == null) return true
        if (nowMs - lastAtMs >= GEOCODE_MIN_INTERVAL_MS) return true
        return distanceMeters(lastLat, lastLon, lat, lon) >= GEOCODE_MIN_MOVE_M
    }
}

/**
 * 주행 중 출발·도착 지점.
 *
 * `Vehicle`이 연결되어 있는 동안에만 저전력 주기로 위치를 받고, 연결이 끊기면(어댑터 탈거 포함)
 * 즉시 리스너를 해제한다. 지하주차장처럼 연결 직후 위성이 안 잡히면 주행 중 처음 들어온 유효
 * 좌표가 출발 지점이 된다. Google Play Services 없이 순정 `LocationManager`와 `Geocoder`만 쓴다.
 */
object TripLocation {

    @Volatile private var tracker: Tracker? = null
    @Volatile private var lastStartPlace: String? = null
    @Volatile private var lastEndPlace: String? = null

    /**
     * 위치 권한이 있으면 수집을 시작한다. 권한이 없으면 아무것도 하지 않고 false.
     * @param speedProvider 그 시점의 OBD 속도(km/h). GPS가 속도를 안 주거나 어긋날 때 이 값을 쓴다.
     */
    fun start(context: Context, speedProvider: (() -> Double?)? = null): Boolean {
        stop()
        lastStartPlace = null
        lastEndPlace = null
        val app = context.applicationContext
        if (!hasPermission(app)) return false
        val manager = app.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        val created = Tracker(app, manager, speedProvider)
        if (!created.start()) return false
        tracker = created
        return true
    }

    fun stop() {
        tracker?.let {
            lastStartPlace = it.startPlace
            lastEndPlace = it.endPlace
            it.stop()
        }
        tracker = null
    }

    fun isActive(): Boolean = tracker != null

    /** 이번 연결에서 처음 잡힌 지점. 아직 없으면 null(지명을 못 받아 좌표로 대신할 수 있다). */
    fun startPlace(): String? = tracker?.startPlace ?: lastStartPlace

    /** 마지막으로 잡힌 지점. */
    fun endPlace(): String? = tracker?.endPlace ?: lastEndPlace

    /**
     * 이번 연결에서 모은 경로 점. 주행을 마감하면서 부르므로, 마지막으로 받은 좌표가 아직 점이
     * 아니면 도착 지점으로 덧붙여 준다. 위치 권한이 없었으면 빈 목록.
     */
    fun points(): List<TripPoint> = tracker?.path() ?: emptyList()

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private class Tracker(
        private val app: Context,
        private val manager: LocationManager,
        private val speedProvider: (() -> Double?)?
    ) : LocationListener {

        /** 위치 콜백이 모으는 경로 점(5초·30m로 받고 15m 이상 움직인 것만 남긴다). */
        private val recorder = TripPathRecorder()

        fun path(): List<TripPoint> = recorder.snapshotWithLast()

        @Volatile var startPlace: String? = null
            private set
        @Volatile var endPlace: String? = null
            private set

        @Volatile private var firstLat: Double? = null
        @Volatile private var firstLon: Double? = null
        @Volatile private var lastLat: Double? = null
        @Volatile private var lastLon: Double? = null
        @Volatile private var geocodedLat: Double? = null
        @Volatile private var geocodedLon: Double? = null
        @Volatile private var geocodedAt = 0L
        @Volatile private var geocoding = false

        private val geocoder: Geocoder? by lazy {
            runCatching { if (Geocoder.isPresent()) Geocoder(app, Locale.KOREAN) else null }.getOrNull()
        }

        fun start(): Boolean {
            val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .filter { provider -> runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false) }
            if (providers.isEmpty()) return false
            var requested = false
            for (provider in providers) {
                val ok = runCatching {
                    manager.requestLocationUpdates(
                        provider,
                        LocationPolicy.UPDATE_INTERVAL_MS,
                        LocationPolicy.UPDATE_DISTANCE_M,
                        this,
                        Looper.getMainLooper()
                    )
                    true
                }.getOrDefault(false)
                requested = requested || ok
            }
            return requested
        }

        fun stop() {
            runCatching { manager.removeUpdates(this) }
            // 마지막 좌표는 받았지만 지명 조회가 끝나지 않았으면 좌표 요약으로 채운다.
            val lat = lastLat
            val lon = lastLon
            if (lat != null && lon != null) {
                if (startPlace == null) startPlace = PlaceName.coordinate(lat, lon)
                if (endPlace == null) endPlace = PlaceName.coordinate(lat, lon)
            }
        }

        @Suppress("DEPRECATION")
        override fun onLocationChanged(location: Location) {
            val lat = location.latitude
            val lon = location.longitude
            if (lat == 0.0 && lon == 0.0) return
            if (location.hasAccuracy() && location.accuracy > 200f) return
            val now = System.currentTimeMillis()
            lastLat = lat
            lastLon = lon
            // 경로 점: 속도는 OBD(0x0D)를 먼저 쓰고, 아직 없으면 GPS 속도를 쓴다.
            val obd = runCatching { speedProvider?.invoke() }.getOrNull()
            val speedKmh = obd ?: if (location.hasSpeed()) location.speed * 3.6 else 0.0
            recorder.offer(lat, lon, speedKmh, now)
            val first = firstLat == null
            if (first) {
                firstLat = lat
                firstLon = lon
                // 지명 조회가 끝나기 전에도 출발 지점을 비워 두지 않는다.
                if (startPlace == null) startPlace = PlaceName.coordinate(lat, lon)
            }
            if (!LocationPolicy.shouldGeocode(geocodedLat, geocodedLon, geocodedAt, lat, lon, now)) return
            geocodedLat = lat
            geocodedLon = lon
            geocodedAt = now
            resolve(lat, lon, first)
        }

        /** 지오코딩은 블로킹이므로 배경 스레드에서 하고, 결과만 반영한다. */
        private fun resolve(lat: Double, lon: Double, first: Boolean) {
            if (geocoding) return
            val coder = geocoder ?: return
            geocoding = true
            Thread({
                val place = lookup(coder, lat, lon)
                if (place != null) {
                    val current = if (first) startPlace else endPlace
                    val worth = current == null || current == PlaceName.coordinate(lat, lon) || first
                    if (first && (worth || startPlace == null)) startPlace = place
                    endPlace = place
                }
                geocoding = false
            }, "car-scanner-geocode").apply { isDaemon = true }.start()
        }

        @Suppress("DEPRECATION")
        private fun lookup(coder: Geocoder, lat: Double, lon: Double): String? {
            val addresses = runCatching { coder.getFromLocation(lat, lon, 1) }.getOrNull()
            val address = addresses?.firstOrNull() ?: return null
            val name = PlaceName.fromList(
                listOf(
                    address.subLocality,
                    address.subAdminArea,
                    address.locality,
                    address.thoroughfare,
                    address.featureName,
                    runCatching { address.getAddressLine(0) }.getOrNull()
                )
            )
            return name
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

        override fun onProviderEnabled(provider: String) {}

        override fun onProviderDisabled(provider: String) {}
    }
}
