package com.leejimin.carscanner.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import com.leejimin.carscanner.core.Prefs
import com.leejimin.carscanner.core.TransportKind
import com.leejimin.carscanner.core.TransportSpec
import com.leejimin.carscanner.core.Vehicle

/** Adapter selection, protocol options and a shortcut into the RAW terminal. */
class SettingsActivity : CarActivity() {

    override val title: String = "연결 설정"
    override val subtitle: String = "어댑터 · 차량 · 터미널"

    private lateinit var prefs: Prefs
    private var kind = TransportKind.CLASSIC
    private lateinit var transportRow: LinearLayout
    private lateinit var deviceBox: LinearLayout
    private lateinit var wifiBox: LinearLayout
    private lateinit var hostField: EditText
    private lateinit var portField: EditText
    private lateinit var gapField: EditText
    private lateinit var displacementField: EditText
    private lateinit var vehicleField: EditText
    private lateinit var atzSwitch: Switch
    private lateinit var diagText: TextView

    override fun onCreateScreen() {
        prefs = Prefs(this)
        kind = runCatching { TransportKind.valueOf(prefs.transport) }.getOrDefault(TransportKind.CLASSIC)

        body.addView(label("연결 방식", 12f, Palette.DIM))
        transportRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6f), 0, dp(6f))
        }
        body.addView(transportRow)
        body.addView(spacer(10f))

        deviceBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(deviceBox)
        body.addView(spacer(6f))

        wifiBox = buildWifiBox()
        body.addView(wifiBox)
        body.addView(spacer(10f))

        body.addView(buildAdvanced())
        body.addView(spacer(12f))

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(actionButton("저장", filled = false) { save(); toast("설정을 저장했습니다") },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        actions.addView(hSpacer(8f))
        actions.addView(actionButton("저장 후 연결", filled = true) { save(); connect() },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        body.addView(actions)
        body.addView(spacer(16f))

        body.addView(buildDiagnostics())
        renderTransport()
        renderDevices()
        updateDiagnostics()
    }

    // ------------------------------------------------------------ transport selection

    private fun renderTransport() {
        if (!::transportRow.isInitialized) return
        transportRow.removeAllViews()
        val options = listOf(
            TransportKind.CLASSIC to "블루투스",
            TransportKind.BLE to "BLE",
            TransportKind.WIFI to "Wi-Fi",
            TransportKind.DEMO to "데모"
        )
        for ((value, name) in options) {
            val chip = chip(name, Palette.ACCENT, active = kind == value) {
                kind = value
                prefs.transport = value.name
                renderTransport()
                renderDevices()
                updateDiagnostics()
            }
            val lp = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
            lp.marginEnd = dp(6f)
            transportRow.addView(chip, lp)
        }
        wifiBox.visibility = if (kind == TransportKind.WIFI) LinearLayout.VISIBLE else LinearLayout.GONE
        deviceBox.visibility = if (kind == TransportKind.CLASSIC || kind == TransportKind.BLE) LinearLayout.VISIBLE else LinearLayout.GONE
    }

    private fun renderDevices() {
        if (!::deviceBox.isInitialized) return
        deviceBox.removeAllViews()
        if (kind != TransportKind.CLASSIC && kind != TransportKind.BLE) return
        val missing = Permissions.missing(this)
        if (missing.isNotEmpty()) {
            val hint = card()
            hint.addView(label("블루투스 권한이 필요합니다", 13f, Palette.TEXT, bold = true))
            hint.addView(label("'주변 기기' 권한을 허용하면 페어링된 ELM327이 목록에 나타납니다.", 11f, Palette.DIM))
            hint.addView(spacer(8f))
            hint.addView(actionButton("권한 허용", filled = false) {
                requestPermissions(missing.toTypedArray(), REQUEST_BT)
            })
            deviceBox.addView(hint)
            return
        }
        val adapter = BluetoothAdapter.getDefaultAdapter()
        val devices = try { adapter?.bondedDevices?.toList().orEmpty() } catch (_: SecurityException) { emptyList() }
        if (devices.isEmpty()) {
            val hint = card()
            hint.addView(label("페어링된 기기가 없습니다", 13f, Palette.TEXT, bold = true))
            hint.addView(label("폰 설정 → 블루투스에서 ELM327을 먼저 페어링한 뒤 새로고침하세요.", 11f, Palette.DIM))
            hint.addView(spacer(8f))
            hint.addView(actionButton("새로고침", filled = false) { renderDevices() })
            deviceBox.addView(hint)
            return
        }
        val titleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        titleRow.addView(label("페어링된 기기", 12f, Palette.DIM), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        titleRow.addView(chip("새로고침", Palette.ACCENT, active = false) { renderDevices() })
        deviceBox.addView(titleRow)
        deviceBox.addView(spacer(4f))
        for (device in devices.sortedBy { it.name ?: "" }) {
            val name = device.name ?: "이름 없음"
            val selected = prefs.deviceAddress == device.address
            val item = card(14f, if (selected) 0xFF15242E.toInt() else Palette.SURFACE,
                if (selected) Palette.ACCENT else Palette.STROKE).apply {
                setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
                isClickable = true
                setOnClickListener {
                    prefs.deviceAddress = device.address
                    prefs.deviceName = name
                    if (name.uppercase().contains("BLE")) {
                        kind = TransportKind.BLE
                        prefs.transport = kind.name
                        renderTransport()
                    }
                    renderDevices()
                }
            }
            item.addView(label(name, 14f, Palette.TEXT, bold = selected))
            item.addView(label(device.address + if (selected) "  ·  선택됨" else "", 11f, if (selected) Palette.ACCENT else Palette.DIM))
            val lp = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            lp.bottomMargin = dp(5f)
            deviceBox.addView(item, lp)
        }
        if (prefs.deviceAddress.isBlank()) {
            deviceBox.addView(label("기기를 눌러 선택하세요", 11f, Palette.ORANGE))
        }
    }

    // ------------------------------------------------------------ wifi + advanced

    private fun buildWifiBox(): LinearLayout {
        val box = card()
        box.addView(label("Wi-Fi 어댑터", 13f, Palette.TEXT, bold = true))
        box.addView(spacer(8f))
        box.addView(label("IP 주소", 11f, Palette.DIM))
        hostField = editText("192.168.0.10", prefs.wifiHost)
        box.addView(hostField)
        box.addView(spacer(8f))
        box.addView(label("포트", 11f, Palette.DIM))
        portField = editText("35000", prefs.wifiPort.toString(), numeric = true)
        box.addView(portField)
        return box
    }

    private fun buildAdvanced(): LinearLayout {
        val box = card()
        box.addView(label("고급 설정", 13f, Palette.TEXT, bold = true))
        box.addView(spacer(6f))
        atzSwitch = Switch(this).apply {
            text = "ATZ 생략 (초기화 빠르게)"
            textSize = 13f
            setTextColor(Palette.TEXT)
            isChecked = prefs.skipAtz
        }
        box.addView(atzSwitch)
        box.addView(label("일부 클론은 ATZ에서 멈추므로, 그럴 때 켜면 연결이 빨라집니다.", 10f, Palette.DIM))
        box.addView(spacer(10f))
        box.addView(label("명령 간격 (ms)", 11f, Palette.DIM))
        gapField = editText("30", prefs.gapMs.toString(), numeric = true)
        box.addView(gapField)
        box.addView(spacer(8f))
        box.addView(label("엔진 배기량 (cc) — Speed-Density 연비 계산용", 11f, Palette.DIM))
        displacementField = editText("998", prefs.displacementCc.toString(), numeric = true)
        box.addView(displacementField)
        box.addView(spacer(8f))
        box.addView(label("차량 이름", 11f, Palette.DIM))
        vehicleField = editText("기아 더 뉴 모닝 (TA) 1.0", prefs.vehicleName)
        box.addView(vehicleField)
        return box
    }

    private fun buildDiagnostics(): LinearLayout {
        val box = card()
        box.addView(label("연결 진단", 13f, Palette.TEXT, bold = true))
        diagText = label("연결되지 않음", 11f, Palette.DIM, mono = true).apply {
            setPadding(0, dp(6f), 0, dp(6f))
        }
        box.addView(diagText)
        box.addView(spacer(6f))
        box.addView(actionButton("RAW AT 터미널 열기", filled = false) { open(TerminalActivity::class.java) })
        return box
    }

    // ------------------------------------------------------------ actions

    private fun save() {
        prefs.transport = kind.name
        prefs.wifiHost = hostField.text.toString().trim().ifBlank { "192.168.0.10" }
        prefs.wifiPort = portField.text.toString().toIntOrNull() ?: 35000
        prefs.gapMs = gapField.text.toString().toIntOrNull() ?: 30
        prefs.displacementCc = displacementField.text.toString().toIntOrNull() ?: 998
        prefs.vehicleName = vehicleField.text.toString().trim().ifBlank { "기아 더 뉴 모닝 (TA) 1.0" }
        prefs.skipAtz = atzSwitch.isChecked
        Vehicle.config(prefs.displacementCc)
    }

    private fun connect() {
        val missing = Permissions.missing(this)
        if (missing.isNotEmpty() && kind != TransportKind.WIFI && kind != TransportKind.DEMO) {
            requestPermissions(missing.toTypedArray(), REQUEST_BT)
            return
        }
        val spec: TransportSpec = prefs.spec()
        if ((kind == TransportKind.CLASSIC || kind == TransportKind.BLE) && spec.address.isBlank()) {
            toast("연결할 기기를 먼저 선택해 주세요")
            return
        }
        Vehicle.connect(this, spec)
        toast("연결을 시작합니다")
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_BT) {
            if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                renderDevices()
            } else {
                toast("권한이 거부되어 기기 목록을 읽을 수 없습니다")
            }
        }
    }

    override fun refresh() {
        updateDiagnostics()
    }

    override fun onVehicleStatus(status: Vehicle.Status) {
        updateDiagnostics()
    }

    private fun updateDiagnostics() {
        if (!::diagText.isInitialized) return
        val session = Vehicle.session
        diagText.text = if (session != null) {
            session.diagnostics()
        } else {
            "연결된 어댑터가 없습니다.\n선택: ${prefs.spec().describe()}"
        }
    }

    companion object {
        private const val REQUEST_BT = 2001
    }
}
