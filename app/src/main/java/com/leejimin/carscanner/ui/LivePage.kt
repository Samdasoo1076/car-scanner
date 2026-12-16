package com.leejimin.carscanner.ui

import android.app.AlertDialog
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.leejimin.carscanner.core.AccelerationTimer
import com.leejimin.carscanner.core.CarSync
import com.leejimin.carscanner.core.PidRegistry
import com.leejimin.carscanner.core.Prefs
import com.leejimin.carscanner.core.Vehicle

/**
 * 2번 탭 — 주행·센서.
 *
 * 세그먼트 탭으로 실시간 센서(CSV 녹화), 주행 통계, 가속 테스트, 전체 PID(검색)를 오간다.
 */
class LivePage(host: MainActivity) : TabPage(host) {

    private data class Sensor(val key: Int, val name: String, val unit: String, val decimals: Int)

    private val sensors = listOf(
        Sensor(0x0C, "엔진 회전수", "RPM", 0),
        Sensor(0x0D, "차속", "km/h", 0),
        Sensor(0x05, "냉각수 온도", "°C", 0),
        Sensor(0x0F, "흡기 온도", "°C", 0),
        Sensor(0x0B, "흡기 매니폴드 압력", "kPa", 0),
        Sensor(0x10, "공기 유량 (MAF)", "g/s", 1),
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

    private lateinit var seg: SegBar
    private lateinit var sensorsPane: LinearLayout
    private lateinit var statsPane: LinearLayout
    private lateinit var accelPane: LinearLayout
    private lateinit var pidsPane: LinearLayout

    private val sensorRows = HashMap<Int, RowHandle>()
    private lateinit var recordAction: TextView
    private lateinit var recordStatus: TextView

    private lateinit var statFigure: TextView
    private lateinit var statMeta: TextView
    private lateinit var statMaxSpeed: TextView
    private lateinit var statMaxRpm: TextView
    private lateinit var statAvgFuel: TextView
    private lateinit var statFuel: TextView
    private lateinit var statCost: TextView
    private lateinit var statSamples: TextView

    private val accel = AccelerationTimer()
    private lateinit var accelFigure: TextView
    private lateinit var accelStatus: TextView
    private lateinit var accelButton: TextView
    private val accelRows = LinkedHashMap<AccelerationTimer.Test, TextView>()
    private lateinit var accelBest: TextView
    private var accelSaved = false

    private lateinit var pidSearch: EditText
    private lateinit var pidGroup: ListGroup
    private val pidRows = ArrayList<Triple<Int, String, RowHandle>>()
    private val pidDividers = HashMap<Int, View>()
    private lateinit var pidEmpty: TextView
    private var pidsBuilt = false

    private val prefs by lazy { Prefs(host) }
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            refreshRecording()
            refreshStats()
            refreshAccelClock()
            handler.postDelayed(this, 1000)
        }
    }

    override fun buildInto(column: LinearLayout) {
        seg = SegBar(host)
        seg.setItems(listOf("실시간 센서", "주행 통계", "가속 테스트", "전체 PID"))
        seg.onSelect = { index -> showPane(index) }
        column.addView(seg)
        sensorsPane = buildSensors().also { column.addView(it) }
        statsPane = buildStats().also {
            it.visibility = LinearLayout.GONE
            column.addView(it)
        }
        accelPane = buildAccel().also {
            it.visibility = LinearLayout.GONE
            column.addView(it)
        }
        pidsPane = buildPids().also {
            it.visibility = LinearLayout.GONE
            column.addView(it)
        }
    }

    private fun showPane(index: Int) {
        sensorsPane.visibility = if (index == 0) LinearLayout.VISIBLE else LinearLayout.GONE
        statsPane.visibility = if (index == 1) LinearLayout.VISIBLE else LinearLayout.GONE
        accelPane.visibility = if (index == 2) LinearLayout.VISIBLE else LinearLayout.GONE
        pidsPane.visibility = if (index == 3) LinearLayout.VISIBLE else LinearLayout.GONE
        if (index == 1) refreshStats()
        if (index == 3) ensurePidRows()
    }

    // ------------------------------------------------------------------ 실시간 센서

    private fun buildSensors(): LinearLayout {
        val pane = VStack(host)
        recordAction = label(if (Vehicle.isRecording()) "■ 녹화 중지" else "● CSV 녹화 시작", 12f, Palette.ACCENT, bold = true).apply {
            isClickable = true
            setPadding(dp(4f), dp(4f), 0, dp(4f))
            setOnClickListener { toggleRecording() }
        }
        val header = sectionHeader("라이브 OBD2 센서")
        header.addView(recordAction)
        pane.addView(header)
        recordStatus = label("대기 중 · 녹화하면 초당 약 4행을 저장합니다", 11f, Palette.MUTED).apply {
            setPadding(dp(16f), 0, dp(16f), dp(8f))
        }
        pane.addView(recordStatus)
        val group = listGroup()
        for (sensor in sensors) {
            val handle = stateRow(
                sensor.name,
                sub = "PID %s".format(if (sensor.key > 0xFFFF) "내부" else "0x%02X".format(sensor.key)),
                value = "—",
                unit = sensor.unit
            ) { showChart(sensor) }
            sensorRows[sensor.key] = handle
            group.row(handle.view)
        }
        pane.addView(group)
        pane.addView(label("센서를 누르면 실시간 차트가 열립니다. 연비는 MAF가 있으면 MAF로, 없으면 MAP·RPM·흡기온 기반으로 계산합니다.", 11f, Palette.MUTED).apply {
            setPadding(dp(16f), dp(12f), dp(16f), 0)
        })
        return pane
    }

    private fun toggleRecording() {
        if (Vehicle.isRecording()) {
            val info = Vehicle.stopRecording(host) ?: run {
                toast("녹화 정보를 찾지 못했습니다")
                return
            }
            val builder = AlertDialog.Builder(host)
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
            if (!Vehicle.startRecording(host)) {
                toast("녹화를 시작하지 못했습니다")
                return
            }
        }
        refreshRecording()
    }

    private fun share(uri: android.net.Uri) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        host.startActivity(Intent.createChooser(intent, "CSV 공유"))
    }

    private fun refreshRecording() {
        if (!::recordAction.isInitialized) return
        if (Vehicle.isRecording()) {
            val seconds = Vehicle.recordingSeconds()
            recordAction.text = "■ 녹화 중지 · %02d:%02d".format(seconds / 60, seconds % 60)
            recordAction.setTextColor(Palette.RED)
            recordStatus.text = "녹화 중 · ${Vehicle.recordingRows()}행 · 중지하면 Downloads/CarScanner 에 CSV로 저장됩니다"
        } else {
            recordAction.text = "● CSV 녹화 시작"
            recordAction.setTextColor(Palette.ACCENT)
            recordStatus.text = "대기 중 · 녹화하면 초당 약 4행을 저장합니다"
        }
    }

    private fun showChart(sensor: Sensor) {
        val dialogColumn = VStack(host).apply {
            setPadding(dp(20f), dp(16f), dp(20f), dp(8f))
        }
        dialogColumn.addView(label(sensor.name, 12f, Palette.DIM))
        val big = label("—", 28f, Palette.TEXT, bold = true)
        dialogColumn.addView(big)
        val spark = SparkView(host).apply { lineColor = Palette.ACCENT }
        dialogColumn.addView(spark, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(150f)))
        val history = Vehicle.history(sensor.key)
        spark.setPoints(history)
        big.text = format(sensor, lastSample)
        dialogColumn.addView(label("최근 ${history.size}개 샘플 · 목록의 값은 계속 갱신됩니다", 10f, Palette.MUTED))
        AlertDialog.Builder(host).setView(dialogColumn).setPositiveButton("닫기", null).show()
    }

    // ------------------------------------------------------------------ 주행 통계

    private fun buildStats(): LinearLayout {
        val pane = VStack(host)
        val hero = HeroBlock(host).apply {
            kicker.text = "이번 트립 주행 요약"
            figure.text = "0.0 km"
            meta.text = "주행을 시작하면 쌓입니다"
        }
        statFigure = hero.figure
        statMeta = hero.meta
        pane.addView(hero)
        pane.addView(hairline())
        val group = listGroup()
        val maxSpeed = stateRow("최고 속도", value = "—", unit = "km/h")
        val maxRpm = stateRow("최고 RPM", value = "—", unit = "rpm")
        val avgFuel = stateRow("평균 연비", value = "—", unit = "km/L")
        val fuel = stateRow("소모 연료량", value = "—", unit = "L")
        val cost = stateRow("예상 유류비 (1,650원/L)", value = "—", unit = "원")
        val samples = stateRow("표본 수", sub = "연결 중 누적", value = "—")
        statMaxSpeed = maxSpeed.value!!
        statMaxRpm = maxRpm.value!!
        statAvgFuel = avgFuel.value!!
        statFuel = fuel.value!!
        statCost = cost.value!!
        statSamples = samples.value!!
        group.row(maxSpeed.view).row(maxRpm.view).row(avgFuel.view).row(fuel.view).row(cost.view).row(samples.view)
        pane.addView(group)
        val actions = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16f), dp(14f), dp(16f), 0)
        }
        actions.addView(pillButton("트립 초기화", PillKind.OUTLINE) { confirmReset() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(5f) })
        actions.addView(pillButton("가계부로 저장", PillKind.ACCENT) { saveTrip() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(5f) })
        pane.addView(actions)
        pane.addView(label("연결이 유지되는 동안 누적됩니다. 가계부에 연결해 두면 연결을 해제할 때 이 주행이 차계부로 자동 전송됩니다.", 11f, Palette.MUTED).apply {
            setPadding(dp(16f), dp(12f), dp(16f), 0)
        })
        return pane
    }

    private fun refreshStats() {
        if (!::statFigure.isInitialized) return
        val trip = Vehicle.trip
        val minutes = (trip.elapsedSeconds / 60).toInt()
        statFigure.text = "%.1f km".format(trip.distanceKm)
        val average = trip.averageSpeedKmh?.let { "평균 %.0f km/h".format(it) } ?: "평균 —"
        statMeta.text = "주행 시간 ${minutes}분 · $average"
        statMaxSpeed.text = "%.0f".format(trip.maxSpeedKmh)
        statMaxRpm.text = "%,.0f".format(trip.maxRpm)
        statAvgFuel.text = trip.averageKilometersPerLiter?.let { "%.1f".format(it) } ?: "—"
        statFuel.text = "%.2f".format(trip.fuelLiters)
        statCost.text = "%,.0f".format(trip.fuelLiters * 1650)
        statSamples.text = "%,d".format(trip.sampleCount)
    }

    private fun confirmReset() {
        confirmDialog("트립 초기화", "주행 시간·거리·연비 누적을 모두 지웁니다. 계속할까요?", "초기화") {
            Vehicle.resetTrip()
            refreshStats()
            toast("트립을 초기화했습니다")
        }
    }

    private fun saveTrip() {
        if (!CarSync.isLinked(host)) {
            toast("진단·설정 탭에서 가계부와 먼저 연결해 주세요")
            return
        }
        if (prefs.carVehicleId <= 0) {
            toast("진단·설정 탭에서 차량을 먼저 선택해 주세요")
            return
        }
        val snapshot = Vehicle.saveTripNow(host) ?: run {
            toast("저장할 주행이 없습니다")
            return
        }
        toast("주행 %.1fkm를 저장합니다".format(snapshot.distanceKm))
        Thread {
            val result = runCatching { CarSync.uploadPending(host) }.getOrNull()
            handler.post {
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

    // ------------------------------------------------------------------ 가속 테스트

    private fun buildAccel(): LinearLayout {
        val pane = VStack(host)
        val hero = HeroBlock(host).apply { kicker.text = "가속 타이머 (0–100 km/h)" }
        accelFigure = hero.figure
        accelFigure.text = "0.00 s"
        accelStatus = hero.meta
        accelStatus.text = "정지 상태에서 출발하면 자동으로 측정합니다"
        accelButton = pillButton("시작", PillKind.ACCENT) { toggleAccel() }
        hero.addView(accelButton)
        pane.addView(hero)
        pane.addView(hairline())
        val group = listGroup()
        for (test in AccelerationTimer.Test.values()) {
            val handle = stateRow(test.label, sub = if (test.targetDistanceM != null) "거리 구간" else "시내 가속 구간", value = "—")
            accelRows[test] = handle.value!!
            group.row(handle.view)
        }
        pane.addView(group)
        pane.addView(sectionHeader("최고 기록"))
        accelBest = label("", 13f, Palette.TEXT)
        pane.addView(accelBest, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(16f), 0, dp(16f), dp(8f))
        })
        pane.addView(label("정지 상태에서 [시작]을 누른 뒤 출발하면 1 km/h 시점을 자동 감지해 타이머가 시작됩니다.", 11f, Palette.MUTED).apply {
            setPadding(dp(16f), dp(6f), dp(16f), 0)
        })
        renderAccelBest()
        return pane
    }

    private fun toggleAccel() {
        when (accel.currentState) {
            AccelerationTimer.State.ARMED, AccelerationTimer.State.RUNNING -> {
                accel.cancel()
                accelStatus.text = "취소됨"
                accelButton.text = "시작"
            }
            else -> {
                accel.arm(SystemClock.elapsedRealtime())
                accelSaved = false
                accelStatus.text = "출발 대기 중… 움직이면 자동 시작"
                accelButton.text = "취소"
                renderAccel(accel.progress())
            }
        }
    }

    private fun renderAccel(progress: AccelerationTimer.Progress) {
        accelFigure.text = if (progress.elapsedSeconds <= 0.0) "0.00 s" else "%.2f s".format(progress.elapsedSeconds)
        for (test in AccelerationTimer.Test.values()) {
            val seconds = progress.results[test]
            accelRows[test]?.text = if (seconds == null) "—" else "%.2f s".format(seconds)
        }
    }

    private fun renderAccelBest() {
        if (!::accelBest.isInitialized) return
        accelBest.text = AccelerationTimer.Test.values().joinToString("\n") { test ->
            val best = prefs.bestResult(test)
            "${test.label}  " + (best?.let { "%.2f s".format(it) } ?: "—")
        }
    }

    private fun refreshAccelClock() {
        if (!::accelFigure.isInitialized) return
        val progress = accel.progress()
        if (progress.state == AccelerationTimer.State.RUNNING || progress.state == AccelerationTimer.State.DONE) {
            renderAccel(progress)
        }
    }

    // ------------------------------------------------------------------ 전체 PID

    private fun buildPids(): LinearLayout {
        val pane = VStack(host)
        val searchRow = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
        }
        searchRow.addView(IconView(host, Icon.SEARCH).apply { tint = Palette.MUTED }, LinearLayout.LayoutParams(dp(16f), dp(16f)).apply { marginEnd = dp(10f) })
        pidSearch = editText("PID 번호 또는 센서명 검색 (예: 010C, 냉각수)", "").apply {
            background = null
            setPadding(0, dp(2f), 0, dp(2f))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = filterPids(s?.toString().orEmpty())
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        searchRow.addView(pidSearch, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        pane.addView(searchRow)
        pane.addView(hairline())
        pidGroup = listGroup()
        pane.addView(pidGroup)
        pidEmpty = label("연결하면 이 차가 지원하는 PID를 보여 줍니다.", 12f, Palette.MUTED).apply {
            setPadding(dp(16f), dp(16f), dp(16f), 0)
        }
        pane.addView(pidEmpty)
        pane.addView(label("목록의 값은 폴링이 순환 조회한 마지막 값입니다. 자주 읽지 않는 PID는 표시가 늦을 수 있습니다.", 11f, Palette.MUTED).apply {
            setPadding(dp(16f), dp(12f), dp(16f), 0)
        })
        return pane
    }

    private fun ensurePidRows() {
        if (pidsBuilt) return
        val supported = Vehicle.session?.supportedPids?.sorted().orEmpty()
        if (supported.isEmpty()) return
        pidsBuilt = true
        pidEmpty.visibility = LinearLayout.GONE
        for (pid in supported) {
            val handle = stateRow(
                PidRegistry.name(pid),
                sub = "PID 0x%02X".format(pid),
                value = "—",
                chevron = true,
                onClick = { showPidChart(pid) }
            )
            pidGroup.addView(
                handle.view,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
            val divider = View(host).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1f))
                setBackgroundColor(Palette.BORDER)
            }
            pidGroup.addView(divider)
            // "냉각수", "0105", "0x05" 어느 쪽으로 쳐도 찾히게 한다.
            val haystack = PidRegistry.name(pid).lowercase() + " 0x%02x".format(pid) + " 01%02x".format(pid)
            pidRows.add(Triple(pid, haystack, handle))
            pidDividers[pid] = divider
        }
        filterPids(pidSearch.text?.toString().orEmpty())
    }

    private fun showPidChart(pid: Int) {
        val column = VStack(host).apply { setPadding(dp(20f), dp(16f), dp(20f), dp(8f)) }
        column.addView(label(PidRegistry.name(pid), 12f, Palette.DIM))
        column.addView(label("PID 0x%02X".format(pid), 10f, Palette.MUTED))
        val big = label(Vehicle.latestValue(pid)?.let { PidRegistry.display(pid, it) } ?: "—", 26f, Palette.TEXT, bold = true)
        column.addView(big)
        val spark = SparkView(host).apply { lineColor = Palette.ACCENT }
        column.addView(spark, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(150f)))
        val history = Vehicle.history(pid)
        spark.setPoints(history)
        column.addView(label("최근 ${history.size}개 샘플", 10f, Palette.MUTED))
        AlertDialog.Builder(host).setView(column).setPositiveButton("닫기", null).show()
    }

    private fun filterPids(query: String) {
        if (pidRows.isEmpty()) return
        val needle = query.trim().lowercase()
        for ((pid, haystack, handle) in pidRows) {
            val visible = needle.isEmpty() || haystack.contains(needle)
            handle.view.visibility = if (visible) View.VISIBLE else View.GONE
            pidDividers[pid]?.visibility = if (visible) View.VISIBLE else View.GONE
        }
    }

    // ------------------------------------------------------------------ 샘플 반영

    private var lastSample: Vehicle.Sample? = null

    override fun onSample(sample: Vehicle.Sample) {
        lastSample = sample
        for (sensor in sensors) {
            sensorRows[sensor.key]?.value?.text = format(sensor, sample)
        }
        for ((pid, _, handle) in pidRows) {
            val value = Vehicle.latestValue(pid)
            handle.value?.text = value?.let { PidRegistry.display(pid, it) } ?: "—"
        }
        if (!::accelFigure.isInitialized) return
        val speed = sample.values[0x0D] ?: return
        val progress = accel.update(speed, SystemClock.elapsedRealtime())
        renderAccel(progress)
        when (progress.state) {
            AccelerationTimer.State.RUNNING -> {
                accelStatus.text = "측정 중 · %.0f km/h".format(speed)
                accelButton.text = "취소"
            }
            AccelerationTimer.State.ARMED -> accelStatus.text = "출발 대기 중… 움직이면 자동 시작"
            AccelerationTimer.State.DONE -> {
                accelStatus.text = "측정 완료"
                accelButton.text = "다시 측정"
                if (!accelSaved) {
                    accelSaved = true
                    for ((test, seconds) in progress.results) prefs.saveBest(test, seconds)
                    renderAccelBest()
                }
            }
            AccelerationTimer.State.IDLE -> Unit
        }
    }

    private fun format(sensor: Sensor, sample: Vehicle.Sample?): String {
        val raw = when (sensor.key) {
            Vehicle.Key.VOLTAGE -> sample?.voltage
            Vehicle.Key.INSTANT_KM_L -> sample?.kilometersPerLiter
            Vehicle.Key.LITERS_PER_100 -> sample?.litersPer100Km
            Vehicle.Key.POWER_HP -> sample?.horsepower
            else -> sample?.values?.get(sensor.key)
        } ?: return "—"
        return if (sensor.decimals == 0) "%.0f".format(raw) else "%.${sensor.decimals}f".format(raw)
    }

    override fun onShown() {
        refreshRecording()
        refreshStats()
        ensurePidRows()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onHidden() {
        handler.removeCallbacks(ticker)
    }

    /** 세그먼트 바를 밖에서 고를 수 있게. (계기판의 차계부 링크 등) */
    fun select(index: Int) {
        seg.select(index)
        showPane(index)
    }

    private fun gradientPill(color: Int): GradientDrawable = GradientDrawable().apply {
        cornerRadius = dp(999f).toFloat()
        setColor(color)
    }
}
