package com.leejimin.carscanner.ui

import android.Manifest
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.leejimin.carscanner.core.CarSync
import com.leejimin.carscanner.core.CarVehicle
import com.leejimin.carscanner.core.ClusterOdometer
import com.leejimin.carscanner.core.DiagState
import com.leejimin.carscanner.core.DtcDatabase
import com.leejimin.carscanner.core.Elm327Session
import com.leejimin.carscanner.core.MonitorStatus
import com.leejimin.carscanner.core.Prefs
import com.leejimin.carscanner.core.ServerAddress
import com.leejimin.carscanner.core.TransportChoice
import com.leejimin.carscanner.core.TransportKind
import com.leejimin.carscanner.core.TransportSpec
import com.leejimin.carscanner.core.Vehicle
import com.leejimin.carscanner.core.VehicleKeepAliveService
import com.leejimin.carscanner.core.VinDecoder

/**
 * 4번 탭 — 진단·설정.
 *
 * 고장·배출가스(DTC·프리즈프레임·모니터), 어댑터·가계부 연동, RAW 터미널을 세그먼트로 오간다.
 */
class DiagPage(host: MainActivity) : TabPage(host) {

    private lateinit var seg: SegBar
    private lateinit var dtcPane: LinearLayout
    private lateinit var settingsPane: LinearLayout
    private lateinit var terminalPane: LinearLayout

    // DTC
    private lateinit var dtcFigure: TextView
    private lateinit var dtcMeta: TextView
    private lateinit var dtcList: LinearLayout
    private lateinit var monitorList: LinearLayout
    private var scanning = false

    // 설정
    private lateinit var deviceBox: LinearLayout
    private lateinit var moneyStatus: TextView
    private lateinit var diagnostics: TextView
    private var kind = TransportKind.CLASSIC
    private var pairingAttempts = 0

    // 터미널
    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var commandInput: EditText

    private val prefs by lazy { Prefs(host) }
    private val handler = Handler(Looper.getMainLooper())
    private val terminalTicker = object : Runnable {
        override fun run() {
            refreshLog()
            handler.postDelayed(this, 700)
        }
    }

    override fun buildInto(column: LinearLayout) {
        seg = SegBar(host)
        seg.setItems(listOf("고장·배출가스", "어댑터·연동", "RAW 터미널"))
        seg.onSelect = { index -> showPane(index) }
        column.addView(seg)
        dtcPane = buildDtc().also { column.addView(it) }
        settingsPane = buildSettings().also {
            it.visibility = LinearLayout.GONE
            column.addView(it)
        }
        terminalPane = buildTerminal().also {
            it.visibility = LinearLayout.GONE
            column.addView(it)
        }
        kind = TransportChoice.stored(prefs.transport)
        // 예전 버전은 데모를 고르면 prefs.transport에 DEMO를 저장했다. 읽을 때 실제 방식으로 되돌린다.
        if (TransportChoice.persisted(kind) != prefs.transport) prefs.transport = kind.name
        renderSettings()
        scan()
    }

    private fun showPane(index: Int) {
        dtcPane.visibility = if (index == 0) LinearLayout.VISIBLE else LinearLayout.GONE
        settingsPane.visibility = if (index == 1) LinearLayout.VISIBLE else LinearLayout.GONE
        terminalPane.visibility = if (index == 2) LinearLayout.VISIBLE else LinearLayout.GONE
        if (index == 0) scan()
        if (index == 2) refreshLog()
    }

    /** 다른 화면에서 세그먼트를 골라 부를 때. */
    fun select(index: Int) {
        seg.select(index)
        showPane(index)
    }

    // ================================================================== 고장·배출가스

