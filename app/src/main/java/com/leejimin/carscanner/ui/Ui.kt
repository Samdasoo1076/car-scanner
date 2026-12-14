package com.leejimin.carscanner.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.leejimin.carscanner.core.Vehicle

/** Dark automotive palette shared by every screen. */
object Palette {
    const val BG = 0xFF080B10.toInt()
    const val SURFACE = 0xFF121821.toInt()
    const val SURFACE_2 = 0xFF1A2432.toInt()
    const val STROKE = 0xFF243244.toInt()
    const val TEXT = 0xFFEAF2FA.toInt()
    const val DIM = 0xFF8FA3B8.toInt()
    const val ACCENT = 0xFF00D4FF.toInt()
    const val ORANGE = 0xFFFF8A00.toInt()
    const val RED = 0xFFFF453A.toInt()
    const val GREEN = 0xFF32D74B.toInt()
    const val YELLOW = 0xFFFFD60A.toInt()
}

fun Context.dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()

fun Context.label(
    content: CharSequence,
    size: Float = 14f,
    color: Int = Palette.TEXT,
    bold: Boolean = false,
    mono: Boolean = false
): TextView = TextView(this).apply {
    text = content
    textSize = size
    setTextColor(color)
    if (mono) typeface = Typeface.MONOSPACE
    else if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    includeFontPadding = false
}

fun Context.card(radius: Float = 18f, color: Int = Palette.SURFACE, stroke: Int = Palette.STROKE): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            cornerRadius = dp(radius).toFloat()
            setColor(color)
            setStroke(dp(1f), stroke)
        }
        setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
    }

fun Context.actionButton(
    caption: String,
    filled: Boolean = true,
    accent: Int = Palette.ACCENT,
    size: Float = 14f,
    onClick: () -> Unit
): TextView = TextView(this).apply {
    text = caption
    textSize = size
    gravity = Gravity.CENTER
    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    setTextColor(if (filled) Palette.BG else accent)
    setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
    background = GradientDrawable().apply {
        cornerRadius = dp(12f).toFloat()
        if (filled) setColor(accent) else {
            setColor(Color.TRANSPARENT)
            setStroke(dp(1.5f), accent)
        }
    }
    isClickable = true
    setOnClickListener { onClick() }
}

fun Context.chip(caption: String, color: Int = Palette.ACCENT, active: Boolean = true, onClick: (() -> Unit)? = null): TextView =
    TextView(this).apply {
        text = caption
        textSize = 12f
        gravity = Gravity.CENTER
        setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
        setTextColor(if (active) Palette.BG else color)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        background = GradientDrawable().apply {
            cornerRadius = dp(20f).toFloat()
            if (active) setColor(color) else {
                setColor(Color.TRANSPARENT)
                setStroke(dp(1f), color)
            }
        }
        if (onClick != null) {
            isClickable = true
            setOnClickListener { onClick() }
        }
    }

fun Context.tile(icon: String, title: String, subtitle: String, onClick: () -> Unit): LinearLayout {
    val box = card(16f).apply {
        isClickable = true
        setOnClickListener { onClick() }
        setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
    }
    box.addView(label(icon, 22f))
    box.addView(label(title, 15f, Palette.TEXT, bold = true).apply {
        setPadding(0, dp(8f), 0, dp(2f))
    })
    box.addView(label(subtitle, 11f, Palette.DIM))
    return box
}

fun Context.spacer(heightDp: Float = 10f): View = View(this).apply {
    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp))
}

/** Fixed-width gap for a horizontal row (a MATCH_PARENT spacer would swallow the row). */
fun Context.hSpacer(widthDp: Float = 8f): View = View(this).apply {
    layoutParams = LinearLayout.LayoutParams(dp(widthDp), 1)
}

fun Context.hDivider(): View = View(this).apply {
    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1f)).apply {
        setMargins(0, dp(8f), 0, dp(8f))
    }
    setBackgroundColor(Palette.STROKE)
}

fun Context.editText(hintText: String, value: String, numeric: Boolean = false): EditText =
    EditText(this).apply {
        hint = hintText
        setText(value)
        textSize = 15f
        setTextColor(Palette.TEXT)
        setHintTextColor(Palette.DIM)
        setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
        background = GradientDrawable().apply {
            cornerRadius = dp(12f).toFloat()
            setColor(Palette.SURFACE_2)
            setStroke(dp(1f), Palette.STROKE)
        }
        if (numeric) inputType = InputType.TYPE_CLASS_NUMBER
    }

