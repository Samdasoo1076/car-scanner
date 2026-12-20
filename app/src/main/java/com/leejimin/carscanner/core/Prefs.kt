package com.leejimin.carscanner.core

import android.content.Context

/** Everything chosen in 연결 설정, persisted between launches. */
class Prefs(context: Context) {

    private val sp = context.getSharedPreferences("car-scanner", Context.MODE_PRIVATE)

    var transport: String
        get() = sp.getString("transport", TransportKind.CLASSIC.name) ?: TransportKind.CLASSIC.name
        set(value) { sp.edit().putString("transport", value).apply() }

    var deviceAddress: String
        get() = sp.getString("device_address", "") ?: ""
        set(value) { sp.edit().putString("device_address", value).apply() }

    var deviceName: String
        get() = sp.getString("device_name", "") ?: ""
        set(value) { sp.edit().putString("device_name", value).apply() }

    var wifiHost: String
        get() = sp.getString("wifi_host", "192.168.0.10") ?: "192.168.0.10"
        set(value) { sp.edit().putString("wifi_host", value).apply() }

    var wifiPort: Int
        get() = sp.getInt("wifi_port", 35000)
        set(value) { sp.edit().putInt("wifi_port", value).apply() }

    var skipAtz: Boolean
        get() = sp.getBoolean("skip_atz", false)
        set(value) { sp.edit().putBoolean("skip_atz", value).apply() }

    var gapMs: Int
        get() = sp.getInt("gap_ms", 30)
        set(value) { sp.edit().putInt("gap_ms", value.coerceIn(0, 500)).apply() }

    var displacementCc: Int
        get() = sp.getInt("displacement_cc", 998)
        set(value) { sp.edit().putInt("displacement_cc", value.coerceIn(300, 8000)).apply() }

    var vehicleName: String
        get() = sp.getString("vehicle_name", "기아 더 뉴 모닝 (TA) 1.0") ?: "기아 더 뉴 모닝 (TA) 1.0"
        set(value) { sp.edit().putString("vehicle_name", value).apply() }

    /** 화면 테마. 기본은 다크. "dark" 또는 "light". */
    var theme: String
        get() = sp.getString("theme", "dark") ?: "dark"
        set(value) { sp.edit().putString("theme", value).apply() }

    var adapterName: String
        get() = sp.getString("adapter_name", "OBD2") ?: "OBD2"
        set(value) { sp.edit().putString("adapter_name", value).apply() }

    var lastProtocol: String
        get() = sp.getString("last_protocol", "") ?: ""
        set(value) { sp.edit().putString("last_protocol", value).apply() }

    // ------------------------------------------------------------ 가계부(차계부) 연동

    var moneyServer: String
        get() = sp.getString("money_server", ServerAddress.DEFAULT) ?: ServerAddress.DEFAULT
        set(value) { sp.edit().putString("money_server", ServerAddress.normalize(value)).apply() }

    /** 연결이 끝난 뒤 쓰는 64자 토큰. 연결 전에는 비어 있다. */
    var moneyToken: String
        get() = sp.getString("money_token", "") ?: ""
        set(value) { sp.edit().putString("money_token", value).apply() }

    /** 연결 코드를 받는 동안 쓰는 비밀값. 승인되면 그대로 토큰이 된다. */
    var moneySecret: String
        get() = sp.getString("money_secret", "") ?: ""
        set(value) { sp.edit().putString("money_secret", value).apply() }

    var moneyAccount: String
        get() = sp.getString("money_account", "") ?: ""
        set(value) { sp.edit().putString("money_account", value).apply() }

    var carVehicleId: Long
        get() = sp.getLong("car_vehicle_id", 0L)
        set(value) { sp.edit().putLong("car_vehicle_id", value).apply() }

    /** 화면에 보여 줄 차량 이름. id만으로는 어느 차인지 알기 어렵다. */
    var carVehicleName: String
        get() = sp.getString("car_vehicle_name", "") ?: ""
        set(value) { sp.edit().putString("car_vehicle_name", value).apply() }