    private fun buildDtc(): LinearLayout {
        val pane = VStack(host)
        val hero = HeroBlock(host).apply {
            kicker.text = "ECU 고장 코드 (Mode 03)"
            figure.text = "확인 전"
            meta.text = "연결하면 VIN으로 차종을 판별해 고장 코드와 배출가스 모니터를 읽습니다"
        }
        dtcFigure = hero.figure
        dtcMeta = hero.meta
        hero.addView(pillButton("다시 스캔", PillKind.OUTLINE) { scan() })
        pane.addView(hero)
        pane.addView(hairline())
        pane.addView(sectionHeader("고장 코드"))
        dtcList = VStack(host)
        pane.addView(dtcList)
        pane.addView(sectionHeader("배출가스 자가진단 모니터"))
        monitorList = VStack(host)
        pane.addView(monitorList)
        val group = listGroup()
        group.row(
            stateRow(
                "프리즈 프레임 스냅샷",
                sub = "고장이 났던 순간의 센서 값 (Mode 02)",
                icon = Icon.PULSE,
                chevron = true
            ) { loadFreezeFrame() }.view
        )
        group.row(
            stateRow(
                "고장 코드 삭제 (Mode 04)",
                sub = "확정·대기 코드와 프리즈 프레임을 함께 지웁니다",
                icon = Icon.ALERT,
                chevron = true,
                onClick = { confirmClear() }
            ).view
        )
        pane.addView(group)
        pane.addView(label("삭제는 되돌릴 수 없습니다. 차량 검사 전에는 신중히 결정하세요.", 11f, Palette.MUTED).apply {
            setPadding(dp(16f), dp(12f), dp(16f), 0)
        })
        return pane
    }

    private fun scan() {
        if (!::dtcFigure.isInitialized) return
        val session = Vehicle.session
        if (session == null || !Vehicle.isReady()) {
            dtcFigure.text = "연결 안 됨"
            dtcFigure.setTextColor(Palette.MUTED)
            dtcMeta.text = "어댑터에 연결하면 고장 코드를 읽습니다"
            dtcList.removeAllViews()
            monitorList.removeAllViews()
            dtcList.addView(hint("차량에 연결한 뒤 다시 스캔해 주세요."))
            return
        }
        if (scanning) return
        scanning = true
        dtcMeta.text = "고장 코드를 읽는 중…"
        Thread {
            val codes = runCatching { session.readDtcBlock(3) }.getOrDefault(emptyList())
            val monitor = runCatching { session.readMonitorStatus() }.getOrNull()
            handler.post {
                scanning = false
                DiagState.recordCodes(codes)
                DiagState.recordMonitor(monitor)
                Vehicle.health.recordCodes(codes)
                renderDtc(codes, monitor)
            }
        }.start()
    }

    private fun renderDtc(codes: List<String>, monitor: MonitorStatus.Report?) {
        if (!::dtcList.isInitialized) return
        val manufacturer = Vehicle.status.manufacturer
        dtcFigure.text = if (codes.isEmpty()) "이상 없음 (0건)" else "${codes.size}건"
        dtcFigure.setTextColor(if (codes.isEmpty()) Palette.GREEN else Palette.RED)
        val meta = ArrayList<String>()
        meta.add(if (monitor?.milOn == true) "MIL 경고등 점등" else "MIL 경고등 소등")
        monitor?.let { meta.add("모니터 ${it.passCount}/${it.supportedCount} 완료") }
        if (manufacturer != VinDecoder.Manufacturer.UNKNOWN) meta.add("${manufacturer.label} 코드 사전")
        if (codes.isNotEmpty()) meta.add(codes.first())
        dtcMeta.text = meta.joinToString(" · ")

        dtcList.removeAllViews()
        if (codes.isEmpty()) {
            dtcList.addView(hint("확정 고장 코드가 없습니다."))
        } else {
            val group = listGroup()
            for (code in codes) {
                group.row(
                    listRow(
                        code,
                        sub = DtcDatabase.describe(code, manufacturer),
                        valueColor = Palette.RED,
                        badgeText = if (DtcDatabase.known(code, manufacturer)) null else "사전 없음",
                        badgeColor = Palette.AMBER
                    )
                )
            }
            dtcList.addView(group)
        }

        monitorList.removeAllViews()
        if (monitor == null) {
            monitorList.addView(hint("이 차량이 배출가스 모니터 정보를 보내지 않았습니다."))
            return
        }
        val group = listGroup()
        for (item in monitor.items) {
            val color = when (item.state) {
                MonitorStatus.State.PASS -> Palette.GREEN
                MonitorStatus.State.INCOMPLETE -> Palette.AMBER
                MonitorStatus.State.NOT_SUPPORTED -> Palette.DIM
            }
            group.row(
                listRow(item.name, badgeText = item.state.label, badgeColor = color)
            )
        }
        monitorList.addView(group)
    }

