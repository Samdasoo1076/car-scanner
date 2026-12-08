package com.leejimin.carscanner.ui

import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.leejimin.carscanner.core.Vehicle

/** Gauges / digital bars / charts, all fed by the live polling engine. */
class DashboardActivity : CarActivity() {

    override val title: String = "대시보드"
    override val subtitle: String = "실시간 계기판"

    private lateinit var gaugeMode: LinearLayout
    private lateinit var digitalMode: LinearLayout
    private lateinit var chartMode: LinearLayout
    private lateinit var rpmGauge: GaugeView
    private lateinit var speedGauge: GaugeView
    private lateinit var sparkline: LineChartView
    private lateinit var bigSpeed: TextView
    private lateinit var rpmBar: BarView
    private lateinit var chartRpm: LineChartView
    private lateinit var chartSpeed: LineChartView
    private lateinit var chartLoad: LineChartView
    private lateinit var modeRow: LinearLayout
    private val values = LinkedHashMap<String, TextView>()
    private var mode = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onCreateScreen() {
        modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        body.addView(modeRow)
        body.addView(spacer(10f))

        if (!Vehicle.isReady()) {
            body.addView(emptyState("어댑터에 연결되어 있지 않습니다. 홈에서 연결하거나 데모 모드를 켜 주세요.", "홈으로") { finish() })
            body.addView(spacer(10f))
        }

        gaugeMode = buildGaugeMode().also { body.addView(it) }
        digitalMode = buildDigitalMode().also {
            it.visibility = LinearLayout.GONE
            body.addView(it)
        }
        chartMode = buildChartMode().also {
            it.visibility = LinearLayout.GONE
            body.addView(it)
        }
        body.addView(spacer(10f))
        body.addView(label("화면 꺼짐 방지 켜짐 · 뷰 모드를 바꿔도 값은 계속 갱신됩니다", 11f, Palette.DIM))
        renderModes()
    }

    private fun buildGaugeMode(): LinearLayout {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        rpmGauge = GaugeView(this).apply {
            gaugeLabel = "RPM"
            unitLabel = "RPM"
            maxValue = 8000.0
            redlineStart = 6500.0
            majorTicks = 8
            accent = Palette.ACCENT
        }
        speedGauge = GaugeView(this).apply {
            gaugeLabel = "SPEED"
            unitLabel = "km/h"
            maxValue = 200.0
            redlineStart = 200.0
            majorTicks = 8
            accent = Palette.ORANGE
            valueSizeSp = 34f
        }
        row.addView(rpmGauge, LinearLayout.LayoutParams(0, dp(188f), 1f))
        row.addView(speedGauge, LinearLayout.LayoutParams(0, dp(188f), 1f))
        container.addView(row)

        container.addView(metricsGrid(listOf(
            "coolant" to "냉각수",
            "voltage" to "배터리",
            "economy" to "순간 연비",
            "load" to "엔진 부하",
            "throttle" to "스로틀",
            "map" to "MAP",
            "odometer" to "총 주행거리"
        )))
        container.addView(spacer(8f))
        val sparkCard = card()
        sparkCard.addView(label("RPM 추이", 11f, Palette.DIM))
        sparkline = LineChartView(this).apply {
            lineColor = Palette.ACCENT
            label = "RPM"
            showScale = true
        }
        sparkCard.addView(sparkline, LinearLayout.LayoutParams(MATCH_PARENT, dp(80f)))
        container.addView(sparkCard)
        return container
    }

    private fun buildDigitalMode(): LinearLayout {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val speedCard = card(20f)
        speedCard.gravity = Gravity.CENTER
        bigSpeed = label("0", 92f, Palette.TEXT, bold = true).apply { gravity = Gravity.CENTER }
        speedCard.addView(bigSpeed)
        speedCard.addView(label("km/h", 14f, Palette.DIM).apply { gravity = Gravity.CENTER })
        container.addView(speedCard)

        val rpmCard = card()
        rpmCard.addView(label("엔진 회전수", 11f, Palette.DIM))
        rpmBar = BarView(this).apply { configure("RPM", "rpm", 8000.0, 0, Palette.ACCENT) }
        rpmCard.addView(rpmBar)
        container.addView(spacer(8f))
        container.addView(rpmCard)

        container.addView(barCard("냉각수", "°C", 120.0, 0, 0x05, Palette.GREEN))
        container.addView(barCard("엔진 부하", "%", 100.0, 0, 0x04, Palette.ACCENT))
        container.addView(barCard("스로틀", "%", 100.0, 0, 0x11, Palette.ORANGE))
        container.addView(barCard("흡기 압력 (MAP)", "kPa", 255.0, 0, 0x0B, 0xFF7C9CFF.toInt()))
        container.addView(barCard("순간 연비", "km/L", 30.0, 1, -1, Palette.GREEN))
        return container
    }

