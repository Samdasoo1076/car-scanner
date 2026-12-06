package com.leejimin.carscanner.ui

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import com.leejimin.carscanner.core.AccelerationTimer
import com.leejimin.carscanner.core.Prefs
import com.leejimin.carscanner.core.Vehicle

/** 0-60 / 0-100 km/h and 0-200 / 0-400 m with automatic launch detection. */
class AccelerationActivity : CarActivity() {

    override val title: String = "가속 테스트"
    override val subtitle: String = "0-60 · 0-100 · 0-200m · 0-400m"

    private val timer = AccelerationTimer()
    private lateinit var prefs: Prefs
    private lateinit var bigTime: TextView
    private lateinit var stateText: TextView
    private lateinit var bestText: TextView
    private lateinit var startButton: TextView
    private val results = LinkedHashMap<AccelerationTimer.Test, TextView>()
    private var savedRun = false
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            renderTime()
            handler.postDelayed(this, 100)
        }
    }

    override fun onCreateScreen() {
        prefs = Prefs(this)
        val stage = card(20f).apply { gravity = Gravity.CENTER }
        val progress = timer.progress()
        bigTime = label(format(progress.elapsedSeconds), 62f, Palette.TEXT, bold = true).apply { gravity = Gravity.CENTER }
        stage.addView(bigTime)
        stateText = label("대기 중", 13f, Palette.DIM).apply { gravity = Gravity.CENTER }
        stage.addView(stateText)
        body.addView(stage)
        body.addView(spacer(10f))

        startButton = actionButton("측정 시작 (출발 대기)", filled = true) { toggle() }
        body.addView(startButton)
        body.addView(spacer(12f))

        val list = card()
        list.addView(label("이번 측정", 11f, Palette.DIM))
        for (test in AccelerationTimer.Test.values()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(9f), 0, dp(9f))
            }
            row.addView(label(test.label, 14f, Palette.TEXT), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            val value = label("—", 18f, Palette.ACCENT, bold = true, mono = true)
            results[test] = value
            row.addView(value)
            list.addView(row)
        }
        body.addView(list)
        body.addView(spacer(10f))

        val best = card()
        best.addView(label("최고 기록", 11f, Palette.DIM))
        bestText = label("", 13f, Palette.TEXT)
        best.addView(bestText)
        body.addView(best)
        body.addView(spacer(12f))
        body.addView(label("정지 상태에서 [측정 시작]을 누른 뒤 출발하면 1 km/h 시점을 자동 감지해 타이머가 시작됩니다. 데모 모드에서는 46초 주행 루프로 반복 측정할 수 있습니다.", 11f, Palette.DIM))
        if (!Vehicle.isReady()) {
            body.addView(spacer(8f))
            body.addView(emptyState("연결되면 속도 데이터로 자동 측정됩니다. 홈에서 연결하거나 데모 모드를 켜 주세요.", "홈으로") { finish() })
        }
        renderBest()
        renderResults(timer.progress())
    }

    private fun toggle() {
        when (timer.currentState) {
            AccelerationTimer.State.ARMED, AccelerationTimer.State.RUNNING -> {
                timer.cancel()
                stateText.text = "취소됨"
                startButton.text = "측정 시작 (출발 대기)"
                renderResults(timer.progress())
            }
            else -> {
                timer.arm(SystemClock.elapsedRealtime())
                savedRun = false
                stateText.text = "출발 대기 중… 움직이면 자동 시작"
                startButton.text = "취소"
                renderResults(timer.progress())
            }
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    override fun onVehicleSample(sample: Vehicle.Sample) {
        val speed = sample.values[0x0D]
        if (speed == null) {
            if (!Vehicle.status.demo) stateText.text = "차속 PID(010D) 응답이 없습니다"
            return
        }
        val progress = timer.update(speed, SystemClock.elapsedRealtime())
        renderResults(progress)
        when (progress.state) {
            AccelerationTimer.State.RUNNING -> {
                stateText.text = "측정 중 · %.0f km/h".format(speed)
                startButton.text = "취소"
            }
            AccelerationTimer.State.ARMED -> {
                stateText.text = "출발 대기 중… 움직이면 자동 시작"
            }
            AccelerationTimer.State.DONE -> {
                stateText.text = "측정 완료"
                startButton.text = "다시 측정"
                if (!savedRun) {
                    savedRun = true
                    for ((test, seconds) in progress.results) prefs.saveBest(test, seconds)
                    renderBest()
                }
            }
            else -> Unit
        }
    }

    private fun renderTime() {
        if (!::bigTime.isInitialized) return
        val progress = timer.progress()
        bigTime.text = format(progress.elapsedSeconds)
    }

    private fun renderResults(progress: AccelerationTimer.Progress) {
        for (test in AccelerationTimer.Test.values()) {
            val seconds = progress.results[test]
            results[test]?.text = if (seconds == null) "—" else "%.2f s".format(seconds)
        }
        bigTime.text = format(progress.elapsedSeconds)
    }

    private fun renderBest() {
        if (!::bestText.isInitialized) return
        val lines = AccelerationTimer.Test.values().map { test ->
            val best = prefs.bestResult(test)
            "${test.label}  " + (best?.let { "%.2f s".format(it) } ?: "—")
        }
        bestText.text = lines.joinToString("\n")
    }

    private fun format(seconds: Double): String = if (seconds <= 0.0) "0.00 s" else "%.2f s".format(seconds)
}
