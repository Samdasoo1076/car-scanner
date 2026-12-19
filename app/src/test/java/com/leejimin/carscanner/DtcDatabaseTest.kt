package com.leejimin.carscanner

import com.leejimin.carscanner.core.DtcDatabase
import com.leejimin.carscanner.core.VinDecoder.Manufacturer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 제조사별 고장 코드 사전:
 * - 표준 코드(P0xxx·P2xxx·C0xxx·B0xxx·U0xxx)는 제조사와 무관하게 같은 설명
 * - 제조사 고유 코드(P1xxx·C1xxx 등)는 제조사마다 다르게 해석(현대 vs 기아 vs KGM 등)
 * - 매핑 없는 고유 코드는 타 제조사 설명을 빌려오지 않고 안전하게 안내
 */
class DtcDatabaseTest {

    @Test
    fun standardCodesAreSharedAcrossManufacturers() {
        for (manufacturer in Manufacturer.values()) {
            assertTrue(manufacturer.name, DtcDatabase.describe("P0420", manufacturer).contains("촉매"))
            assertTrue(manufacturer.name, DtcDatabase.describe("P0171", manufacturer).contains("희박"))
            assertTrue(manufacturer.name, DtcDatabase.describe("U0100", manufacturer).contains("엔진 ECU"))
            assertTrue(manufacturer.name, DtcDatabase.known("P0420", manufacturer))
        }
    }

    @Test
    fun manufacturerSpecificDetection() {
        assertTrue(DtcDatabase.isManufacturerSpecific("P1120"))
        assertTrue(DtcDatabase.isManufacturerSpecific("P3ABC"))
        assertTrue(DtcDatabase.isManufacturerSpecific("C1101"))
        assertTrue(DtcDatabase.isManufacturerSpecific("B1234"))
        assertTrue(DtcDatabase.isManufacturerSpecific("U1000"))
        assertFalse(DtcDatabase.isManufacturerSpecific("P0420"))
        assertFalse(DtcDatabase.isManufacturerSpecific("P2FFF"))
        assertFalse(DtcDatabase.isManufacturerSpecific("C0035"))
        assertFalse(DtcDatabase.isManufacturerSpecific("U0100"))
    }

    @Test
    fun hyundaiAndKiaReadSameCodeDifferently() {
        val hyundai = DtcDatabase.describe("P1102", Manufacturer.HYUNDAI)
        val kia = DtcDatabase.describe("P1102", Manufacturer.KIA)
        assertTrue(hyundai, hyundai.contains("맵 센서"))
        assertTrue(kia, kia.contains("O2 센서"))
        assertFalse(hyundai == kia)

        val hyundaiP1103 = DtcDatabase.describe("P1103", Manufacturer.HYUNDAI)
        assertTrue(hyundaiP1103.contains("맵 센서"))
        // 기아 사전에는 P1103이 없다 — 현대 설명을 빌려오지 않고 기아 고유 코드 안내로 떨어진다.
        val kiaP1103 = DtcDatabase.describe("P1103", Manufacturer.KIA)
        assertTrue(kiaP1103, kiaP1103.contains("기아 고유 고장 코드"))
        assertTrue(kiaP1103, kiaP1103.contains("매뉴얼"))
        assertFalse(kiaP1103, kiaP1103.contains("맵 센서"))
        assertFalse(DtcDatabase.known("P1103", Manufacturer.KIA))
        assertTrue(DtcDatabase.known("P1103", Manufacturer.HYUNDAI))
    }

    @Test
    fun genesisUsesHyundaiFamilyCodes() {
        assertEquals(
            DtcDatabase.describe("P1110", Manufacturer.HYUNDAI),
            DtcDatabase.describe("P1110", Manufacturer.GENESIS)
        )
        assertTrue(DtcDatabase.describe("P1110", Manufacturer.GENESIS).contains("스로틀"))
        assertTrue(DtcDatabase.known("P1118", Manufacturer.GENESIS))
    }

