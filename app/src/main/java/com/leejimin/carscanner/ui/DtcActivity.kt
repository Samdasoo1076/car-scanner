package com.leejimin.carscanner.ui

import android.app.AlertDialog
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import com.leejimin.carscanner.core.DtcDatabase
import com.leejimin.carscanner.core.Vehicle

/** Confirmed / pending / permanent trouble codes with a guarded Mode 04 clear. */
class DtcActivity : CarActivity() {

    override val title: String = "고장 코드"
    override val subtitle: String = "DTC 읽기 · 삭제"

    private var mode = 3
    private lateinit var tabRow: LinearLayout
    private lateinit var listBox: LinearLayout
    private lateinit var summary: TextView
    private var loaded = false

    override fun onCreateScreen() {
        tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        body.addView(tabRow)
        body.addView(spacer(10f))
        summary = label("불러오는 중…", 11f, Palette.DIM)
        body.addView(summary)
        body.addView(spacer(6f))
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(listBox)

        if (!Vehicle.isReady()) {
            body.addView(emptyState("어댑터가 연결되어 있지 않습니다. 먼저 차량에 연결해 주세요.", "홈으로") { finish() })
            return
        }

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12f), 0, 0)
        }
        actions.addView(actionButton("다시 읽기", filled = false) { load() }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        actions.addView(hSpacer(8f))
        actions.addView(actionButton("코드 삭제", filled = false, accent = Palette.RED) { confirmClear() }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        body.addView(actions)
        body.addView(spacer(12f))
        body.addView(label("삭제(Mode 04)는 확정 코드·프리즈 프레임·배출가스 준비 상태를 함께 초기화합니다. 차량 검사 전에는 신중히 결정하세요.", 11f, Palette.DIM))
        renderTabs()
        load()
    }

    private fun renderTabs() {
        tabRow.removeAllViews()
        val tabs = listOf(3 to "확정", 7 to "대기", 10 to "영구")
        for ((value, name) in tabs) {
            val chip = chip(name, Palette.ACCENT, active = mode == value) {
                mode = value
                renderTabs()
                load()
            }
            val lp = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
            lp.marginEnd = dp(6f)
            tabRow.addView(chip, lp)
        }
    }

    private fun load() {
        if (!::listBox.isInitialized) return
        listBox.removeAllViews()
        summary.text = "불러오는 중…"
        val session = Vehicle.session
        if (session == null) {
            summary.text = "연결되지 않음"
            return
        }
        val target = mode
        runBackground({
            val codes = session.readDtcBlock(target)
            runOnUiThread { renderCodes(target, codes) }
        })
    }

    private fun renderCodes(target: Int, codes: List<String>) {
        if (!::listBox.isInitialized) return
        // 확정 코드는 주행 기록의 차량 컨디션에도 남긴다.
        if (target == 3) Vehicle.health.recordCodes(codes)
        val labelText = when (target) {
            3 -> "확정 코드"
            7 -> "대기 코드"
            else -> "영구 코드"
        }
        summary.text = "$labelText ${codes.size}건 · ${when (target) { 3 -> "Mode 03"; 7 -> "Mode 07"; else -> "Mode 0A" }}"
        listBox.removeAllViews()
        if (codes.isEmpty()) {
            listBox.addView(emptyState("${labelText}가 없습니다"))
            return
        }
        val color = when (target) {
            3 -> Palette.RED
            7 -> Palette.ORANGE
            else -> Palette.YELLOW
        }
        for (code in codes) {
            val item = card(14f).apply { setPadding(dp(14f), dp(12f), dp(14f), dp(12f)) }
            val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            top.addView(label(code, 20f, color, bold = true, mono = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            top.addView(chip(labelText, color, active = false))
            item.addView(top)
            item.addView(label(DtcDatabase.describe(code), 12f, Palette.TEXT).apply { setPadding(0, dp(6f), 0, 0) })
            if (!DtcDatabase.known(code)) {
                item.addView(label("내장 사전에 없는 코드입니다", 10f, Palette.DIM).apply { setPadding(0, dp(4f), 0, 0) })
            }
            val lp = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            lp.bottomMargin = dp(7f)
            listBox.addView(item, lp)
        }
    }

    private fun confirmClear() {
        val session = Vehicle.session ?: run { toast("연결되어 있지 않습니다"); return }
        AlertDialog.Builder(this)
            .setTitle("고장 코드 삭제")
            .setMessage("Mode 04로 확정·대기 코드를 삭제합니다. 배출가스 준비 상태와 프리즈 프레임도 지워집니다.\n계속할까요?")
            .setNegativeButton("취소", null)
            .setPositiveButton("계속") { _, _ -> confirmClearFinal(session) }
            .show()
    }

    private fun confirmClearFinal(session: com.leejimin.carscanner.core.Elm327Session) {
        AlertDialog.Builder(this)
            .setTitle("정말 삭제할까요?")
            .setMessage("삭제 후에는 되돌릴 수 없습니다. 시동을 켠 상태에서 실행하는 것을 권장합니다.")
            .setNegativeButton("취소", null)
            .setPositiveButton("삭제") { _, _ ->
                runBackground({
                    val ok = session.clearDtcs()
                    if (ok) Vehicle.health.recordCodes(emptyList())
                    runOnUiThread {
                        toast(if (ok) "고장 코드를 삭제했습니다" else "삭제 요청이 거부되었습니다")
                        load()
                    }
                })
            }
            .show()
    }
}
