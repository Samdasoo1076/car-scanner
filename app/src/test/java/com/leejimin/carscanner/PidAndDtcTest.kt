package com.leejimin.carscanner

import com.leejimin.carscanner.core.DtcDatabase
import com.leejimin.carscanner.core.PidRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PidAndDtcTest {

    private fun pid(id: Int) = PidRegistry.def(id)!!

    @Test
    fun decodesEngineRpm() {
        assertEquals(1726.0, pid(0x0C).decode(intArrayOf(0x1A, 0xF8))!!, 0.001)
        assertEquals(6902.0, pid(0x0C).decode(intArrayOf(0x6B, 0xD8))!!, 0.001)
    }

    @Test
    fun decodesSpeed() {
        assertEquals(55.0, pid(0x0D).decode(intArrayOf(0x37))!!, 0.001)
    }

    @Test
    fun decodesCoolantWithOffset() {
        assertEquals(83.0, pid(0x05).decode(intArrayOf(0x7B))!!, 0.001)
        assertEquals(-40.0, pid(0x05).decode(intArrayOf(0x00))!!, 0.001)
    }

    @Test
    fun decodesEngineLoad() {
        assertEquals(100.0, pid(0x04).decode(intArrayOf(0xFF))!!, 0.001)
        assertEquals(50.2, pid(0x04).decode(intArrayOf(0x80))!!, 0.1)
    }

    @Test
    fun decodesMafAndMap() {
        assertEquals(30.0, pid(0x10).decode(intArrayOf(0x0B, 0xB8))!!, 0.001)
        assertEquals(98.0, pid(0x0B).decode(intArrayOf(0x62))!!, 0.001)
    }

    @Test
    fun decodesIntakeAndAmbientTemperature() {
        assertEquals(10.0, pid(0x0F).decode(intArrayOf(0x32))!!, 0.001)
        assertEquals(12.0, pid(0x46).decode(intArrayOf(0x34))!!, 0.001)
    }

    @Test
    fun decodesThrottleAndPedal() {
        assertEquals(50.2, pid(0x11).decode(intArrayOf(0x80))!!, 0.1)
        assertEquals(20.0, pid(0x45).decode(intArrayOf(0x33))!!, 0.1)
    }

    @Test
    fun decodesTimingAdvance() {
        assertEquals(0.0, pid(0x0E).decode(intArrayOf(0x80))!!, 0.001)
        assertEquals(-10.0, pid(0x0E).decode(intArrayOf(0x6C))!!, 0.001)
    }

    @Test
    fun decodesFuelTrims() {
        assertEquals(0.0, pid(0x06).decode(intArrayOf(0x80))!!, 0.01)
        assertEquals(-10.0, pid(0x07).decode(intArrayOf(0x73))!!, 0.5)
    }

    @Test
    fun decodesVoltage() {
        assertEquals(14.096, pid(0x42).decode(intArrayOf(0x37, 0x10))!!, 0.001)
    }

    @Test
    fun decodesFuelLevel() {
        assertEquals(50.2, pid(0x2F).decode(intArrayOf(0x80))!!, 0.1)
    }

    @Test
    fun decodesFuelRate() {
        assertEquals(5.0, pid(0x5E).decode(intArrayOf(0x00, 0x64))!!, 0.001)
    }

    @Test
    fun decodesRunTimeAndDistance() {
        assertEquals(300.0, pid(0x1F).decode(intArrayOf(0x01, 0x2C))!!, 0.001)
        assertEquals(1240.0, pid(0x31).decode(intArrayOf(0x04, 0xD8))!!, 0.001)
    }

    @Test
    fun decodesOdometer() {
        assertEquals(12345.6, pid(0xA6).decode(intArrayOf(0x00, 0x01, 0xE2, 0x40))!!, 0.001)
    }

    @Test
    fun rejectsShortData() {
        assertNull(pid(0x0C).decode(intArrayOf(0x1A)))
        assertNull(pid(0x42).decode(intArrayOf(0x00)))
    }

    @Test
    fun formatsWithUnitAndDecimals() {
        assertEquals("1725 RPM", pid(0x0C).display(1725.5))
        assertEquals("83 °C", pid(0x05).display(83.4))
        assertEquals("14.096 V", pid(0x42).display(14.096))
    }

    @Test
    fun hasAtLeastTwentyFivePids() {
        assertTrue(PidRegistry.all.size >= 25)
    }

    @Test
    fun decodesSupportedBitmap() {
        val bitmap = intArrayOf(0xBE, 0x1F, 0xA8, 0x13)
        val supported = PidRegistry.supportedFromBitmap(0x00, bitmap)
        assertTrue(supported.contains(0x01))
        assertTrue(supported.contains(0x04))
        assertTrue(supported.contains(0x0C))
        assertTrue(supported.contains(0x0D))
        assertTrue(supported.contains(0x10))
        assertFalse(supported.contains(0x02))
    }

    @Test
    fun bitmapEncodeDecodeRoundTrip() {
        val pids = setOf(0x01, 0x04, 0x05, 0x0C, 0x0D, 0x20)
        val encoded = PidRegistry.encodeBitmap(0x00, pids)
        assertEquals(pids, PidRegistry.supportedFromBitmap(0x00, encoded))
    }

    @Test
    fun decodesDtcLetters() {
        assertEquals("P0133", DtcDatabase.decode(0x01, 0x33))
        assertEquals("P0171", DtcDatabase.decode(0x01, 0x71))
        assertEquals("P0300", DtcDatabase.decode(0x03, 0x00))
        assertEquals("C0035", DtcDatabase.decode(0x40, 0x35))
        assertEquals("B0001", DtcDatabase.decode(0x80, 0x01))
        assertEquals("U0100", DtcDatabase.decode(0xC1, 0x00))
        assertEquals("P2135", DtcDatabase.decode(0x21, 0x35))
    }

    @Test
    fun splitsDtcPayloadAndStopsAtZero() {
        val codes = DtcDatabase.decodeAll(intArrayOf(0x01, 0x33, 0x01, 0x71, 0x00, 0x00, 0x00, 0x00))
        assertEquals(listOf("P0133", "P0171"), codes)
    }

    @Test
    fun emptyDtcPayloadMeansNoCodes() {
        assertTrue(DtcDatabase.decodeAll(intArrayOf(0, 0, 0, 0)).isEmpty())
    }

    @Test
    fun dictionaryCoversOverOneHundredCodes() {
        assertTrue("사전 항목 수: " + DtcDatabase.size(), DtcDatabase.size() >= 100)
        assertTrue(DtcDatabase.known("P0420"))
        assertTrue(DtcDatabase.known("U0100"))
    }

    @Test
    fun describesKnownAndUnknownCodes() {
        assertTrue(DtcDatabase.describe("P0420").contains("촉매"))
        assertTrue(DtcDatabase.describe("P0171").contains("희박"))
        assertTrue(DtcDatabase.describe("P0FFF").contains("제조사"))
        assertTrue(DtcDatabase.describe("U0999").contains("네트워크"))
        assertNotNull(DtcDatabase.describe("B1234"))
    }

    @Test
    fun validatesDtcShape() {
        assertTrue(DtcDatabase.isDecodable("P0133"))
        assertTrue(DtcDatabase.isDecodable("U0100"))
        assertFalse(DtcDatabase.isDecodable("P000"))
        assertFalse(DtcDatabase.isDecodable("0133"))
    }
}
