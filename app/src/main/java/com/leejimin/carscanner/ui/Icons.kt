package com.leejimin.carscanner.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** 화면에서 쓰는 아이콘. 이모지 대신 24×24 격자에 선을 그려 그린다(Lucide 계열 모양). */
enum class Icon {
    GAUGE, PULSE, CAR, SLIDERS, SUN, MOON, CHEVRON, SEARCH, SHIELD,
    ODOMETER, SYNC, TERMINAL, PLUS, FUEL, DROP, CHECK, ALERT
}

/**
 * 벡터 아이콘 한 개. VectorDrawable 대신 Canvas에 직접 그려서 리소스 없이 테마 색을 따른다.
 */
class IconView @JvmOverloads constructor(
    context: Context,
    val icon: Icon = Icon.GAUGE,
    attrs: AttributeSet? = null
) : View(context) {

    var tint: Int = Palette.DIM
        set(value) {
            field = value
            invalidate()
        }

    var strokeWidth: Float = 1.9f
        set(value) {
            field = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()
    private val rect = RectF()

    init {
        paint.strokeWidth = strokeWidth
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = dp(20f)
        setMeasuredDimension(
            resolveSize(size, widthMeasureSpec),
            resolveSize(size, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side = min(width, height).toFloat()
        if (side <= 0f) return
        val scale = side / 24f
        canvas.save()
        canvas.translate((width - side) / 2f, (height - side) / 2f)
        canvas.scale(scale, scale)
        paint.color = tint
        paint.strokeWidth = strokeWidth
        fill.color = tint
        drawIcon(canvas)
        canvas.restore()
    }

    private fun drawIcon(canvas: Canvas) {
        when (icon) {
            Icon.GAUGE -> {
                rect.set(3f, 4f, 21f, 22f)
                canvas.drawArc(rect, 180f, 180f, false, paint)
                canvas.drawLine(12f, 13f, 15.6f, 8.4f, paint)
                canvas.drawCircle(12f, 13f, 1.4f, fill)
            }

            Icon.PULSE -> {
                path.reset()
                path.moveTo(2f, 12f)
                path.lineTo(6f, 12f)
                path.lineTo(9f, 5f)
                path.lineTo(13f, 19f)
                path.lineTo(16f, 12f)
                path.lineTo(22f, 12f)
                canvas.drawPath(path, paint)
            }

            Icon.CAR -> {
                rect.set(3f, 7f, 21f, 16f)
                canvas.drawRoundRect(rect, 3f, 3f, paint)
                canvas.drawLine(7f, 11f, 17f, 11f, paint)
                canvas.drawCircle(7.5f, 18f, 1.8f, paint)
                canvas.drawCircle(16.5f, 18f, 1.8f, paint)
            }

            Icon.SLIDERS -> {
                canvas.drawLine(3f, 6f, 21f, 6f, paint)
                canvas.drawLine(3f, 12f, 21f, 12f, paint)
                canvas.drawLine(3f, 18f, 21f, 18f, paint)
                knob(canvas, 9f, 6f)
                knob(canvas, 15f, 12f)
                knob(canvas, 7f, 18f)
            }

            Icon.SUN -> {
                canvas.drawCircle(12f, 12f, 4f, paint)
                for (i in 0 until 8) {
                    val angle = Math.PI * i / 4
                    val x1 = 12f + (6.6f * cos(angle)).toFloat()
                    val y1 = 12f + (6.6f * sin(angle)).toFloat()
                    val x2 = 12f + (9.2f * cos(angle)).toFloat()
                    val y2 = 12f + (9.2f * sin(angle)).toFloat()
                    canvas.drawLine(x1, y1, x2, y2, paint)
                }
            }

            Icon.MOON -> {
                canvas.drawCircle(11.5f, 12f, 8f, fill)
                fill.color = Palette.BG
                canvas.drawCircle(16f, 8.2f, 6.6f, fill)
                fill.color = tint
            }

            Icon.CHEVRON -> {
                path.reset()
                path.moveTo(9f, 5f)
                path.lineTo(16f, 12f)
                path.lineTo(9f, 19f)
                canvas.drawPath(path, paint)
            }

            Icon.SEARCH -> {
                canvas.drawCircle(10.5f, 10.5f, 6.5f, paint)
                canvas.drawLine(15.4f, 15.4f, 20f, 20f, paint)
            }

            Icon.SHIELD -> {
                path.reset()
                path.moveTo(12f, 2.5f)
                path.lineTo(19.5f, 5.5f)
                path.lineTo(19.5f, 12f)
                path.cubicTo(19.5f, 17f, 12f, 21.5f, 12f, 21.5f)
                path.cubicTo(12f, 21.5f, 4.5f, 17f, 4.5f, 12f)
                path.lineTo(4.5f, 5.5f)
                path.close()
                canvas.drawPath(path, paint)
            }

            Icon.ODOMETER -> {
                rect.set(4f, 3f, 20f, 9f)
                canvas.drawOval(rect, paint)
                rect.set(4f, 7.5f, 20f, 13.5f)
                canvas.drawArc(rect, 0f, 180f, false, paint)
                rect.set(4f, 12.5f, 20f, 18.5f)
                canvas.drawArc(rect, 0f, 180f, false, paint)
                canvas.drawLine(4f, 6f, 4f, 15.5f, paint)
                canvas.drawLine(20f, 6f, 20f, 15.5f, paint)
            }

            Icon.SYNC -> {
                canvas.drawLine(12f, 16f, 12f, 5f, paint)
                path.reset()
                path.moveTo(7f, 10f)
                path.lineTo(12f, 5f)
                path.lineTo(17f, 10f)
                canvas.drawPath(path, paint)
                path.reset()
                path.moveTo(5f, 16f)
                path.lineTo(5f, 20f)
                path.lineTo(19f, 20f)
                path.lineTo(19f, 16f)
                canvas.drawPath(path, paint)
            }

            Icon.TERMINAL -> {
                rect.set(3f, 4f, 21f, 20f)
                canvas.drawRoundRect(rect, 2.5f, 2.5f, paint)
                path.reset()
                path.moveTo(7f, 9f)
                path.lineTo(10f, 12f)
                path.lineTo(7f, 15f)
                canvas.drawPath(path, paint)
                canvas.drawLine(12.5f, 15f, 17f, 15f, paint)
            }

            Icon.PLUS -> {
                canvas.drawLine(12f, 5f, 12f, 19f, paint)
                canvas.drawLine(5f, 12f, 19f, 12f, paint)
            }

            Icon.FUEL -> {
                rect.set(4f, 4f, 14f, 20f)
                canvas.drawRoundRect(rect, 2.5f, 2.5f, paint)
                canvas.drawLine(7f, 4f, 7f, 8f, paint)
                path.reset()
                path.moveTo(14f, 9.5f)
                path.lineTo(17.5f, 9.5f)
                path.lineTo(17.5f, 14f)
                canvas.drawPath(path, paint)
                canvas.drawLine(17.5f, 17.5f, 20f, 17.5f, paint)
            }

            Icon.DROP -> {
                path.reset()
                path.moveTo(12f, 3f)
                path.cubicTo(8f, 8f, 6f, 11f, 6f, 14.5f)
                path.cubicTo(6f, 17.8f, 8.7f, 20.5f, 12f, 20.5f)
                path.cubicTo(15.3f, 20.5f, 18f, 17.8f, 18f, 14.5f)
                path.cubicTo(18f, 11f, 16f, 8f, 12f, 3f)
                path.close()
                canvas.drawPath(path, paint)
            }

            Icon.CHECK -> {
                path.reset()
                path.moveTo(5f, 13f)
                path.lineTo(10f, 18f)
                path.lineTo(19f, 6f)
                canvas.drawPath(path, paint)
            }

            Icon.ALERT -> {
                path.reset()
                path.moveTo(12f, 3f)
                path.lineTo(22f, 20f)
                path.lineTo(2f, 20f)
                path.close()
                canvas.drawPath(path, paint)
                canvas.drawLine(12f, 9f, 12f, 14f, paint)
                canvas.drawCircle(12f, 17f, 0.9f, fill)
            }
        }
    }

    private fun knob(canvas: Canvas, x: Float, y: Float) {
        val radius = 2.6f
        paint.style = Paint.Style.FILL
        paint.color = Palette.BG
        canvas.drawCircle(x, y, radius, paint)
        paint.style = Paint.Style.STROKE
        paint.color = tint
        canvas.drawCircle(x, y, radius, paint)
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()
}
