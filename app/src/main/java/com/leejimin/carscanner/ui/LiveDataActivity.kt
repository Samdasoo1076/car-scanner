package com.leejimin.carscanner.ui

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import com.leejimin.carscanner.core.PidRegistry
import com.leejimin.carscanner.core.Vehicle

/** Live sensor list with tap-to-chart and CSV logging of the drive. */
class LiveDataActivity : CarActivity() {

    override val title: String = "실시간 데이터"
    override val subtitle: String = "센서 목록 · CSV 녹화"

    private data class Sensor(val key: Int, val name: String, val unit: String, val decimals: Int)

    private val sensors = listOf(
        Sensor(0x0C, "엔진 회전수", "RPM", 0),
        Sensor(0x0D, "차속", "km/h", 0),
        Sensor(0x05, "냉각수 온도", "°C", 0),
        Sensor(0x0F, "흡기 온도", "°C", 0),
        Sensor(0x0B, "흡기 매니폴드 압력", "kPa", 0),
        Sensor(0x10, "공기 유량 (MAF)", "g/s", 2),
        Sensor(0x11, "스로틀 위치", "%", 1),
        Sensor(0x04, "엔진 부하", "%", 1),
        Sensor(0x0E, "점화 시기 진각", "°", 1),
        Sensor(0x06, "단기 연료 트림", "%", 1),
        Sensor(0x07, "장기 연료 트림", "%", 1),
        Sensor(0x2F, "연료 탱크 잔량", "%", 1),
        Sensor(0x14, "O2 센서 (B1S1)", "V", 3),
        Sensor(0x1F, "시동 후 경과 시간", "s", 0),
        Sensor(Vehicle.Key.VOLTAGE, "배터리 전압", "V", 2),
        Sensor(Vehicle.Key.INSTANT_KM_L, "순간 연비", "km/L", 1),
        Sensor(Vehicle.Key.LITERS_PER_100, "연비 (L/100km)", "L/100km", 1),
        Sensor(Vehicle.Key.POWER_HP, "추정 출력", "HP", 0)
    )

    private val rowValues = HashMap<Int, TextView>()
    private lateinit var recordStatus: TextView
    private lateinit var recordButton: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            updateRecordingLabel()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreateScreen() {
        body.addView(buildRecordCard())
        body.addView(spacer(10f))
        body.addView(label("센서를 누르면 실시간 차트가 열립니다", 11f, Palette.DIM))
        body.addView(spacer(6f))

        val list = card()
        sensors.forEachIndexed { index, sensor ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4f), dp(11f), dp(4f), dp(11f))
                isClickable = true
                setOnClickListener { showChart(sensor) }
            }
            row.addView(label(sensor.name, 13f, Palette.DIM), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            val value = label("—", 15f, Palette.TEXT, bold = true)
            value.gravity = Gravity.END
            row.addView(value)
            rowValues[sensor.key] = value
            list.addView(row)
            if (index < sensors.size - 1) {
                list.addView(android.view.View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(1f))
                    setBackgroundColor(0x14FFFFFF)
                })
            }
        }
        body.addView(list)
        body.addView(spacer(10f))
        body.addView(label("연비는 MAF가 있으면 MAF로, 없으면 MAP·RPM·흡기온 기반 Speed-Density로 계산합니다 (배기량은 설정에서 변경).", 11f, Palette.DIM))
    }

    private fun buildRecordCard(): LinearLayout {
        val card = card(16f)
        val title = label("주행 데이터 녹화 (CSV)", 13f, Palette.TEXT, bold = true)
        card.addView(title)
        recordStatus = label(if (Vehicle.isRecording()) "녹화 중" else "대기 중 · 녹화를 시작하면 초당 약 4행이 기록됩니다", 11f, Palette.DIM)
        card.addView(recordStatus)
        card.addView(spacer(8f))
        recordButton = actionButton(if (Vehicle.isRecording()) "녹화 중지" else "녹화 시작", filled = true) {
            toggleRecording()
        }
        card.addView(recordButton)
        return card
    }

    private fun toggleRecording() {
        if (Vehicle.isRecording()) {
            val info = Vehicle.stopRecording(this)
            recordButton.text = "녹화 시작"
            updateRecordingLabel()
            if (info == null) {
                toast("녹화 정보를 찾지 못했습니다")
                return
            }
            val builder = AlertDialog.Builder(this)
                .setTitle("CSV 저장 완료")
                .setMessage("${info.rows}행 · ${info.seconds}초\n${info.displayPath}")
                .setPositiveButton("확인", null)
            if (info.uri != null) {
                builder.setNeutralButton("공유") { _, _ -> share(info.uri) }
            }
            builder.show()
        } else {
            if (!Vehicle.isReady()) {
                toast("어댑터에 연결된 뒤 녹화할 수 있습니다")
                return
            }
            if (Vehicle.startRecording(this)) {
                recordButton.text = "녹화 중지"
                updateRecordingLabel()
            } else {
                toast("녹화를 시작하지 못했습니다")
            }
        }
    }

    private fun share(uri: android.net.Uri) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "CSV 공유"))
    }

    private fun updateRecordingLabel() {
        if (!::recordStatus.isInitialized) return
        recordStatus.text = if (Vehicle.isRecording()) {
            val seconds = Vehicle.recordingSeconds()
            "녹화 중 · %02d:%02d · %d행".format(seconds / 60, seconds % 60, Vehicle.recordingRows())
        } else {
            "대기 중 · 녹화를 시작하면 초당 약 4행이 기록됩니다"
        }
    }

    private fun showChart(sensor: Sensor) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(16f), dp(20f), dp(8f))
        }
        container.addView(label(sensor.name, 13f, Palette.DIM))
        val big = label("—", 30f, Palette.TEXT, bold = true)
        container.addView(big)
        val chart = LineChartView(this).apply {
            lineColor = Palette.ACCENT
            label = sensor.unit
        }
        container.addView(chart, LinearLayout.LayoutParams(MATCH_PARENT, dp(160f)))
        val history = Vehicle.history(sensor.key)
        chart.setPoints(history)
        val sample = lastSample
        big.text = sample?.let { format(sensor, it) } ?: "—"
        container.addView(label("최근 ${history.size}개 샘플 · 실시간 값은 목록에서 계속 갱신됩니다", 10f, Palette.DIM))
        AlertDialog.Builder(this)
            .setView(container)
            .setPositiveButton("닫기", null)
            .show()
    }

    private var lastSample: Vehicle.Sample? = null

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
        recordButton.text = if (Vehicle.isRecording()) "녹화 중지" else "녹화 시작"
        updateRecordingLabel()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    override fun onVehicleSample(sample: Vehicle.Sample) {
        lastSample = sample
        for (sensor in sensors) {
            rowValues[sensor.key]?.text = format(sensor, sample)
        }
    }

    private fun format(sensor: Sensor, sample: Vehicle.Sample): String {
        val raw = when (sensor.key) {
            Vehicle.Key.VOLTAGE -> sample.voltage
            Vehicle.Key.INSTANT_KM_L -> sample.kilometersPerLiter
            Vehicle.Key.LITERS_PER_100 -> sample.litersPer100Km
            Vehicle.Key.POWER_HP -> sample.horsepower
            else -> sample.values[sensor.key]
        } ?: return "—"
        return when (sensor.decimals) {
            0 -> "%.0f %s".format(raw, sensor.unit)
            else -> "%.${sensor.decimals}f %s".format(raw, sensor.unit)
        }
    }
}
