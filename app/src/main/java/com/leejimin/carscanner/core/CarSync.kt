package com.leejimin.carscanner.core

import android.content.Context
import java.security.SecureRandom

/**
 * 가계부(money.leejimin.kr) 차계부와 주고받는 일.
 *
 * 화면 스레드에서 부르지 않는다. 연결 정보는 Prefs 에만 두고, 보내지 못한 주행은 SyncQueue 에
 * 쌓아 두었다가 다음 기회에 다시 보낸다.
 */
object CarSync {

    data class UploadResult(val sent: Int, val pending: Int, val error: String?)
    data class Pairing(val code: String, val url: String)

    fun queue(context: Context): SyncQueue = SyncQueue(PrefsQueueStorage(context))

    private fun api(prefs: Prefs): CarApi =
        CarApi(prefs.moneyServer, prefs.moneyToken.ifBlank { prefs.moneySecret })

    fun isLinked(context: Context): Boolean = Prefs(context).moneyToken.isNotBlank()

    fun accountLabel(context: Context): String? = Prefs(context).moneyAccount.ifBlank { null }

    // ------------------------------------------------------------------ 주행 기록 전송

    /** 대기열의 주행을 차례로 보낸다. 서버가 내용을 거부한 기록은 계속 쌓이지 않게 지운다. */
    fun uploadPending(context: Context): UploadResult {
        val prefs = Prefs(context)
        val queue = queue(context)
        if (prefs.moneyToken.isBlank()) return UploadResult(0, queue.size(), "가계부 연결이 필요합니다")
        val vehicleId = prefs.carVehicleId
        if (vehicleId <= 0) return UploadResult(0, queue.size(), "차량을 먼저 선택해 주세요")
        val client = api(prefs)
        var sent = 0
        var error: String? = null
        for (entry in queue.entries()) {
            val trip = runCatching { Json.parseObject(entry.payload) }.getOrNull()
            if (trip == null) {
                queue.remove(entry.clientId)
                continue
            }
            try {
                client.post("tools_car_sync", mapOf("vehicleId" to vehicleId, "trips" to listOf(trip)), write = true)
                queue.remove(entry.clientId)
                // tools_car_sync 는 서버에서 car_odometer_set 으로 총 주행거리도 갱신한다.
                // 서버에 반영된 마지막 총 주행거리를 기억해 두 번 올리지 않게 한다.
                // 데모 주행의 가짜 주행거리(92,810)는 반영값으로 기록하지 않는다.
                if (Values.bool(trip, "demo") != true && Values.string(trip, "source") != "demo") {
                    val current = prefs.odometerState()
                    val next = OdometerGuard.applyUploaded(current, Values.int(trip, "odometerKm"))
                    if (next != current) prefs.applyOdometerState(next)
                }
                sent++
            } catch (e: CarApiFailure) {
                error = e.message
                if (e.status in 400..499 && e.status != 401 && e.status != 403 && e.status != 429) {
                    // 형식이 잘못된 기록은 몇 번을 보내도 같다.
                    queue.remove(entry.clientId)
                } else {
                    queue.fail(entry.clientId, e.message ?: "전송 실패")
                    break
                }
            } catch (e: Exception) {
                error = e.message ?: "전송 실패"
                queue.fail(entry.clientId, error)
                break
            }
        }
        queue.entries().lastOrNull()?.lastError?.let { if (error == null) error = it }
        return UploadResult(sent, queue.size(), error)
    }

    // ------------------------------------------------------------------ 차계부 조회·입력

    fun vehicles(context: Context): List<CarVehicle> {
        val prefs = Prefs(context)
        requireLinked(prefs)
        val response = api(prefs).post("tools_vehicle_list")
        return Values.objects(response, "items").mapNotNull { CarVehicle.from(it) }
    }

    fun createVehicle(context: Context, name: String, plate: String): CarVehicle {
        val prefs = Prefs(context)
        requireLinked(prefs)
        val response = api(prefs).post(
            "tools_vehicle_save",
            mapOf("id" to 0, "name" to name.trim(), "plate" to plate.trim(), "memo" to ""),
            write = true
        )
        val id = Values.long(response, "id") ?: throw IllegalStateException("차량을 등록하지 못했습니다.")
        prefs.carVehicleId = id
        prefs.carVehicleName = name.trim()
        // 헤더 왼쪽 위 차량 이름도 가계부에서 고른 차량 이름으로 맞춘다.
        prefs.vehicleName = name.trim()
        return CarVehicle(id, name.trim(), plate.trim())
    }

