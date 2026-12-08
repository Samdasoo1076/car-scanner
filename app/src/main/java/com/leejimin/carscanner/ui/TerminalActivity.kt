package com.leejimin.carscanner.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.leejimin.carscanner.core.ClusterOdometer
import com.leejimin.carscanner.core.Vehicle

/** Raw AT command console plus the full session log. */
class TerminalActivity : CarActivity() {

    override val title: String = "RAW 터미널"
    override val subtitle: String = "AT 명령 직접 전송 · 진단 로그"

    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var input: EditText
    private lateinit var statusLine: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            refreshLog()
            handler.postDelayed(this, 600)
        }
    }

    override fun onCreateScreen() {
        statusLine = label(
            if (Vehicle.session == null) "연결된 어댑터가 없습니다 · 데모 모드에서도 모든 명령을 시험할 수 있습니다"
            else "연결됨 · ${Vehicle.session?.transportName}",
            11f, Palette.DIM
        )
        body.addView(statusLine)
        body.addView(spacer(8f))

        val logCard = card()
        logCard.addView(label("세션 로그", 11f, Palette.DIM))
        logScroll = ScrollView(this)
        logView = label("로그가 비어 있습니다", 10f, 0xFFB0BEC5.toInt(), mono = true).apply {
            setPadding(0, dp(6f), 0, dp(6f))
        }
        logScroll.addView(logView)
        logCard.addView(logScroll, LinearLayout.LayoutParams(MATCH_PARENT, dp(300f)))
        body.addView(logCard)
        body.addView(spacer(10f))

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        input = editText("예: 010C", "")
        input.setText("")
        row.addView(input, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.addView(spacer(6f))
        row.addView(actionButton("전송", filled = true) { send(input.text.toString()) })
        body.addView(row)
        body.addView(spacer(8f))

        val quick = listOf("ATZ", "ATI", "ATRV", "ATDPN", "ATDP", "0100", "010C", "010D", "03", "0902")
        var index = 0
        while (index < quick.size) {
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(4f), 0, 0)
            }
            for (column in 0..3) {
                val command = quick.getOrNull(index + column) ?: break
                val chip = chip(command, Palette.ACCENT, active = false) { send(command) }
                val lp = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
                lp.marginEnd = dp(6f)
                line.addView(chip, lp)
            }
            body.addView(line)
            index += 4
        }
        body.addView(spacer(10f))

        val odoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        odoRow.addView(chip("계기판 총주행거리 읽기 (7C6 · 22 B0 02)", Palette.ORANGE, active = false) { readOdometer() })
        body.addView(odoRow)
        body.addView(spacer(10f))

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(actionButton("로그 복사", filled = false) { copyLog() }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        actions.addView(hSpacer(8f))
        actions.addView(actionButton("로그 지우기", filled = false, accent = Palette.DIM) {
            Vehicle.session?.log?.clear()
            refreshLog()
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        body.addView(actions)
        body.addView(spacer(14f))
        body.addView(label("보내는 명령과 받은 응답은 자동으로 세션 로그에 남습니다. 클론의 에코·SEARCHING·NUL 문자는 표시 전에 정리됩니다.", 11f, Palette.DIM))
    }

    private fun send(command: String) {
        val text = command.trim()
        if (text.isEmpty()) return
        val session = Vehicle.session
        if (session == null) {
            toast("먼저 어댑터에 연결하거나 데모 모드를 켜 주세요")
            return
        }
        runBackground({
            try {
                session.command(text, 5000)
            } catch (e: Exception) {
                runOnUiThread { toast(e.message ?: "전송 실패") }
            }
        }, {
            refreshLog()
            input.setText("")
        })
    }

    private fun readOdometer() {
        if (Vehicle.session == null) {
            toast("먼저 어댑터에 연결하거나 데모 모드를 켜 주세요")
            return
        }
        runBackground({
            val km = Vehicle.readOdometerNow()
            runOnUiThread {
                val detail = ClusterOdometer.lastResult.ifBlank { "응답 없음" }
                toast(if (km == null) "읽지 못했습니다 · $detail" else "총 주행거리 %,d km".format(km))
            }
        }, {
            refreshLog()
        })
    }

    private fun refreshLog() {
        if (!::logView.isInitialized) return
        val session = Vehicle.session
        val text = session?.log?.asText()
        logView.text = if (text.isNullOrBlank()) "로그가 비어 있습니다" else text
        logScroll.post { logScroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun copyLog() {
        val text = Vehicle.session?.log?.asText().orEmpty()
        if (text.isBlank()) {
            toast("복사할 로그가 없습니다")
            return
        }
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("Car Scanner 로그", text))
        toast("로그를 복사했습니다")
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }
}
