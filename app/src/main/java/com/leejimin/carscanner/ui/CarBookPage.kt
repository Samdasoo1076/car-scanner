package com.leejimin.carscanner.ui

import android.app.AlertDialog
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.leejimin.carscanner.core.CarDashboard
import com.leejimin.carscanner.core.CarSync
import com.leejimin.carscanner.core.FuelFill
import com.leejimin.carscanner.core.MaintenanceItem
import com.leejimin.carscanner.core.OdometerGuard
import com.leejimin.carscanner.core.Prefs
import com.leejimin.carscanner.core.TripFormat
import com.leejimin.carscanner.core.TripRecord
import com.leejimin.carscanner.core.TripStore
import com.leejimin.carscanner.core.Vehicle
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * 3번 탭 — 차계부.
 *
 * 위에는 총 주행거리 히어로, 아래는 주행 기록 · 소모품 관리 · 주유 내역.
 * 주행 기록은 이 기기에 남긴 출발지 → 도착지 기록과 가계부(서버) 기록을 함께 보여 준다.
 */
class CarBookPage(host: MainActivity) : TabPage(host) {

    private lateinit var odoFigure: TextView
    private lateinit var odoMeta: TextView
    private lateinit var monthLabel: TextView
    private lateinit var seg: SegBar
    private lateinit var tripsPane: LinearLayout
    private lateinit var maintPane: LinearLayout
    private lateinit var fuelPane: LinearLayout
    private lateinit var statusLine: TextView

    private val prefs by lazy { Prefs(host) }
    private val handler = Handler(Looper.getMainLooper())
    private var month: YearMonth = YearMonth.now(ZoneId.of("Asia/Seoul"))
    private var dashboard: CarDashboard? = null
    private var loading = false
    private var pendingLoad = false

    override fun buildInto(column: LinearLayout) {
        column.addView(buildHero())
        column.addView(buildMonthRow())
        seg = SegBar(host)
        seg.setItems(listOf("주행 기록", "소모품 관리", "주유 내역"))
        seg.onSelect = { index -> showPane(index) }
        column.addView(seg)
        tripsPane = VStack(host)
        maintPane = VStack(host).apply {
            visibility = LinearLayout.GONE
        }
        fuelPane = VStack(host).apply {
            visibility = LinearLayout.GONE
        }
        column.addView(tripsPane)
        column.addView(maintPane)
        column.addView(fuelPane)
        statusLine = label("", 11f, Palette.MUTED).apply { setPadding(dp(16f), dp(12f), dp(16f), 0) }
        column.addView(statusLine)
        renderTrips()
        renderMaintenance()
        renderFuel()
        if (CarSync.isLinked(host)) load() else renderUnlinked()
    }

    private fun buildHero(): LinearLayout {
        val hero = HeroBlock(host).apply { kicker.text = "총 주행거리 · ${prefs.vehicleName}" }
        odoFigure = hero.figure
        odoMeta = hero.meta
        odoFigure.text = odoText()
        odoMeta.text = "어댑터를 뽑으면 자동으로 가계부에 반영됩니다"
        hero.addView(pillButton("+ 기록 추가", PillKind.ACCENT) { addRecord() })
        return hero
    }

    private fun odoText(): String {
        // 데모 모드에선 데모 값만, 실차는 실측값 → 신뢰할 수 있는 저장값 → 서버 값 순(오염된 92,810은 제외).
        val km = OdometerGuard.displayKm(
            demo = Vehicle.status.demo,
            measuredKm = Vehicle.odometerKm,
            stored = prefs.odometerState(),
            dashboardKm = dashboard?.odometer
        )
        return km?.let { "%,d km".format(it) } ?: "— km"
    }

    private fun buildMonthRow(): LinearLayout {
        val row = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
        }
        row.addView(iconChip("‹") { shiftMonth(-1) })
        monthLabel = label(month.toString(), 13f, Palette.TEXT, bold = true).apply {
            gravity = Gravity.CENTER
        }
        row.addView(monthLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(iconChip("›") { shiftMonth(1) })
        row.addView(iconChip("새로고침") { load() })
        return row
    }

