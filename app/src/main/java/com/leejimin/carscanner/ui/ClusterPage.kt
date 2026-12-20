package com.leejimin.carscanner.ui

import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.leejimin.carscanner.core.CarSync
import com.leejimin.carscanner.core.DiagState
import com.leejimin.carscanner.core.OdometerGuard
import com.leejimin.carscanner.core.Prefs
import com.leejimin.carscanner.core.Vehicle

/**
 * 1번 탭 — 계기판.
 *
 * 목업처럼 반원 아크 하나가 화면을 채우고, 그 아래는 1px 선으로만 나눈 수치 스트립과 리스트다.
 * HUD 반사 모드는 지민님 요청으로 넣지 않았다.
 */
class ClusterPage(host: MainActivity) : TabPage(host) {

    private lateinit var pills: LinearLayout
    private lateinit var pillCluster: TextView
    private lateinit var pillChart: TextView
    private lateinit var stage: LinearLayout
    private lateinit var chartStage: LinearLayout
    private lateinit var gauge: ArcGaugeView
    private lateinit var speedValue: TextView
    private lateinit var rpmValue: TextView
    private lateinit var coolantValue: TextView
    private lateinit var coolantRail: RailView
    private lateinit var loadValue: TextView
    private lateinit var loadRail: RailView
    private lateinit var strip: MetricStrip
    private lateinit var odometerRow: RowHandle
    private lateinit var ledgerRow: RowHandle
    private lateinit var dtcRow: RowHandle
    private lateinit var chartRpmValue: TextView
    private lateinit var chartSpeedValue: TextView
    private lateinit var chartLoadValue: TextView
    private lateinit var chartRpm: SparkView
    private lateinit var chartSpeed: SparkView
    private lateinit var chartLoad: SparkView

