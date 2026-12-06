package com.leejimin.carscanner.ui

import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import com.leejimin.carscanner.core.DtcDatabase
import com.leejimin.carscanner.core.PidRegistry
import com.leejimin.carscanner.core.Vehicle

/** Mode 02: the sensor snapshot the ECU stored when the fault was set. */
class FreezeFrameActivity : CarActivity() {

    override val title: String = "프리즈 프레임"
    override val subtitle: String = "고장 시점 스냅샷 (Mode 02)"

    private lateinit var stateText: TextView
    private lateinit var listBox: LinearLayout

    override fun onCreateScreen() {
        val session = Vehicle.session
        if (session == null) {
            body.addView(emptyState("어댑터가 연결되어 있지 않습니다. 먼저 차량에 연결해 주세요.", "홈으로") { finish() })
            return
        }
        stateText = label("불러오는 중…", 11f, Palette.DIM)
        body.addView(stateText)
        body.addView(spacer(8f))
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(listBox)
        body.addView(spacer(10f))
        body.addView(actionButton("다시 읽기", filled = false) { load() })
        body.addView(spacer(12f))
        body.addView(label("프리즈 프레임은 ECU가 고장을 감지한 순간의 센서 값입니다. 코드를 삭제하면 함께 지워집니다.", 11f, Palette.DIM))
        load()
    }

    private fun load() {
        val session = Vehicle.session ?: return
        stateText.text = "불러오는 중…"
        listBox.removeAllViews()
        runBackground({
            val pids = session.readFreezeFramePids()
            val entries = ArrayList<Pair<Int, Double>>()
            for (pid in pids.sorted()) {
                val data = session.readFreezeFrame(pid) ?: continue
                val def = PidRegistry.def(pid) ?: continue
                val value = def.decode(data) ?: continue
                entries.add(pid to value)
            }
            val codes = session.readDtcBlock(3)
            runOnUiThread { render(entries, codes) }
        })
    }

    private fun render(entries: List<Pair<Int, Double>>, codes: List<String>) {
        if (!::listBox.isInitialized) return
        listBox.removeAllViews()
        if (entries.isEmpty()) {
            stateText.text = "저장된 프리즈 프레임이 없습니다"
            listBox.addView(emptyState("ECU에 저장된 고장 시점 스냅샷이 없습니다"))
            return
        }
        stateText.text = "${entries.size}개 센서 · 프레임 00"
        if (codes.isNotEmpty()) {
            val cause = card(16f).apply { setPadding(dp(14f), dp(12f), dp(14f), dp(12f)) }
            cause.addView(label("저장 원인 코드", 11f, Palette.DIM))
            cause.addView(label(codes.first(), 22f, Palette.RED, bold = true, mono = true))
            cause.addView(label(DtcDatabase.describe(codes.first()), 12f, Palette.TEXT))
            listBox.addView(cause, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(8f) })
        }
        val card = card()
        entries.forEachIndexed { index, (pid, value) ->
            val def = PidRegistry.def(pid)!!
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2f), dp(9f), dp(2f), dp(9f))
            }
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            box.addView(label(def.name, 13f, Palette.TEXT))
            box.addView(label("PID 0x%02X".format(pid), 10f, Palette.DIM))
            row.addView(box, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            row.addView(label(def.display(value), 14f, Palette.ACCENT, bold = true))
            card.addView(row)
            if (index < entries.size - 1) {
                card.addView(android.view.View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(1f))
                    setBackgroundColor(0x14FFFFFF)
                })
            }
        }
        listBox.addView(card)
    }
}
