package com.leejimin.carscanner.ui

import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.leejimin.carscanner.core.CarDashboard
import com.leejimin.carscanner.core.CarSync
import com.leejimin.carscanner.core.HealthSnapshot
import com.leejimin.carscanner.core.MaintenanceItem
import com.leejimin.carscanner.core.Prefs
import com.leejimin.carscanner.core.Vehicle
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

/**
 * 차계부: 서버에 저장된 차량 유지비·실연비·소모품·주행 요약을 한 화면에서 본다.
 * 주유 기록과 소모품 교체, 누적 주행거리는 여기서 바로 입력한다.
 */
class CarBookActivity : CarActivity() {

    override val title: String = "차계부"
    override val subtitle: String = "유지비 · 실연비 · 소모품"

    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout
    private lateinit var monthLabel: TextView
    private lateinit var statusLine: TextView
    private var month: YearMonth = YearMonth.now(ZoneId.of("Asia/Seoul"))
    private var dashboard: CarDashboard? = null
    private var loading = false

    override fun onCreateScreen() {
        prefs = Prefs(this)
        restoredState?.getString("month")?.let { saved ->
            runCatching { YearMonth.parse(saved) }.getOrNull()?.let { month = it }
        }
        body.addView(buildToolbar())
        statusLine = label("", 12f, Palette.DIM)
        body.addView(statusLine)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(content)
        if (!CarSync.isLinked(this)) {
            content.addView(
                emptyState("가계부(money.leejimin.kr)와 연결하면 차량 유지비·실연비·소모품을 여기서 볼 수 있습니다.", "가계부 연결") {
                    open(SettingsActivity::class.java)
                }
            )
            return
        }
        load()
    }

    override fun onResume() {
        super.onResume()
        if (!::content.isInitialized || !CarSync.isLinked(this)) return
        val hasPending = CarSync.queue(this).size() > 0 || (prefs.odometer() ?: -1) > prefs.odometerSynced
        if (dashboard == null || hasPending) load()
    }

    private fun buildToolbar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bar.addView(actionButton("‹", filled = false) { month = month.minusMonths(1); load() })
        monthLabel = label(month.toString(), 16f, Palette.TEXT, bold = true).apply {
            gravity = Gravity.CENTER
        }
        bar.addView(monthLabel, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        bar.addView(actionButton("›", filled = false) { month = month.plusMonths(1); load() })
        bar.addView(hSpacer(8f))
        bar.addView(actionButton("새로고침", filled = false) { load() })
        return bar
    }

    private fun load() {
        if (loading) return
        loading = true
        monthLabel.text = month.toString()
        statusLine.text = "불러오는 중…"
        runBackground({
            try {
                // 주행 종료 때 밀린 대기열(주행 기록·총 주행거리)이 있으면 먼저 올려 최신 상태를 받는다.
                if (CarSync.queue(this).size() > 0) {
                    runCatching { CarSync.uploadPending(this) }
                }
                runCatching { CarSync.syncOdometerIfBehind(this) }
                val data = CarSync.dashboard(this, month.toString())
                runOnUiThread {
                    dashboard = data
                    loading = false
                    render(data)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    loading = false
                    statusLine.text = e.message ?: "차계부를 불러오지 못했습니다"
                }
            }
        })
    }

    // ------------------------------------------------------------------ render

    private fun render(data: CarDashboard) {
        content.removeAllViews()
        statusLine.text = "${data.vehicle.name}${if (data.vehicle.plate.isBlank()) "" else " · ${data.vehicle.plate}"} · 누적 " +
            (data.odometer?.let { format(it) + "km" } ?: "주행거리 미입력")

        content.addView(buildExpenseCard(data))
        content.addView(spacer(10f))
        content.addView(buildFuelCard(data))
        content.addView(spacer(10f))
        content.addView(buildMaintenanceCard(data))
        if (data.health != null || data.trips.isNotEmpty()) {
            content.addView(spacer(10f))
            content.addView(buildTripCard(data))
        }
        content.addView(spacer(10f))
        content.addView(buildActions())
    }

    private fun buildExpenseCard(data: CarDashboard): LinearLayout {
        val box = card()
        box.addView(label("차량 유지비", 13f, Palette.DIM))
        box.addView(label(formatWon(data.expenses.total), 26f, Palette.TEXT, bold = true))
        box.addView(label("${data.expenses.month} · 연간 ${formatWon(data.expenses.yearTotal)}", 12f, Palette.DIM))
        if (data.expenses.byKind.isNotEmpty()) {
            box.addView(hDivider())
            for (kind in data.expenses.byKind) {
                box.addView(valueRow(kind.label + " " + kind.count + "건", formatWon(kind.total)))
            }
        }
        if (data.expenses.series.any { it.second > 0 }) {
            box.addView(hDivider())
            box.addView(label("최근 6개월", 11f, Palette.DIM))
            val max = data.expenses.series.maxOf { it.second }.coerceAtLeast(1.0)
            for ((key, total) in data.expenses.series) {
                val blocks = ((total / max) * 14).toInt().coerceIn(if (total > 0) 1 else 0, 14)
                val row = label("${key.substring(5)}월 ${"█".repeat(blocks)}", 11f, if (blocks > 0) Palette.ACCENT else Palette.DIM, mono = true)
                box.addView(row)
            }
        }
        if (data.expenses.byKind.isEmpty()) {
            box.addView(label("이 달에 기록된 차량 비용이 없습니다. 주유 결제는 알림에서 자동으로 연결됩니다.", 11f, Palette.DIM))
        }
        return box
    }

