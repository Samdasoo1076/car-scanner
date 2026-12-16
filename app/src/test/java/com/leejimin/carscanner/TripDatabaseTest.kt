package com.leejimin.carscanner

import com.leejimin.carscanner.core.TripMigration
import com.leejimin.carscanner.core.TripSchema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 로컬 주행 DB(`car-scanner.db`)의 스키마 계약.
 *
 * 실제 SQLite 파일은 Android에서만 열리므로(JVM 테스트에는 구현이 없다), 여기서는
 * 1.2.0 SharedPreferences 저장소를 대신할 만큼 필요한 컬럼·제약·색인이 SQL에 들어 있는지를 확인한다.
 */
class TripDatabaseTest {

    /** CREATE TABLE 문에서 컬럼 이름만 뽑는다. */
    private fun columns(sql: String): Set<String> =
        Regex("[,(]\\s*(\\w+)\\s+(?:INTEGER|REAL|TEXT)").findAll(sql).map { it.groupValues[1] }.toSet()

    @Test
    fun `DB 파일 이름과 버전`() {
        assertEquals("car-scanner.db", TripSchema.DATABASE)
        assertEquals(1, TripSchema.VERSION)
    }

    @Test
    fun `trips 테이블에 필요한 컬럼이 모두 있다`() {
        val columns = columns(TripSchema.CREATE_TRIPS)
        for (column in listOf(
            "id", "client_id", "started_at_ms", "ended_at_ms", "distance_km", "odometer_km",
            "avg_fuel_km_l", "max_speed_kmh", "avg_speed_kmh", "start_place", "end_place",
            "demo", "route_synced"
        )) {
            assertTrue("trips에 $column 이 없다: ${TripSchema.CREATE_TRIPS}", column in columns)
        }
    }

    @Test
    fun `같은 주행은 한 번만 남도록 시작 시각이 UNIQUE`() {
        assertTrue(TripSchema.CREATE_TRIPS.contains("started_at_ms INTEGER NOT NULL UNIQUE"))
    }

    @Test
    fun `trip_points 테이블과 시작 시각 인덱스`() {
        val columns = columns(TripSchema.CREATE_POINTS)
        for (column in listOf("id", "trip_started_at_ms", "seq", "lat", "lon", "speed_kmh", "ts_ms")) {
            assertTrue("trip_points에 $column 이 없다: ${TripSchema.CREATE_POINTS}", column in columns)
        }
        assertTrue(TripSchema.CREATE_POINTS_INDEX.contains("idx_trip_points_trip"))
        assertTrue(TripSchema.CREATE_POINTS_INDEX.contains("trip_started_at_ms"))
    }

    @Test
    fun `개수 제한이 없도록 삭제 조건은 SQL에 없다`() {
        // 1.2.0의 60건 제한을 대신하는 트리거나 자동 삭제 문장이 스키마에 없어야 한다.
        assertFalse(TripSchema.CREATE_TRIPS.contains("LIMIT", ignoreCase = true))
        assertFalse(TripSchema.CREATE_TRIPS.contains("DELETE", ignoreCase = true))
    }

    @Test
    fun `서버 동기화용 client_id 와 route_synced`() {
        assertTrue(TripSchema.CREATE_TRIPS.contains("client_id TEXT"))
        assertTrue(TripSchema.CREATE_TRIPS.contains("route_synced INTEGER NOT NULL DEFAULT 0"))
        assertTrue(TripSchema.CREATE_TRIPS_CLIENT_INDEX.contains("idx_trips_client"))
        assertTrue(TripSchema.CREATE_TRIPS_CLIENT_INDEX.contains("client_id"))
    }

    @Test
    fun `trip_points는 시작 시각으로 trips와 이어진다`() {
        // 서버에서도 trips(1) : trip_points(N) 조인이 그대로 되도록 같은 컬럼 이름을 쓴다.
        assertEquals("started_at_ms", TripSchema.COL_STARTED)
        assertEquals("trip_started_at_ms", TripSchema.COL_POINT_TRIP)
    }

    @Test
    fun `옛 기록 이전은 한 번만`() {
        assertTrue(TripMigration.shouldRun(migrated = false))
        assertFalse(TripMigration.shouldRun(migrated = true))
        assertEquals("car-scanner-trips", TripMigration.PREFS)
        assertEquals("records", TripMigration.KEY)
    }
}
