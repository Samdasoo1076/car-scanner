package com.leejimin.carscanner.ui

import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import com.leejimin.carscanner.core.CarSync
import com.leejimin.carscanner.core.Prefs
import com.leejimin.carscanner.core.TransportKind
import com.leejimin.carscanner.core.TransportSpec
import com.leejimin.carscanner.core.Vehicle

/** Home screen: connection card and the Car Scanner style 2-column tile grid. */
class MainActivity : CarActivity() {

    override val title: String = "Car Scanner"
    override val subtitle: String = "OBD-II 진단 · 기아 더 뉴 모닝 (TA) 1.0"

    private lateinit var prefs: Prefs
    private lateinit var dot: View
    private lateinit var statusLabel: android.widget.TextView
    private lateinit var voltageLabel: android.widget.TextView
    private lateinit var adapterValue: android.widget.TextView
    private lateinit var protocolValue: android.widget.TextView
    private lateinit var vehicleValue: android.widget.TextView
    private lateinit var connectButton: android.widget.TextView
    private lateinit var demoButton: android.widget.TextView
    private lateinit var footer: android.widget.TextView
    /** 알림 권한을 묻는 동안 잠시 멈춰 둔 연결 동작. */
    private var pendingAction: (() -> Unit)? = null

    override fun onCreateScreen() {
        prefs = Prefs(this)
        body.addView(buildConnectionCard())
        body.addView(spacer(14f))
        body.addView(buildGrid())
        body.addView(spacer(14f))
        footer = label("버전 1.1.3 · ELM327 v1.5/v2.1 호환 · 연결하면 백그라운드 연결 유지 알림이 뜨고, 실차 연결 전에는 데모 모드로 모든 화면을 확인할 수 있습니다", 11f, Palette.DIM)
        footer.gravity = Gravity.CENTER
        body.addView(footer)
        refresh()
    }

    override fun onResume() {
        super.onResume()
        flushPendingUploads()
    }

    /** 어댑터를 뽑을 때 못 올린 주행·총 주행거리가 남아 있으면 앱을 열 때 자동으로 다시 올린다. */
    private fun flushPendingUploads() {
        if (CarSync.isLinked(this).not()) return
        val hasPending = CarSync.queue(this).size() > 0 || (prefs.odometer() ?: -1) > prefs.odometerSynced
        if (!hasPending) return
        runBackground({
            runCatching {
                if (CarSync.queue(this).size() > 0) CarSync.uploadPending(this)
                CarSync.syncOdometerIfBehind(this)
            }
        })
    }

