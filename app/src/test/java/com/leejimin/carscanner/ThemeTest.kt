package com.leejimin.carscanner

import com.leejimin.carscanner.ui.Palette
import com.leejimin.carscanner.ui.Themes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 목업의 다크/라이트 토큰:
 * - 기본은 다크, 전환 버튼은 dark ↔ light로만 바뀐다.
 * - 라이트에서는 배경이 밝고 글자가 어둡다(다크와 반대).
 */
class ThemeTest {

    @After
    fun restoreDark() {
        Themes.apply(Themes.DARK)
    }

    @Test
    fun `기본 값은 다크`() {
        assertTrue(Themes.isDark(Themes.DARK))
        assertFalse(Themes.isDark(Themes.LIGHT))
    }

    @Test
    fun `전환은 다크와 라이트를 오간다`() {
        assertEquals(Themes.LIGHT, Themes.next(Themes.DARK))
        assertEquals(Themes.DARK, Themes.next(Themes.LIGHT))
    }

    @Test
    fun `다크에서는 배경이 어둡고 글자가 밝다`() {
        Themes.apply(Themes.DARK)
        assertTrue(luminance(Palette.BG) < 0.2)
        assertTrue(luminance(Palette.TEXT) > 0.8)
    }

    @Test
    fun `라이트에서는 배경이 밝고 글자가 어둡다`() {
        Themes.apply(Themes.LIGHT)
        assertTrue(luminance(Palette.BG) > 0.9)
        assertTrue(luminance(Palette.TEXT) < 0.2)
    }

    @Test
    fun `테마를 바꾸면 강조색도 바뀐다`() {
        Themes.apply(Themes.DARK)
        val darkAccent = Palette.ACCENT
        Themes.apply(Themes.LIGHT)
        assertNotEquals(darkAccent, Palette.ACCENT)
        assertEquals(0xFF0284C7.toInt(), Palette.ACCENT)
    }

    @Test
    fun `예전 이름은 새 토큰과 같은 색을 가리킨다`() {
        Themes.apply(Themes.DARK)
        assertEquals(Palette.ELEVATED, Palette.SURFACE)
        assertEquals(Palette.BORDER, Palette.STROKE)
        assertEquals(Palette.AMBER, Palette.ORANGE)
    }

    private fun luminance(color: Int): Double {
        val r = (color shr 16 and 0xFF) / 255.0
        val g = (color shr 8 and 0xFF) / 255.0
        val b = (color and 0xFF) / 255.0
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }
}