    private fun loadFreezeFrame() {
        val session = Vehicle.session ?: run {
            toast("먼저 차량에 연결해 주세요")
            return
        }
        toast("프리즈 프레임을 읽는 중…")
        Thread {
            val pids = runCatching { session.readFreezeFramePids() }.getOrDefault(emptyList())
            val entries = ArrayList<Pair<String, String>>()
            for (pid in pids.sorted()) {
                val data = runCatching { session.readFreezeFrame(pid) }.getOrNull() ?: continue
                val def = com.leejimin.carscanner.core.PidRegistry.def(pid) ?: continue
                val value = def.decode(data) ?: continue
                entries.add(def.name to def.display(value))
            }
            handler.post {
                val column = VStack(host).apply {
                    setPadding(dp(20f), dp(12f), dp(20f), dp(8f))
                }
                if (entries.isEmpty()) {
                    column.addView(label("ECU에 저장된 고장 시점 스냅샷이 없습니다.", 13f, Palette.DIM))
                } else {
                    for ((name, value) in entries) {
                        column.addView(listRow(name, value = value, valueColor = Palette.ACCENT))
                    }
                }
                AlertDialog.Builder(host).setTitle("프리즈 프레임").setView(column).setPositiveButton("닫기", null).show()
            }
        }.start()
    }

    private fun confirmClear() {
        val session = Vehicle.session ?: run {
            toast("연결되어 있지 않습니다")
            return
        }
        confirmDialog(
            "고장 코드 삭제",
            "Mode 04로 확정·대기 코드를 지웁니다. 배출가스 준비 상태와 프리즈 프레임도 지워집니다. 계속할까요?",
            "삭제"
        ) {
            confirmDialog("정말 삭제할까요?", "삭제 후에는 되돌릴 수 없습니다. 시동을 켠 상태에서 실행하는 것을 권장합니다.", "삭제") {
                Thread {
                    val ok = runCatching { session.clearDtcs() }.getOrDefault(false)
                    handler.post {
                        if (ok) {
                            Vehicle.health.recordCodes(emptyList())
                            DiagState.recordCodes(emptyList())
                        }
                        toast(if (ok) "고장 코드를 삭제했습니다" else "삭제 요청이 거부되었습니다")
                        scan()
                    }
                }.start()
            }
        }
    }

    private fun hint(message: String): TextView = label(message, 12f, Palette.MUTED).apply {
        setPadding(dp(16f), dp(10f), dp(16f), dp(14f))
    }

    // ================================================================== 어댑터·연동

    private fun buildSettings(): LinearLayout {
        val pane = VStack(host)
        settingsPane = pane
        return pane
    }

