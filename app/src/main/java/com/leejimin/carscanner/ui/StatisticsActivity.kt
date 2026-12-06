package com.leejimin.carscanner.ui

import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import com.leejimin.carscanner.core.CarSync
import com.leejimin.carscanner.core.Prefs
import com.leejimin.carscanner.core.Vehicle

/** Trip summary accumulated while the app is connected. */
class StatisticsActivity : CarActivity() {

    override val title: String = "주행 통계"
    override val subtitle: String = "트립 요약"

    private lateinit var clock: TextView
    private lateinit var distance: TextView
    private lateinit var averageSpeed: TextView
    private lateinit var maxSpeed: TextView
    private lateinit var maxRpm: TextView
    private lateinit var samples: TextView
    private lateinit var averageEconomy: TextView
    private lateinit var fuel: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            render()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreateScreen() {
        metricRow("주행 시간", "주행 거리").let { clock = it.first; distance = it.second }
        body.addView(spacer(8f))
        metricRow("평균 속도", "최고 속도").let { averageSpeed = it.first; maxSpeed = it.second }
        body.addView(spacer(8f))
        metricRow("평균 연비", "소모 연료").let { averageEconomy = it.first; fuel = it.second }
        body.addView(spacer(8f))
        metricRow("최고 RPM", "표본 수").let { maxRpm = it.first; samples = it.second }
        body.addView(spacer(14f))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(actionButton("지금 갱신", filled = false) { render() }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        actions.addView(hSpacer(8f))
        actions.addView(actionButton("트립 초기화", filled = false, accent = Palette.RED) { confirmReset() },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        body.addView(actions)
        body.addView(spacer(8f))
        body.addView(actionButton("이 주행을 가계부에 저장", filled = true) { saveToLedger() })
        body.addView(spacer(12f))
        body.addView(label("연결이 유지되는 동안 누적됩니다. 가계부에 연결해 두면 연결을 해제할 때 이 주행이 차계부로 자동 전송됩니다.", 11f, Palette.DIM))
        render()
    }

    private fun metricRow(leftTitle: String, rightTitle: String): Pair<TextView, TextView> {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val left = cell(leftTitle)
        val right = cell(rightTitle)
        row.addView(left.first, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(4f) })
        row.addView(right.first, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(4f) })
        body.addView(row)
        return left.second to right.second
    }

    private fun cell(title: String): Pair<LinearLayout, TextView> {
        val box = card(16f)
        box.addView(label(title, 11f, Palette.DIM))
        val value = label("—", 22f, Palette.TEXT, bold = true)
        box.addView(value)
        return box to value
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    private fun render() {
        if (!::clock.isInitialized) return
        val trip = Vehicle.trip
        val seconds = trip.elapsedSeconds.toLong()
        clock.text = "%02d:%02d:%02d".format(seconds / 3600, (seconds % 3600) / 60, seconds % 60)
        distance.text = "%.2f km".format(trip.distanceKm)
        averageSpeed.text = trip.averageSpeedKmh?.let { "%.0f km/h".format(it) } ?: "—"
        maxSpeed.text = "%.0f km/h".format(trip.maxSpeedKmh)
        maxRpm.text = "%.0f".format(trip.maxRpm)
        samples.text = "%d".format(trip.sampleCount)
        averageEconomy.text = trip.averageKilometersPerLiter?.let { "%.1f km/L".format(it) } ?: "—"
        fuel.text = "%.2f L".format(trip.fuelLiters)
    }

    private fun saveToLedger() {
        val prefs = Prefs(this)
        if (!CarSync.isLinked(this)) {
            toast("연결 설정에서 가계부와 먼저 연결해 주세요")
            return
        }
        if (prefs.carVehicleId <= 0) {
            toast("연결 설정에서 차량을 먼저 선택해 주세요")
            return
        }
        val snapshot = Vehicle.saveTripNow(this) ?: run {
            toast("저장할 주행이 없습니다")
            return
        }
        toast("주행 ${"%.1f".format(snapshot.distanceKm)}km를 저장합니다")
        Thread {
            val result = runCatching { CarSync.uploadPending(this) }.getOrNull()
            runOnUiThread {
                toast(
                    when {
                        result == null -> "전송하지 못했습니다. 다음에 다시 시도합니다"
                        result.sent > 0 -> "가계부에 저장했습니다"
                        result.error != null -> result.error ?: "전송 대기 중입니다"
                        else -> "전송 대기 중입니다"
                    }
                )
            }
        }.start()
    }

    private fun confirmReset() {
        AlertDialog.Builder(this)
            .setTitle("트립 초기화")
            .setMessage("주행 시간·거리·연비 누적을 모두 지웁니다. 계속할까요?")
            .setNegativeButton("취소", null)
            .setPositiveButton("초기화") { _, _ ->
                Vehicle.resetTrip()
                render()
                toast("트립을 초기화했습니다")
            }
            .show()
    }
}
