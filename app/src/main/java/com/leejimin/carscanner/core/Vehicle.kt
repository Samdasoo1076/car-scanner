package com.leejimin.carscanner.core

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.util.concurrent.CopyOnWriteArrayList

private val CSV_PIDS = listOf(0x0C, 0x0D, 0x04, 0x05, 0x0B, 0x0F, 0x10, 0x11, 0x0E, 0x06, 0x07, 0x2F)

/** 총 주행거리를 다시 묻는 간격. 계기판 조회는 AT 3개를 쓰므로 자주 보내지 않는다. */
private const val ODOMETER_REFRESH_MS = 60_000L

/** 계기판이 계속 답하지 않을 때의 최대 간격(5분). */
private const val ODOMETER_MAX_INTERVAL_MS = 300_000L

/** 연결이 끊긴 직후 업로드 스레드를 기다려 주는 시간. 이 안에 못 끝나면 대기열에 남아 다음에 다시 올린다. */
private const val UPLOAD_GRACE_MS = 3000L

/** 화면이 보일 때 매 사이클 읽는 빠른 센서: RPM과 속도. */
private val FAST_PIDS = listOf(0x0C, 0x0D)

/**
 * The live vehicle: one adapter session, one polling thread, one set of listeners.
 *
 * Views subscribe while they are visible. The poll loop reads RPM and speed every cycle, rotates
 * four slower sensors, and recomputes fuel economy and trip statistics from whatever the ECU
 * actually supports (MAF or Speed-Density).
 */
object Vehicle {

    object Key {
        const val INSTANT_KM_L = 0x7E01
        const val LITERS_PER_100 = 0x7E02
        const val POWER_HP = 0x7E03
        const val VOLTAGE = 0x7E04
        const val FUEL_RATE = 0x7E05
    }

    enum class Phase { IDLE, CONNECTING, READY, ERROR }

    data class Status(
        val phase: Phase = Phase.IDLE,
        val message: String = "연결되지 않음",
        val adapter: String = "",
        val protocol: String = "",
        val voltage: Double? = null,
        val supportedCount: Int = 0,
        val demo: Boolean = false,
        val transportLabel: String = "",
        /** 이번 연결에서 읽은 17자리 VIN. 못 읽으면 빈 값. */
        val vin: String = "",
        /** VIN으로 판별한 차량 표시 이름. 연결 중에는 헤더가 이 값을 우선한다. */
        val detectedVehicle: String = "",
        /** VIN/WMI로 판별한 제조사. 고장 코드 사전·총주행거리 프로브를 가른다. */
        val manufacturer: VinDecoder.Manufacturer = VinDecoder.Manufacturer.UNKNOWN,
        /** 이번 세션에 실제로 적용한 배기량(cc). VIN으로 판별하지 못하면 설정값. */
        val activeDisplacementCc: Int = 0
    )

    data class Sample(
        val timeMs: Long,
        val values: Map<Int, Double>,
        val fuelRateLph: Double?,
        val fuelSource: FuelMath.Source,
        val kilometersPerLiter: Double?,
        val litersPer100Km: Double?,
        val horsepower: Double?,
        val voltage: Double?,
        val monitor: MonitorStatus.Report?
    ) {
        fun value(key: Int): Double? = when (key) {
            Key.INSTANT_KM_L -> kilometersPerLiter
            Key.LITERS_PER_100 -> litersPer100Km
            Key.POWER_HP -> horsepower
            Key.VOLTAGE -> voltage
            Key.FUEL_RATE -> fuelRateLph
            else -> values[key]
        }
    }

    data class RecordingInfo(
        val file: File,
        val rows: Int,
        val seconds: Long,
        val displayPath: String,
        val uri: Uri?
    )

    interface Listener {
        fun onStatus(status: Status) {}
        fun onSample(sample: Sample) {}
    }

    @Volatile var status: Status = Status()
        private set

    @Volatile var session: Elm327Session? = null
        private set

    /**
     * 총 주행거리(km). 표준 `01 A6`가 되면 그 값을, 안 되면 계기판(`7C6` · `22 B0 02`) 값을 쓴다.
     * 모든 화면은 이 값을 PID `0xA6` 자리(주행 거리계)에 실어 보여 준다.
     */
    @Volatile var odometerKm: Int? = null
        private set

    /** 총 주행거리를 어디서 읽었는지. "표준 A6" 또는 "계기판 7C6". */
    @Volatile var odometerSource: String = ""
        private set

    val trip = TripComputer()

    /** 데모 주행의 가상 경로(가락동 → 잠실). 차 없이도 지도 화면을 확인할 수 있게 한다. */
    private val demoRoute = DemoRoute()

    /** 주행 중 배터리·냉각수·경고등. 연결을 시작할 때 비운다. */
    val health = TripHealth()

