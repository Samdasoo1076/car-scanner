package com.leejimin.carscanner

import com.leejimin.carscanner.core.ClusterOdometer
import com.leejimin.carscanner.core.DemoTransport
import com.leejimin.carscanner.core.Elm327Session
import com.leejimin.carscanner.core.ElmConfig
import com.leejimin.carscanner.core.ObdTransport
import com.leejimin.carscanner.core.TransportKind
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 계기판(7C6) 총 주행거리: `62 B0 02` 응답 파싱(싱글/멀티프레임·헤더 표시)과
 * `ATSH 7C6` → `22 B0 02` → `ATSH 7DF` 순서, 실패 시에도 기본 헤더 복구.
 */
class ClusterOdometerTest {

    /** 명령을 기록하고 정해진 응답을 돌려주는 ELM327 클론. */
    private class FakeAdapter(
        private val failHeader: Boolean = false,
        private val replies: (String) -> String
    ) : ObdTransport {
        val commands = ArrayList<String>()
        override val displayName = "fake elm327"
        override val kind = TransportKind.DEMO
        override var isConnected: Boolean = true
        override fun connect() { isConnected = true }
        override fun disconnect() { isConnected = false }
        override fun write(bytes: ByteArray) {
            commands.add(String(bytes, Charsets.US_ASCII).trim())
        }
        override fun read(timeoutMs: Long): ByteArray {
            val command = commands.last()
            if (command.startsWith("ATSH") && failHeader) return "?\r\r>".toByteArray(Charsets.US_ASCII)
            val reply = replies(command)
            return (reply + "\r\r>").toByteArray(Charsets.US_ASCII)
        }
        override fun flush() {}
    }

    /** Kona/Niro 예: payload[6..8] = 01 6A 8A = 92,810 km (ISO-TP 멀티프레임). */
    private val konaFrames = "10 0F 62 B0 02 60 00 00\r21 00 00 B7 01 6A 8A 00\r22 00 00"

    private fun session(transport: ObdTransport, longTimeout: Long = 6000): Elm327Session =
        Elm327Session(transport, ElmConfig(commandTimeoutMs = 120, longTimeoutMs = longTimeout))

    // ------------------------------------------------------------------ parsing

    @Test
    fun parsesSingleFramePayload() {
        val reading = ClusterOdometer.parse("62 B0 02 60 00 00 00 00 B7 01 6A 8A 00 00 00")
        assertNotNull(reading)
        assertEquals(92_810, reading!!.km)
        assertEquals(ClusterOdometer.PRIMARY_OFFSET, reading.offset)
    }

    @Test
    fun parsesIsoTpMultiFrame() {
        val reading = ClusterOdometer.parse(konaFrames)
        assertNotNull(reading)
        assertEquals(92_810, reading!!.km)
        assertEquals("92,810", reading.formatted)
    }

    @Test
    fun parsesHeadersOnReply() {
        val reply = "7CE 10 0F 62 B0 02 60 00 00\r7CE 21 00 00 B7 01 6A 8A 00\r7CE 22 00 00"
        assertEquals(92_810, ClusterOdometer.parse(reply)!!.km)
    }

    @Test
    fun parsesPicantoStyleReply() {
        // Pelican Kia Picanto: payload[6..8] = 00 26 69 = 9,833 km
        val reply = "10 0C 62 B0 02 00 00 00\r21 00 00 00 00 26 69"
        assertEquals(9_833, ClusterOdometer.parse(reply)!!.km)
    }

    @Test
    fun toleratesCounterPrefixesAndExtraLines() {
        val reply = "SEARCHING...\r0: 62 B0 02 60 00 00 00\r1: 00 B7 01 6A 8A 00 00 00\r>"
        assertEquals(92_810, ClusterOdometer.parse(reply)!!.km)
    }

    @Test
    fun ignoresNoDataAndErrors() {
        assertNull(ClusterOdometer.parse(""))
        assertNull(ClusterOdometer.parse("NO DATA"))
        assertNull(ClusterOdometer.parse("SEARCHING...\rNO DATA"))
        assertNull(ClusterOdometer.parse("?"))
        assertNull(ClusterOdometer.parse("BUFFER FULL"))
        assertNull(ClusterOdometer.parse("62 B0 02 00 00 00"))
    }

    @Test
    fun rejectsOutOfRangeValues() {
        // FF FF FF(16,777,215 km)도, 0 km도 계기판 값으로 받지 않는다.
        assertNull(ClusterOdometer.parse("62 B0 02 FF FF FF FF FF FF FF FF FF FF FF FF"))
        val chained = ClusterOdometer.fromPayload(intArrayOf(0))
        assertNull(chained)
    }

