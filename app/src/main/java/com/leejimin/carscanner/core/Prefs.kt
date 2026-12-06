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

    var adapterName: String
        get() = sp.getString("adapter_name", "OBD2") ?: "OBD2"
        set(value) { sp.edit().putString("adapter_name", value).apply() }

    var lastProtocol: String
        get() = sp.getString("last_protocol", "") ?: ""
        set(value) { sp.edit().putString("last_protocol", value).apply() }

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