    @Test
    fun kgmSsangYongCodes() {
        assertTrue(DtcDatabase.describe("P1120", Manufacturer.KGM_SSANGYONG).contains("가속 페달 센서 #1"))
        assertTrue(DtcDatabase.describe("P1115", Manufacturer.KGM_SSANGYONG).contains("냉각수"))
        assertTrue(DtcDatabase.describe("P1191", Manufacturer.KGM_SSANGYONG).contains("레일 압력"))
        assertTrue(DtcDatabase.describe("P1235", Manufacturer.KGM_SSANGYONG).contains("VGT"))
        assertTrue(DtcDatabase.describe("P1678", Manufacturer.KGM_SSANGYONG).contains("예열 플러그"))
        assertTrue(DtcDatabase.describe("C1101", Manufacturer.KGM_SSANGYONG).contains("배터리"))
        assertTrue(DtcDatabase.known("P1120", Manufacturer.KGM_SSANGYONG))
        assertTrue(DtcDatabase.known("C1061", Manufacturer.KGM_SSANGYONG))

        val hyundai = DtcDatabase.describe("P1120", Manufacturer.HYUNDAI)
        val kgm = DtcDatabase.describe("P1120", Manufacturer.KGM_SSANGYONG)
        assertFalse("현대와 KGM은 같은 P1120이 다르다", hyundai == kgm)
    }

    @Test
    fun chevroletGmCodes() {
        assertTrue(DtcDatabase.describe("P1106", Manufacturer.CHEVROLET_GM).contains("맵 센서"))
        assertTrue(DtcDatabase.describe("P1133", Manufacturer.CHEVROLET_GM).contains("O2 센서"))
        assertTrue(DtcDatabase.describe("P1125", Manufacturer.CHEVROLET_GM).contains("가속 페달"))
        assertTrue(DtcDatabase.describe("P1171", Manufacturer.CHEVROLET_GM).contains("희박"))
        assertTrue(DtcDatabase.known("P1133", Manufacturer.CHEVROLET_GM))
        assertEquals(
            DtcDatabase.describe("P1133", Manufacturer.CHEVROLET_GM),
            DtcDatabase.describe("P1133", Manufacturer.CHEVROLET_GM)
        )
    }

    @Test
    fun renaultKoreaCodes() {
        assertTrue(DtcDatabase.describe("P1683", Manufacturer.RENAULT_KOREA).contains("배터리"))
        assertTrue(DtcDatabase.describe("P1205", Manufacturer.RENAULT_KOREA).contains("DPF"))
        assertTrue(DtcDatabase.describe("P1641", Manufacturer.RENAULT_KOREA).contains("히터"))
        assertTrue(DtcDatabase.known("P1683", Manufacturer.RENAULT_KOREA))
    }

    @Test
    fun unmappedManufacturerCodeNeverBorrowsAnotherBrand() {
        // P1ABC는 어느 제조사 사전에도 없다.
        val kgm = DtcDatabase.describe("P1ABC", Manufacturer.KGM_SSANGYONG)
        assertTrue(kgm, kgm.contains("KGM(쌍용) 고유 고장 코드"))
        assertTrue(kgm, kgm.contains("매뉴얼"))
        assertFalse(kgm, kgm.contains("현대") || kgm.contains("기아") || kgm.contains("맵 센서"))

        val chevrolet = DtcDatabase.describe("C1ABC", Manufacturer.CHEVROLET_GM)
        assertTrue(chevrolet, chevrolet.contains("쉐보레(GM) 고유 고장 코드"))
        assertFalse(chevrolet, chevrolet.contains("현대"))

        val kia = DtcDatabase.describe("P1ABC", Manufacturer.KIA)
        assertTrue(kia, kia.contains("기아 고유 고장 코드"))
        assertFalse(DtcDatabase.known("P1ABC", Manufacturer.KIA))
    }

    @Test
    fun unknownManufacturerSpecificCodeIsSafe() {
        val text = DtcDatabase.describe("P1ABC")
        assertTrue(text, text.contains("제조사 고유 고장 코드"))
        assertTrue(text, text.contains("매뉴얼"))
        assertFalse(text, text.contains("현대") || text.contains("기아"))
        assertFalse(DtcDatabase.known("P1ABC"))
    }

    @Test
    fun genericUnknownCodeStillFallsBackToFamily() {
        assertTrue(DtcDatabase.describe("P0FFF", Manufacturer.KIA).contains("제조사"))
        assertTrue(DtcDatabase.describe("U0999", Manufacturer.HYUNDAI).contains("네트워크"))
        assertNotNull(DtcDatabase.describe("B0777", Manufacturer.KGM_SSANGYONG))
    }

    @Test
    fun dictionaryStillCoversOldSize() {
        assertTrue("항목 수: " + DtcDatabase.size(), DtcDatabase.size() >= 130)
        assertTrue(DtcDatabase.known("P0420"))
        assertTrue(DtcDatabase.known("U0100"))
        assertTrue(DtcDatabase.describe("P0420").contains("촉매"))
    }
}
