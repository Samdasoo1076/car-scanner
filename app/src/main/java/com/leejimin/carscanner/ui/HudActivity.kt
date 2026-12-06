package com.leejimin.carscanner.ui

import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.leejimin.carscanner.core.Vehicle

/** Big high-contrast numbers, mirrored for reflection on the windscreen. */
class HudActivity : android.app.Activity(), Vehicle.Listener {

    private lateinit var mirrorBox: LinearLayout
    private lateinit var speedText: TextView
    private lateinit var rpmBar: BarView
    private lateinit var infoText: TextView
    private lateinit var stateText: TextView
    private lateinit var mirrorButton: TextView
    private var mirrored = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = 0xFF000000.toInt()
        window.navigationBarColor = 0xFF000000.toInt()
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }

        mirrorBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(30f), dp(12f), dp(10f))
        }
        speedText = label("0", 132f, 0xFFFFFFFF.toInt(), bold = true).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        mirrorBox.addView(speedText)
        mirrorBox.addView(label("km/h", 20f, 0xFFB0BEC5.toInt()).apply { gravity = Gravity.CENTER })
        mirrorBox.addView(spacer(18f))
        rpmBar = BarView(this).apply {
            configure("RPM", "rpm", 8000.0, 0, Palette.ACCENT)
        }
        mirrorBox.addView(rpmBar, LinearLayout.LayoutParams(MATCH_PARENT, dp(46f)))
        mirrorBox.addView(spacer(10f))
        infoText = label("냉각수 —   ·   배터리 —", 20f, 0xFFE0E0E0.toInt(), bold = true).apply { gravity = Gravity.CENTER }
        mirrorBox.addView(infoText)
        stateText = label("HUD", 13f, 0xFF607D8B.toInt()).apply { gravity = Gravity.CENTER }
        mirrorBox.addView(stateText)
        root.addView(mirrorBox, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER).apply {
            topMargin = 0
        })

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(8f), dp(12f), dp(18f))
        }
        mirrorButton = actionButton("좌우 반전: 켜짐", filled = false, accent = Palette.ACCENT) {
            mirrored = !mirrored
            applyMirror()
        }
        controls.addView(mirrorButton, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        controls.addView(hSpacer(8f))
        controls.addView(actionButton("닫기", filled = false, accent = Palette.DIM) { finish() },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        root.addView(controls, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        setContentView(root)
        applyMirror()
    }

    private fun applyMirror() {
        mirrorBox.scaleX = if (mirrored) -1f else 1f
        mirrorButton.text = if (mirrored) "좌우 반전: 켜짐" else "좌우 반전: 꺼짐"
    }

    override fun onResume() {
        super.onResume()
        Vehicle.addListener(this)
        stateText.text = when (Vehicle.status.phase) {
            Vehicle.Phase.READY -> if (Vehicle.status.demo) "데모 모드 · HUD" else "연결됨 · HUD"
            Vehicle.Phase.CONNECTING -> "연결 중…"
            Vehicle.Phase.ERROR -> "연결 오류"
            else -> "연결되지 않음"
        }
    }

    override fun onPause() {
        super.onPause()
        Vehicle.removeListener(this)
    }

    override fun onSample(sample: Vehicle.Sample) {
        speedText.text = "%.0f".format(sample.values[0x0D] ?: 0.0)
        rpmBar.setValue(sample.values[0x0C] ?: 0.0)
        val coolant = sample.values[0x05]?.let { "냉각수 %.0f °C".format(it) } ?: "냉각수 —"
        val voltage = sample.voltage?.let { "배터리 %.1f V".format(it) } ?: "배터리 —"
        infoText.text = "$coolant   ·   $voltage"
        val monitor = sample.monitor
        if (monitor != null && monitor.milOn) {
            infoText.text = "⚠ MIL 점등 (${monitor.dtcCount}건)   ·   $voltage"
            infoText.setTextColor(0xFFFF5252.toInt())
        } else {
            infoText.setTextColor(0xFFE0E0E0.toInt())
        }
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()
}