    private fun iconChip(text: String, onClick: () -> Unit): TextView = label(text, 13f, Palette.DIM).apply {
        gravity = Gravity.CENTER
        setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun shiftMonth(delta: Int) {
        month = if (delta < 0) month.minusMonths(1) else month.plusMonths(1)
        monthLabel.text = month.toString()
        load()
    }

    private fun showPane(index: Int) {
        tripsPane.visibility = if (index == 0) LinearLayout.VISIBLE else LinearLayout.GONE
        maintPane.visibility = if (index == 1) LinearLayout.VISIBLE else LinearLayout.GONE
        fuelPane.visibility = if (index == 2) LinearLayout.VISIBLE else LinearLayout.GONE
    }

    // ------------------------------------------------------------------ 데이터

    private fun load() {
        if (!CarSync.isLinked(host)) {
            renderUnlinked()
            return
        }
        if (loading) {
            pendingLoad = true
            return
        }
        loading = true
        statusLine.text = "불러오는 중…"
        Thread {
            val result = runCatching {
                if (CarSync.queue(host).size() > 0) runCatching { CarSync.uploadPending(host) }
                runCatching { CarSync.syncOdometerIfBehind(host) }
                CarSync.dashboard(host, month.toString())
            }
            handler.post {
                loading = false
                result.onSuccess {
                    dashboard = it
                    statusLine.text = "${it.vehicle.name}${if (it.vehicle.plate.isBlank()) "" else " · " + it.vehicle.plate} · 누적 " +
                        (it.odometer?.let { km -> "%,dkm".format(km) } ?: "주행거리 미입력")
                    renderTrips()
                    renderMaintenance()
                    renderFuel()
                    odoFigure.text = odoText()
                }.onFailure {
                    statusLine.text = it.message ?: "차계부를 불러오지 못했습니다"
                }
                if (pendingLoad) {
                    pendingLoad = false
                    load()
                }
            }
        }.start()
    }

    private fun renderUnlinked() {
        if (!::tripsPane.isInitialized) return
        tripsPane.addView(
            emptyNotice(
                "가계부(money.leejimin.kr)와 연결하면 차량 유지비·실연비·소모품이 여기에 표시됩니다.",
                "진단·설정에서 연결"
            ) { host.openTab(MainActivity.TAB_DIAG) },
            0
        )
    }

    // ------------------------------------------------------------------ 주행 기록

    private fun renderTrips() {
        if (!::tripsPane.isInitialized) return
        tripsPane.removeAllViews()
        val local = runCatching { TripStore(host).all() }.getOrDefault(emptyList())
        val header = sectionHeader(
            "이 기기 주행 기록" + if (local.isEmpty()) "" else " · ${local.size}건",
            if (local.isEmpty()) null else "지우기"
        ) {
            confirmDialog("주행 기록 지우기", "이 기기에 남은 주행 기록 ${local.size}건과 경로를 지웁니다. 가계부에 저장된 기록은 그대로 남습니다.", "지우기") {
                runCatching { TripStore(host).clear() }
                renderTrips()
            }
        }
        tripsPane.addView(header)
        if (local.isEmpty()) {
            tripsPane.addView(hintText("OBD로 주행하고 연결을 해제하면 출발지 → 도착지와 속도별 경로가 여기에 영구히 남습니다. 기록을 누르면 지도로 볼 수 있어요. (데모 모드로도 확인할 수 있습니다)"))
        } else {
            val group = listGroup()
            for (record in local) {
                group.row(tripRow(record))
            }
            tripsPane.addView(group)
            tripsPane.addView(hintText("기록을 누르면 속도별 색으로 그린 주행 경로를 봅니다. 기록 수 제한은 없고, 지우기 전까지 이 기기에 남습니다."))
        }

        val data = dashboard
        if (data != null && data.trips.isNotEmpty()) {
            tripsPane.addView(sectionHeader("가계부 주행 기록"))
            val group = listGroup()
            for (trip in data.trips.take(12)) {
                val sub = trip.startedAt.take(16).replace('T', ' ')
                group.row(
                    stateRow(
                        trip.summary,
                        sub = sub,
                        value = "%.1f".format(trip.distanceKm),
                        unit = "km",
                        badgeText = if (trip.dtcCount > 0) "DTC ${trip.dtcCount}" else null,
                        badgeColor = if (trip.dtcCount > 0) Palette.AMBER else Palette.DIM
                    ).view
                )
            }
            tripsPane.addView(group)
        } else if (data != null) {
            tripsPane.addView(hintText("가계부에 이 달 주행 기록이 없습니다. 이번 달 ${data.tripMonth.count}회 기록을 서버에서 확인했습니다."))
        }
    }

    private fun tripRow(record: TripRecord): LinearLayout {
        val details = ArrayList<String>()
        details.add(TripFormat.range(record.startedAtMs, record.endedAtMs))
        record.avgFuelKmL?.let { details.add("평균 %.1f km/L".format(it)) }
        record.odometerKm?.let { details.add("%,d km".format(it)) }
        return listRow(
            record.title,
            sub = details.joinToString(" · "),
            icon = Icon.CAR,
            value = "%.1f".format(record.distanceKm),
            unit = "km",
            valueColor = Palette.ACCENT,
            badgeText = if (record.demo) "데모" else null,
            badgeColor = Palette.AMBER,
            chevron = true,
            subMaxLines = 2
        ) { openTripMap(record) }
    }

    /** 기록을 누르면 속도별 색 경로 지도가 열린다. 경로 점이 없으면 요약만 보여 준다. */
    private fun openTripMap(record: TripRecord) {
        val points = runCatching { TripStore(host).points(record.startedAtMs) }.getOrDefault(emptyList())
        TripMapDialog(host).show(record, points) { renderTrips() }
    }

    // ------------------------------------------------------------------ 소모품

    private fun renderMaintenance() {
        if (!::maintPane.isInitialized) return
        maintPane.removeAllViews()
        val data = dashboard
        if (data == null || data.maintenance.isEmpty()) {
            maintPane.addView(sectionHeader("소모품 관리"))
            maintPane.addView(hintText(if (data == null) "가계부와 연결하면 소모품 교체 시기를 계산합니다." else "등록된 소모품이 없습니다."))
            return
        }
        val alerts = data.maintenance.filter { it.state == "due" || it.state == "soon" }
        maintPane.addView(
            sectionHeader(
                "소모품 관리",
                if (alerts.isEmpty()) null else alerts.size.toString() + "건 점검"
            )
        )
        val group = listGroup()
        for (item in data.maintenance.filter { it.active }) {
            group.row(maintenanceRow(item))
        }
        maintPane.addView(group)
        maintPane.addView(hintText("교체 시점을 기록하면 다음 교체까지 남은 거리·날짜를 계산합니다."))
    }

    private fun maintenanceRow(item: MaintenanceItem): LinearLayout {
        val column = VStack(host).apply {
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
        }
        val head = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(label(item.name, 14f, Palette.TEXT), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val color = when (item.state) {
            "due" -> Palette.RED
            "soon" -> Palette.AMBER
            "ok" -> Palette.GREEN
            else -> Palette.DIM
        }
        head.addView(badge(item.stateLabel, color))
        column.addView(head)
        column.addView(label(item.detail(), 12f, Palette.DIM).apply { setPadding(0, dp(3f), 0, 0) })
        val fraction = item.remainingKm?.let { remaining ->
            item.intervalKm?.let { interval ->
                if (interval <= 0) 0f else (remaining.toFloat() / interval.toFloat()).coerceIn(0f, 1f)
            }
        } ?: 0.5f
        column.addView(RailView(host).apply {
            this.fraction = fraction
            barColor = color
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4f)).apply { topMargin = dp(8f) })
        val action = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8f), 0, 0)
        }
        action.addView(pillButton("교체 기록", PillKind.OUTLINE) { replacementDialog(item) })
        column.addView(action)
        return column
    }

    // ------------------------------------------------------------------ 주유

    private fun renderFuel() {
        if (!::fuelPane.isInitialized) return
        fuelPane.removeAllViews()
        val data = dashboard
        if (data == null) {
            fuelPane.addView(sectionHeader("주유 내역"))
            fuelPane.addView(hintText("가계부와 연결하면 주유 기록과 실연비를 계산합니다."))
            return
        }
        val hero = HeroBlock(host).apply {
            kicker.text = "실연비 · 주유"
            figure.text = data.fuel.averageKmL?.let { "%.1f km/L".format(it) } ?: "계산 전"
            figure.setTextColor(if (data.fuel.averageKmL != null) Palette.GREEN else Palette.MUTED)
            val details = ArrayList<String>()
            data.fuel.wonPerKm?.let { details.add("원/km ${Math.round(it)}원") }
            data.fuel.averagePricePerLiter?.let { details.add("평균 단가 ${Math.round(it)}원/L") }
            if (data.fuel.totalLiters > 0) details.add("누적 %.0fL".format(data.fuel.totalLiters))
            meta.text = details.joinToString(" · ")
        }
        hero.addView(pillButton("주유 기록", PillKind.OUTLINE) { fuelDialog() })
        fuelPane.addView(hero)
        fuelPane.addView(hairline())
        if (data.fuel.fills.isEmpty()) {
            fuelPane.addView(hintText("주유 기록이 없습니다. 금액·주유량·주행거리를 넣으면 실연비를 계산합니다."))
            return
        }
        val group = listGroup()
        for (fill in data.fuel.fills.take(24)) {
            group.row(fuelRow(fill))
        }
        fuelPane.addView(group)
        if (data.expenses.byKind.isNotEmpty()) {
            fuelPane.addView(sectionHeader("이 달 차량 유지비"))
            val expenseGroup = listGroup()
            for (kind in data.expenses.byKind) {
                expenseGroup.row(
                    listRow(
                        kind.label,
                        sub = "${kind.count}건",
                        value = "%,.0f".format(kind.total),
                        unit = "원"
                    )
                )
            }
            expenseGroup.row(
                listRow("이 달 합계", value = "%,.0f".format(data.expenses.total), unit = "원", valueColor = Palette.ACCENT)
            )
            fuelPane.addView(expenseGroup)
        }
    }

    private fun fuelRow(fill: FuelFill): LinearLayout {
        val details = ArrayList<String>()
        details.add(fill.date)
        fill.liters?.let { details.add("%.1fL".format(it)) }
        fill.kmL?.let { details.add("%.1fkm/L".format(it)) }
        fill.odometer?.let { details.add("%,dkm".format(it)) }
        return listRow(
            "주유",
            sub = details.joinToString(" · "),
            icon = Icon.FUEL,
            value = "%,.0f".format(fill.amount),
            unit = "원"
        )
    }

    // ------------------------------------------------------------------ 입력

    private fun addRecord() {
        val options = arrayOf("주유 기록", "소모품 교체", "누적 주행거리")
        AlertDialog.Builder(host)
            .setTitle("기록 추가")
            .setItems(options) { _, index ->
                when (index) {
                    0 -> fuelDialog()
                    1 -> pickMaintenance()
                    else -> odometerDialog()
                }
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun fuelDialog() {
        val today = LocalDate.now(ZoneId.of("Asia/Seoul")).toString()
        formDialog(
            "주유 기록",
            listOf(
                Triple("날짜 (YYYY-MM-DD)", today, false),
                Triple("주유 금액 (원)", "", true),
                Triple("주유량 (L, 선택)", "", false),
                Triple("누적 주행거리 (km, 선택)", OdometerGuard.trustedBase(prefs.odometerState())?.toString() ?: "", true),
                Triple("메모 (선택)", "", false)
            )
        ) { values ->
            val amount = values.getOrElse(1) { "" }.ifBlank { "0" }
            val odometer = values.getOrElse(3) { "" }.toIntOrNull()
            Thread {
                runCatching { CarSync.addFuel(host, values[0], amount, values.getOrElse(2) { "" }, odometer, values.getOrElse(4) { "" }) }
                    .onSuccess {
                        handler.post {
                            toast("주유 기록을 저장했습니다")
                            load()
                        }
                    }
                    .onFailure { error -> handler.post { toast(error.message ?: "저장하지 못했습니다") } }
            }.start()
        }
    }

    private fun replacementDialog(item: MaintenanceItem) {
        val today = LocalDate.now(ZoneId.of("Asia/Seoul")).toString()
        formDialog(
            "${item.name} 교체 기록",
            listOf(
                Triple("교체 날짜 (YYYY-MM-DD)", today, false),
                Triple("교체 시 주행거리 (km)", OdometerGuard.trustedBase(prefs.odometerState())?.toString() ?: "", true)
            )
        ) { values ->
            Thread {
                runCatching { CarSync.recordReplacement(host, item, values[0], values.getOrElse(1) { "" }.toIntOrNull()) }
                    .onSuccess {
                        handler.post {
                            toast("교체 기록을 저장했습니다")
                            load()
                        }
                    }
                    .onFailure { error -> handler.post { toast(error.message ?: "저장하지 못했습니다") } }
            }.start()
        }
    }

    private fun pickMaintenance() {
        val items = dashboard?.maintenance?.filter { it.active }.orEmpty()
        if (items.isEmpty()) {
            toast("가계부에서 소모품을 먼저 불러와 주세요")
            return
        }
        AlertDialog.Builder(host)
            .setTitle("교체할 소모품")
            .setItems(items.map { it.name }.toTypedArray()) { _, index -> replacementDialog(items[index]) }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun odometerDialog() {
        // 데모 값(92,810)은 실제 차 값이 아니므로 입력칸에 미리 채우지 않는다.
        val prefill = OdometerGuard.trustedBase(prefs.odometerState())?.toString()
            ?: Vehicle.odometerKm?.takeIf { !Vehicle.status.demo }?.toString()
            ?: ""
        formDialog(
            "누적 주행거리",
            listOf(Triple("현재 계기판 주행거리 (km)", prefill, true))
        ) { values ->
            val km = values[0].toIntOrNull()
            if (km == null || km < 0) {
                toast("주행거리를 숫자로 입력해 주세요")
                return@formDialog
            }
            Thread {
                // 사용자가 직접 저장한 값이므로 기존 값보다 작아도 그대로 덮어쓴다(manual = true).
                runCatching { CarSync.saveOdometer(host, km, manual = true) }
                    .onSuccess {
                        handler.post {
                            toast("주행거리를 저장했습니다")
                            odoFigure.text = odoText()
                            load()
                        }
                    }
                    .onFailure { error -> handler.post { toast(error.message ?: "저장하지 못했습니다") } }
            }.start()
        }
    }

    // ------------------------------------------------------------------ 작은 조각

    private fun hintText(message: String): TextView = label(message, 12f, Palette.MUTED).apply {
        setPadding(dp(16f), dp(10f), dp(16f), dp(14f))
    }

    private fun emptyNotice(message: String, action: String, onClick: () -> Unit): LinearLayout {
        val column = VStack(host).apply {
            setPadding(dp(16f), dp(16f), dp(16f), dp(16f))
            background = GradientDrawable().apply {
                cornerRadius = dp(0f).toFloat()
                setColor(Palette.SUBTLE)
            }
        }
        column.addView(label(message, 12f, Palette.DIM))
        column.addView(space(10f))
        column.addView(pillButton(action, PillKind.OUTLINE, onClick))
        return column.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    override fun onShown() {
        if (!::odoFigure.isInitialized) return
        odoFigure.text = odoText()
        // 주행이 끝나고 돌아오면 새 기록이 바로 보이게 다시 그린다.
        renderTrips()
        if (CarSync.isLinked(host) && dashboard == null) load()
    }
}
