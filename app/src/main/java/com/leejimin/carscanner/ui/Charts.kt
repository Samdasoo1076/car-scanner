package com.leejimin.carscanner.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * 목업의 풀블리드 반원 RPM 아크. 바늘이나 카드 없이 아크 그라데이션과 눈금만 그린다.
 * 가운데 큰 숫자(속도)는 화면이 겹쳐 놓는다.
 */
class ArcGaugeView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context) {

    var maxValue: Double = 8000.0
        set(value) {
            field = value.coerceAtLeast(1.0)
            invalidate()
        }

    var redlineStart: Double = 6500.0
        set(value) {
            field = value
            invalidate()
        }

    var majorTicks: Int = 8

    private var target = 0.0
    private var shown = 0.0

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val rect = RectF()
    private var shader: SweepGradient? = null
    private var shaderSize = 0

    fun setValue(value: Double, animate: Boolean = true) {
        target = value.coerceIn(0.0, maxValue)
        if (!animate) {
            shown = target
            invalidate()
        } else {
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = w / 2f
        val cy = h * 0.88f
        val radius = min(w / 2f - dp(6f), h * 0.82f)
        val stroke = dp(12f)
        val arcRadius = radius - stroke / 2f - dp(1f)
        rect.set(cx - arcRadius, cy - arcRadius, cx + arcRadius, cy + arcRadius)

        // 배경 트랙
        trackPaint.strokeWidth = stroke
        trackPaint.color = Palette.HOVER
        canvas.drawArc(rect, 180f, 180f, false, trackPaint)

        // 값 아크
        val fraction = (shown / maxValue).toFloat().coerceIn(0f, 1f)
        if (fraction > 0.002f) {
            if (shader == null || shaderSize != w.toInt()) {
                shaderSize = w.toInt()
                shader = SweepGradient(
                    cx, cy,
                    intArrayOf(Palette.ACCENT, Palette.GREEN, Palette.AMBER, Palette.RED),
                    floatArrayOf(0.5f, 0.86f, 0.925f, 1.0f)
                )
            }
            arcPaint.strokeWidth = stroke
            arcPaint.shader = shader
            canvas.drawArc(rect, 180f, 180f * fraction, false, arcPaint)
            arcPaint.shader = null
        }

        // 눈금과 숫자. 레드존(7~8)은 빨갛게.
        textPaint.textSize = sp(11f)
        for (i in 0..majorTicks) {
            val ratio = i.toFloat() / majorTicks
            val angle = Math.toRadians(180.0 + 180.0 * ratio)
            val at = maxValue * ratio
            val color = if (at >= redlineStart) Palette.RED else Palette.MUTED
            tickPaint.strokeWidth = dp(2f)
            tickPaint.color = color
            val outer = radius - dp(2f)
            val inner = outer - dp(9f)
            canvas.drawLine(
                cx + (inner * cos(angle)).toFloat(), cy + (inner * sin(angle)).toFloat(),
                cx + (outer * cos(angle)).toFloat(), cy + (outer * sin(angle)).toFloat(),
                tickPaint
            )
            textPaint.color = color
            val labelRadius = radius - dp(24f)
            val lx = cx + (labelRadius * cos(angle)).toFloat()
            val ly = cy + (labelRadius * sin(angle)).toFloat() + dp(4f)
            canvas.drawText((at / 1000.0).let { if (it % 1.0 == 0.0) it.toInt().toString() else "%.1f".format(it) }, lx, ly, textPaint)
        }

        val delta = target - shown
        if (abs(delta) > 0.5) {
            shown += delta * 0.25
            postInvalidateOnAnimation()
        } else {
            shown = target
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
    private fun sp(value: Float): Float = value * resources.displayMetrics.scaledDensity
}

/** 1px 구분선만 있는 얇은 진행 레일(냉각수·엔진 부하·소모품 잔량). */
class RailView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context) {

    var fraction: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    var barColor: Int = Palette.ACCENT
        set(value) {
            field = value
            invalidate()
        }

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize(dp(80f).toInt(), widthMeasureSpec),
            resolveSize(dp(4f).toInt(), heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val h = height.toFloat()
        val radius = h / 2f
        track.color = Palette.HOVER
        canvas.drawRoundRect(0f, 0f, width.toFloat(), h, radius, radius, track)
        if (fraction > 0.001f) {
            bar.color = barColor
            canvas.drawRoundRect(0f, 0f, width * fraction, h, radius, radius, bar)
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}

/** 추이 그래프. 값 목록을 선과 옅은 면으로 그린다. */
class SparkView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context) {

    var lineColor: Int = Palette.ACCENT
        set(value) {
            field = value
            invalidate()
        }

    var maxOverride: Double? = null
    var emptyLabel: String = "데이터 없음"

    private var points: List<Float> = emptyList()

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Palette.BORDER
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val path = Path()
    private val fillPath = Path()

    fun setPoints(values: List<Float>) {
        points = values
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val left = dp(2f)
        val right = w - dp(2f)
        val top = dp(4f)
        val bottom = h - dp(4f)

        gridPaint.strokeWidth = dp(1f)
        for (i in 0..2) {
            val y = top + (bottom - top) * i / 2f
            canvas.drawLine(left, y, right, y, gridPaint)
        }

        if (points.size < 2) {
            textPaint.textSize = sp(10f)
            textPaint.color = Palette.MUTED
            canvas.drawText(emptyLabel, w / 2f, h / 2f, textPaint)
            return
        }
        val maxValue = (maxOverride ?: points.max().toDouble()).coerceAtLeast(1.0)
        val step = (right - left) / (points.size - 1).toFloat()
        linePaint.color = lineColor
        linePaint.strokeWidth = dp(2f)
        path.reset()
        fillPath.reset()
        for ((index, value) in points.withIndex()) {
            val x = left + step * index
            val y = bottom - (value.toDouble() / maxValue).toFloat().coerceIn(0f, 1f) * (bottom - top)
            if (index == 0) {
                path.moveTo(x, y)
                fillPath.moveTo(x, bottom)
                fillPath.lineTo(x, y)
            } else {
                path.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(right, bottom)
        fillPath.close()
        fillPaint.shader = LinearGradient(
            0f, top, 0f, bottom,
            (lineColor and 0x00FFFFFF) or 0x33000000, Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
        canvas.drawPath(fillPath, fillPaint)
        fillPaint.shader = null
        canvas.drawPath(path, linePaint)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
    private fun sp(value: Float): Float = value * resources.displayMetrics.scaledDensity
}

/** 켜고 끄는 스위치. 목업의 42×24 알약 모양을 직접 그린다. */
class SwitchView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context) {

    var checked: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var onToggle: (() -> Unit)? = null

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    init {
        isClickable = true
        setOnClickListener {
            checked = !checked
            onToggle?.invoke()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize(dp(42f).toInt(), widthMeasureSpec),
            resolveSize(dp(24f).toInt(), heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val radius = h / 2f
        track.color = if (checked) Palette.ACCENT else Palette.HOVER
        canvas.drawRoundRect(0f, 0f, w, h, radius, radius, track)
        val knobRadius = radius - dp(2f)
        val cx = if (checked) w - radius else radius
        knobPaint.color = if (checked) Palette.BG else Palette.DIM
        canvas.drawCircle(cx, h / 2f, knobRadius, knobPaint)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