    private fun buildFuelCard(data: CarDashboard): LinearLayout {
        val box = card()
        box.addView(label("실연비 · 주유", 13f, Palette.DIM))
        val fuel = data.fuel
        val headline = fuel.averageKmL?.let { "%.1f km/L".format(it) } ?: "계산 전"
        box.addView(label(headline, 26f, if (fuel.averageKmL != null) Palette.GREEN else Palette.DIM, bold = true))
        val details = ArrayList<String>()
        fuel.wonPerKm?.let { details.add("원/km ${Math.round(it)}원") }
        fuel.averagePricePerLiter?.let { details.add("평균 단가 ${Math.round(it)}원/L") }
        if (fuel.totalLiters > 0) details.add("누적 ${"%.0f".format(fuel.totalLiters)}L")
        if (details.isNotEmpty()) box.addView(label(details.joinToString(" · "), 12f, Palette.DIM))
        if (fuel.fills.isNotEmpty()) {
            box.addView(hDivider())
            for (fill in fuel.fills.take(4)) {
                val line = buildString {
                    append(fill.date)
                    fill.kmL?.let { append("  %.1fkm/L".format(it)) }
                    fill.liters?.let { append("  %.1fL".format(it)) }
                }
                box.addView(valueRow(line, formatWon(fill.amount), if (fill.kmL != null) Palette.TEXT else Palette.DIM))
            }
        } else {
            box.addView(label("주유 기록이 없습니다. 아래 [주유 기록 추가]로 금액·주유량·주행거리를 넣으면 실연비를 계산합니다.", 11f, Palette.DIM))
        }
        return box
    }

    private fun buildMaintenanceCard(data: CarDashboard): LinearLayout {
        val box = card()
        box.addView(label("소모품", 13f, Palette.DIM))
        if (data.maintenance.isEmpty()) {
            box.addView(label("소모품 목록을 불러오지 못했습니다.", 11f, Palette.DIM))
            return box
        }
        val alerts = data.maintenance.filter { it.state == "due" || it.state == "soon" }
        box.addView(
            label(
                if (alerts.isEmpty()) "교체할 때가 된 소모품이 없습니다." else alerts.joinToString(", ") { it.name + " " + it.stateLabel },
                12f,
                if (alerts.any { it.state == "due" }) Palette.RED else if (alerts.isEmpty()) Palette.GREEN else Palette.ORANGE,
                bold = true
            )
        )
        box.addView(hDivider())
        for (item in data.maintenance.filter { it.active }.take(6)) {
            val color = when (item.state) {
                "due" -> Palette.RED
                "soon" -> Palette.ORANGE
                "ok" -> Palette.GREEN
                else -> Palette.DIM
            }
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(label(item.name, 13f, Palette.TEXT, bold = item.state == "due"))
            texts.addView(label(item.detail(), 11f, Palette.DIM))
            row.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            row.addView(label(item.stateLabel, 11f, color, bold = true))
            row.addView(hSpacer(8f))
            row.addView(chip("교체", Palette.ACCENT, active = false) { replacementDialog(item) })
            box.addView(row)
        }
        box.addView(spacer(4f))
        box.addView(label("교체 시점을 기록하면 다음 교체까지 남은 거리·날짜를 계산합니다.", 10f, Palette.DIM))
        return box
    }

    private fun buildTripCard(data: CarDashboard): LinearLayout {
        val box = card()
        box.addView(label("주행", 13f, Palette.DIM))
        val month = data.tripMonth
        box.addView(
            label(
                "이번 달 ${month.count}회 · %.1fkm · %s".format(month.distanceKm, duration(month.drivingSeconds)),
                22f,
                Palette.TEXT,
                bold = true
            )
        )
        if (data.trips.isNotEmpty()) {
            box.addView(hDivider())
            for (trip in data.trips.take(4)) {
                box.addView(label(trip.summary, 12f, if (trip.dtcCount > 0) Palette.ORANGE else Palette.TEXT))
                box.addView(label(trip.startedAt.substring(5, 16), 10f, Palette.DIM))
            }
        } else {
            box.addView(label("OBD로 주행하면 연결을 해제할 때 자동으로 저장됩니다.", 11f, Palette.DIM))
        }
        val health = data.health
        if (health != null) {
            box.addView(hDivider())
            box.addView(healthLines(health))
        }
        return box
    }