    var autoUpload: Boolean
        get() = sp.getBoolean("car_auto_upload", true)
        set(value) { sp.edit().putBoolean("car_auto_upload", value).apply() }

    /**
     * 연결 유지(포그라운드 서비스 + 상단 알림).
     * 기본값은 켬 — 차에서 T맵을 보는 동안 연결이 끊기는 문제를 막는 기능이다.
     */
    var keepAlive: Boolean
        get() = sp.getBoolean("keep_alive", true)
        set(value) { sp.edit().putBoolean("keep_alive", value).apply() }

    /** 마지막으로 확인한 누적 주행거리. -1이면 아직 모른다. */
    var odometerBase: Int
        get() = sp.getInt("odometer_base", -1)
        set(value) { sp.edit().putInt("odometer_base", value).apply() }

    /** 마지막으로 서버(가계부)에 반영된 누적 주행거리. -1이면 아직 올린 적이 없다. */
    var odometerSynced: Int
        get() = sp.getInt("odometer_synced", -1)
        set(value) { sp.edit().putInt("odometer_synced", value).apply() }

    /** 사용자가 차계부에서 직접 총 주행거리를 저장한 적이 있는지(1.2.5+). */
    var odometerUserSaved: Boolean
        get() = sp.getBoolean("odometer_user_saved", false)
        set(value) { sp.edit().putBoolean("odometer_user_saved", value).apply() }

    /** 실차 OBD에서 읽은 실측값으로 총 주행거리를 갱신한 적이 있는지(1.2.5+, 데모 제외). */
    var odometerObdMeasured: Boolean
        get() = sp.getBoolean("odometer_obd_measured", false)
        set(value) { sp.edit().putBoolean("odometer_obd_measured", value).apply() }

    fun odometer(): Int? = odometerBase.takeIf { it >= 0 }

    /** 총 주행거리 저장 값 한 벌. 저장·표시 판단은 [OdometerGuard]가 한다. */
    fun odometerState(): OdometerGuard.Stored = OdometerGuard.Stored(
        base = odometerBase,
        synced = odometerSynced,
        userSaved = odometerUserSaved,
        obdMeasured = odometerObdMeasured
    )

    /** 바뀐 항목만 SharedPreferences에 쓴다. */
    fun applyOdometerState(state: OdometerGuard.Stored) {
        val editor = sp.edit()
        if (state.base != odometerBase) editor.putInt("odometer_base", state.base)
        if (state.synced != odometerSynced) editor.putInt("odometer_synced", state.synced)
        if (state.userSaved != odometerUserSaved) editor.putBoolean("odometer_user_saved", state.userSaved)
        if (state.obdMeasured != odometerObdMeasured) editor.putBoolean("odometer_obd_measured", state.obdMeasured)
        editor.apply()
    }

    fun bestResult(test: AccelerationTimer.Test): Double? =
        sp.getFloat("best_" + test.name, -1f).takeIf { it > 0 }?.toDouble()

    fun saveBest(test: AccelerationTimer.Test, seconds: Double) {
        val current = bestResult(test)
        if (current == null || seconds < current) {
            sp.edit().putFloat("best_" + test.name, seconds.toFloat()).apply()
        }
    }

    fun spec(): TransportSpec = TransportSpec(
        kind = runCatching { TransportKind.valueOf(transport) }.getOrDefault(TransportKind.CLASSIC),
        address = deviceAddress,
        deviceName = deviceName,
        wifiHost = wifiHost,
        wifiPort = wifiPort,
        skipAtz = skipAtz,
        gapMs = gapMs
    )
}

