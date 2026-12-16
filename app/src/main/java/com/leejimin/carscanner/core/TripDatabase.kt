package com.leejimin.carscanner.core

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * 지도에 찍는 한 점. 그때의 OBD 속도(km/h)와 시각을 함께 남겨 구간별 색을 나눈다.
 * `seq`는 한 주행 안에서 0부터 늘어나는 순서다.
 */
data class TripPoint(
    val seq: Int,
    val lat: Double,
    val lon: Double,
    val speedKmh: Double,
    val tsMs: Long
)

/**
 * 로컬 주행 DB(`car-scanner.db`)의 스키마.
 *
 * Android 없이 시험할 수 있게 SQL 문장과 컬럼 이름을 따로 모았다. `trips`는 시작 시각이 키(UNIQUE)라
 * 같은 주행을 두 번 넣어도 한 건만 남고, `trip_points`는 시작 시각으로 묶어 순서대로 읽는다.
 * 개수 제한은 없다(1.2.0의 SharedPreferences 60건 제한을 없앴다).
 */
object TripSchema {

    const val DATABASE = "car-scanner.db"
    const val VERSION = 1

    const val TRIPS = "trips"
    const val POINTS = "trip_points"

    // trips
    const val COL_ID = "id"
    const val COL_CLIENT_ID = "client_id"
    const val COL_STARTED = "started_at_ms"
    const val COL_ENDED = "ended_at_ms"
    const val COL_DISTANCE = "distance_km"
    const val COL_ODOMETER = "odometer_km"
    const val COL_AVG_FUEL = "avg_fuel_km_l"
    const val COL_MAX_SPEED = "max_speed_kmh"
    const val COL_AVG_SPEED = "avg_speed_kmh"
    const val COL_START_PLACE = "start_place"
    const val COL_END_PLACE = "end_place"
    const val COL_DEMO = "demo"
    const val COL_ROUTE_SYNCED = "route_synced"

    // trip_points
    const val COL_POINT_ID = "id"
    const val COL_POINT_TRIP = "trip_started_at_ms"
    const val COL_SEQ = "seq"
    const val COL_LAT = "lat"
    const val COL_LON = "lon"
    const val COL_SPEED = "speed_kmh"
    const val COL_TS = "ts_ms"

    const val CREATE_TRIPS = "CREATE TABLE " + TRIPS + " (" +
        COL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +
        COL_CLIENT_ID + " TEXT, " +
        COL_STARTED + " INTEGER NOT NULL UNIQUE, " +
        COL_ENDED + " INTEGER NOT NULL, " +
        COL_DISTANCE + " REAL NOT NULL DEFAULT 0, " +
        COL_ODOMETER + " INTEGER, " +
        COL_AVG_FUEL + " REAL, " +
        COL_MAX_SPEED + " REAL, " +
        COL_AVG_SPEED + " REAL, " +
        COL_START_PLACE + " TEXT, " +
        COL_END_PLACE + " TEXT, " +
        COL_DEMO + " INTEGER NOT NULL DEFAULT 0, " +
        COL_ROUTE_SYNCED + " INTEGER NOT NULL DEFAULT 0)"

    const val CREATE_POINTS = "CREATE TABLE " + POINTS + " (" +
        COL_POINT_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +
        COL_POINT_TRIP + " INTEGER NOT NULL, " +
        COL_SEQ + " INTEGER NOT NULL, " +
        COL_LAT + " REAL NOT NULL, " +
        COL_LON + " REAL NOT NULL, " +
        COL_SPEED + " REAL NOT NULL DEFAULT 0, " +
        COL_TS + " INTEGER NOT NULL)"

    const val CREATE_POINTS_INDEX =
        "CREATE INDEX idx_trip_points_trip ON " + POINTS + " (" + COL_POINT_TRIP + ")"

    /** 서버(가계부)·외부 DB와 `client_id`로 바로 맞춰 볼 수 있게 둔 색인. */
    const val CREATE_TRIPS_CLIENT_INDEX =
        "CREATE INDEX idx_trips_client ON " + TRIPS + " (" + COL_CLIENT_ID + ")"

    /**
     * `trips` 한 행. `client_id`가 비어 있으면 시작 시각으로 만든 고정 UUID를 넣는다
     * (같은 주행을 다시 저장해도 서버에서 같은 건으로 맞출 수 있게).
     */
    fun tripValues(record: TripRecord): ContentValues = ContentValues().apply {
        put(COL_CLIENT_ID, record.clientId ?: TripIds.forTrip(record.startedAtMs))
        put(COL_STARTED, record.startedAtMs)
        put(COL_ENDED, record.endedAtMs)
        put(COL_DISTANCE, record.distanceKm)
        if (record.odometerKm != null) put(COL_ODOMETER, record.odometerKm) else putNull(COL_ODOMETER)
        if (record.avgFuelKmL != null) put(COL_AVG_FUEL, record.avgFuelKmL) else putNull(COL_AVG_FUEL)
        if (record.maxSpeedKmh != null) put(COL_MAX_SPEED, record.maxSpeedKmh) else putNull(COL_MAX_SPEED)
        if (record.avgSpeedKmh != null) put(COL_AVG_SPEED, record.avgSpeedKmh) else putNull(COL_AVG_SPEED)
        if (record.startPlace != null) put(COL_START_PLACE, record.startPlace) else putNull(COL_START_PLACE)
        if (record.endPlace != null) put(COL_END_PLACE, record.endPlace) else putNull(COL_END_PLACE)
        put(COL_DEMO, if (record.demo) 1 else 0)
        put(COL_ROUTE_SYNCED, if (record.routeSynced) 1 else 0)
    }