    @Volatile private var appContext: Context? = null
    @Volatile private var lastQueuedTripStart = -1L
    /** 이 기기(로컬 주행 기록)에 이미 저장한 주행의 시작 시각. 같은 주행을 두 번 남기지 않는다. */
    @Volatile private var lastLocalTripStart = -1L
    /** 이번 연결에서 총 주행거리만 따로 올린 마지막 값(짧은 연결에서 중복 요청 방지). */
    @Volatile private var lastOdometerSyncAtKm = -1

    private val listeners = CopyOnWriteArrayList<Listener>()
    private val main = Handler(Looper.getMainLooper())
    private val latest = LinkedHashMap<Int, Double>()
    private val history = HashMap<Int, ArrayDeque<Float>>()
    private val historyLimit = 240

    @Volatile private var running = false
    @Volatile private var generation = 0
    private var worker: Thread? = null
    /** 직전 연결의 워커 스레드. 새 연결 워커가 종료를 잠깐 기다린다. */
    @Volatile private var previousWorker: Thread? = null
    /** 직전 세션 소켓을 닫은 시각(elapsedRealtime). 모르면 0. */
    @Volatile private var lastSocketReleaseAt = 0L
    /** 마지막으로 닫은 세션. 이미 닫힌 세션을 다시 닫을 때 해제 시각을 덮어쓰지 않으려고 기억한다. */
    @Volatile private var releasedSession: Elm327Session? = null
    private var displacementCc = 998
    /** 이번 연결에서 VIN으로 판별한 배기량(cc). 0이면 설정값([displacementCc])을 쓴다. 세션 한정. */
    @Volatile private var sessionDisplacementCc = 0
    private var pollIntervalMs = 220L
    private var lastSampleAt = 0L

    /** 지금 연비 계산에 실제로 쓰는 배기량(cc). VIN 판별값이 있으면 설정값보다 우선한다. */
    val effectiveDisplacementCc: Int
        get() = if (sessionDisplacementCc > 0) sessionDisplacementCc else displacementCc

    @Volatile private var recorder: CsvRecorder? = null
    @Volatile private var recordingStartedAt = 0L
    private val recordingLock = Any()

    /**
     * 연결 유지 서비스가 떠 있는지. 화면이 없어도 이 값이 true면 폴링을 멈추지 않고
     * 핵심 PID를 계속 읽는다. 켜고 끄는 쪽은 [VehicleKeepAliveService]다.
     */
    @Volatile var keepAlive: Boolean = false
        private set

    fun setKeepAlive(active: Boolean) {
        keepAlive = active
    }

