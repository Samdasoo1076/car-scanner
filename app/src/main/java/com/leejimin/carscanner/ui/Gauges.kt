package com.leejimin.carscanner.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Car Scanner style analogue gauge: 270° scale, major ticks with numbers, red zone, a needle that
 * eases toward the latest value, and the value itself in the middle.
 */
class GaugeView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context) {

    var maxValue: Double = 8000.0
    var redlineStart: Double = 6500.0
    var startAngle: Float = 135f
    var sweepAngle: Float = 270f
    var majorTicks: Int = 8
    var gaugeLabel: String = "RPM"
    var unitLabel: String = "RPM"
    var decimals: Int = 0
    var accent: Int = Palette.ACCENT
    var valueSizeSp: Float = 34f
    var tickLabelEvery: Int = 1

    private var target = 0.0
    private var shown = 0.0

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val needlePath = Path()

    private var backgroundShader: Shader? = null
    private var lastSize = 0

    fun setValue(value: Double, animate: Boolean = true) {
        target = value.coerceIn(0.0, maxValue)
        if (!animate) {
            shown = target
            invalidate()
        } else {
            invalidate()
        }
    }

    fun setRange(max: Double, redline: Double) {
        maxValue = max
        redlineStart = redline
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        if (lastSize != w.toInt()) {
            lastSize = w.toInt()
            backgroundShader = RadialGradient(
                w / 2f, h * 0.52f, min(w, h) * 0.52f,
                intArrayOf(0xFF1B2634.toInt(), 0xFF0C1119.toInt()),
                null, Shader.TileMode.CLAMP
            )
        }
        val cx = w / 2f
        val cy = h * 0.53f
        val radius = min(w, h) * 0.45f

        ringPaint.shader = backgroundShader
        canvas.drawCircle(cx, cy, radius, ringPaint)
        ringPaint.shader = null
        ringPaint.style = Paint.Style.STROKE
        ringPaint.strokeWidth = dp(1.5f)
        ringPaint.color = Palette.STROKE
        canvas.drawCircle(cx, cy, radius, ringPaint)
        ringPaint.style = Paint.Style.FILL

        val arcRadius = radius - dp(14f)
        rect.set(cx - arcRadius, cy - arcRadius, cx + arcRadius, cy + arcRadius)

        trackPaint.strokeWidth = dp(10f)
        trackPaint.color = 0xFF1E2A38.toInt()
        canvas.drawArc(rect, startAngle, sweepAngle, false, trackPaint)

        val valueSweep = (sweepAngle * (shown / maxValue)).toFloat()
        valuePaint.strokeWidth = dp(10f)
        valuePaint.color = if (shown >= redlineStart) Palette.RED else accent
        canvas.drawArc(rect, startAngle, valueSweep, false, valuePaint)

        if (redlineStart < maxValue) {
            val redStart = startAngle + sweepAngle * (redlineStart / maxValue).toFloat()
            val redSweep = sweepAngle - sweepAngle * (redlineStart / maxValue).toFloat()
            val redPaint = Paint(valuePaint).apply { color = Palette.RED; alpha = 200 }
            canvas.drawArc(rect, redStart, redSweep, false, redPaint)
        }

        // Ticks and numbers.
        textPaint.textSize = sp(10f)
        textPaint.color = Palette.DIM
        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        for (i in 0..majorTicks) {
            val fraction = i.toFloat() / majorTicks
            val angle = Math.toRadians((startAngle + sweepAngle * fraction).toDouble())
            val outer = arcRadius - dp(10f)
            val inner = outer - dp(9f)
            tickPaint.strokeWidth = dp(2f)
            tickPaint.color = if (maxValue * fraction >= redlineStart) Palette.RED else Palette.DIM
            canvas.drawLine(
                cx + (inner * cos(angle)).toFloat(), cy + (inner * sin(angle)).toFloat(),
                cx + (outer * cos(angle)).toFloat(), cy + (outer * sin(angle)).toFloat(),
                tickPaint
            )
            if (i % tickLabelEvery == 0) {
                val labelRadius = arcRadius - dp(30f)
                val lx = cx + (labelRadius * cos(angle)).toFloat()
                val ly = cy + (labelRadius * sin(angle)).toFloat() + dp(3.5f)
                canvas.drawText(formatTick(maxValue * fraction), lx, ly, textPaint)
            }
        }

        // Needle: a tapered line from just behind the hub to the scale.
        val needleAngle = startAngle + sweepAngle * (shown / maxValue).toFloat()
        canvas.save()
        canvas.rotate(needleAngle + 90f, cx, cy)
        needlePath.reset()
        needlePath.moveTo(cx - dp(3.5f), cy + dp(10f))
        needlePath.lineTo(cx, cy - (arcRadius - dp(26f)))
        needlePath.lineTo(cx + dp(3.5f), cy + dp(10f))
        needlePath.close()
        needlePaint.color = if (shown >= redlineStart) Palette.RED else Palette.ORANGE
        needlePaint.style = Paint.Style.FILL
        canvas.drawPath(needlePath, needlePaint)
        canvas.restore()

        glowPaint.color = 0x33000000
        canvas.drawCircle(cx, cy, dp(9f), glowPaint)
        glowPaint.color = if (shown >= redlineStart) Palette.RED else Palette.ORANGE
        canvas.drawCircle(cx, cy, dp(6f), glowPaint)
        glowPaint.color = Palette.BG
        canvas.drawCircle(cx, cy, dp(2.5f), glowPaint)

        textPaint.color = Palette.TEXT
        textPaint.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        textPaint.textSize = sp(valueSizeSp)
        val valueText = if (decimals == 0) shown.toInt().toString() else "%.${decimals}f".format(shown)
        canvas.drawText(valueText, cx, cy + radius * 0.46f, textPaint)

        textPaint.textSize = sp(10f)
        textPaint.color = Palette.DIM
        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        canvas.drawText(unitLabel, cx, cy + radius * 0.62f, textPaint)
        canvas.drawText(gaugeLabel, cx, cy - radius * 0.34f, textPaint)

        val delta = target - shown
        if (abs(delta) > 0.2) {
            shown += delta * 0.22
            postInvalidateOnAnimation()
        } else {
            shown = target
        }
    }