    /** `trip_points` 한 행. */
    fun pointValues(tripStartedAtMs: Long, point: TripPoint): ContentValues = ContentValues().apply {
        put(COL_POINT_TRIP, tripStartedAtMs)
        put(COL_SEQ, point.seq)
        put(COL_LAT, point.lat)
        put(COL_LON, point.lon)
        put(COL_SPEED, point.speedKmh)
        put(COL_TS, point.tsMs)
    }
}

/** 이 기기의 주행 기록을 담는 SQLite 파일. */
class TripDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, TripSchema.DATABASE, null, TripSchema.VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(TripSchema.CREATE_TRIPS)
        db.execSQL(TripSchema.CREATE_POINTS)
        db.execSQL(TripSchema.CREATE_POINTS_INDEX)
        db.execSQL(TripSchema.CREATE_TRIPS_CLIENT_INDEX)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // 1.2.0에서 만든 파일은 없다. 앞으로 스키마를 바꾸면 여기서 마이그레이션한다.
        if (oldVersion < 1) onCreate(db)
    }
}

/**
 * 이 기기의 주행 기록(경로 포함) 저장소. 1.2.0의 `SharedPreferences` 60건 제한을 없애고
 * `car-scanner.db`에 개수 제한 없이 보관한다.
 *
 * 처음 열 때 `car-scanner-trips` SharedPreferences에 남아 있던 기록을 한 번만 옮겨 온다.
 * 옮긴 뒤에도 옛 JSON은 지우지 않는다(사고로 지웠을 때 되살릴 여지를 남긴다).
 */
class TripStore(context: Context) {

    private val app = context.applicationContext

    /** 주행 기록. 최신이 앞. */
    fun all(): List<TripRecord> {
        val records = ArrayList<TripRecord>()
        db.query(
            TripSchema.TRIPS, null, null, null, null, null,
            TripSchema.COL_STARTED + " DESC"
        ).use { cursor ->
            while (cursor.moveToNext()) records.add(readTrip(cursor))
        }
        return records
    }

    fun count(): Int = db.rawQuery("SELECT COUNT(*) FROM " + TripSchema.TRIPS, null).use { cursor ->
        if (cursor.moveToFirst()) cursor.getInt(0) else 0
    }

