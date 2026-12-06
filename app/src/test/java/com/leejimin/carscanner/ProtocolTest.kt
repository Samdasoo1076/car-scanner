package com.leejimin.carscanner

import com.leejimin.carscanner.core.ElmResponse
import com.leejimin.carscanner.core.Hex
import com.leejimin.carscanner.core.ObdFrame
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {

    @Test
    fun compactRemovesSpacesAndUppercases() {
        assertEquals("410C1AF8", Hex.compact("41 0c 1a f8"))
        assertEquals("410C1AF8", Hex.compact(" 41\t0C 1A F8 "))
    }

    @Test
    fun parsesEvenHexOnly() {
        assertArrayEquals(intArrayOf(0x41, 0x0C, 0x1A, 0xF8), Hex.toBytes("41 0C 1A F8"))
        assertNull(Hex.toBytes("41 0C 1A F"))
        assertNull(Hex.toBytes("41 0C ZZ F8"))
        assertNull(Hex.toBytes(""))
    }

    @Test
    fun formatsBytes() {
        assertEquals("41 0C 1A F8", Hex.fromBytes(intArrayOf(0x41, 0x0C, 0x1A, 0xF8)))
        assertEquals("010C", Hex.request(0x01, 0x0C))
    }

    @Test
    fun removesEchoSearchingAndPrompt() {
        val cleaned = ElmResponse.clean("0100", "0100\rSEARCHING...\r41 00 BE 1F A8 13\r\r>")
        assertEquals("4100BE1FA813", cleaned)
    }

    @Test
    fun stripsNulAndControlCharacters() {
        val cleaned = ElmResponse.clean("010C", "\u0000010C\r41 0C\u0000 1A F8\r\r>")
        assertEquals("410C1AF8", cleaned)
    }

    @Test
    fun keepsUnsupportedMarker() {
        assertEquals("?", ElmResponse.clean("ATAT1", "ATAT1\r?\r>"))
        assertTrue(ElmResponse.isError("?"))
    }

    @Test
    fun ignoresBusInitOkButKeepsError() {
        assertEquals("4100BE1FA813", ElmResponse.clean("0100", "0100\rBUS INIT: ...OK\r41 00 BE 1F A8 13\r>"))
        assertTrue(ElmResponse.isError(ElmResponse.clean("0100", "0100\rBUS INIT: ERROR\r>")))
    }

    @Test
    fun textRepliesKeepTheirSpacing() {
        assertEquals("ELM327 V1.5", ElmResponse.clean("ATI", "ELM327 v1.5\r>"))
        assertEquals("14.1V", ElmResponse.clean("ATRV", "14.1V\r>"))
        assertFalse(ElmResponse.isError("ELM327 V1.5"))
    }

    @Test
    fun parsesVoltage() {
        assertEquals(14.1, ElmResponse.parseVoltage("14.1V")!!, 0.001)
        assertEquals(12.6, ElmResponse.parseVoltage("12.6 V")!!, 0.001)
        assertNull(ElmResponse.parseVoltage("?"))
    }

    @Test
    fun detectsNoData() {
        assertTrue(ElmResponse.isNoData(ElmResponse.clean("0111", "NO DATA\r>")))
    }

    @Test
    fun extractsSingleFramePayload() {
        val payload = ObdFrame.firstPayload("41 0C 1A F8", 0x01, 0x0C)
        assertArrayEquals(intArrayOf(0x1A, 0xF8), payload)
    }

    @Test
    fun extractsPayloadWhenEchoRemains() {
        val payload = ObdFrame.firstPayload("410C1AF8", 0x01, 0x0C)
        assertArrayEquals(intArrayOf(0x1A, 0xF8), payload)
    }

    @Test
    fun readsSeveralEcuReplies() {
        val payloads = ObdFrame.payloads("41 0C 1A F8\n41 0C 1A F0", 0x01, 0x0C)
        assertEquals(2, payloads.size)
        assertArrayEquals(intArrayOf(0x1A, 0xF8), payloads[0])
        assertArrayEquals(intArrayOf(0x1A, 0xF0), payloads[1])
    }

    @Test
    fun readsFramePrefixedLines() {
        val response = "014\n0: 49 02 01 4B 4E 41 42\n1: 32 35 31 31 42 47 54\n2: 31 32 33 34 35 36"
        val payload = ObdFrame.firstPayload(response, 0x09, 0x02)
        val vin = payload!!.drop(1).map { it.toChar() }.joinToString("")
        assertEquals("KNAB2511BGT123456", vin)
    }

    @Test
    fun reassemblesIsoTpMultiFrame() {
        val response = "10 14 49 02 01 4B 4E 41\n21 42 32 35 31 31 42 47\n22 54 31 32 33 34 35 36"
        val payload = ObdFrame.firstPayload(response, 0x09, 0x02)
        val vin = payload!!.drop(1).map { it.toChar() }.joinToString("")
        assertEquals("KNAB2511BGT123456", vin)
    }

    @Test
    fun reassemblyLeavesShortFramesAlone() {
        val bytes = intArrayOf(0x41, 0x0C, 0x1A, 0xF8)
        assertArrayEquals(bytes, ObdFrame.reassemble(bytes))
    }

    @Test
    fun readsDtcPayload() {
        val payload = ObdFrame.dtcPayload("43 01 33 01 71 00 00 00", 0x03)
        assertArrayEquals(intArrayOf(0x01, 0x33, 0x01, 0x71, 0x00, 0x00, 0x00), payload)
    }

    @Test
    fun readsFreezeFrameWithFrameNumber() {
        val payload = ObdFrame.firstPayload("42 0C 00 1A F8", 0x02, 0x0C)
        assertArrayEquals(intArrayOf(0x00, 0x1A, 0xF8), payload)
    }
}
