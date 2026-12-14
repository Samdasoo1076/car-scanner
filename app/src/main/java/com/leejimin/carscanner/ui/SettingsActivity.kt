package com.leejimin.carscanner.ui

import android.Manifest
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import com.leejimin.carscanner.core.CarSync
import com.leejimin.carscanner.core.CarVehicle
import com.leejimin.carscanner.core.Prefs
import com.leejimin.carscanner.core.ServerAddress
import com.leejimin.carscanner.core.TransportKind
import com.leejimin.carscanner.core.TransportSpec
import com.leejimin.carscanner.core.Vehicle
import com.leejimin.carscanner.core.VehicleKeepAliveService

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
    private lateinit var keepAliveSwitch: Switch
    private lateinit var diagText: TextView
    private lateinit var moneyBox: LinearLayout
    private lateinit var moneyStatus: TextView
    private lateinit var moneyServerField: EditText
    private lateinit var autoUploadSwitch: Switch
    private val handler = Handler(Looper.getMainLooper())
    private var pairingAttempts = 0
    /** 알림 권한을 묻는 동안 기다리는 연결 요청. */
    private var pendingConnect = false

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

        body.addView(buildMoneyBox())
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
        keepAliveSwitch = Switch(this).apply {
            text = "백그라운드 연결 유지 (상단 알림)"
            textSize = 13f
            setTextColor(Palette.TEXT)
            isChecked = prefs.keepAlive
            setOnCheckedChangeListener { _, value ->
                prefs.keepAlive = value
                val phase = Vehicle.status.phase
                if (value && (phase == Vehicle.Phase.READY || phase == Vehicle.Phase.CONNECTING)) {
                    VehicleKeepAliveService.start(this@SettingsActivity)
                } else if (!value) {
                    VehicleKeepAliveService.stop(this@SettingsActivity)
                }
            }
        }
        box.addView(keepAliveSwitch)
        box.addView(label("켜 두면 T맵 등 다른 앱을 보는 동안에도 ELM327 연결을 놓지 않고, 알림에 RPM·전압을 보여 줍니다.", 10f, Palette.DIM))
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

    // ------------------------------------------------------------ money (차계부) 연동

    private fun buildMoneyBox(): LinearLayout {
        moneyBox = card()
        moneyBox.addView(label("가계부 연동 (차계부)", 13f, Palette.TEXT, bold = true))
        moneyStatus = label("", 12f, Palette.DIM).apply { setPadding(0, dp(6f), 0, dp(4f)) }
        moneyBox.addView(moneyStatus)

        val linkRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        linkRow.addView(actionButton("가계부와 연결", filled = true) { startPairing() },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        linkRow.addView(hSpacer(8f))
        linkRow.addView(actionButton("연결 해제", filled = false, accent = Palette.RED) { confirmUnlink() },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        moneyBox.addView(linkRow)
        moneyBox.addView(spacer(6f))

        val vehicleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        vehicleRow.addView(actionButton("차량 선택·등록", filled = false) { chooseVehicle() },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        vehicleRow.addView(hSpacer(8f))
        vehicleRow.addView(actionButton("연결 확인", filled = false) { checkLink() },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        moneyBox.addView(vehicleRow)
        moneyBox.addView(spacer(8f))

        autoUploadSwitch = Switch(this).apply {
            text = "주행을 가계부에 자동 저장"
            textSize = 13f
            setTextColor(Palette.TEXT)
            isChecked = prefs.autoUpload
            setOnCheckedChangeListener { _, value -> prefs.autoUpload = value }
        }
        moneyBox.addView(autoUploadSwitch)
        moneyBox.addView(label("연결을 해제하면 자동 저장도 멈춥니다. 보내지 못한 주행은 앱에 쌓아 두었다가 다시 보냅니다.", 10f, Palette.DIM))
        moneyBox.addView(spacer(8f))
        moneyBox.addView(label("서버 주소", 11f, Palette.DIM))
        moneyServerField = editText(ServerAddress.DEFAULT, prefs.moneyServer)
        moneyBox.addView(moneyServerField)
        moneyBox.addView(spacer(6f))
        moneyBox.addView(label("X-Money-Token 직접 입력", 11f, Palette.DIM))
        moneyBox.addView(actionButton("토큰 붙여넣기", filled = false) { manualToken() })
        return moneyBox
    }

    private fun renderMoney() {
        if (!::moneyStatus.isInitialized) return
        val linked = CarSync.isLinked(this)
        val account = CarSync.accountLabel(this)
        val vehicle = prefs.carVehicleName.ifBlank { prefs.carVehicleId.takeIf { it > 0 }?.let { "#$it" } ?: "" }.ifBlank { "선택 안 함" }
        moneyStatus.text = when {
            linked && account != null -> "연결됨 · $account · 차량 $vehicle"
            linked -> "연결됨 · 차량 $vehicle"
            else -> "연결되지 않음. 가계부에 로그인한 브라우저에서 코드를 한 번 승인하면 됩니다."
        }
        moneyStatus.setTextColor(if (linked) Palette.GREEN else Palette.DIM)
        if (::autoUploadSwitch.isInitialized) autoUploadSwitch.isChecked = prefs.autoUpload
    }

    private fun startPairing() {
        if (::moneyServerField.isInitialized) prefs.moneyServer = moneyServerField.text.toString()
        toast("연결 코드를 받는 중…")
        runBackground({
            val pairing = CarSync.beginPairing(this)
            runOnUiThread {
                AlertDialog.Builder(this)
                    .setTitle("가계부 연결")
                    .setMessage("아래 코드를 가계부에 로그인한 브라우저에서 승인해 주세요.\n\n코드: ${pairing.code}")
                    .setNegativeButton("닫기", null)
                    .setPositiveButton("브라우저 열기") { _, _ ->
                        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pairing.url))) }
                    }
                    .show()
                pollPairing()
            }
        }, { renderMoney() })
    }

    private fun pollPairing() {
        pairingAttempts = 0
        handler.postDelayed(object : Runnable {
            override fun run() {
                pairingAttempts++
                if (pairingAttempts > 40) return
                runBackground({
                    val result = runCatching { CarSync.pollPairing(this@SettingsActivity) }.getOrDefault("pending")
                    runOnUiThread {
                        if (result == "linked") {
                            toast("가계부에 연결했습니다")
                            renderMoney()
                            chooseVehicle()
                        } else if (pairingAttempts <= 40) {
                            handler.postDelayed(this, 3000)
                        }
                    }
                })
            }
        }, 3000)
    }

    private fun checkLink() {
        if (!CarSync.isLinked(this)) {
            toast("먼저 가계부와 연결해 주세요")
            return
        }
        runBackground({
            val vehicles = CarSync.vehicles(this)
            runOnUiThread {
                toast(if (vehicles.isEmpty()) "연결됐지만 등록된 차량이 없습니다" else "차량 ${vehicles.size}대를 확인했습니다")
                renderMoney()
            }
        })
    }

    private fun chooseVehicle() {
        if (!CarSync.isLinked(this)) {
            toast("먼저 가계부와 연결해 주세요")
            return
        }
        runBackground({
            val vehicles = CarSync.vehicles(this)
            runOnUiThread {
                if (vehicles.isEmpty()) {
                    createVehicle()
                    return@runOnUiThread
                }
                val labels = vehicles.map { it.name + if (it.plate.isBlank()) "" else " (${it.plate})" }
                AlertDialog.Builder(this)
                    .setTitle("차량 선택")
                    .setItems(labels.toTypedArray()) { _, index ->
                        CarSync.selectVehicle(this, vehicles[index])
                        toast("${vehicles[index].name}(으)로 선택했습니다")
                        renderMoney()
                    }
                    .setNeutralButton("차량 추가") { _, _ -> createVehicle() }
                    .setNegativeButton("닫기", null)
                    .show()
            }
        })
    }

    private fun createVehicle() {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(8f), dp(20f), 0)
        }
        column.addView(label("차량 이름", 11f, Palette.DIM))
        val nameField = editText("차량 이름", prefs.vehicleName)
        column.addView(nameField)
        column.addView(spacer(6f))
        column.addView(label("차량 번호 (선택)", 11f, Palette.DIM))
        val plateField = editText("12가3456", "")
        column.addView(plateField)
        AlertDialog.Builder(this)
            .setTitle("가계부에 차량 등록")
            .setView(column)
            .setNegativeButton("취소", null)
            .setPositiveButton("등록") { _, _ ->
                runBackground({
                    val vehicle: CarVehicle = CarSync.createVehicle(this, nameField.text.toString(), plateField.text.toString())
                    runOnUiThread {
                        CarSync.selectVehicle(this, vehicle)
                        toast("${vehicle.name} 등록 완료")
                        renderMoney()
                    }
                })
            }
            .show()
    }

    private fun manualToken() {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(8f), dp(20f), 0)
        }
        column.addView(label("가계부 앱에서 연결한 64자 토큰", 11f, Palette.DIM))
        val tokenField = editText("64자 hex 토큰", "")
        tokenField.inputType = android.text.InputType.TYPE_CLASS_TEXT
        column.addView(tokenField)
        AlertDialog.Builder(this)
            .setTitle("토큰 직접 입력")
            .setView(column)
            .setNegativeButton("취소", null)
            .setPositiveButton("저장") { _, _ ->
                val token = tokenField.text.toString().trim()
                if (!Regex("[a-f0-9]{64}").matches(token)) {
                    toast("64자 hex 토큰이 아닙니다")
                    return@setPositiveButton
                }
                prefs.moneySecret = token
                prefs.moneyToken = token
                runBackground({
                    val vehicles = runCatching { CarSync.vehicles(this) }.getOrNull()
                    runOnUiThread {
                        toast(if (vehicles == null) "토큰을 확인하지 못했습니다" else "연결을 확인했습니다")
                        renderMoney()
                    }
                })
            }
            .show()
    }

    private fun confirmUnlink() {
        AlertDialog.Builder(this)
            .setTitle("가계부 연결 해제")
            .setMessage("이 기기에서 가계부 차계부를 더 이상 쓰지 않습니다. 가계부에 저장된 기록은 그대로 남습니다.")
            .setNegativeButton("취소", null)
            .setPositiveButton("해제") { _, _ ->
                runBackground({
                    CarSync.unlink(this)
                    runOnUiThread {
                        toast("연결을 해제했습니다")
                        renderMoney()
                    }
                })
            }
            .show()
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
        if (::keepAliveSwitch.isInitialized) prefs.keepAlive = keepAliveSwitch.isChecked
        if (::moneyServerField.isInitialized) prefs.moneyServer = moneyServerField.text.toString()
        if (::autoUploadSwitch.isInitialized) prefs.autoUpload = autoUploadSwitch.isChecked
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
        // 연결 유지 알림 권한이 없으면 연결하는 김에 한 번 묻는다(거부해도 연결은 진행).
        val notifications = Permissions.missingNotifications(this)
        if (notifications.isNotEmpty()) {
            pendingConnect = true
            requestPermissions(notifications.toTypedArray(), REQUEST_NOTIFICATIONS)
            return
        }
        connectNow(spec)
    }

    private fun connectNow(spec: TransportSpec = prefs.spec()) {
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
        if (requestCode == REQUEST_NOTIFICATIONS) {
            if (grantResults.isEmpty() || grantResults.any { it != PackageManager.PERMISSION_GRANTED }) {
                toast("알림을 허용하지 않아 상단 표시는 나오지 않습니다. 연결 유지는 계속 동작합니다")
            }
            if (pendingConnect) {
                pendingConnect = false
                connectNow()
            }
        }
    }

    override fun refresh() {
        updateDiagnostics()
        renderMoney()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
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
        private const val REQUEST_NOTIFICATIONS = 2002
    }
}