fun Context.toast(message: String) {
    Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

object Permissions {
    fun required(): Array<String> = if (Build.VERSION.SDK_INT >= 31) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    fun missing(context: Context): List<String> =
        required().filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    /**
     * Android 13+ 알림 권한. 거부해도 연결 유지 서비스는 그대로 돌고 알림만 보이지 않는다.
     * 그래서 거부를 이유로 연결을 막지 않는다.
     */
    fun missingNotifications(context: Context): List<String> =
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
}

/**
 * Shared screen chrome: dark background, back arrow, title, and a scrollable body.
 *
 * Subclasses build their content in [onCreateScreen] and receive vehicle callbacks only while the
 * screen is visible.
 */
abstract class CarActivity : Activity(), Vehicle.Listener {

    protected lateinit var body: LinearLayout
    protected lateinit var subtitleView: TextView
    protected var scrollable: Boolean = true
    /** 화면이 다시 만들어질 때 되살릴 상태. onCreateScreen 에서 읽는다. */
    protected var restoredState: Bundle? = null
    private var rootView: LinearLayout? = null
    private var subscribed = false

    abstract val title: String
    open val subtitle: String get() = "기아 더 뉴 모닝 (TA) 1.0 · OBD-II"

    /** Builds the screen body after the header exists. */
    abstract fun onCreateScreen()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        restoredState = savedInstanceState
        window.statusBarColor = Palette.BG
        window.navigationBarColor = Palette.BG
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
            fitsSystemWindows = true
        }
        root.addView(buildHeader())
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(4f), dp(16f), dp(24f))
        }
        if (scrollable) {
            val scroll = ScrollView(this).apply {
                isFillViewport = true
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(content, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        } else {
            root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        rootView = root
        body = content
        setContentView(root)
        onCreateScreen()
    }

    private fun buildHeader(): View {
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8f), dp(10f), dp(16f), dp(8f))
        }
        val back = label("‹", 30f, Palette.ACCENT).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12f), 0, dp(12f), dp(4f))
            isClickable = true
            setOnClickListener { finish() }
        }
        header.addView(back)
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label(title, 19f, Palette.TEXT, bold = true))
        subtitleView = label(subtitle, 11f, Palette.DIM)
        texts.addView(subtitleView)
        header.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return header
    }

    protected fun addTrailingHeader(view: View) {
        rootView?.let { root ->
            if (root.childCount > 0) {
                val header = root.getChildAt(0) as LinearLayout
                header.addView(view)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!subscribed) {
            Vehicle.addListener(this)
            subscribed = true
        }
        onVehicleStatus(Vehicle.status)
        refresh()
    }

    override fun onPause() {
        super.onPause()
        if (subscribed) {
            Vehicle.removeListener(this)
            subscribed = false
        }
    }

    final override fun onStatus(status: Vehicle.Status) {
        subtitleView.text = when (status.phase) {
            Vehicle.Phase.READY -> if (status.demo) "데모 모드 · ${status.protocol}" else "연결됨 · ${status.protocol}"
            Vehicle.Phase.CONNECTING -> "연결 중…"
            Vehicle.Phase.ERROR -> "연결 오류"
            Vehicle.Phase.IDLE -> subtitle
        }
        onVehicleStatus(status)
    }

    final override fun onSample(sample: Vehicle.Sample) {
        onVehicleSample(sample)
    }

    protected open fun onVehicleStatus(status: Vehicle.Status) {}
    protected open fun onVehicleSample(sample: Vehicle.Sample) {}
    protected open fun refresh() {}

    protected fun runBackground(work: () -> Unit, done: (() -> Unit)? = null) {
        Thread {
            try { work() } catch (e: Exception) {
                runOnUiThread { toast(e.message ?: "오류가 발생했습니다") }
            } finally {
                runOnUiThread { done?.invoke() }
            }
        }.start()
    }

    protected fun open(screen: Class<out Activity>) {
        startActivity(Intent(this, screen))
    }
}

/** Simple full-width row with a label on the left and a value on the right. */
fun Context.valueRow(name: String, value: String, valueColor: Int = Palette.TEXT): LinearLayout {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(7f), 0, dp(7f))
    }
    row.addView(label(name, 13f, Palette.DIM), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    row.addView(label(value, 15f, valueColor, bold = true))
    return row
}

fun Context.emptyState(message: String, action: String? = null, onClick: (() -> Unit)? = null): LinearLayout {
    val box = card().apply {
        gravity = Gravity.CENTER
        setPadding(dp(18f), dp(28f), dp(18f), dp(28f))
    }
    box.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    box.addView(label(message, 14f, Palette.DIM).apply { gravity = Gravity.CENTER })
    if (action != null && onClick != null) {
        box.addView(actionButton(action, filled = false, onClick = onClick).apply {
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.gravity = Gravity.CENTER
            lp.topMargin = dp(16f)
            layoutParams = lp
        })
    }
    return box
}