data class TransportSpec(
    val kind: TransportKind,
    val address: String = "",
    val deviceName: String = "",
    val wifiHost: String = "192.168.0.10",
    val wifiPort: Int = 35000,
    val skipAtz: Boolean = false,
    val gapMs: Int = 30
) {
    fun describe(): String = when (kind) {
        TransportKind.CLASSIC -> "블루투스 · ${deviceName.ifBlank { address.ifBlank { "기기 미선택" } }}"
        TransportKind.BLE -> "BLE · ${deviceName.ifBlank { address.ifBlank { "기기 미선택" } }}"
        TransportKind.WIFI -> "Wi-Fi · $wifiHost:$wifiPort"
        TransportKind.DEMO -> "데모 모드"
    }
}

/**
 * 연결 방식 선택 규칙.
 *
 * 데모는 상단 헤더의 [데모] 필과 같은 세션 한정 모드다. 진단·설정에서 골라도 `prefs.transport`에는
 * 저장하지 않고, 저장 값은 실제 어댑터 통신 방식(CLASSIC/BLE/WIFI)만 가리킨다.
 */
object TransportChoice {

    /** 진단·설정에서 고른 방식을 `prefs.transport`에 저장할 값. 데모는 저장하지 않으므로 null. */
    fun persisted(kind: TransportKind): String? =
        if (kind == TransportKind.DEMO) null else kind.name

    /** `prefs.transport`에 남은 문자열에서 실제 연결 방식을 읽는다. 데모·알 수 없는 값은 CLASSIC으로 본다. */
    fun stored(raw: String?): TransportKind {
        val kind = runCatching { TransportKind.valueOf(raw ?: "") }.getOrNull()
        return if (kind == null || kind == TransportKind.DEMO) TransportKind.CLASSIC else kind
    }

    /**
     * 상단 [연결] 버튼이 시도할 연결 계획.
     * - [recoveredFromDemo]: 예전 버그로 `prefs.transport`에 DEMO가 남아 있어 CLASSIC으로 복구해야 한다.
     * - [needsDevice]: 블루투스(Classic/BLE)인데 페어링 기기를 고르지 않아 설정 탭으로 안내해야 한다.
     */
    data class HeaderPlan(
        val kind: TransportKind,
        val recoveredFromDemo: Boolean,
        val needsDevice: Boolean
    )

    /**
     * 페어링된 기기 이름으로 블루투스 통신 방식을 고른다(양방향).
     * 이름에 "BLE"가 들어 있으면 [TransportKind.BLE], 아니면 일반 SPP인 [TransportKind.CLASSIC]이다.
     * 예전에는 BLE 기기를 누를 때만 BLE로 바꾸고, 일반 SPP 기기(예: "OBD2")를 다시 눌러도
     * CLASSIC으로 되돌리지 않아 저장 방식과 화면 선택이 BLE에 머물렀다.
     */
    fun kindForDeviceName(deviceName: String): TransportKind =
        if (deviceName.contains("BLE", ignoreCase = true)) TransportKind.BLE else TransportKind.CLASSIC

    fun headerConnect(storedTransport: String?, deviceAddress: String): HeaderPlan {
        val raw = runCatching { TransportKind.valueOf(storedTransport ?: "") }.getOrNull()
        val kind = stored(storedTransport)
        val needsDevice = (kind == TransportKind.CLASSIC || kind == TransportKind.BLE) && deviceAddress.isBlank()
        return HeaderPlan(kind, recoveredFromDemo = raw == TransportKind.DEMO, needsDevice = needsDevice)
    }
}

fun createTransport(context: Context, spec: TransportSpec): ObdTransport = when (spec.kind) {
    TransportKind.CLASSIC -> {
        if (spec.address.isBlank()) throw IllegalStateException("연결 설정에서 블루투스 기기를 먼저 선택해 주세요")
        BluetoothClassicTransport(context, spec.address, spec.deviceName)
    }
    TransportKind.BLE -> {
        if (spec.address.isBlank()) throw IllegalStateException("연결 설정에서 BLE 기기를 먼저 선택해 주세요")
        BluetoothLeTransport(context, spec.address, spec.deviceName)
    }
    TransportKind.WIFI -> WifiTcpTransport(spec.wifiHost, spec.wifiPort)
    TransportKind.DEMO -> DemoTransport()
}
