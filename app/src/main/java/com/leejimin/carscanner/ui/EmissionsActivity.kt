package com.leejimin.carscanner.ui

import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import com.leejimin.carscanner.core.MonitorStatus
import com.leejimin.carscanner.core.Vehicle

/** Mode 01 PID 01: MIL lamp, stored code count and per-monitor readiness. */
class EmissionsActivity : CarActivity() {

    override val title: String = "배출가스 자가진단"
    override val subtitle: String = "MIL · 모니터 준비 상태"

    private lateinit var content: LinearLayout

    override fun onCreateScreen() {
        val session = Vehicle.session
        if (session == null) {
            body.addView(emptyState("어댑터가 연결되어 있지 않습니다. 먼저 차량에 연결해 주세요.", "홈으로") { finish() })
            return
        }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(content)
        body.addView(spacer(10f))
        body.addView(actionButton("자가진단 다시 읽기", filled = false) { load() })
        body.addView(spacer(12f))
        body.addView(label("PASS = 진단 완료, INC = 아직 미완료, N/A = 이 차량에 없는 항목. 코드를 삭제하면 대부분 INC로 돌아갑니다.", 11f, Palette.DIM))
        load()
    }

    private fun load() {
        val session = Vehicle.session ?: return
        content.removeAllViews()
        content.addView(label("읽는 중…", 12f, Palette.DIM))
        runBackground({
            val report = session.readMonitorStatus()
            runOnUiThread { render(report) }
        })
    }

    private fun render(report: MonitorStatus.Report?) {
        if (!::content.isInitialized) return
        content.removeAllViews()
        if (report == null) {
            content.addView(emptyState("차량이 배출가스 모니터 정보를 보내지 않았습니다"))
            return
        }
        val head = card(20f)
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(label("MIL 경고등", 14f, Palette.TEXT, bold = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        top.addView(chip(if (report.milOn) "점등" else "정상", if (report.milOn) Palette.RED else Palette.GREEN))
        head.addView(top)
        head.addView(spacer(8f))
        head.addView(valueRow("저장된 확정 코드", "${report.dtcCount}건", if (report.dtcCount > 0) Palette.ORANGE else Palette.GREEN))
        head.addView(valueRow("진단 완료 / 미완료", "${report.passCount} / ${report.incompleteCount}"))
        head.addView(valueRow("지원 항목", "${report.supportedCount} / ${report.items.size}"))
        content.addView(head)
        content.addView(spacer(10f))

        val list = card()
        report.items.forEachIndexed { index, item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2f), dp(9f), dp(2f), dp(9f))
            }
            row.addView(label(item.name, 13f, Palette.TEXT), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            val color = when (item.state) {
                MonitorStatus.State.PASS -> Palette.GREEN
                MonitorStatus.State.INCOMPLETE -> Palette.ORANGE
                MonitorStatus.State.NOT_SUPPORTED -> Palette.DIM
            }
            row.addView(chip(item.state.label, color, active = item.state != MonitorStatus.State.NOT_SUPPORTED))
            list.addView(row)
            if (index < report.items.size - 1) {
                list.addView(android.view.View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(1f))
                    setBackgroundColor(0x14FFFFFF)
                })
            }
        }
        content.addView(list)
    }
}
