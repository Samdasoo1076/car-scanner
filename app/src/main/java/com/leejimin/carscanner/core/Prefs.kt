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

    fun odometer(): Int? = odometerBase.takeIf { it >= 0 }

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