    private fun buildConnectionCard(): LinearLayout {
        val card = card(20f)
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        dot = View(this).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(Palette.DIM)
            }
            layoutParams = LinearLayout.LayoutParams(dp(9f), dp(9f)).apply { marginEnd = dp(8f) }
        }
        statusLabel = label("연결되지 않음", 15f, Palette.TEXT, bold = true)
        top.addView(dot)
        top.addView(statusLabel, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        voltageLabel = label("-- V", 15f, Palette.ACCENT, bold = true)
        top.addView(voltageLabel)
        card.addView(top)
        card.addView(spacer(10f))

        adapterValue = infoLine(card, "어댑터", "OBD2")
        protocolValue = infoLine(card, "프로토콜", "—")
        vehicleValue = infoLine(card, "차량", prefs.vehicleName)
        card.addView(spacer(10f))

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        connectButton = actionButton("연결", filled = true) { startConnection() }
        buttons.addView(connectButton, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        buttons.addView(spacerView(dp(8f)))
        val disconnect = actionButton("해제", filled = false) { Vehicle.disconnect() }
        buttons.addView(disconnect, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        buttons.addView(spacerView(dp(8f)))
        demoButton = actionButton("데모 모드", filled = false, accent = Palette.ORANGE) { toggleDemo() }
        buttons.addView(demoButton, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        card.addView(buttons)
        return card
    }

    private fun infoLine(parent: LinearLayout, name: String, value: String): android.widget.TextView {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3f), 0, dp(3f))
        }
        row.addView(label(name, 12f, Palette.DIM))
        val valueView = label(value, 13f, Palette.TEXT, bold = true)
        valueView.gravity = Gravity.END
        row.addView(valueView, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        parent.addView(row)
        return valueView
    }

    private fun spacerView(width: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(width, 1)
    }

    private fun buildGrid(): LinearLayout {
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tiles = listOf(
            Tile("📊", "대시보드", "RPM · 속도 게이지") { open(DashboardActivity::class.java) },
            Tile("📈", "실시간 데이터", "센서 목록 · CSV 녹화") { open(LiveDataActivity::class.java) },
            Tile("🧭", "모든 센서", "지원 PID 전체 보기") { open(AllSensorsActivity::class.java) },
            Tile("⚠️", "고장 코드", "DTC 읽기 · 삭제") { open(DtcActivity::class.java) },
            Tile("🧊", "프리즈 프레임", "고장 시점 스냅샷") { open(FreezeFrameActivity::class.java) },
            Tile("🌿", "배출가스 자가진단", "MIL · 모니터 상태") { open(EmissionsActivity::class.java) },
            Tile("⏱️", "가속 테스트", "0-60 · 0-100 · 400m") { open(AccelerationActivity::class.java) },
            Tile("🧮", "주행 통계", "트립 요약") { open(StatisticsActivity::class.java) },
            Tile("📒", "차계부 · 유지비", "실연비 · 소모품") { open(CarBookActivity::class.java) },
            Tile("🪞", "HUD 모드", "앞유리 반사 표시") { open(HudActivity::class.java) },
            Tile("⚙️", "연결 설정 & 터미널", "어댑터 · RAW AT") { open(SettingsActivity::class.java) }
        )
        var index = 0
        while (index < tiles.size) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(5f), 0, dp(5f))
            }
            for (column in 0..1) {
                val entry = tiles.getOrNull(index + column)
                if (entry != null) {
                    val view = tile(entry.icon, entry.title, entry.subtitle, entry.onClick)
                    val lp = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
                    if (column == 0) lp.marginEnd = dp(5f) else lp.marginStart = dp(5f)
                    row.addView(view, lp)
                } else {
                    row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                }
            }
            grid.addView(row)
            index += 2
        }
        return grid
    }

    private data class Tile(val icon: String, val title: String, val subtitle: String, val onClick: () -> Unit)

    override fun refresh() {
        applyStatus(Vehicle.status)
    }

    override fun onVehicleStatus(status: Vehicle.Status) {
        applyStatus(status)
    }

    private fun applyStatus(status: Vehicle.Status) {
        if (!::statusLabel.isInitialized) return
        val ready = status.phase == Vehicle.Phase.READY
        val color = when (status.phase) {
            Vehicle.Phase.READY -> if (status.demo) Palette.ORANGE else Palette.GREEN
            Vehicle.Phase.CONNECTING -> Palette.YELLOW
            Vehicle.Phase.ERROR -> Palette.RED
            Vehicle.Phase.IDLE -> Palette.DIM
        }
        (dot.background as? android.graphics.drawable.GradientDrawable)?.setColor(color)
        statusLabel.text = status.message
        statusLabel.setTextColor(if (status.phase == Vehicle.Phase.ERROR) Palette.RED else Palette.TEXT)
        voltageLabel.text = status.voltage?.let { "%.1f V".format(it) } ?: "-- V"
        adapterValue.text = status.adapter.ifBlank { prefs.adapterName }
        protocolValue.text = status.protocol.ifBlank { "—" }
        vehicleValue.text = prefs.vehicleName + if (status.supportedCount > 0) " · PID ${status.supportedCount}" else ""
        connectButton.text = if (ready) "재연결" else if (status.phase == Vehicle.Phase.CONNECTING) "연결 중…" else "연결"
        demoButton.text = if (status.demo) "데모 종료" else "데모 모드"
    }

    private fun startConnection() {
        val missing = Permissions.missing(this)
        if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), REQUEST_BLUETOOTH)
            return
        }
        ensureNotifications { connectNow() }
    }

    /**
     * 연결 유지 알림 권한(Android 13+)을 연결하는 김에 한 번 묻는다.
     * 거부해도 연결과 백그라운드 유지는 그대로 진행되고, 알림만 보이지 않는다.
     */
    private fun ensureNotifications(action: () -> Unit) {
        val missing = Permissions.missingNotifications(this)
        if (missing.isEmpty()) {
            action()
            return
        }
        pendingAction = action
        requestPermissions(missing.toTypedArray(), REQUEST_NOTIFICATIONS)
    }

    private fun connectNow() {
        val spec = prefs.spec()
        if (spec.kind == TransportKind.CLASSIC || spec.kind == TransportKind.BLE) {
            if (spec.address.isBlank()) {
                toast("연결 설정에서 ELM327 기기를 먼저 선택해 주세요")
                open(SettingsActivity::class.java)
                return
            }
        }
        Vehicle.config(prefs.displacementCc)
        Vehicle.connect(this, spec)
    }

    private fun toggleDemo() {
        if (Vehicle.status.demo && Vehicle.status.phase == Vehicle.Phase.READY) {
            Vehicle.disconnect()
        } else {
            ensureNotifications {
                Vehicle.config(prefs.displacementCc)
                Vehicle.connect(this, TransportSpec(TransportKind.DEMO))
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_BLUETOOTH) {
            if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                startConnection()
            } else {
                toast("블루투스 권한을 허용해야 어댑터에 연결할 수 있습니다")
            }
        }
        if (requestCode == REQUEST_NOTIFICATIONS) {
            // 허용·거부 어느 쪽이든 연결은 그대로 진행한다.
            if (grantResults.isEmpty() || grantResults.any { it != PackageManager.PERMISSION_GRANTED }) {
                toast("알림을 허용하지 않아 상단 표시는 나오지 않습니다. 연결 유지는 계속 동작합니다")
            }
            val action = pendingAction
            pendingAction = null
            action?.invoke()
        }
    }

    companion object {
        private const val REQUEST_BLUETOOTH = 1001
        private const val REQUEST_NOTIFICATIONS = 1002
    }
}