    @Test
    fun fallsBackToNearbyOffsetWhenPrimaryIsInvalid() {
        val reading = ClusterOdometer.fromPayload(intArrayOf(0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0xFF, 0xFF, 0xFF))
        assertNotNull(reading)
        assertEquals(5, reading!!.offset)
        assertEquals(0x00FFFF, reading.km)
    }

    @Test
    fun findsPayloadAfterIsoTpReassembly() {
        val payload = ClusterOdometer.findPayload(intArrayOf(0x62, 0xB0, 0x02, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x02, 0x66, 0x9D))
        assertNotNull(payload)
        assertArrayEquals(intArrayOf(0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x02, 0x66, 0x9D), payload)
    }

    // ------------------------------------------------------------------ session sequence

    @Test
    fun switchesHeaderReadsAndRestores() {
        val adapter = FakeAdapter { command ->
            when {
                command.startsWith("ATSH") -> "OK"
                command == ClusterOdometer.REQUEST -> konaFrames
                else -> "NODATA"
            }
        }
        val reading = ClusterOdometer.read(session(adapter))
        assertEquals(92_810, reading!!.km)
        assertEquals(listOf("ATSH 7C6", "22B002", "ATSH 7DF"), adapter.commands)
    }

    @Test
    fun restoresHeaderAfterNoData() {
        val adapter = FakeAdapter { command -> if (command.startsWith("ATSH")) "OK" else "NO DATA" }
        assertNull(ClusterOdometer.read(session(adapter)))
        assertEquals("ATSH 7DF", adapter.commands.last())
    }

    @Test
    fun restoresHeaderAfterTimeout() {
        val adapter = FakeAdapter { command -> if (command.startsWith("ATSH")) "OK" else "" }
        assertNull(ClusterOdometer.read(session(adapter, longTimeout = 150)))
        assertEquals("ATSH 7DF", adapter.commands.last())
        val log = adapter.commands.joinToString(" ")
        assertTrue(log.contains("ATSH 7C6"))
    }

    @Test
    fun leavesHeaderAloneWhenCloneRefusesIt() {
        val adapter = FakeAdapter(failHeader = true) { "NODATA" }
        assertNull(ClusterOdometer.read(session(adapter)))
        // 헤더 전환이 거절되면 조회도 복구도 보내지 않는다(기본 헤더가 그대로다).
        assertEquals(listOf("ATSH 7C6"), adapter.commands)
    }

    @Test
    fun returnsNullWhenAdapterIsDisconnected() {
        val adapter = FakeAdapter { "NODATA" }
        adapter.isConnected = false
        assertNull(ClusterOdometer.read(session(adapter)))
    }

    @Test
    fun demoVehicleAnswersOnlyOnClusterHeader() {
        val transport = RecordingDemo()
        val elm = session(transport)
        transport.connect()
        assertEquals("OK", elm.command("ATSH 7C6").trim())
        val reading = ClusterOdometer.parse(elm.command(ClusterOdometer.REQUEST))
        assertEquals(92_810, reading!!.km)
        assertEquals("OK", elm.command("ATSH 7DF").trim())
        // 기본 헤더로 물으면 계기판은 답하지 않는다.
        assertTrue(elm.command(ClusterOdometer.REQUEST).uppercase().contains("NODATA"))
        // 실제 조회 경로(헤더 전환 → 조회 → 복구)도 확인한다.
        assertEquals(92_810, ClusterOdometer.read(elm)!!.km)
        assertEquals("ATSH 7DF", transport.commands.last())
    }

    @Test
    fun logsRawClusterReplyForDiagnosis() {
        val adapter = FakeAdapter { command ->
            when {
                command.startsWith("ATSH") -> "OK"
                else -> "62 B0 02 11 22 33 44 55 66 77 88"
            }
        }
        val elm = session(adapter)
        val reading = ClusterOdometer.read(elm)
        assertNull(reading)
        val text = elm.log.asText()
        assertTrue(text.contains("계기판 총주행거리 응답 없음"))
        assertTrue(text.contains("62B0021122334455667788"))
        assertTrue(ClusterOdometer.lastResult.contains("응답 없음"))
        assertTrue(ClusterOdometer.lastRawReply.contains("62B0021122334455667788"))
    }

    /** DemoTransport를 감싸 보낸 명령을 기록한다. */
    private class RecordingDemo : ObdTransport {
        private val inner = DemoTransport()
        val commands = ArrayList<String>()
        override val displayName = inner.displayName
        override val kind: TransportKind = inner.kind
        override val isConnected: Boolean get() = inner.isConnected
        override fun connect() = inner.connect()
        override fun disconnect() = inner.disconnect()
        override fun write(bytes: ByteArray) {
            commands.add(String(bytes, Charsets.US_ASCII).trim())
            inner.write(bytes)
        }
        override fun read(timeoutMs: Long): ByteArray = inner.read(timeoutMs)
        override fun flush() = inner.flush()
    }
}