    private fun barCard(title: String, unit: String, max: Double, decimals: Int, pid: Int, color: Int): LinearLayout {
        val box = card().apply { setPadding(dp(16f), dp(10f), dp(16f), dp(10f)) }
        val bar = BarView(this).apply { configure(title, unit, max, decimals, color) }
        bar.tag = pid
        bars[pid] = bar
        box.addView(bar)
        return box
    }

    private val bars = HashMap<Int, BarView>()

    private fun buildChartMode(): LinearLayout {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        chartRpm = chart(container, "엔진 회전수 (RPM)", Palette.ACCENT, 110f)
        chartSpeed = chart(container, "차속 (km/h)", Palette.ORANGE, 110f)
        chartLoad = chart(container, "엔진 부하 (%)", Palette.GREEN, 110f)
        return container
    }

    private fun chart(parent: LinearLayout, title: String, color: Int, height: Float): LineChartView {
        val box = card()
        box.addView(label(title, 11f, Palette.DIM))
        val chart = LineChartView(this).apply {
            lineColor = color
            label = title.substringBefore(" (")
        }
        box.addView(chart, LinearLayout.LayoutParams(MATCH_PARENT, dp(height)))
        parent.addView(box)
        parent.addView(spacer(8f))
        return chart
    }

    private fun metricsGrid(entries: List<Pair<String, String>>): LinearLayout {
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var index = 0
        while (index < entries.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (column in 0..1) {
                val entry = entries.getOrNull(index + column)
                if (entry == null) {
                    row.addView(android.view.View(this), LinearLayout.LayoutParams(0, 1, 1f))
                    continue
                }
                val metric = card(14f).apply { setPadding(dp(14f), dp(10f), dp(14f), dp(10f)) }
                metric.addView(label(entry.second, 11f, Palette.DIM))
                val valueView = label("—", 18f, Palette.TEXT, bold = true)
                values[entry.first] = valueView
                metric.addView(valueView)
                val lp = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
                if (column == 0) lp.marginEnd = dp(4f) else lp.marginStart = dp(4f)
                lp.topMargin = dp(4f)
                lp.bottomMargin = dp(4f)
                row.addView(metric, lp)
            }
            grid.addView(row)
            index += 2
        }
        return grid
    }

    private fun renderModes() {
        modeRow.removeAllViews()
        val names = listOf("아날로그 게이지", "디지털 & 바", "차트")
        names.forEachIndexed { index, name ->
            val chip = chip(name, Palette.ACCENT, active = mode == index) {
                mode = index
                renderModes()
            }
            val lp = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
            lp.marginEnd = dp(6f)
            modeRow.addView(chip, lp)
        }
        gaugeMode.visibility = if (mode == 0) LinearLayout.VISIBLE else LinearLayout.GONE
        digitalMode.visibility = if (mode == 1) LinearLayout.VISIBLE else LinearLayout.GONE
        chartMode.visibility = if (mode == 2) LinearLayout.VISIBLE else LinearLayout.GONE
    }

    override fun onVehicleSample(sample: Vehicle.Sample) {
        if (!::rpmGauge.isInitialized) return
        val rpm = sample.values[0x0C] ?: 0.0
        val speed = sample.values[0x0D] ?: 0.0
        rpmGauge.setValue(rpm)
        speedGauge.setValue(speed)
        if (::bigSpeed.isInitialized) bigSpeed.text = "%.0f".format(speed)
        if (::rpmBar.isInitialized) rpmBar.setValue(rpm)
        for ((pid, bar) in bars) {
            val value = if (pid == -1) sample.kilometersPerLiter ?: 0.0 else sample.values[pid] ?: 0.0
            bar.setValue(value)
        }
        values["coolant"]?.text = sample.values[0x05]?.let { "%.0f °C".format(it) } ?: "—"
        values["voltage"]?.text = sample.voltage?.let { "%.1f V".format(it) } ?: "—"
        values["economy"]?.text = sample.kilometersPerLiter?.let { "%.1f km/L".format(it) } ?: "—"
        values["load"]?.text = sample.values[0x04]?.let { "%.0f %%".format(it) } ?: "—"
        values["throttle"]?.text = sample.values[0x11]?.let { "%.0f %%".format(it) } ?: "—"
        values["map"]?.text = sample.values[0x0B]?.let { "%.0f kPa".format(it) } ?: "—"
        values["odometer"]?.text = sample.values[0xA6]?.let { "%,d km".format(it.toLong()) }
            ?: Vehicle.odometerKm?.let { "%,d km".format(it) } ?: "—"
        if (::sparkline.isInitialized) sparkline.setPoints(Vehicle.history(0x0C))
        if (::chartRpm.isInitialized) {
            chartRpm.setPoints(Vehicle.history(0x0C))
            chartSpeed.setPoints(Vehicle.history(0x0D))
            chartLoad.setPoints(Vehicle.history(0x04))
        }
    }
}