    fun addListener(listener: Listener) {
        listeners.addIfAbsent(listener)
        listener.onStatus(status)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun isReady(): Boolean = status.phase == Phase.READY

    fun config(displacement: Int) {
        displacementCc = displacement.coerceIn(300, 8000)
    }

    fun connect(context: Context, spec: TransportSpec) {
        val appContext = context.applicationContext
        this.appContext = appContext
        stopInternal("연결을 다시 시작합니다")
        // 앞 연결의 주행거리로 새 연결의 주행 기록이 만들어지지 않게 비운다.
        odometerKm = null
        odometerSource = ""
        lastOdometerSyncAtKm = -1
        // 실차 연결 시작: 과거 버전(1.2.4 이하)이 데모 고정값(92,810km)으로 오염시킨 저장값을 비운다.
        // 사용자가 직접 저장했거나 실차 OBD에서 실제로 읽은 적이 있으면 OdometerGuard가 건드리지 않는다.
        if (spec.kind != TransportKind.DEMO) {
            try {
                val prefs = Prefs(appContext)
                val state = prefs.odometerState()
                val cleaned = OdometerGuard.cleanPollutedOnStartup(state, demo = false)
                if (cleaned != state) prefs.applyOdometerState(cleaned)
            } catch (_: Exception) {
            }
        }
        val myGeneration = ++generation
        // 이전 워커·소켓 해제 시각은 새 워커가 connect() 직전에 확인한다. 메인(UI) 스레드는 기다리지 않는다.
        val oldWorker = previousWorker
        val releasedAt = lastSocketReleaseAt
        status = Status(Phase.CONNECTING, "어댑터에 연결하는 중…", demo = spec.kind == TransportKind.DEMO,
            transportLabel = spec.describe())
        dispatchStatus()
        // 출발·도착 지점과 경로: 연결되어 있는 동안에만 저전력으로 위치를 받는다. 데모는 가상 경로를 쓴다.
        if (spec.kind == TransportKind.DEMO) {
            TripLocation.stop()
            demoRoute.reset()
        } else {
            // 속도는 OBD(0x0D) 값을 경로 점에 함께 남긴다.
            TripLocation.start(appContext) { currentSpeedKmh() }
        }
        // 앱을 백그라운드로 보내도(T맵 등) 연결이 끊기지 않도록 포그라운드 서비스를 띄운다.
        if (Prefs(appContext).keepAlive) VehicleKeepAliveService.start(appContext)
        worker = Thread({
            try {
                // ① 이전 워커 스레드가 끝나기를 최대 1.5초 기다리고,
                // ② 직전 소켓 해제 뒤 최소 350ms 쿨다운이 남았으면 그 시간만 기다린다.
                // 그 사이 다른 연결로 교체되면(generation 변경) 즉시 멈춘다. 인터럽트는 아래 catch로 빠진다.
                val ready = ReconnectGate.awaitReady(
                    previousWorker = oldWorker,
                    releasedAt = releasedAt,
                    now = { SystemClock.elapsedRealtime() },
                    isCurrent = { generation == myGeneration }
                )
                if (!ready) return@Thread
                val transport = createTransport(appContext, spec)
                val newSession = Elm327Session(transport, ElmConfig(skipAtz = spec.skipAtz, minGapMs = spec.gapMs.toLong()))
                session = newSession
                newSession.connect()
                if (generation != myGeneration) {
                    newSession.disconnect(); return@Thread
                }
                status = status.copy(
                    message = "ELM327 초기화 중…",
                    adapter = newSession.transportName,
                    demo = spec.kind == TransportKind.DEMO
                )
                dispatchStatus()
                val atzOk = newSession.initialize()
                if (generation != myGeneration) {
                    newSession.disconnect(); return@Thread
                }
                if (!atzOk && newSession.supportedPids.isEmpty()) {
                    fail("어댑터가 응답하지 않습니다. 시동을 켜고 다시 시도해 주세요.")
                    return@Thread
                }
                if (newSession.supportedPids.isEmpty()) {
                    fail("차량에서 OBD-II 응답을 받지 못했습니다. 시동(IGN ON) 상태를 확인해 주세요.")
                    return@Thread
                }
                val monitor = try { newSession.readMonitorStatus() } catch (_: Exception) { null }
                val demo = spec.kind == TransportKind.DEMO
                // VIN은 연결에 성공한 뒤 1회만 시도한다. 못 읽는 구형 차·클론이어도 연결은 그대로 진행한다.
                val vinText = if (demo) {
                    DEMO_VIN
                } else {
                    try { newSession.readVin(VIN_READ_TIMEOUT_MS) } catch (_: Exception) { null } ?: ""
                }
                if (generation != myGeneration) {
                    newSession.disconnect(); return@Thread
                }
                val identity = if (demo) null else VinDecoder.decode(vinText)
                val detectedName = when {
                    demo -> DEMO_VEHICLE_NAME
                    identity != null -> identity.displayName
                    else -> ""
                }
                val detectedManufacturer = when {
                    demo -> VinDecoder.Manufacturer.KIA
                    identity != null -> identity.manufacturer
                    else -> VinDecoder.Manufacturer.UNKNOWN
                }
                val detectedCc = when {
                    demo -> DEMO_DISPLACEMENT_CC
                    identity?.displacementCc != null -> identity.displacementCc
                    else -> 0
                }
                sessionDisplacementCc = detectedCc.coerceIn(0, 8000)
                status = Status(
                    Phase.READY,
                    "연결됨",
                    adapter = if (demo) "ELM327 v1.5 (데모)" else newSession.adapterId,
                    protocol = newSession.protocolName,
                    voltage = newSession.voltage,
                    supportedCount = newSession.supportedPids.size,
                    demo = demo,
                    transportLabel = spec.describe(),
                    vin = vinText,
                    detectedVehicle = detectedName,
                    manufacturer = detectedManufacturer,
                    activeDisplacementCc = effectiveDisplacementCc
                )
                dispatchStatus()
                trip.reset()
                health.reset()
                odometerKm = null
                odometerSource = ""
                lastQueuedTripStart = -1L
                lastSampleAt = SystemClock.elapsedRealtime()
                running = true
                // 지난번 연결이 어댑터를 뽑는 바람에 못 올린 주행·주행거리가 있으면 지금 다시 올린다.
                launchPendingUpload(appContext)
                pollLoop(newSession, myGeneration, monitor)
            } catch (e: InterruptedException) {
                // 연결이 해제·교체됐다. fail()을 부르지 않고 조용히 끝낸다.
                Thread.currentThread().interrupt()
            } catch (e: Exception) {
                if (generation == myGeneration) fail(describeFailure(e))
            }
        }, "car-scanner-poll").also { it.isDaemon = true; it.start() }
    }

    private fun describeFailure(e: Exception): String {
        val text = e.message ?: e.javaClass.simpleName
        return when {
            text.contains("BLUETOOTH", true) || text.contains("permission", true) ->
                "블루투스 권한이 없습니다. 앱 설정에서 '주변 기기' 권한을 허용해 주세요."
            text.contains("socket", true) || text.contains("Broken pipe", true) ->
                "어댑터와의 연결이 끊어졌습니다. 시동을 켜고 ELM327을 다시 꽂아 주세요."
            else -> "연결 실패: $text"
        }
    }

    private fun fail(message: String) {
        running = false
        // 데모 세션의 가짜 총 주행거리(92,810km)는 연결이 끊긴 뒤에도 화면·저장에 남지 않게 버린다.
        if (status.demo) {
            odometerKm = null
            odometerSource = ""
        }
        releaseSession(session)
        // 어댑터를 뽑아 통신이 끊긴 경우다. 포그라운드 서비스가 내려가면 백그라운드 네트워크가
        // 제한될 수 있으므로, 주행 저장과 업로드 스레드 시작을 서비스 종료보다 먼저 한다.
        saveLocalTrip()
        val upload = queueFinishedTrip()
        waitForUpload(upload)
        // 어댑터 탈거: 위치 리스너도 바로 해제한다(배터리).
        TripLocation.stop()
        appContext?.let { VehicleKeepAliveService.stop(it) }
        status = status.copy(phase = Phase.ERROR, message = message)
        dispatchStatus()
    }

    fun disconnect() {
        stopInternal("연결 해제")
    }

    private fun stopInternal(message: String) {
        running = false
        sessionDisplacementCc = 0
        generation++
        val oldWorker = worker
        worker = null
        oldWorker?.interrupt()
        stopRecordingInternal()
        val oldSession = session
        session = null
        releaseSession(oldSession)
        // 새 연결 워커가 이전 워커의 종료를 기다릴 수 있게 남긴다.
        previousWorker = oldWorker
        latest.clear()
        synchronized(history) { history.clear() }
        // 서비스가 내려가기 전에 주행을 대기열에 넣고 업로드를 시작한다.
        saveLocalTrip()
        val upload = queueFinishedTrip()
        waitForUpload(upload)
        TripLocation.stop()
        appContext?.let { VehicleKeepAliveService.stop(it) }
        // 데모 세션의 가짜 총 주행거리(92,810km)는 연결을 닫은 뒤에도 남기지 않는다.
        if (status.demo) {
            odometerKm = null
            odometerSource = ""
        }
        status = Status(Phase.IDLE, message)
        dispatchStatus()
    }

    /**
     * 세션을 닫고 소켓을 실제로 해제한 시각을 남긴다. 새 연결 워커는 이 시각에서 최소 쿨다운이
     * 지날 때까지 기다린 뒤 connect()를 부른다. 이미 닫아 둔 같은 세션을 다시 닫을 때는 시각을 덮어쓰지 않는다.
     */
    private fun releaseSession(target: Elm327Session?) {
        if (target == null) return
        val alreadyReleased = target === releasedSession
        try { target.disconnect() } catch (_: Exception) {}
        if (!alreadyReleased) {
            releasedSession = target
            lastSocketReleaseAt = SystemClock.elapsedRealtime()
        }
    }

    /** 업로드 스레드가 짧은 시간 안에 끝나기를 기다린다. 화면(메인) 스레드에서는 기다리지 않는다. */
    private fun waitForUpload(thread: Thread?) {
        if (thread == null) return
        try {
            if (Looper.myLooper() == Looper.getMainLooper()) return
            thread.join(UPLOAD_GRACE_MS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    /**
     * 주행을 이 기기의 주행 기록(출발지 → 도착지 + 속도별 경로)에 남긴다. 가계부 연결 여부와 상관없이
     * 남기고, 데모 주행은 가상 경로로 남기되 서버에는 올리지 않는다([queueFinishedTrip]이 건너뛴다).
     * 위치·경로는 호출 직전까지 살아 있어야 한다.
     */
    private fun saveLocalTrip() {
        val context = appContext ?: return
        if (trip.distanceKm < TripOdometerSync.MIN_TRIP_KM) return
        if (trip.startedAtMs == lastLocalTripStart) return
        lastLocalTripStart = trip.startedAtMs
        val demo = status.demo
        val points = if (demo) demoRoute.points() else TripLocation.points()
        val record = TripRecord(
            startedAtMs = trip.startedAtMs,
            endedAtMs = trip.endedAtMs,
            distanceKm = trip.distanceKm,
            // 데모의 총 주행거리(92,810km)는 가짜 값이라 기록에 넣지 않는다.
            odometerKm = if (demo) null else odometerKm,
            avgFuelKmL = trip.averageKilometersPerLiter,
            startPlace = if (demo) DemoRoute.START_PLACE else TripLocation.startPlace(),
            endPlace = if (demo) DemoRoute.END_PLACE else TripLocation.endPlace(),
            maxSpeedKmh = trip.maxSpeedKmh.takeIf { it > 0.0 },
            avgSpeedKmh = trip.averageSpeedKmh,
            demo = demo
        )
        runCatching { TripStore(context).add(record, points) }
    }

    /**
     * 연결이 끝난 주행을 로컬 대기열에 넣는다. 토큰·차량이 준비돼 있으면 바로 전송을 시도한다.
     * 자동 업로드를 꺼 두었거나 아직 연결하지 않았다면 대기열에도 넣지 않는다.
     * 주행 거리가 짧아 주행 기록을 안 남길 때도, 이번 연결에서 읽은 총 주행거리가 있으면
     * 가계부 차량의 총 주행거리만 갱신한다.
     * @return 바로 시작한 업로드 스레드(없으면 null)
     */
    private fun queueFinishedTrip(): Thread? {
        val context = appContext ?: return null
        val prefs = Prefs(context)
        if (!prefs.autoUpload) return null
        // 데모 주행은 실제 가계부에 쌓지 않는다(사용자가 직접 저장할 때만 보낸다).
        if (status.demo) return null
        if (trip.distanceKm >= TripOdometerSync.MIN_TRIP_KM) {
            if (trip.startedAtMs == lastQueuedTripStart) return null
            lastQueuedTripStart = trip.startedAtMs
            return enqueueTrip(context, prefs, snapshot(context))
        }
        return syncOdometerOnly(context, prefs)
    }

    /**
     * 주행 기록을 남기지 않는 짧은 연결에서도 OBD로 읽은 총 주행거리를 가계부에 반영한다.
     * 서버에 아직 반영되지 않은(더 크거나 올린 적 없는) 값일 때만 백그라운드로 올린다.
     */
    private fun syncOdometerOnly(context: Context, prefs: Prefs): Thread? {
        val km = odometerKm ?: return null
        if (!TripOdometerSync.shouldUpload(
                odometerKm = km,
                syncedKm = prefs.odometerSynced,
                autoUpload = prefs.autoUpload,
                linked = prefs.moneyToken.isNotBlank(),
                vehicleId = prefs.carVehicleId,
                demo = status.demo
            )
        ) return null
        if (km <= lastOdometerSyncAtKm) return null
        lastOdometerSyncAtKm = km
        // OBD 실측 자동 반영이므로 manual = false (오염된 데모값만 작아도 교체).
        val thread = Thread({ runCatching { CarSync.saveOdometer(context, km, manual = false) } }, "car-scanner-odometer")
        thread.isDaemon = true
        thread.start()
        return thread
    }

    private fun snapshot(context: Context): TripSnapshot {
        val prefs = Prefs(context)
        val demo = status.demo
        // 데모의 총 주행거리(92,810km)는 가짜 값이라 시작값·실측값 모두 스냅샷에 싣지 않는다.
        // 오염된 저장값(92,810)도 시작값으로 쓰지 않는다(OdometerGuard가 걸러 낸다).
        val odo = OdometerGuard.snapshotOdometer(demo, prefs.odometerState(), odometerKm)
        return TripSnapshots.build(
            startedAtMs = trip.startedAtMs,
            endedAtMs = trip.endedAtMs,
            distanceKm = trip.distanceKm,
            drivingSeconds = trip.elapsedSeconds.toInt(),
            maxSpeedKmh = trip.maxSpeedKmh,
            fuelLiters = trip.fuelLiters,
            odometerStartKm = odo.startKm,
            // 이번 주행 중 OBD로 실측한 총 주행거리가 있으면 그 값을 우선 쓴다.
            measuredOdometerKm = odo.measuredKm,
            health = health.snapshot(),
            source = if (demo) "demo" else "obd"
        )
    }

    private fun enqueueTrip(context: Context, prefs: Prefs, snapshot: TripSnapshot): Thread? {
        val queued = CarSync.queue(context).add(snapshot.clientId, Json.write(snapshot.payload()), System.currentTimeMillis())
        // 데모 스냅샷의 총 주행거리는 저장 기준값에 반영하지 않는다(과거 92,810 오염 경로).
        // 실차면 실측값이 오염값보다 작아도 교체하고, 더 작은 이상값은 무시한다.
        val current = prefs.odometerState()
        val next = OdometerGuard.applyTripSnapshot(current, snapshot.odometerKm, demo = status.demo)
        if (next != current) prefs.applyOdometerState(next)
        if (!queued) return null
        if (prefs.moneyToken.isBlank() || prefs.carVehicleId <= 0) return null
        val thread = Thread({ runCatching { CarSync.uploadPending(context) } }, "car-scanner-upload")
        thread.isDaemon = true
        thread.start()
        return thread
    }

    /** 대기열에 남은 주행과 서버에 아직 반영 안 된 총 주행거리를 백그라운드에서 올린다. */
    private fun launchPendingUpload(context: Context) {
        val prefs = Prefs(context)
        if (prefs.moneyToken.isBlank() || prefs.carVehicleId <= 0) return
        Thread({
            runCatching {
                if (CarSync.queue(context).size() > 0) CarSync.uploadPending(context)
                CarSync.syncOdometerIfBehind(context)
            }
        }, "car-scanner-upload").apply { isDaemon = true; start() }
    }

    /**
     * 지금까지의 주행을 사용자가 직접 저장한다(자동 업로드가 꺼져 있어도 한 번 보낸다).
     * 보낼 내용이 없으면 null, 대기열에 넣었으면 그 기록을 돌려준다.
     */
    fun saveTripNow(context: Context): TripSnapshot? {
        if (trip.distanceKm < 0.05) return null
        val prefs = Prefs(context)
        val snapshot = snapshot(context)
        lastQueuedTripStart = trip.startedAtMs
        enqueueTrip(context, prefs, snapshot)
        return snapshot
    }

    private fun pollLoop(elm: Elm327Session, myGeneration: Int, initialMonitor: MonitorStatus.Report?) {
        val supported = elm.supportedPids
        val rotate = listOf(0x04, 0x05, 0x11, 0x0B, 0x0F, 0x10, 0x0E, 0x06, 0x07, 0x2F, 0x5E, 0x14, 0x1F, 0x46, 0x5C, 0x3C)
            .filter { it in supported }
        var rotateIndex = 0
        var cycle = 0
        var monitor = initialMonitor
        var lastOdometerAt = 0L
        var odoInterval = ODOMETER_REFRESH_MS
        var lastVoltageAt = 0L
        var lastAnswerAt = SystemClock.elapsedRealtime()
        lastSampleAt = SystemClock.elapsedRealtime()

        while (running && generation == myGeneration) {
            // 화면도 녹화도 없을 때: 연결 유지 서비스가 떠 있으면 핵심 PID만 계속 읽고,
            // 아니면 어댑터를 재워 배터리를 아낀다(예전 동작).
            val mode = KeepAlive.mode(listeners.isNotEmpty(), recorder != null, keepAlive)
            if (mode == KeepAlive.Mode.IDLE) {
                try { Thread.sleep(KeepAlive.IDLE_SLEEP_MS) } catch (_: InterruptedException) { return }
                lastSampleAt = SystemClock.elapsedRealtime()
                continue
            }
            // 백그라운드 연결 유지: RPM·속도·냉각수(+연비 입력)만 읽어 알림과 주행 기록을 이어 간다.
            val ticking = mode == KeepAlive.Mode.KEEP_ALIVE
            val cycleStart = SystemClock.elapsedRealtime()
            try {
                val readings = LinkedHashMap<Int, Double>()
                for (pid in if (ticking) KeepAlive.backgroundPids(supported) else FAST_PIDS) {
                    if (pid !in supported) continue
                    elm.readPid(pid)?.let { readings[pid] = it }
                }
                if (!ticking) {
                    var added = 0
                    var guard = 0
                    while (added < 4 && guard < rotate.size && rotate.isNotEmpty()) {
                        val pid = rotate[rotateIndex % rotate.size]
                        rotateIndex++
                        guard++
                        val value = elm.readPid(pid) ?: continue
                        readings[pid] = value
                        added++
                    }
                }
                if (readings.isNotEmpty()) lastAnswerAt = SystemClock.elapsedRealtime()
                // 시동을 끄고 내린 뒤 어댑터가 침묵하면 알림만 남지 않게 주행을 저장하고 정리한다.
                if (ticking && KeepAlive.isStale(lastAnswerAt, SystemClock.elapsedRealtime())) {
                    fail("어댑터가 응답하지 않아 주행을 저장하고 연결을 정리했습니다.")
                    return
                }
                // 총 주행거리는 1분에 한 번만 묻고(실패하면 간격을 늘림), 값은 latest에 남아 계속 보인다.
                val odoClock = SystemClock.elapsedRealtime()
                if (odoClock - lastOdometerAt >= odoInterval) {
                    lastOdometerAt = odoClock
                    val attempt = refreshOdometer(elm, supported)
                    odoInterval = if (attempt.fresh) ODOMETER_REFRESH_MS
                    else (odoInterval * 2).coerceAtMost(ODOMETER_MAX_INTERVAL_MS)
                    attempt.value?.let { readings[0xA6] = it }
                }
                val voltageClock = SystemClock.elapsedRealtime()
                val voltageDue = if (ticking) voltageClock - lastVoltageAt >= KeepAlive.BACKGROUND_VOLTAGE_MS
                else cycle % 25 == 0
                if (voltageDue) {
                    lastVoltageAt = voltageClock
                    elm.readVoltage()?.let {
                        status = status.copy(voltage = it)
                        dispatchStatus()
                    }
                }
                if (!ticking && cycle > 0 && cycle % 150 == 0) {
                    monitor = try { elm.readMonitorStatus() } catch (_: Exception) { monitor }
                }
                val now = SystemClock.elapsedRealtime()
                val sample = buildSample(readings, now, monitor)
                val dt = ((now - lastSampleAt) / 1000.0).coerceIn(0.0, 5.0)
                lastSampleAt = now
                trip.onSample(sample.values[0x0D], sample.values[0x0C], sample.fuelRateLph, dt)
                // 데모는 GPS 대신 가상 경로(가락동 → 잠실)를 같은 속도로 움직인다.
                if (status.demo) demoRoute.onSample(sample.values[0x0D], dt, System.currentTimeMillis())
                health.onSample(sample.voltage, sample.values[0x05], sample.monitor)
                synchronized(recordingLock) { recorder?.append(sample) }
                dispatchSample(sample)
            } catch (e: InterruptedException) {
                return
            } catch (e: Exception) {
                if (generation == myGeneration) {
                    fail("통신 오류로 연결이 끊어졌습니다: ${e.message}")
                }
                return
            }
            cycle++
            val elapsed = SystemClock.elapsedRealtime() - cycleStart
            val wait = KeepAlive.intervalMs(mode, pollIntervalMs) - elapsed
            if (wait > 0) {
                try { Thread.sleep(wait) } catch (_: InterruptedException) { return }
            }
        }
    }

    /** 한 번의 총 주행거리 조회 결과. fresh 가 false 면 새로 읽지 못해 마지막 값을 돌려준 것이다. */
    private data class OdometerAttempt(val value: Double?, val fresh: Boolean)

    /**
     * 총 주행거리 갱신. 표준 `01 A6`가 응답하면 그대로 쓰고, 없으면 현대/기아 계기판(`7C6`)에
     * `22 B0 02`를 묻는다. 둘 다 안 되면 마지막으로 확인한 값을 그대로 둔다.
     * 실패해도 예외를 던지지 않으므로 센서 폴링은 계속 돈다.
     */
    private fun refreshOdometer(elm: Elm327Session, supported: Set<Int>): OdometerAttempt {
        if (0xA6 in supported) {
            val standard = try { elm.readPid(0xA6) } catch (_: Exception) { null }
            if (standard != null && standard >= 0.0) {
                publishOdometer(standard.toInt(), "표준 A6")
                return OdometerAttempt(standard, fresh = true)
            }
        }
        // 7C6·7E0 프로브는 현대/기아/제네시스 전용이다. 타 제조사(VIN 판별)는 표준 01 A6만 쓴다.
        val cluster = try { ClusterOdometer.read(elm, status.manufacturer) } catch (_: Exception) { null }
        if (cluster != null) {
            publishOdometer(cluster.km, cluster.source)
            return OdometerAttempt(cluster.km.toDouble(), fresh = true)
        }
        return OdometerAttempt(odometerKm?.toDouble(), fresh = false)
    }

    private fun publishOdometer(km: Int, source: String) {
        odometerKm = km
        odometerSource = source
        // 데모 주행거리는 실제 기록(차계부)에 남기지 않는다.
        if (status.demo) return
        val context = appContext ?: return
        try {
            val prefs = Prefs(context)
            val current = prefs.odometerState()
            // 기존 값이 데모 고정값(92,810) 오염이면 실측값이 더 작아도 즉시 교체한다.
            val next = OdometerGuard.applyMeasured(current, km, demo = false)
            if (next != current) prefs.applyOdometerState(next)
        } catch (_: Exception) {
        }
    }

    /** RAW 터미널·화면에서 총 주행거리를 바로 한 번 읽어 본다. 폴링과 같은 명령 잠금을 쓴다. */
    fun readOdometerNow(): Int? {
        val elm = session ?: return odometerKm
        val attempt = try { refreshOdometer(elm, elm.supportedPids) } catch (_: Exception) { null }
        return attempt?.value?.toInt() ?: odometerKm
    }

    private fun buildSample(readings: Map<Int, Double>, now: Long, monitor: MonitorStatus.Report?): Sample {
        synchronized(latest) { latest.putAll(readings) }
        val snapshot: Map<Int, Double> = synchronized(latest) { LinkedHashMap(latest) }
        val maf = snapshot[0x10]
        // MAF가 있는 차는 MAF가 우선이고, Speed-Density 폴백일 때만 이번 세션 배기량을 쓴다.
        val rate = FuelMath.fuelRate(maf, snapshot[0x0B], snapshot[0x0C], snapshot[0x0F], effectiveDisplacementCc.toDouble())
        val speed = snapshot[0x0D]
        val sample = Sample(
            timeMs = now,
            values = snapshot,
            fuelRateLph = rate?.litersPerHour,
            fuelSource = rate?.source ?: FuelMath.Source.NONE,
            kilometersPerLiter = FuelMath.kilometersPerLiter(speed, rate?.litersPerHour),
            litersPer100Km = FuelMath.litersPer100Km(speed, rate?.litersPerHour),
            horsepower = FuelMath.horsepower(rate?.litersPerHour),
            voltage = snapshot[0x42] ?: status.voltage,
            monitor = monitor
        )
        synchronized(history) {
            for ((pid, value) in readings) pushLocked(pid, value.toFloat())
            sample.kilometersPerLiter?.let { pushLocked(Key.INSTANT_KM_L, it.toFloat()) }
            sample.litersPer100Km?.let { pushLocked(Key.LITERS_PER_100, it.toFloat()) }
            sample.horsepower?.let { pushLocked(Key.POWER_HP, it.toFloat()) }
            sample.fuelRateLph?.let { pushLocked(Key.FUEL_RATE, it.toFloat()) }
            sample.voltage?.let { pushLocked(Key.VOLTAGE, it.toFloat()) }
        }
        return sample
    }

    private fun pushLocked(key: Int, value: Float) {
        val deque = history.getOrPut(key) { ArrayDeque<Float>() }
        deque.addLast(value)
        while (deque.size > historyLimit) deque.removeFirst()
    }

    fun history(key: Int): List<Float> = synchronized(history) {
        history[key]?.toList() ?: emptyList()
    }

    /** 센서 목록 화면이 보여 줄 값. 폴링이 마지막으로 읽은 값이다. */
    fun latestValue(pid: Int): Double? = synchronized(latest) { latest[pid] }

    /** 지금의 OBD 속도(km/h). 경로 점의 색을 정하는 값이다. */
    fun currentSpeedKmh(): Double? = latestValue(0x0D)

    private fun dispatchStatus() {
        val snapshot = status
        main.post { for (listener in listeners) listener.onStatus(snapshot) }
    }

    private fun dispatchSample(sample: Sample) {
        main.post { for (listener in listeners) listener.onSample(sample) }
    }

    fun resetTrip() {
        trip.reset()
    }

    // ------------------------------------------------------------------ CSV recording

    fun startRecording(context: Context): Boolean {
        synchronized(recordingLock) {
            if (recorder != null) return false
            val base = context.getExternalFilesDir(null) ?: context.filesDir
            val dir = File(base, "recordings")
            dir.mkdirs()
            val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.KOREA).format(java.util.Date())
            val file = File(dir, "car-scanner-$stamp.csv")
            recorder = CsvRecorder(file)
            recordingStartedAt = System.currentTimeMillis()
            return true
        }
    }

    fun isRecording(): Boolean = recorder != null

    fun recordingRows(): Int = recorder?.rows ?: 0

    fun recordingSeconds(): Long =
        if (recorder == null) 0 else (System.currentTimeMillis() - recordingStartedAt) / 1000

    fun stopRecording(context: Context): RecordingInfo? {
        val active: CsvRecorder
        val seconds: Long
        synchronized(recordingLock) {
            active = recorder ?: return null
            seconds = (System.currentTimeMillis() - recordingStartedAt) / 1000
            recorder = null
            active.close()
        }
        val file = active.file
        val rows = active.rows
        val uri = exportToDownloads(context, file)
        val display = if (uri != null) "Downloads/CarScanner/${file.name}" else file.absolutePath
        return RecordingInfo(file, rows, seconds, display, uri)
    }

    private fun stopRecordingInternal() {
        synchronized(recordingLock) {
            recorder?.close()
            recorder = null
        }
    }

    private fun exportToDownloads(context: Context, file: File): Uri? {
        if (Build.VERSION.SDK_INT < 29) return null
        return try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/csv")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/CarScanner")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            context.contentResolver.openOutputStream(uri)?.use { output ->
                file.inputStream().use { input -> input.copyTo(output) }
            }
            uri
        } catch (_: Exception) {
            null
        }
    }

    /** 데모 모드의 차량 표시: 2016 기아 더 뉴 모닝(TA) 1.0 시뮬레이터. */
    const val DEMO_VEHICLE_NAME = "기아 더 뉴 모닝 (TA) 1.0"
    const val DEMO_VIN = "KNAB2511BGT123456"
    const val DEMO_DISPLACEMENT_CC = 998

    /** VIN 조회 1회에 기다리는 시간. 응답 없는 차에서 연결 시작이 오래 걸리지 않게 짧게 둔다. */
    private const val VIN_READ_TIMEOUT_MS = 2500L

    private class CsvRecorder(val file: File) {
        private val writer: BufferedWriter = BufferedWriter(FileWriter(file, false))
        var rows: Int = 0
            private set

        init {
            val header = ArrayList<String>()
            header.add("시각(ms)")
            for (pid in CSV_PIDS) header.add(PidRegistry.name(pid) + "(" + PidRegistry.unit(pid) + ")")
            header.add("순간연비(km/L)")
            header.add("연비(L/100km)")
            header.add("추정출력(HP)")
            header.add("배터리(V)")
            header.add("연료소모(L/h)")
            writer.write(header.joinToString(","))
            writer.newLine()
        }

        fun append(sample: Sample) {
            try {
                val row = ArrayList<String>(CSV_PIDS.size + 6)
                row.add(sample.timeMs.toString())
                for (pid in CSV_PIDS) row.add(sample.values[pid]?.let { "%.2f".format(it) } ?: "")
                row.add(sample.kilometersPerLiter?.let { "%.2f".format(it) } ?: "")
                row.add(sample.litersPer100Km?.let { "%.2f".format(it) } ?: "")
                row.add(sample.horsepower?.let { "%.1f".format(it) } ?: "")
                row.add(sample.voltage?.let { "%.2f".format(it) } ?: "")
                row.add(sample.fuelRateLph?.let { "%.2f".format(it) } ?: "")
                writer.write(row.joinToString(","))
                writer.newLine()
                rows++
                if (rows % 20 == 0) writer.flush()
            } catch (_: Exception) {
            }
        }

        fun close() {
            try { writer.flush(); writer.close() } catch (_: Exception) {}
        }
    }

}