    fun dashboard(context: Context, month: String? = null): CarDashboard {
        val prefs = Prefs(context)
        requireLinked(prefs)
        var vehicleId = prefs.carVehicleId
        if (vehicleId <= 0) {
            vehicleId = vehicles(context).firstOrNull()?.id
                ?: throw IllegalStateException("가계부에 등록된 차량이 없습니다. 차량을 먼저 등록해 주세요.")
            prefs.carVehicleId = vehicleId
        }
        val input = LinkedHashMap<String, Any?>()
        input["vehicleId"] = vehicleId
        if (month != null) input["month"] = month
        val dashboard = CarBookParser.parse(api(prefs).post("tools_car_dashboard", input))
        dashboard.odometer?.let { serverKm ->
            // 서버가 가진 값도 과거 데모 업로드로 92,810이 박혔을 수 있어 OdometerGuard를 거친다.
            val current = prefs.odometerState()
            val next = OdometerGuard.applyServerReported(current, serverKm)
            if (next != current) prefs.applyOdometerState(next)
        }
        prefs.carVehicleName = dashboard.vehicle.name
        return dashboard
    }

    fun selectVehicle(context: Context, vehicle: CarVehicle) {
        val prefs = Prefs(context)
        prefs.carVehicleId = vehicle.id
        prefs.carVehicleName = vehicle.name
        // 가계부 차량을 고르면 홈 헤더의 차량 이름도 같이 바꾼다(화면 갱신은 호출부에서 refreshHeader).
        prefs.vehicleName = vehicle.name
    }

    /**
     * 총 주행거리를 가계부에 저장한다.
     *
     * @param manual 사용자가 차계부(`CarBookPage`)에서 직접 입력해 저장한 값이면 true(기존 값보다 작아도 덮어쓴다).
     *   OBD 실측값 자동 반영이면 false — 기존 값이 데모 고정값(92,810)으로 오염됐을 때만 작은 값도 교체한다.
     */
    fun saveOdometer(context: Context, km: Int, manual: Boolean = true): Int {
        val prefs = Prefs(context)
        requireLinked(prefs)
        val response = api(prefs).post(
            "tools_car_odometer_save",
            mapOf("vehicleId" to vehicleId(prefs), "odometerKm" to km),
            write = true
        )
        val odometer = Values.int(response, "odometer") ?: km
        val current = prefs.odometerState()
        val next = OdometerGuard.afterSave(current, odometer, manual = manual)
        if (next != current) prefs.applyOdometerState(next)
        return odometer
    }

    /**
     * 어댑터를 뽑는 바람에 바로 올리지 못한 총 주행거리(로컬에 저장된 마지막 실측값)가
     * 서버 반영값보다 크거나 아직 올린 적 없으면 가계부에 올린다. 실패해도 예외를 던지지 않는다.
     * 앱을 다시 열거나 다음 연결 때 [uploadPending]과 함께 불러 누락을 줄인다.
     */
    fun syncOdometerIfBehind(context: Context): Boolean {
        val prefs = Prefs(context)
        // 오염된 데모 고정값(92,810)은 올릴 기준값으로 쓰지 않는다.
        val km = OdometerGuard.trustedBase(prefs.odometerState()) ?: return false
        if (!TripOdometerSync.shouldUpload(
                odometerKm = km,
                syncedKm = prefs.odometerSynced,
                autoUpload = prefs.autoUpload,
                linked = prefs.moneyToken.isNotBlank(),
                vehicleId = prefs.carVehicleId,
                demo = false
            )
        ) return false
        return runCatching {
            saveOdometer(context, km, manual = false)
            true
        }.getOrDefault(false)
    }

    fun recordReplacement(context: Context, item: MaintenanceItem, date: String, odometerKm: Int?): MaintenanceItem {
        val prefs = Prefs(context)
        requireLinked(prefs)
        val input = LinkedHashMap<String, Any?>()
        input["vehicleId"] = vehicleId(prefs)
        input["item"] = item.item
        input["intervalKm"] = item.intervalKm
        input["intervalMonths"] = item.intervalMonths
        input["revision"] = item.revision
        input["replacedOn"] = date
        input["replacedKm"] = odometerKm ?: OdometerGuard.trustedBase(prefs.odometerState())
        val response = api(prefs).post("tools_car_maintenance_save", input, write = true)
        return CarBookParser.maintenanceItem(Values.map(response["item"]))
    }

