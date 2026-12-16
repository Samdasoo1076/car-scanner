package com.leejimin.carscanner.ui

/**
 * 화면 전체가 쓰는 색. 목업(`work/car-scanner-mockup/index.html`)의 다크/라이트 토큰을 그대로 옮겼다.
 *
 * 값은 [Themes.apply]가 바꾼다. 커스텀 View들은 그릴 때마다 이 값을 읽으므로, 테마를 바꾸면
 * 화면을 다시 만들어 한 번에 새 색으로 그린다.
 */
object Palette {

    var BG = 0xFF0A0C10.toInt()
    var ELEVATED = 0xFF11151C.toInt()
    var SUBTLE = 0x0AFFFFFF
    var HOVER = 0x12FFFFFF
    var BORDER = 0x14FFFFFF
    var BORDER_STRONG = 0x29FFFFFF

    var TEXT = 0xFFF4F6F9.toInt()
    var DIM = 0xFF9AA4B2.toInt()
    var MUTED = 0xFF5E6775.toInt()

    var ACCENT = 0xFF38BDF8.toInt()
    var ACCENT_DIM = 0x2438BDF8
    var GREEN = 0xFF34D399.toInt()
    var GREEN_DIM = 0x2434D399
    var AMBER = 0xFFFBBF24.toInt()
    var AMBER_DIM = 0x24FBBF24
    var RED = 0xFFF87171.toInt()
    var RED_DIM = 0x24F87171

    // 예전 화면들이 쓰던 이름 (같은 색을 가리킨다).
    var SURFACE = ELEVATED
    var SURFACE_2 = ELEVATED
    var STROKE = BORDER
    var ORANGE = AMBER
    var YELLOW = AMBER

    var dark: Boolean = true
        private set

    fun apply(isDark: Boolean) {
        dark = isDark
        if (isDark) {
            BG = 0xFF0A0C10.toInt()
            ELEVATED = 0xFF11151C.toInt()
            SUBTLE = 0x0AFFFFFF
            HOVER = 0x12FFFFFF
            BORDER = 0x14FFFFFF
            BORDER_STRONG = 0x29FFFFFF
            TEXT = 0xFFF4F6F9.toInt()
            DIM = 0xFF9AA4B2.toInt()
            MUTED = 0xFF5E6775.toInt()
            ACCENT = 0xFF38BDF8.toInt()
            ACCENT_DIM = 0x2438BDF8
            GREEN = 0xFF34D399.toInt()
            GREEN_DIM = 0x2434D399
            AMBER = 0xFFFBBF24.toInt()
            AMBER_DIM = 0x24FBBF24
            RED = 0xFFF87171.toInt()
            RED_DIM = 0x24F87171
        } else {
            BG = 0xFFFAFAFA.toInt()
            ELEVATED = 0xFFFFFFFF.toInt()
            SUBTLE = 0x0A0F172A
            HOVER = 0x120F172A
            BORDER = 0x140F172A
            BORDER_STRONG = 0x290F172A
            TEXT = 0xFF0F172A.toInt()
            DIM = 0xFF475569.toInt()
            MUTED = 0xFF94A3B8.toInt()
            ACCENT = 0xFF0284C7.toInt()
            ACCENT_DIM = 0x120284C7
            GREEN = 0xFF059669.toInt()
            GREEN_DIM = 0x12059669
            AMBER = 0xFFD97706.toInt()
            AMBER_DIM = 0x12D97706
            RED = 0xFFDC2626.toInt()
            RED_DIM = 0x12DC2626
        }
        SURFACE = ELEVATED
        SURFACE_2 = ELEVATED
        STROKE = BORDER
        ORANGE = AMBER
        YELLOW = AMBER
    }
}

object Themes {
    const val DARK = "dark"
    const val LIGHT = "light"

    fun isDark(name: String): Boolean = name != LIGHT

    fun apply(name: String) {
        Palette.apply(isDark(name))
    }

    fun next(name: String): String = if (isDark(name)) LIGHT else DARK
}