    private fun renderSettings() {
        if (!::settingsPane.isInitialized) return
        settingsPane.removeAllViews()

        settingsPane.addView(sectionHeader("연결 방식"))
        val chips = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16f), 0, dp(16f), dp(10f))
        }
        val options = listOf(
            TransportKind.CLASSIC to "블루투스",
            TransportKind.BLE to "BLE",
            TransportKind.WIFI to "Wi-Fi",
            TransportKind.DEMO to "데모"
        )
        for ((value, name) in options) {
            val active = kind == value
            val chip = label(name, 12f, if (active) Palette.TEXT else Palette.DIM, bold = active).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
                background = GradientDrawable().apply {
                    cornerRadius = dp(999f).toFloat()
                    setColor(if (active) Palette.HOVER else 0x00000000)
                }
                isClickable = true
                setOnClickListener {
                    kind = value
                    // 데모는 저장하지 않는다 — 상단 헤더의 [데모] 필처럼 이번 연결에만 쓰는 모드.
                    TransportChoice.persisted(value)?.let { prefs.transport = it }
                    renderSettings()
                }
            }
            chips.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(6f)
            })
        }
        settingsPane.addView(chips)

        val connectGroup = listGroup()
        connectGroup.row(
            stateRow(
                when (kind) {
                    TransportKind.CLASSIC, TransportKind.BLE -> "어댑터 연결"
                    TransportKind.WIFI -> "Wi-Fi 어댑터 연결"
                    TransportKind.DEMO -> "데모 모드 시작"
                },
                sub = when (kind) {
                    TransportKind.DEMO -> "차 없이 시뮬레이션 주행 · 저장된 연결 방식은 그대로"
                    else -> prefs.spec().describe()
                },
                icon = Icon.SYNC,
                badgeText = if (Vehicle.isReady()) "연결됨" else "끊김",
                badgeColor = if (Vehicle.isReady()) Palette.GREEN else Palette.DIM,
                onClick = { host.connectCurrent(kind) }
            ).view
        )
        if (Vehicle.isReady()) {
            connectGroup.row(
                stateRow("연결 해제", sub = Vehicle.status.message, icon = Icon.ALERT, onClick = { Vehicle.disconnect() }).view
            )
        }
        connectGroup.row(switchRow("ATZ 생략", "일부 클론이 ATZ에서 멈출 때 켜면 연결이 빨라집니다", prefs.skipAtz) { on ->
            prefs.skipAtz = on
        }.view)
        connectGroup.row(switchRow("백그라운드 연결 유지", "T맵을 보는 동안에도 연결과 알림을 유지합니다", prefs.keepAlive) { on ->
            prefs.keepAlive = on
            val phase = Vehicle.status.phase
            if (on && (phase == Vehicle.Phase.READY || phase == Vehicle.Phase.CONNECTING)) {
                VehicleKeepAliveService.start(host)
            } else if (!on) {
                VehicleKeepAliveService.stop(host)
            }
        }.view)
        connectGroup.row(switchRow("어댑터 뽑을 때 가계부 업로드", "운행 거리 + 7C6 총 주행거리 동기화", prefs.autoUpload) { on ->
            prefs.autoUpload = on
        }.view)
        connectGroup.row(
            stateRow(
                "계기판 총주행거리 진단 로그",
                sub = "7C6(22B002) → 7E0(22ED03/2103)",
                icon = Icon.ODOMETER,
                badgeText = if (ClusterOdometer.lastResult.isBlank()) "기록 없음" else "확인",
                badgeColor = if (ClusterOdometer.lastResult.isBlank()) Palette.DIM else Palette.GREEN,
                chevron = true,
                onClick = { showOdometerLog() }
            ).view
        )
        connectGroup.row(stateRow("명령 간격", value = "${prefs.gapMs} ms", chevron = true) {
            formDialog("명령 간격 (ms)", listOf(Triple("ms", prefs.gapMs.toString(), true))) { values ->
                prefs.gapMs = values[0].toIntOrNull() ?: 30
                renderSettings()
            }
        }.view)
        connectGroup.row(stateRow("엔진 배기량", sub = "Speed-Density 연비 계산", value = "${prefs.displacementCc} cc", chevron = true) {
            formDialog("엔진 배기량 (cc)", listOf(Triple("cc", prefs.displacementCc.toString(), true))) { values ->
                prefs.displacementCc = values[0].toIntOrNull() ?: 998
                Vehicle.config(prefs.displacementCc)
                renderSettings()
            }
        }.view)
        connectGroup.row(stateRow("차량 이름", value = prefs.vehicleName, chevron = true) {
            formDialog("차량 이름", listOf(Triple("이름", prefs.vehicleName, false))) { values ->
                prefs.vehicleName = values[0].ifBlank { "내 차" }
                host.refreshHeader()
                renderSettings()
            }
        }.view)
        val detected = Vehicle.status
        val detectedName = detected.detectedVehicle.ifBlank { "연결 후 VIN으로 자동 판별" }
        val vinText = detected.vin.ifBlank { "VIN 아직 없음" }
        connectGroup.row(stateRow(
            "감지된 차종 (VIN)",
            sub = "$vinText · ${detected.manufacturer.label}",
            icon = Icon.CAR,
            value = detectedName
        ).view)
        val activeCc = if (detected.activeDisplacementCc > 0) detected.activeDisplacementCc else prefs.displacementCc
        val ccSource = if (detected.activeDisplacementCc > 0 && detected.activeDisplacementCc != prefs.displacementCc) {
            "VIN 판별값을 이번 연결에만 적용 · 설정 ${prefs.displacementCc} cc"
        } else {
            "설정값 사용 · VIN 판별 시 이번 연결에만 우선 적용"
        }
        connectGroup.row(stateRow("적용 배기량", sub = ccSource, value = "${activeCc} cc").view)
        settingsPane.addView(connectGroup)

        if (kind == TransportKind.CLASSIC || kind == TransportKind.BLE) {
            settingsPane.addView(sectionHeader("페어링된 기기", "새로고침") { renderSettings() })
            deviceBox = VStack(host)
            settingsPane.addView(deviceBox)
            renderDevices()
        } else if (kind == TransportKind.WIFI) {
            settingsPane.addView(sectionHeader("Wi-Fi 주소"))
            val group = listGroup()
            group.row(stateRow("IP 주소", value = prefs.wifiHost, chevron = true) {
                formDialog("Wi-Fi IP", listOf(Triple("IP", prefs.wifiHost, false))) { values ->
                    prefs.wifiHost = values[0].ifBlank { "192.168.0.10" }
                    renderSettings()
                }
            }.view)
            group.row(stateRow("포트", value = prefs.wifiPort.toString(), chevron = true) {
                formDialog("포트", listOf(Triple("포트", prefs.wifiPort.toString(), true))) { values ->
                    prefs.wifiPort = values[0].toIntOrNull() ?: 35000
                    renderSettings()
                }
            }.view)
            settingsPane.addView(group)
        }

        settingsPane.addView(sectionHeader("가계부 연동 (차계부)"))
        moneyStatus = label("", 12f, Palette.DIM).apply { setPadding(dp(16f), 0, dp(16f), dp(8f)) }
        settingsPane.addView(moneyStatus)
        renderMoneyStatus()
        val moneyRow = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16f), 0, dp(16f), dp(4f))
        }
        moneyRow.addView(pillButton(if (CarSync.isLinked(host)) "연결 해제" else "가계부와 연결", PillKind.OUTLINE) {
            if (CarSync.isLinked(host)) unlink() else startPairing()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(5f) })
        moneyRow.addView(pillButton("차량 선택·등록", PillKind.OUTLINE) { chooseVehicle() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(5f) })
        settingsPane.addView(moneyRow)
        val moneyGroup = listGroup()
        moneyGroup.row(stateRow("서버 주소", value = prefs.moneyServer, chevron = true) {
            formDialog("가계부 서버", listOf(Triple("주소", prefs.moneyServer, false))) { values ->
                prefs.moneyServer = ServerAddress.normalize(values[0])
                renderSettings()
            }
        }.view)
        moneyGroup.row(stateRow("X-Money-Token 직접 입력", sub = "가계부 앱에서 받은 64자 토큰", chevron = true) { manualToken() }.view)
        settingsPane.addView(moneyGroup)

        settingsPane.addView(sectionHeader("연결 진단"))
        diagnostics = label("", 11f, Palette.MUTED, mono = true).apply {
            setPadding(dp(16f), dp(4f), dp(16f), dp(12f))
        }
        settingsPane.addView(diagnostics)
        updateDiagnostics()
    }

    private fun switchRow(title: String, sub: String, checked: Boolean, onToggle: (Boolean) -> Unit): RowHandle {
        val toggle = SwitchView(host).apply {
            this.checked = checked
            this.onToggle = { onToggle(this.checked) }
        }
        return stateRow(title, sub = sub, trailing = toggle)
    }

    private fun renderDevices() {
        if (!::deviceBox.isInitialized) return
        deviceBox.removeAllViews()
        val missing = Permissions.missing(host)
        if (missing.isNotEmpty()) {
            deviceBox.addView(
                stateRow("블루투스 권한 필요", sub = "권한을 허용하면 페어링된 ELM327이 보입니다", icon = Icon.ALERT, chevron = true) {
                    host.requestPermissions(missing.toTypedArray(), MainActivity.REQUEST_CONNECT)
                }.view
            )
            return
        }
        val adapter = BluetoothAdapter.getDefaultAdapter()
        val devices = runCatching { adapter?.bondedDevices?.toList().orEmpty() }.getOrDefault(emptyList())
        if (devices.isEmpty()) {
            deviceBox.addView(stateRow("페어링된 기기 없음", sub = "폰 설정 → 블루투스에서 ELM327을 먼저 페어링하세요", icon = Icon.ALERT).view)
            return
        }
        val group = listGroup()
        for (device in devices.sortedBy { it.name ?: "" }) {
            val name = device.name ?: "이름 없음"
            val selected = prefs.deviceAddress == device.address
            group.row(
                stateRow(
                    name,
                    sub = device.address,
                    icon = Icon.SYNC,
                    badgeText = if (selected) "선택됨" else null,
                    badgeColor = Palette.ACCENT,
                    onClick = {
                        prefs.deviceAddress = device.address
                        prefs.deviceName = name
                        // BLE 기기면 BLE, 일반 SPP 기기면 CLASSIC으로 양방향 맞춘다.
                        val next = TransportChoice.kindForDeviceName(name)
                        prefs.transport = next.name
                        kind = next
                        renderSettings()
                    }
                ).view
            )
        }
        deviceBox.addView(group)
    }

    private fun showOdometerLog() {
        val text = buildString {
            append("마지막 조회 결과\n")
            append(ClusterOdometer.lastResult.ifBlank { "아직 조회한 적이 없습니다" })
            append("\n\n원본 응답\n")
            append(ClusterOdometer.lastRawReply.ifBlank { "—" })
        }
        AlertDialog.Builder(host)
            .setTitle("7C6 / 7E0 진단 로그")
            .setMessage(text)
            .setPositiveButton("닫기", null)
            .show()
    }

    private fun renderMoneyStatus() {
        if (!::moneyStatus.isInitialized) return
        val linked = CarSync.isLinked(host)
        val account = CarSync.accountLabel(host)
        val vehicle = prefs.carVehicleName.ifBlank {
            prefs.carVehicleId.takeIf { it > 0 }?.let { "#$it" } ?: ""
        }.ifBlank { "선택 안 함" }
        moneyStatus.text = when {
            linked && account != null -> "연결됨 · $account · 차량 $vehicle"
            linked -> "연결됨 · 차량 $vehicle"
            else -> "연결되지 않음. 가계부에 로그인한 브라우저에서 코드를 한 번 승인하면 됩니다."
        }
        moneyStatus.setTextColor(if (linked) Palette.GREEN else Palette.DIM)
    }

    private fun startPairing() {
        toast("연결 코드를 받는 중…")
        Thread {
            val pairing = runCatching { CarSync.beginPairing(host) }
            handler.post {
                pairing.onSuccess { result ->
                    AlertDialog.Builder(host)
                        .setTitle("가계부 연결")
                        .setMessage("아래 코드를 가계부에 로그인한 브라우저에서 승인해 주세요.\n\n코드: ${result.code}")
                        .setNegativeButton("닫기", null)
                        .setPositiveButton("브라우저 열기") { _, _ ->
                            runCatching { host.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(result.url))) }
                        }
                        .show()
                    pollPairing()
                }.onFailure { error -> toast(error.message ?: "연결 코드를 받지 못했습니다") }
            }
        }.start()
    }

    private fun pollPairing() {
        pairingAttempts = 0
        handler.postDelayed(object : Runnable {
            override fun run() {
                pairingAttempts++
                if (pairingAttempts > 40) return
                Thread {
                    val result = runCatching { CarSync.pollPairing(host) }.getOrDefault("pending")
                    handler.post {
                        if (result == "linked") {
                            toast("가계부에 연결했습니다")
                            renderSettings()
                            chooseVehicle()
                        } else if (pairingAttempts <= 40) {
                            handler.postDelayed(this, 3000)
                        }
                    }
                }.start()
            }
        }, 3000)
    }

    private fun unlink() {
        confirmDialog("가계부 연결 해제", "이 기기에서 차계부를 더 이상 쓰지 않습니다. 가계부에 저장된 기록은 그대로 남습니다.", "해제") {
            Thread {
                CarSync.unlink(host)
                handler.post {
                    toast("연결을 해제했습니다")
                    renderSettings()
                }
            }.start()
        }
    }

    private fun chooseVehicle() {
        if (!CarSync.isLinked(host)) {
            toast("먼저 가계부와 연결해 주세요")
            return
        }
        Thread {
            val vehicles = runCatching { CarSync.vehicles(host) }.getOrNull()
            handler.post {
                if (vehicles == null) {
                    toast("차량 목록을 불러오지 못했습니다")
                    return@post
                }
                if (vehicles.isEmpty()) {
                    createVehicle()
                    return@post
                }
                val labels = vehicles.map { it.name + if (it.plate.isBlank()) "" else " (${it.plate})" }
                AlertDialog.Builder(host)
                    .setTitle("차량 선택")
                    .setItems(labels.toTypedArray()) { _, index ->
                        CarSync.selectVehicle(host, vehicles[index])
                        host.refreshHeader()
                        toast("${vehicles[index].name}(으)로 선택했습니다")
                        renderSettings()
                    }
                    .setNeutralButton("차량 추가") { _, _ -> createVehicle() }
                    .setNegativeButton("닫기", null)
                    .show()
            }
        }.start()
    }

    private fun createVehicle() {
        formDialog(
            "가계부에 차량 등록",
            listOf(
                Triple("차량 이름", prefs.vehicleName, false),
                Triple("차량 번호 (선택)", "", false)
            ),
            positive = "등록"
        ) { values ->
            Thread {
                val result = runCatching { CarSync.createVehicle(host, values[0], values.getOrElse(1) { "" }) }
                handler.post {
                    result.onSuccess { vehicle: CarVehicle ->
                        CarSync.selectVehicle(host, vehicle)
                        host.refreshHeader()
                        toast("${vehicle.name} 등록 완료")
                        renderSettings()
                    }.onFailure { error -> toast(error.message ?: "등록하지 못했습니다") }
                }
            }.start()
        }
    }

    private fun manualToken() {
        formDialog("토큰 직접 입력", listOf(Triple("가계부 앱에서 받은 64자 토큰", "", false))) { values ->
            val token = values[0].trim()
            if (!Regex("[a-f0-9]{64}").matches(token)) {
                toast("64자 hex 토큰이 아닙니다")
                return@formDialog
            }
            prefs.moneySecret = token
            prefs.moneyToken = token
            renderSettings()
        }
    }

    private fun updateDiagnostics() {
        if (!::diagnostics.isInitialized) return
        val session: Elm327Session? = Vehicle.session
        val st = Vehicle.status
        val vehicleLines = buildString {
            appendLine("감지 차종: ${st.detectedVehicle.ifBlank { "-" }}")
            appendLine("VIN: ${st.vin.ifBlank { "-" }} · 제조사: ${st.manufacturer.label}")
            appendLine("적용 배기량: ${if (st.activeDisplacementCc > 0) st.activeDisplacementCc else prefs.displacementCc} cc (설정 ${prefs.displacementCc} cc)")
        }
        diagnostics.text = if (session != null) vehicleLines + session.diagnostics() else
            vehicleLines + "연결된 어댑터가 없습니다.\n선택: ${prefs.spec().describe()}"
    }

    // ================================================================== RAW 터미널

    private fun buildTerminal(): LinearLayout {
        val pane = VStack(host)
        val presets = listOf("ATZ", "ATRV", "ATSH 7C6", "22B002", "010C")
        val chipRow = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
        }
        for (command in presets) {
            chipRow.addView(
                label(command, 12f, Palette.DIM).apply {
                    setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(999f).toFloat()
                        setStroke(dp(1f), Palette.BORDER)
                        setColor(0x00000000)
                    }
                    isClickable = true
                    setOnClickListener { sendPreset(command) }
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(6f)
                }
            )
        }
        pane.addView(HorizontalScrollView(host).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(chipRow)
        })

        logScroll = ScrollView(host).apply {
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            setBackgroundColor(Palette.SUBTLE)
        }
        logView = label("로그가 비어 있습니다", 11f, Palette.DIM, mono = true).apply {
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
        }
        logScroll.addView(logView)
        pane.addView(logScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(260f)))
        pane.addView(hairline())

        val inputRow = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
        }
        commandInput = editText("AT 또는 OBD 명령 입력 (예: ATRV)", "").apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(10f).toFloat()
                setColor(Palette.SUBTLE)
                setStroke(dp(1f), Palette.BORDER)
            }
        }
        inputRow.addView(commandInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        inputRow.addView(widthSpace(8f))
        inputRow.addView(pillButton("전송", PillKind.ACCENT) { sendInput() })
        pane.addView(inputRow)

        val group = listGroup()
        group.row(stateRow("계기판 총주행거리 읽기", sub = "7C6 · 22 B0 02 (실패 시 7E0 폴백)", icon = Icon.ODOMETER, chevron = true) {
            readOdometer()
        }.view)
        group.row(stateRow("로그 복사", sub = "보낸 명령과 받은 응답", icon = Icon.TERMINAL) { copyLog() }.view)
        group.row(stateRow("로그 지우기", icon = Icon.ALERT) {
            Vehicle.session?.log?.clear()
            refreshLog()
        }.view)
        pane.addView(group)
        pane.addView(label("명령과 응답은 세션 로그에 남습니다. 클론의 에코·SEARCHING·NUL 문자는 표시 전에 정리됩니다.", 11f, Palette.MUTED).apply {
            setPadding(dp(16f), dp(12f), dp(16f), 0)
        })
        return pane
    }

    private fun sendInput() {
        val text = commandInput.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        commandInput.setText("")
        send(text)
    }

    private fun sendPreset(command: String) {
        send(command)
    }

    private fun send(command: String) {
        val text = command.trim()
        if (text.isEmpty()) return
        val session = Vehicle.session
        if (session == null) {
            toast("먼저 어댑터에 연결하거나 데모 모드를 켜 주세요")
            return
        }
        Thread {
            runCatching { session.command(text, 5000) }
                .onFailure { error -> handler.post { toast(error.message ?: "전송 실패") } }
            handler.post { refreshLog() }
        }.start()
    }

    private fun readOdometer() {
        if (Vehicle.session == null) {
            toast("먼저 어댑터에 연결하거나 데모 모드를 켜 주세요")
            return
        }
        Thread {
            val km = Vehicle.readOdometerNow()
            handler.post {
                val detail = ClusterOdometer.lastResult.ifBlank { "응답 없음" }
                toast(if (km == null) "읽지 못했습니다 · $detail" else "총 주행거리 %,d km".format(km))
                refreshLog()
            }
        }.start()
    }

    private fun refreshLog() {
        if (!::logView.isInitialized) return
        val text = Vehicle.session?.log?.asText()
        logView.text = if (text.isNullOrBlank()) "로그가 비어 있습니다" else text
        logScroll.post { logScroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun copyLog() {
        val text = Vehicle.session?.log?.asText().orEmpty()
        if (text.isBlank()) {
            toast("복사할 로그가 없습니다")
            return
        }
        val clipboard = host.getSystemService(android.content.ClipboardManager::class.java)
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Car Scanner 로그", text))
        toast("로그를 복사했습니다")
    }

    override fun onShown() {
        if (::settingsPane.isInitialized) {
            renderMoneyStatus()
            updateDiagnostics()
        }
        handler.removeCallbacks(terminalTicker)
        handler.post(terminalTicker)
    }

    override fun onHidden() {
        handler.removeCallbacks(terminalTicker)
    }

    override fun onStatus(status: Vehicle.Status) {
        if (::diagnostics.isInitialized) updateDiagnostics()
    }
}