    fun saveMaintenanceInterval(context: Context, item: MaintenanceItem, intervalKm: Int?, intervalMonths: Int?): MaintenanceItem {
        val prefs = Prefs(context)
        requireLinked(prefs)
        val input = LinkedHashMap<String, Any?>()
        input["vehicleId"] = vehicleId(prefs)
        input["item"] = item.item
        input["name"] = item.name
        input["intervalKm"] = intervalKm
        input["intervalMonths"] = intervalMonths
        input["active"] = item.active
        input["revision"] = item.revision
        val response = api(prefs).post("tools_car_maintenance_save", input, write = true)
        return CarBookParser.maintenanceItem(Values.map(response["item"]))
    }

    fun addFuel(context: Context, date: String, amount: String, liters: String, odometerKm: Int?, note: String) {
        val prefs = Prefs(context)
        requireLinked(prefs)
        val input = LinkedHashMap<String, Any?>()
        input["id"] = 0
        input["vehicleId"] = vehicleId(prefs)
        input["kind"] = "fuel"
        input["date"] = date
        input["amount"] = amount
        input["odometer"] = odometerKm
        input["liters"] = liters.ifBlank { null }
        input["note"] = note
        api(prefs).post("tools_vehicle_log_save", input, write = true)
        if (odometerKm != null && odometerKm > prefs.odometerBase) {
            prefs.odometerBase = odometerKm
            // 사용자가 직접 입력한 주행거리이므로 앱 시작 정리 대상에서 빠지게 표시한다.
            prefs.odometerUserSaved = true
        }
    }

    fun saveAutoLink(context: Context, autoLink: Boolean, revision: String) {
        val prefs = Prefs(context)
        requireLinked(prefs)
        val input = LinkedHashMap<String, Any?>()
        input["autoLink"] = autoLink
        input["revision"] = revision
        api(prefs).post("tools_car_settings_save", input, write = true)
    }

    // ------------------------------------------------------------------ 가계부 연결

    fun beginPairing(context: Context): Pairing {
        val prefs = Prefs(context)
        if (!prefs.moneySecret.matches(Regex("[a-f0-9]{64}"))) prefs.moneySecret = randomHex()
        val response = api(prefs).post("begin", mapOf("secret" to prefs.moneySecret))
        val code = Values.string(response, "code") ?: throw IllegalStateException("연결 코드를 받지 못했습니다.")
        val url = Values.string(response, "url") ?: "${ServerAddress.normalize(prefs.moneyServer)}/mobile/connect.php?code=$code"
        return Pairing(code, url)
    }

    /** "pending" 또는 "linked". 승인되면 비밀값이 그대로 토큰이 된다. */
    fun pollPairing(context: Context): String {
        val prefs = Prefs(context)
        if (prefs.moneySecret.isBlank()) return "none"
        val response = api(prefs).post("poll")
        if (Values.string(response, "status") == "linked") {
            prefs.moneyToken = prefs.moneySecret
            val account = Values.map(response["account"])
            prefs.moneyAccount = listOfNotNull(
                Values.string(account, "name"),
                Values.string(account, "email")?.let { "<$it>" }
            ).joinToString(" ")
            return "linked"
        }
        return "pending"
    }

    fun unlink(context: Context) {
        val prefs = Prefs(context)
        runCatching { if (prefs.moneyToken.isNotBlank()) api(prefs).post("unlink") }
        prefs.moneyToken = ""
        prefs.moneyAccount = ""
        prefs.moneySecret = ""
    }

    private fun vehicleId(prefs: Prefs): Long {
        if (prefs.carVehicleId <= 0) throw IllegalStateException("차량을 먼저 선택해 주세요")
        return prefs.carVehicleId
    }

    private fun requireLinked(prefs: Prefs) {
        if (prefs.moneyToken.isBlank()) throw IllegalStateException("가계부 연결이 필요합니다")
    }

    private fun randomHex(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