    private fun formatTick(value: Double): String =
        if (value >= 10000) "%.0fk".format(value / 1000) else "%.0f".format(value)

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    private fun sp(value: Float): Float = value * resources.displayMetrics.scaledDensity
}

/** Line chart with a soft fill; used for sparklines and the chart view mode. */
class LineChartView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context) {

    var lineColor: Int = Palette.ACCENT
    var fillColor: Int = 0x3300D4FF
    var label: String = ""
    var maxOverride: Double? = null
    var showScale: Boolean = true

    private var points: List<Float> = emptyList()
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.2f)
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(0.8f)
        color = 0x1AFFFFFF
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(9f)
        color = Palette.DIM
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val path = Path()
    private val fillPath = Path()

    fun setPoints(values: List<Float>, color: Int? = null) {
        points = values
        if (color != null) {
            lineColor = color
            fillColor = (color and 0x00FFFFFF) or 0x33000000
            linePaint.color = color
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        val left = dp(6f)
        val right = w - dp(6f)
        val top = dp(if (showScale) 14f else 4f)
        val bottom = h - dp(if (showScale) 4f else 4f)

        if (showScale) {
            for (i in 0..3) {
                val y = top + (bottom - top) * i / 3f
                canvas.drawLine(left, y, right, y, gridPaint)
            }
        }
        if (points.size < 2) {
            textPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(if (label.isBlank()) "데이터 없음" else "$label · 데이터 없음", w / 2f, h / 2f, textPaint)
            return
        }
        val maxValue = maxOverride ?: points.max().toDouble().coerceAtLeast(1.0)
        val minValue = if (maxOverride != null) 0.0 else points.min().toDouble().coerceAtMost(0.0)
        val span = (maxValue - minValue).coerceAtLeast(0.0001)

        linePaint.color = lineColor
        path.reset()
        fillPath.reset()
        val step = (right - left) / (points.size - 1).toFloat()
        for ((i, value) in points.withIndex()) {
            val x = left + step * i
            val y = bottom - ((value - minValue) / span).toFloat() * (bottom - top)
            if (i == 0) {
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
        fillPaint.shader = LinearGradient(0f, top, 0f, bottom, fillColor, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawPath(fillPath, fillPaint)
        fillPaint.shader = null
        canvas.drawPath(path, linePaint)

        if (showScale) {
            textPaint.textAlign = Paint.Align.LEFT
            canvas.drawText("%,.0f".format(maxValue), left, dp(10f), textPaint)
            textPaint.textAlign = Paint.Align.RIGHT
            textPaint.textSize = sp(10f)
            canvas.drawText(label, right, dp(10f), textPaint)
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
    private fun sp(value: Float): Float = value * resources.displayMetrics.scaledDensity
}

/** Horizontal value bar (digital dashboard). */
class BarView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context) {

    var labelText: String = ""
    var unitText: String = ""
    var maxValue: Double = 100.0
    var decimals: Int = 0
    var barColor: Int = Palette.ACCENT
    private var value: Double = 0.0

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    init {
        minimumHeight = dp(48f).toInt()
    }

    fun setValue(v: Double, max: Double = maxValue, color: Int = barColor) {
        value = v.coerceIn(0.0, max)
        maxValue = max
        barColor = color
        invalidate()
    }

    fun configure(label: String, unit: String, max: Double, decimals: Int, color: Int) {
        labelText = label
        unitText = unit
        maxValue = max
        this.decimals = decimals
        barColor = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        textPaint.textSize = sp(11f)
        textPaint.color = Palette.DIM
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(labelText, 0f, dp(12f), textPaint)
        textPaint.textSize = sp(14f)
        textPaint.color = Palette.TEXT
        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textPaint.textAlign = Paint.Align.RIGHT
        val valueText = if (decimals == 0) value.toInt().toString() else "%.${decimals}f".format(value)
        canvas.drawText(if (unitText.isEmpty()) valueText else "$valueText $unitText", w, dp(13f), textPaint)
        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

        val barTop = dp(24f)
        val barHeight = dp(7f)
        val radius = barHeight / 2f
        trackPaint.color = 0xFF1E2A38.toInt()
        canvas.drawRoundRect(0f, barTop, w, barTop + barHeight, radius, radius, trackPaint)
        val fraction = (value / maxValue).toFloat().coerceIn(0f, 1f)
        if (fraction > 0.001f) {
            barPaint.color = barColor
            canvas.drawRoundRect(0f, barTop, w * fraction, barTop + barHeight, radius, radius, barPaint)
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
    private fun sp(value: Float): Float = value * resources.displayMetrics.scaledDensity
}