    /**
     * 주행 한 건을 경로 점과 함께 저장한다. 같은 시작 시각이 이미 있으면 새 값으로 바꾼다
     * (앱이 주행을 두 번 마감해도 한 건만 남는다).
     */
    fun add(record: TripRecord, points: List<TripPoint> = emptyList()) {
        val database = db
        database.beginTransaction()
        try {
            database.delete(
                TripSchema.TRIPS, TripSchema.COL_STARTED + " = ?",
                arrayOf(record.startedAtMs.toString())
            )
            database.delete(
                TripSchema.POINTS, TripSchema.COL_POINT_TRIP + " = ?",
                arrayOf(record.startedAtMs.toString())
            )
            database.insertOrThrow(TripSchema.TRIPS, null, TripSchema.tripValues(record))
            for (point in points) {
                database.insert(TripSchema.POINTS, null, TripSchema.pointValues(record.startedAtMs, point))
            }
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
    }

    /** 한 주행의 경로 점. `seq` 순서. */
    fun points(tripStartedAtMs: Long): List<TripPoint> {
        val points = ArrayList<TripPoint>()
        db.query(
            TripSchema.POINTS, null,
            TripSchema.COL_POINT_TRIP + " = ?", arrayOf(tripStartedAtMs.toString()),
            null, null, TripSchema.COL_SEQ + " ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                points.add(
                    TripPoint(
                        seq = cursor.getInt(cursor.getColumnIndexOrThrow(TripSchema.COL_SEQ)),
                        lat = cursor.getDouble(cursor.getColumnIndexOrThrow(TripSchema.COL_LAT)),
                        lon = cursor.getDouble(cursor.getColumnIndexOrThrow(TripSchema.COL_LON)),
                        speedKmh = cursor.getDouble(cursor.getColumnIndexOrThrow(TripSchema.COL_SPEED)),
                        tsMs = cursor.getLong(cursor.getColumnIndexOrThrow(TripSchema.COL_TS))
                    )
                )
            }
        }
        return points
    }

    fun pointCount(tripStartedAtMs: Long): Int =
        db.rawQuery(
            "SELECT COUNT(*) FROM " + TripSchema.POINTS + " WHERE " + TripSchema.COL_POINT_TRIP + " = ?",
            arrayOf(tripStartedAtMs.toString())
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) else 0 }

    /** 주행 한 건을 경로 점까지 지운다. */
    fun delete(tripStartedAtMs: Long) {
        val database = db
        database.beginTransaction()
        try {
            database.delete(
                TripSchema.TRIPS, TripSchema.COL_STARTED + " = ?",
                arrayOf(tripStartedAtMs.toString())
            )
            database.delete(
                TripSchema.POINTS, TripSchema.COL_POINT_TRIP + " = ?",
                arrayOf(tripStartedAtMs.toString())
            )
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
    }

    /** 이 기기의 주행 기록을 모두 지운다(가계부 서버 기록은 그대로). */
    fun clear() {
        val database = db
        database.beginTransaction()
        try {
            database.delete(TripSchema.POINTS, null, null)
            database.delete(TripSchema.TRIPS, null, null)
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
    }

    /**
     * 경로를 서버(가계부)·외부 DB로 올린 뒤 표시한다. `trips.route_synced`만 1로 바꾼다.
     * 앱은 아직 서버로 경로를 올리지 않으므로(가계부 스펙은 주행 요약만 받는다) 지금은 0으로 남는다.
     */
    fun markRouteSynced(tripStartedAtMs: Long, synced: Boolean = true) {
        val values = ContentValues().apply {
            put(TripSchema.COL_ROUTE_SYNCED, if (synced) 1 else 0)
        }
        db.update(
            TripSchema.TRIPS, values,
            TripSchema.COL_STARTED + " = ?", arrayOf(tripStartedAtMs.toString())
        )
    }

    /**
     * 1.2.0까지 `SharedPreferences`에 쌓인 주행 기록을 한 번만 옮겨 온다.
     * @return 옮긴 건수 (이미 옮겼으면 0)
     */
    fun migrateLegacy(): Int {
        val prefs = app.getSharedPreferences(TripMigration.PREFS, Context.MODE_PRIVATE)
        if (!TripMigration.shouldRun(prefs.getBoolean(TripMigration.FLAG, false))) return 0
        val legacy = TripHistoryCodec.decode(prefs.getString(TripMigration.KEY, null))
        var moved = 0
        for (record in legacy) {
            runCatching { add(record) }.onSuccess { moved++ }
        }
        prefs.edit().putBoolean(TripMigration.FLAG, true).apply()
        return moved
    }

    private fun readTrip(cursor: android.database.Cursor): TripRecord = TripRecord(
        startedAtMs = cursor.getLong(cursor.getColumnIndexOrThrow(TripSchema.COL_STARTED)),
        endedAtMs = cursor.getLong(cursor.getColumnIndexOrThrow(TripSchema.COL_ENDED)),
        distanceKm = cursor.getDouble(cursor.getColumnIndexOrThrow(TripSchema.COL_DISTANCE)),
        odometerKm = cursor.getIntOrNull(TripSchema.COL_ODOMETER),
        avgFuelKmL = cursor.getDoubleOrNull(TripSchema.COL_AVG_FUEL),
        startPlace = cursor.getStringOrNull(TripSchema.COL_START_PLACE),
        endPlace = cursor.getStringOrNull(TripSchema.COL_END_PLACE),
        maxSpeedKmh = cursor.getDoubleOrNull(TripSchema.COL_MAX_SPEED),
        avgSpeedKmh = cursor.getDoubleOrNull(TripSchema.COL_AVG_SPEED),
        demo = cursor.getInt(cursor.getColumnIndexOrThrow(TripSchema.COL_DEMO)) != 0,
        clientId = cursor.getStringOrNull(TripSchema.COL_CLIENT_ID),
        routeSynced = cursor.getInt(cursor.getColumnIndexOrThrow(TripSchema.COL_ROUTE_SYNCED)) != 0
    )

    private fun android.database.Cursor.getStringOrNull(column: String): String? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getString(index)
    }

    private fun android.database.Cursor.getDoubleOrNull(column: String): Double? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getDouble(index)
    }

    private fun android.database.Cursor.getIntOrNull(column: String): Int? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getInt(index)
    }

    private fun openDb(): SQLiteDatabase {
        val helper = shared(app)
        // 처음 여는 순간에만 옛 기록을 옮긴다(플래그로 한 번만).
        if (migrated.compareAndSet(false, true)) runCatching { migrateLegacy() }
        return helper.writableDatabase
    }

    private val db: SQLiteDatabase get() = openDb()

    companion object {
        @Volatile private var cached: TripDatabase? = null
        private val migrated = java.util.concurrent.atomic.AtomicBoolean(false)

        /** 앱 전체가 SQLite 연결 하나를 나눠 쓴다. */
        private fun shared(context: Context): TripDatabase {
            cached?.let { return it }
            synchronized(this) {
                cached?.let { return it }
                return TripDatabase(context).also { cached = it }
            }
        }
    }
}

/** 1.2.0 SharedPreferences에서 넘어오는 기록의 위치와 1회 이전 플래그. */
object TripMigration {
    const val PREFS = "car-scanner-trips"
    const val KEY = "records"
    const val FLAG = "migrated_to_sqlite_v1"

    fun shouldRun(migrated: Boolean): Boolean = !migrated
}