    private fun healthLines(health: HealthSnapshot): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val parts = ArrayList<String>()
        health.batteryMinV?.let { parts.add("시동 %.1fV".format(it)) }
        health.batteryChargeV?.let { parts.add("충전 %.1fV".format(it)) }
        health.coolantMaxC?.let { parts.add("냉각수 %.0f℃".format(it)) }
        parts.add(if (health.milOn == true) "경고등 켜짐" else "경고등 없음")
        parts.add("DTC ${health.dtcCount}건")
        box.addView(label("차량 컨디션", 11f, Palette.DIM))
        box.addView(label(parts.joinToString(" · "), 12f, Palette.TEXT))
        if (health.batteryNote.isNotEmpty()) box.addView(label(health.batteryNote, 11f, Palette.DIM))
        if (health.dtcCodes.isNotEmpty()) box.addView(label(health.dtcCodes.joinToString(" "), 11f, Palette.ORANGE, mono = true))
        return box
    }

    private fun buildActions(): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(actionButton("주유 기록 추가", filled = true) { fuelDialog() })
        box.addView(spacer(6f))
        box.addView(actionButton("누적 주행거리 입력", filled = false) { odometerDialog() })
        box.addView(spacer(6f))
        box.addView(actionButton("지금 주행 가계부로 저장", filled = false) {
            val snapshot = Vehicle.saveTripNow(this)
            toast(if (snapshot == null) "저장할 주행이 없습니다" else "주행을 대기열에 넣고 전송합니다")
            if (snapshot != null) runBackground({
                CarSync.uploadPending(this)
                runOnUiThread { load() }
            })
        })
        box.addView(spacer(6f))
        box.addView(actionButton("가계부 연결 설정", filled = false) { open(SettingsActivity::class.java) })
        return box
    }

    // ------------------------------------------------------------------ dialogs

    private fun form(title: String, fields: List<Triple<String, String, Boolean>>, onOk: (List<String>) -> Unit) {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(8f), dp(20f), 0)
        }
        val inputs = ArrayList<EditText>()
        for ((name, value, numeric) in fields) {
            column.addView(label(name, 11f, Palette.DIM))
            val field = editText(name, value, numeric = numeric)
            column.addView(field)
            column.addView(spacer(6f))
            inputs.add(field)
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(column)
            .setNegativeButton("취소", null)
            .setPositiveButton("저장") { _, _ -> onOk(inputs.map { it.text.toString().trim() }) }
            .show()
    }

    private fun fuelDialog() {
        val today = LocalDate.now(ZoneId.of("Asia/Seoul")).toString()
        form(
            "주유 기록",
            listOf(
                Triple("날짜 (YYYY-MM-DD)", today, false),
                Triple("주유 금액 (원)", "", true),
                Triple("주유량 (L, 선택)", "", false),
                Triple("누적 주행거리 (km, 선택)", prefs.odometer()?.toString() ?: "", true),
                Triple("메모 (선택)", "", false)
            )
        ) { values ->
            val amount = values[1].ifBlank { "0" }
            val odometer = values[3].toIntOrNull()
            runBackground({
                CarSync.addFuel(this, values[0], amount, values[2], odometer, values[4])
                runOnUiThread {
                    toast("주유 기록을 저장했습니다")
                    load()
                }
            })
        }
    }

    private fun replacementDialog(item: MaintenanceItem) {
        val today = LocalDate.now(ZoneId.of("Asia/Seoul")).toString()
        form(
            "${item.name} 교체 기록",
            listOf(
                Triple("교체 날짜 (YYYY-MM-DD)", today, false),
                Triple("교체 시 주행거리 (km)", prefs.odometer()?.toString() ?: "", true)
            )
        ) { values ->
            runBackground({
                CarSync.recordReplacement(this, item, values[0], values[1].toIntOrNull())
                runOnUiThread {
                    toast("교체 기록을 저장했습니다")
                    load()
                }
            })
        }
    }

    private fun odometerDialog() {
        form(
            "누적 주행거리",
            listOf(Triple("현재 계기판 주행거리 (km)", (prefs.odometer() ?: Vehicle.odometerKm)?.toString() ?: "", true))
        ) { values ->
            val km = values[0].toIntOrNull()
            if (km == null || km < 0) {
                toast("주행거리를 숫자로 입력해 주세요")
                return@form
            }
            runBackground({
                CarSync.saveOdometer(this, km)
                runOnUiThread {
                    toast("주행거리를 저장했습니다")
                    load()
                }
            })
        }
    }

    // ------------------------------------------------------------------ format

    private fun formatWon(value: Double): String = String.format(Locale.KOREA, "%,.0f원", value)

    private fun format(km: Int): String = String.format(Locale.KOREA, "%,d", km)

    private fun duration(seconds: Int): String =
        if (seconds >= 3600) "${seconds / 3600}시간 ${(seconds % 3600) / 60}분" else "${seconds / 60}분"

    override fun onSaveInstanceState(out: Bundle) {
        out.putString("month", month.toString())
        super.onSaveInstanceState(out)
    }
}
