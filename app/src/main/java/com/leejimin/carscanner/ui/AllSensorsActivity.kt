package com.leejimin.carscanner.ui

import android.app.AlertDialog
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import com.leejimin.carscanner.core.PidRegistry
import com.leejimin.carscanner.core.Vehicle

/** Every PID the car advertises, read round-robin in the background. */
class AllSensorsActivity : CarActivity() {

    override val title: String = "모든 센서"
    override val subtitle: String = "지원 PID 전체"

    private val supported = LinkedHashSet<Int>()
    private val rows = HashMap<Int, TextView>()
    private val histories = HashMap<Int, ArrayDeque<Float>>()
    private val latestValues = HashMap<Int, Double>()
    private var poller: Thread? = null
    @Volatile private var polling = false
    private lateinit var progressView: TextView

    override fun onCreateScreen() {
        val session = Vehicle.session
        if (session == null || !Vehicle.isReady()) {
            body.addView(emptyState("어댑터가 연결되어 있지 않습니다. 먼저 차량에 연결해 주세요.", "홈으로") { finish() })
            return
        }
        supported.addAll(session.supportedPids.sorted())
        progressView = label("스캔 준비", 11f, Palette.DIM)
        body.addView(progressView)
        body.addView(spacer(8f))

        val list = card()
        if (supported.isEmpty()) {
            list.addView(label("이 차량은 지원 PID를 보고하지 않았습니다", 13f, Palette.DIM))
        }
        for (pid in supported) {
            val def = PidRegistry.def(pid)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4f), dp(9f), dp(4f), dp(9f))
                isClickable = true
                setOnClickListener { showChart(pid) }
            }
            val nameBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            nameBox.addView(label(def?.name ?: "PID 0x%02X".format(pid), 13f, Palette.TEXT))
            nameBox.addView(label("PID 0x%02X · %s".format(pid, def?.group ?: "기타"), 10f, Palette.DIM))
            row.addView(nameBox, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            val value = label("—", 14f, Palette.ACCENT, bold = true)
            value.gravity = Gravity.END
            row.addView(value)
            rows[pid] = value
            list.addView(row)
            list.addView(android.view.View(this).apply {
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(1f))
                setBackgroundColor(0x14FFFFFF)
            })
        }
        body.addView(list)
        body.addView(spacer(10f))
        body.addView(label("실시간 데이터 화면보다 느린 주기로 전체 PID를 순환 조회합니다.", 11f, Palette.DIM))
    }

    override fun onResume() {
        super.onResume()
        if (supported.isNotEmpty()) startPolling()
    }

    override fun onPause() {
        polling = false
        poller?.interrupt()
        super.onPause()
    }

    private fun startPolling() {
        if (poller?.isAlive == true) return
        polling = true
        poller = Thread({
            val session = Vehicle.session ?: return@Thread
            val vin = try { session.readVin() } catch (_: Exception) { null }
            if (vin != null) runOnUiThread {
                if (::progressView.isInitialized) progressView.text = "VIN $vin · PID ${supported.size}개 스캔 중"
            }
            var sweep = 0
            while (polling) {
                var scanned = 0
                if (Vehicle.session !== session) break
                for (pid in supported) {
                    if (!polling) break
                    val value = try { session.readPid(pid) } catch (_: Exception) { null }
                    if (value != null) {
                        scanned++
                        runOnUiThread { record(pid, value) }
                    }
                }
                sweep++
                runOnUiThread {
                    if (::progressView.isInitialized && vin == null) {
                        progressView.text = "스캔 ${sweep}회차 · ${supported.size}개 PID 중 ${scanned}개 응답"
                    }
                }
            }
        }, "all-sensors").also { it.isDaemon = true; it.start() }
    }

    private fun record(pid: Int, value: Double) {
        latestValues[pid] = value
        rows[pid]?.text = PidRegistry.display(pid, value)
        val deque = histories.getOrPut(pid) { ArrayDeque<Float>() }
        deque.addLast(value.toFloat())
        while (deque.size > 120) deque.removeFirst()
    }

    private fun showChart(pid: Int) {
        val def = PidRegistry.def(pid)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(16f), dp(20f), dp(8f))
        }
        container.addView(label(def?.name ?: "PID 0x%02X".format(pid), 13f, Palette.DIM))
        container.addView(label(latestValues[pid]?.let { def?.display(it) ?: "%.2f".format(it) } ?: "—",
            30f, Palette.TEXT, bold = true))
        val chart = LineChartView(this).apply { lineColor = Palette.ACCENT; label = def?.unit ?: "" }
        container.addView(chart, LinearLayout.LayoutParams(MATCH_PARENT, dp(150f)))
        val history = histories[pid]?.toList().orEmpty()
        chart.setPoints(history)
        container.addView(label("이 화면에서 수집한 ${history.size}개 샘플 · 탭을 닫아도 값은 계속 갱신됩니다", 10f, Palette.DIM))
        AlertDialog.Builder(this).setView(container).setPositiveButton("닫기", null).show()
    }
}