    private val prefs: Prefs get() = host.prefs
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            refreshSlow()
            handler.postDelayed(this, 2000)
        }
    }

    private var mode = 0

    override fun buildInto(column: LinearLayout) {
        column.addView(buildModeRow())
        column.addView(buildStage())
        column.addView(buildChartStage().apply { visibility = LinearLayout.GONE })
        column.addView(buildStrip())
        column.addView(hairline())
        column.addView(sectionHeader("차량 상태 & 동기화", "차계부 보기 →") { host.selectTab(2) })
        val group = listGroup()
        odometerRow = context.stateRow(
            "총 주행거리 (7C6 계기판)",
            sub = "OBD 탈거 시 가계부 자동 반영",
            icon = Icon.ODOMETER,
            value = "—",
            unit = "km",
            onClick = { host.selectTab(2) }
        )
        ledgerRow = context.stateRow(
            "가계부 연동",
            sub = "money.leejimin.kr",
            icon = Icon.SYNC,
            badgeText = "확인 중",
            badgeColor = Palette.DIM,
            onClick = { host.selectTab(3) }
        )
        dtcRow = context.stateRow(
            "자가진단 (DTC)",
            sub = "고장 코드 · MIL 경고등",
            icon = Icon.SHIELD,
            badgeText = "확인",
            badgeColor = Palette.DIM,
            chevron = true,
            onClick = { host.openTab(MainActivity.TAB_DIAG) }
        )
        group.row(odometerRow.view).row(ledgerRow.view).row(dtcRow.view)
        column.addView(group)
        applyMode()
    }

    // ------------------------------------------------------------------ 모드 전환

    private fun buildModeRow(): LinearLayout {
        val row = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(12f), dp(16f), dp(6f))
        }
        pills = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(3f), dp(3f), dp(3f), dp(3f))
            background = GradientDrawable().apply {
                cornerRadius = dp(999f).toFloat()
                setColor(Palette.SUBTLE)
            }
        }
        pillCluster = modePill("계기판") { setMode(0) }
        pillChart = modePill("그래프") { setMode(1) }
        pills.addView(pillCluster)
        pills.addView(pillChart)
        row.addView(pills, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            weight = 0f
        })
        row.addView(android.view.View(host), LinearLayout.LayoutParams(0, 1, 1f))
        return row
    }

    private fun modePill(text: String, onClick: () -> Unit): TextView =
        label(text, 12f, Palette.DIM, bold = true).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(dp(14f), dp(6f), dp(14f), dp(6f))
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun setMode(next: Int) {
        if (next == mode) return
        mode = next
        applyMode()
    }

    private fun applyMode() {
        if (!::stage.isInitialized) return
        val cluster = mode == 0
        stage.visibility = if (cluster) LinearLayout.VISIBLE else LinearLayout.GONE
        chartStage.visibility = if (cluster) LinearLayout.GONE else LinearLayout.VISIBLE
        val active = GradientDrawable().apply {
            cornerRadius = dp(999f).toFloat()
            setColor(Palette.ELEVATED)
        }
        val plain = GradientDrawable().apply {
            cornerRadius = dp(999f).toFloat()
            setColor(0x00000000)
        }
        pillCluster.background = if (cluster) active else plain
        pillCluster.setTextColor(if (cluster) Palette.TEXT else Palette.DIM)
        pillChart.background = if (cluster) plain else active
        pillChart.setTextColor(if (cluster) Palette.DIM else Palette.TEXT)
    }

    // ------------------------------------------------------------------ 계기판

    private fun buildStage(): LinearLayout {
        stage = VStack(host).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16f), dp(18f), dp(16f), dp(16f))
        }
        val gaugeWrap = FrameLayout(host)
        gauge = ArcGaugeView(host).apply {
            maxValue = 8000.0
            redlineStart = 6500.0
            majorTicks = 8
        }
        gaugeWrap.addView(gauge, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))

        val overlay = VStack(host).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4f), 0, dp(4f), dp(6f))
        }
        speedValue = label("0", 58f, Palette.TEXT, bold = true).apply {
            gravity = Gravity.CENTER
            letterSpacing = -0.04f
        }
        overlay.addView(speedValue)
        overlay.addView(label("KM/H", 11f, Palette.MUTED, bold = true).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.12f
        })
        rpmValue = label("0 RPM", 13f, Palette.DIM).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(6f), 0, 0)
        }
        overlay.addView(rpmValue)
        gaugeWrap.addView(overlay, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
        ))
        stage.addView(gaugeWrap, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(196f)
        ))

        val bars = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10f), 0, dp(2f))
        }
        val coolant = subBar("냉각수")
        coolantValue = coolant.first
        coolantRail = coolant.second
        val load = subBar("엔진 부하")
        loadValue = load.first
        loadRail = load.second
        bars.addView(coolant.third, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10f) })
        bars.addView(load.third, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10f) })
        stage.addView(bars, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return stage
    }

    /** 제목·값 머리와 얇은 레일 한 쌍. */
    private fun subBar(title: String): Triple<TextView, RailView, LinearLayout> {
        val column = VStack(host)
        val head = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(label(title, 12f, Palette.DIM), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val value = label("—", 12f, Palette.TEXT, bold = true)
        head.addView(value)
        column.addView(head)
        val rail = RailView(host).apply {
            fraction = 0f
            barColor = Palette.GREEN
        }
        column.addView(rail, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4f)).apply { topMargin = dp(6f) })
        return Triple(value, rail, column)
    }

    // ------------------------------------------------------------------ 그래프

    private fun buildChartStage(): LinearLayout {
        chartStage = VStack(host).apply {
            setPadding(0, dp(8f), 0, dp(8f))
        }
        val rpm = chartRow("엔진 회전수 (RPM)", Palette.ACCENT, 8000.0)
        chartRpmValue = rpm.first
        chartRpm = rpm.second
        val speed = chartRow("주행 속도 (km/h)", Palette.GREEN, 160.0)
        chartSpeedValue = speed.first
        chartSpeed = speed.second
        val load = chartRow("엔진 부하 (%)", Palette.AMBER, 100.0)
        chartLoadValue = load.first
        chartLoad = load.second
        return chartStage
    }

    private fun chartRow(title: String, color: Int, max: Double): Pair<TextView, SparkView> {
        val head = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(10f), dp(16f), dp(6f))
        }
        head.addView(label(title, 12f, Palette.DIM), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val value = label("—", 16f, Palette.TEXT, bold = true)
        head.addView(value)
        chartStage.addView(head)
        val spark = SparkView(host).apply {
            lineColor = color
            maxOverride = max
            emptyLabel = "데이터 없음"
        }
        chartStage.addView(spark, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56f)).apply {
            leftMargin = dp(16f)
            rightMargin = dp(16f)
        })
        chartStage.addView(hairline())
        return value to spark
    }

    // ------------------------------------------------------------------ 수치 스트립

    private fun buildStrip(): LinearLayout {
        val wrapper = VStack(host)
        strip = MetricStrip(host)
        strip.setCells(listOf("순간 연비" to "km/L", "평균 연비" to "km/L", "이번 주행" to "km"))
        wrapper.addView(strip)
        return wrapper
    }

    // ------------------------------------------------------------------ 갱신

    override fun onSample(sample: Vehicle.Sample) {
        if (!::gauge.isInitialized) return
        val rpm = sample.values[0x0C] ?: 0.0
        val speed = sample.values[0x0D] ?: 0.0
        gauge.setValue(rpm)
        speedValue.text = "%.0f".format(speed)
        rpmValue.text = "%,.0f RPM".format(rpm)
        sample.values[0x05]?.let { coolant ->
            coolantValue.text = "%.0f°C".format(coolant)
            coolantRail.fraction = (coolant / 120.0).toFloat()
            coolantRail.barColor = if (coolant >= 105) Palette.RED else Palette.GREEN
        }
        sample.values[0x04]?.let { load ->
            loadValue.text = "%.0f%%".format(load)
            loadRail.fraction = (load / 100.0).toFloat()
            loadRail.barColor = Palette.ACCENT
        }
        sample.kilometersPerLiter?.let { strip.values[0].text = "%.1f".format(it) }
        strip.values[1].text = Vehicle.trip.averageKilometersPerLiter?.let { "%.1f".format(it) } ?: "—"
        strip.values[2].text = "%.1f".format(Vehicle.trip.distanceKm)

        if (mode == 1) {
            chartRpmValue.text = "%,.0f".format(rpm)
            chartSpeedValue.text = "%.0f".format(speed)
            chartLoadValue.text = sample.values[0x04]?.let { "%.0f".format(it) } ?: "—"
            chartRpm.setPoints(Vehicle.history(0x0C))
            chartSpeed.setPoints(Vehicle.history(0x0D))
            chartLoad.setPoints(Vehicle.history(0x04))
        }
    }

    private fun refreshSlow() {
        if (!::odometerRow.isInitialized) return
        // 데모 모드: 데모 계기판 값만 보여 준다(저장값으로 대체하지 않음).
        // 실차: 이번에 읽은 실측값 → 신뢰할 수 있는 저장값(오염된 92,810은 제외) 순.
        val demo = Vehicle.status.demo
        val km = OdometerGuard.displayKm(demo, Vehicle.odometerKm, prefs.odometerState())
        odometerRow.value?.text = km?.let { "%,d".format(it) } ?: "—"
        val source = Vehicle.odometerSource
        val odoSub = (odometerRow.view.getChildAt(1) as? LinearLayout)?.getChildAt(1) as? TextView
        odoSub?.text = when {
            demo -> "${source.ifBlank { "데모" }} · 데모 값(저장 안 함)"
            source.isNotBlank() -> "$source · OBD 탈거 시 가계부 자동 반영"
            else -> "OBD 탈거 시 가계부 자동 반영"
        }

        val linked = CarSync.isLinked(host)
        val pending = runCatching { CarSync.queue(host).size() }.getOrDefault(0)
        ledgerRow.badge?.apply {
            text = when {
                linked && pending > 0 -> "대기 $pending"
                linked -> "연결됨"
                else -> "미연결"
            }
            setTextColor(if (linked) Palette.GREEN else Palette.DIM)
            background = GradientDrawable().apply {
                cornerRadius = dp(999f).toFloat()
                setColor(if (linked) Palette.GREEN_DIM else Palette.SUBTLE)
            }
        }
        val sub = (ledgerRow.view.getChildAt(1) as? LinearLayout)?.getChildAt(1) as? TextView
        sub?.text = if (linked) "${prefs.moneyAccount.ifBlank { "money.leejimin.kr" }} · 대기 ${pending}건" else "설정에서 가계부와 연결"

        val codes = DiagState.codes
        dtcRow.badge?.apply {
            text = when {
                codes == null -> "확인"
                codes.isEmpty() -> "0건"
                else -> "${codes.size}건"
            }
            val color = when {
                codes == null -> Palette.DIM
                codes.isEmpty() -> Palette.GREEN
                else -> Palette.AMBER
            }
            setTextColor(color)
            background = GradientDrawable().apply {
                cornerRadius = dp(999f).toFloat()
                setColor(
                    when {
                        codes == null -> Palette.SUBTLE
                        codes.isEmpty() -> Palette.GREEN_DIM
                        else -> Palette.AMBER_DIM
                    }
                )
            }
        }
        strip.values[1].text = Vehicle.trip.averageKilometersPerLiter?.let { "%.1f".format(it) } ?: "—"
        strip.values[2].text = "%.1f".format(Vehicle.trip.distanceKm)
    }

    override fun onShown() {
        refreshSlow()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onHidden() {
        handler.removeCallbacks(ticker)
    }
}
