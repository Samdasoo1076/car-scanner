package com.leejimin.carscanner.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.InputType
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast

fun Context.dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()

/** 공통 텍스트. bold는 medium 계열을 쓴다. */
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

fun Context.editText(hintText: String, value: String, numeric: Boolean = false): EditText =
    EditText(this).apply {
        hint = hintText
        setText(value)
        textSize = 15f
        setTextColor(Palette.TEXT)
        setHintTextColor(Palette.MUTED)
        setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
        background = GradientDrawable().apply {
            cornerRadius = dp(10f).toFloat()
            setColor(Palette.SUBTLE)
            setStroke(dp(1f), Palette.BORDER)
        }
        if (numeric) inputType = InputType.TYPE_CLASS_NUMBER
    }

fun Context.toast(message: String) {
    Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

object Permissions {

    /** 어댑터 통신 권한. Android 12+는 주변 기기, 그 아래는 위치 권한을 같이 쓴다. */
    fun required(): Array<String> = if (Build.VERSION.SDK_INT >= 31) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    fun missing(context: Context): List<String> =
        required().filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    /** 출발·도착 지점용 위치 권한. 거부해도 OBD 연결과 주행 기록은 그대로 동작한다. */
    fun location(): Array<String> =
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    fun missingLocation(context: Context): List<String> =
        location().filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    /**
     * Android 13+ 알림 권한. 거부해도 연결 유지 서비스는 그대로 돌고 알림만 보이지 않는다.
     * 그래서 거부를 이유로 연결을 막지 않는다.
     */
    fun missingNotifications(context: Context): List<String> =
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
}
