package com.leejimin.carscanner

import com.leejimin.carscanner.core.HeaderTitle
import org.junit.Assert.assertEquals
import org.junit.Test

/** 홈 헤더 왼쪽 위 차량 이름: 연결 중 VIN 판별 차종 우선, 없으면 설정 이름. */
class HeaderTitleTest {

    @Test
    fun detectedVehicleWinsWhileConnected() {
        assertEquals(
            "KGM(쌍용) 티볼리 1.6 · 2016년식",
            HeaderTitle.forStatus("KGM(쌍용) 티볼리 1.6 · 2016년식", "기아 더 뉴 모닝 (TA) 1.0")
        )
        assertEquals(
            "기아 모닝 (TA) 1.0 · 2016년식",
            HeaderTitle.forStatus("기아 모닝 (TA) 1.0 · 2016년식", "내 차")
        )
    }

    @Test
    fun fallsBackToSavedNameWhenVinUnavailableOrIdle() {
        assertEquals(
            "기아 더 뉴 모닝 (TA) 1.0",
            HeaderTitle.forStatus("", "기아 더 뉴 모닝 (TA) 1.0")
        )
        assertEquals(
            "기아 더 뉴 모닝 (TA) 1.0",
            HeaderTitle.forStatus("   ", "기아 더 뉴 모닝 (TA) 1.0")
        )
    }

    @Test
    fun trimsWhitespaceFromDetectedName() {
        assertEquals("기아 레이 1.0 · 2018년식", HeaderTitle.forStatus("  기아 레이 1.0 · 2018년식  ", "모닝"))
    }

    @Test
    fun usesFallbackWhenBothAreBlank() {
        assertEquals(HeaderTitle.FALLBACK, HeaderTitle.forStatus("", ""))
        assertEquals(HeaderTitle.FALLBACK, HeaderTitle.forStatus("  ", "  "))
    }
}
