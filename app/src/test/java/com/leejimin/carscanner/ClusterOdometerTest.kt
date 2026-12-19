package com.leejimin.carscanner

import com.leejimin.carscanner.core.ClusterOdometer
import com.leejimin.carscanner.core.DemoTransport
import com.leejimin.carscanner.core.DemoVehicle
import com.leejimin.carscanner.core.Elm327Session
import com.leejimin.carscanner.core.ElmConfig
import com.leejimin.carscanner.core.ObdTransport
import com.leejimin.carscanner.core.TransportKind
import com.leejimin.carscanner.core.VinDecoder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 총 주행거리 조회:
 * - 계기판(7C6) `62 B0 02` 응답 파싱(싱글/멀티프레임·헤더 표시)
 * - `ATSH 7C6` → 명시적 Flow Control(`ATFCSH/ATFCSD/ATFCSM 1`) → `22 B0 02`
 * - 응답 없으면 `ATFCSM 0` 후 재시도, 그래도 없으면 7E0(`22 ED 03`·`2103`) 폴백
 * - 어떤 경우에도 `ATFCSM 0`·`ATSH 7DF`(필요 시 ATD) 복구
 */
class ClusterOdometerTest {

    /** 명령을 기록하고 정해진 응답을 돌려주는 ELM327 클론. 현재 헤더 상태를 기억한다. */
    private class FakeAdapter(
        private val failHeader: Boolean = false,
        private val replies: (String) -> String
    ) : ObdTransport {
        val commands = ArrayList<String>()
        var headerNow: String = "7DF"
            private set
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
            if (command.startsWith("ATSH")) headerNow = command.removePrefix("ATSH").trim().uppercase()
            val reply = replies(command)
            return (reply + "\r\r>").toByteArray(Charsets.US_ASCII)
        }
        override fun flush() {}
    }

    /** Kona/Niro 예: payload[6..8] = 01 6A 8A = 92,810 km (ISO-TP 멀티프레임). */
    private val konaFrames = "10 0F 62 B0 02 60 00 00\r21 00 00 B7 01 6A 8A 00\r22 00 00"

    private fun session(transport: ObdTransport, longTimeout: Long = 6000): Elm327Session =
        Elm327Session(transport, ElmConfig(commandTimeoutMs = 120, longTimeoutMs = longTimeout))

    /** 7E0 `22 ED 03` 응답: `62 ED 03` 뒤 payload(53바이트)의 49..52에 32-bit big-endian ÷1000 km. */
    private fun engineDataFrames(kmTimes1000: Long): String {
        val after = IntArray(53)
        putU32(after, ClusterOdometer.ENGINE_DATA_OFFSET, kmTimes1000)
        val full = intArrayOf(0x62, 0xED, 0x03) + after
        return isoFrames(full)
    }

    /** 7E0 `21 03` 응답: `61 03` 뒤 payload(61바이트)의 57..60에 32-bit big-endian ÷1000 km. */
    private fun engineMemoryFrames(kmTimes1000: Long): String {
        val after = IntArray(61)
        putU32(after, ClusterOdometer.ENGINE_MEMORY_OFFSET, kmTimes1000)
        val full = intArrayOf(0x61, 0x03) + after
        return isoFrames(full)
    }

    private fun putU32(target: IntArray, offset: Int, value: Long) {
        target[offset] = ((value shr 24) and 0xFF).toInt()
        target[offset + 1] = ((value shr 16) and 0xFF).toInt()
        target[offset + 2] = ((value shr 8) and 0xFF).toInt()
        target[offset + 3] = (value and 0xFF).toInt()
    }

    private fun isoFrames(payload: IntArray): String {
        val out = StringBuilder()
        out.append("%02X %02X".format(0x10 or ((payload.size shr 8) and 0x0F), payload.size and 0xFF))
        var index = 0
        repeat(6) { if (index < payload.size) out.append(" %02X".format(payload[index++])); }
        var frame = 1
        while (index < payload.size) {
            out.append('\r').append("%02X".format(0x20 or (frame and 0x0F)))
            repeat(7) { if (index < payload.size) out.append(" %02X".format(payload[index++])); }
            frame++
        }
        return out.toString()
    }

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

    // ------------------------------------------------------------------ 7E0 fallback parsing

    @Test
    fun parsesEngineEcu22Ed03Reply() {
        val reading = ClusterOdometer.parseEngineData(engineDataFrames(92_810_000L))
        assertNotNull(reading)
        assertEquals(92_810, reading!!.km)
        assertEquals(ClusterOdometer.ENGINE_DATA_OFFSET, reading.offset)
        assertEquals(ClusterOdometer.SOURCE_ENGINE_DATA, reading.source)
    }

    @Test
    fun parsesEngineEcu2103Reply() {
        val reading = ClusterOdometer.parseEngineMemory(engineMemoryFrames(123_456_000L))
        assertNotNull(reading)
        assertEquals(123_456, reading!!.km)
        assertEquals(ClusterOdometer.ENGINE_MEMORY_OFFSET, reading.offset)
        assertEquals(ClusterOdometer.SOURCE_ENGINE_MEMORY, reading.source)
    }

    @Test
    fun rejectsEngineRepliesWithStrictLengthAndRange() {
        // 22 ED 03: payload 49..52를 읽으려면 최소 53바이트여야 한다.
        val shortAfter = IntArray(52)
        putU32(shortAfter, 48, 92_810_000L)
        val shortReply = isoFrames(intArrayOf(0x62, 0xED, 0x03) + shortAfter)
        assertNull(ClusterOdometer.parseEngineData(shortReply))
        // 2103: 최소 61바이트.
        val shortMem = IntArray(60)
        putU32(shortMem, 56, 123_456_000L)
        assertNull(ClusterOdometer.parseEngineMemory(isoFrames(intArrayOf(0x61, 0x03) + shortMem)))
        // 범위 밖 값(0 또는 KM_MAX 초과)은 거부한다.
        assertNull(ClusterOdometer.parseEngineData(engineDataFrames(0L)))
        assertNull(ClusterOdometer.parseEngineData(engineDataFrames(3_000_000_000L)))
        assertNull(ClusterOdometer.parseEngineMemory(engineMemoryFrames(400L))) // 0.4km → 0km
        assertNull(ClusterOdometer.parseEngineData("NO DATA"))
        assertNull(ClusterOdometer.parseEngineMemory("62 ED 03 00"))
    }

    // ------------------------------------------------------------------ session sequence

    @Test
    fun switchesHeaderSetsFlowControlReadsAndRestores() {
        val adapter = FakeAdapter { command ->
            when {
                command.startsWith("ATSH") -> "OK"
                command == ClusterOdometer.REQUEST -> konaFrames
                else -> "NODATA"
            }
        }
        val reading = ClusterOdometer.read(session(adapter))
        assertEquals(92_810, reading!!.km)
        assertEquals(ClusterOdometer.SOURCE_CLUSTER, reading.source)
        assertEquals(
            listOf(
                "ATSH 7C6",
                "ATFCSH 7C6",
                "ATFCSD 300000",
                "ATFCSM 1",
                "22B002",
                "ATFCSM 0",
                "ATSH 7DF"
            ),
            adapter.commands
        )
        assertTrue(ClusterOdometer.lastResult.startsWith("계기판 7C6 성공: 92,810 km"))
        assertTrue(ClusterOdometer.lastRawReply.contains("7C6 22B002"))
        assertTrue(ClusterOdometer.lastRawReply.contains("62B002"))
    }

    @Test
    fun ignoresQuestionMarksFromFlowControlCommands() {
        val adapter = FakeAdapter { command ->
            when {
                command.startsWith("ATSH") -> "OK"
                command.startsWith("ATFC") -> "?"
                command == ClusterOdometer.REQUEST -> konaFrames
                else -> "NODATA"
            }
        }
        val reading = ClusterOdometer.read(session(adapter))
        assertEquals(92_810, reading!!.km)
        assertTrue(adapter.commands.contains("ATFCSM 1"))
        assertEquals("ATSH 7DF", adapter.commands.last())
    }

    @Test
    fun retriesClusterRequestWithFlowControlOffWhenNoData() {
        var calls = 0
        val adapter = FakeAdapter { command ->
            when {
                command.startsWith("ATSH") -> "OK"
                command == ClusterOdometer.REQUEST -> {
                    calls++
                    if (calls == 1) "NO DATA" else konaFrames
                }
                else -> "OK"
            }
        }
        val reading = ClusterOdometer.read(session(adapter))
        assertEquals(92_810, reading!!.km)
        assertEquals(2, calls)
        val retryIndex = adapter.commands.indexOfLast { it == "22B002" }
        val fcsOffBeforeRetry = adapter.commands.subList(0, retryIndex).lastIndexOf("ATFCSM 0")
        assertTrue(fcsOffBeforeRetry in 0 until retryIndex)
        assertEquals(listOf("ATFCSM 0", "ATSH 7DF"), adapter.commands.takeLast(2))
        assertTrue(ClusterOdometer.lastResult.contains("7C6 성공"))
        assertTrue(ClusterOdometer.lastRawReply.contains("7C6 22B002 재시도(FCSM 0)"))
    }

    @Test
    fun restoresFlowControlAndHeaderAfterNoData() {
        val adapter = FakeAdapter { command ->
            when {
                command.startsWith("ATSH") -> "OK"
                command.startsWith("ATFC") -> "OK"
                else -> "NO DATA"
            }
        }
        assertNull(ClusterOdometer.read(session(adapter)))
        assertTrue(adapter.commands.contains("22B002"))
        assertTrue(adapter.commands.contains("ATSH 7E0"))
        assertTrue(adapter.commands.contains("ATFCSH 7E0"))
        assertTrue(adapter.commands.contains("22ED03"))
        assertTrue(adapter.commands.contains("2103"))
        assertEquals("ATFCSM 0", adapter.commands[adapter.commands.size - 2])
        assertEquals("ATSH 7DF", adapter.commands.last())
        assertTrue(ClusterOdometer.lastResult.contains("응답 없음"))
        assertTrue(ClusterOdometer.lastResult.contains("7C6"))
        assertTrue(ClusterOdometer.lastRawReply.contains("7E0 22ED03"))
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
        // 헤더 전환이 거절되면 FC·조회 명령은 보내지 않는다. 단, finally의 FC/헤더 복구는 보낸다.
        val nonRestore = adapter.commands.filterNot { it == "ATFCSM 0" || it == "ATSH 7DF" }
        assertTrue(nonRestore.none { it.startsWith("ATFCSH") || it.startsWith("22") || it == "2103" })
        assertTrue(adapter.commands.contains("ATFCSM 0"))
        // 복구할 기본 헤더도 거절당하면 ATD로 어댑터를 초기화한다.
        assertTrue(adapter.commands.contains("ATD"))
    }

    @Test
    fun restoresWithAtdWhenDefaultHeaderCannotBeRestored() {
        val adapter = FakeAdapter(failHeader = true) { "?" }
        assertNull(ClusterOdometer.read(session(adapter)))
        val cmds = adapter.commands
        val fcsOff = cmds.lastIndexOf("ATFCSM 0")
        val firstDefault = cmds.indexOf("ATSH 7DF")
        assertTrue(fcsOff in 0 until firstDefault)
        assertEquals(2, cmds.count { it == "ATSH 7DF" })
        assertTrue(cmds.indexOf("ATD") > cmds.lastIndexOf("ATSH 7DF"))
        assertTrue(cmds.contains("ATE0"))
        assertTrue(cmds.contains("ATH0"))
    }

    @Test
    fun returnsNullWhenAdapterIsDisconnected() {
        val adapter = FakeAdapter { "NODATA" }
        adapter.isConnected = false
        assertNull(ClusterOdometer.read(session(adapter)))
    }

    @Test
    fun fallsBackToEngineEcu22Ed03WhenClusterFails() {
        lateinit var adapter: FakeAdapter
        adapter = FakeAdapter { command ->
            when {
                command.startsWith("ATSH") -> "OK"
                command.startsWith("ATFC") -> "OK"
                command == ClusterOdometer.REQUEST -> "NO DATA"
                adapter.headerNow == "7E0" && command == ClusterOdometer.ENGINE_DATA_REQUEST -> engineDataFrames(92_810_000L)
                else -> "NO DATA"
            }
        }
        val reading = ClusterOdometer.read(session(adapter))
        assertNotNull(reading)
        assertEquals(92_810, reading!!.km)
        assertEquals(ClusterOdometer.SOURCE_ENGINE_DATA, reading.source)
        val cmds = adapter.commands
        assertTrue(cmds.indexOf("ATSH 7E0") > cmds.indexOf("22B002"))
        assertTrue(cmds.contains("ATFCSH 7E0"))
        assertTrue(cmds.contains("ATFCSD 300000"))
        assertTrue(cmds.indexOf("ATFCSM 1") < cmds.indexOf("22ED03"))
        assertEquals(listOf("ATFCSM 0", "ATSH 7DF"), cmds.takeLast(2))
        assertTrue(ClusterOdometer.lastResult.contains("7C6 실패"))
        assertTrue(ClusterOdometer.lastResult.contains("22ED03 성공"))
        assertTrue(ClusterOdometer.lastRawReply.contains("7E0 22ED03"))
    }

    @Test
    fun fallsBackToEngineEcu2103When22Ed03HasNoData() {
        lateinit var adapter: FakeAdapter
        adapter = FakeAdapter { command ->
            when {
                command.startsWith("ATSH") -> "OK"
                command.startsWith("ATFC") -> "OK"
                adapter.headerNow == "7C6" && command == ClusterOdometer.REQUEST -> "NO DATA"
                adapter.headerNow == "7E0" && command == ClusterOdometer.ENGINE_DATA_REQUEST -> "NO DATA"
                adapter.headerNow == "7E0" && command == ClusterOdometer.ENGINE_MEMORY_REQUEST ->
                    engineMemoryFrames(123_456_000L)
                else -> "NO DATA"
            }
        }
        val reading = ClusterOdometer.read(session(adapter))
        assertNotNull(reading)
        assertEquals(123_456, reading!!.km)
        assertEquals(ClusterOdometer.SOURCE_ENGINE_MEMORY, reading.source)
        val cmds = adapter.commands
        assertTrue(cmds.indexOf("22ED03") < cmds.indexOf("2103"))
        assertEquals(listOf("ATFCSM 0", "ATSH 7DF"), cmds.takeLast(2))
        assertTrue(ClusterOdometer.lastResult.contains("2103 성공"))
    }

    @Test
    fun doesNotUseEngineFallbackWhenClusterSucceeds() {
        val adapter = FakeAdapter { command ->
            when {
                command.startsWith("ATSH") -> "OK"
                command.startsWith("ATFC") -> "OK"
                command == ClusterOdometer.REQUEST -> konaFrames
                else -> "NODATA"
            }
        }
        assertEquals(92_810, ClusterOdometer.read(session(adapter))!!.km)
        assertTrue(adapter.commands.none { it == "ATSH 7E0" || it == "22ED03" || it == "2103" })
    }

    @Test
    fun demoVehicleAcceptsFlowControlAndAnswersCluster() {
        val vehicle = DemoVehicle()
        assertEquals("OK", vehicle.respond("ATFCSH 7C6"))
        assertEquals("OK", vehicle.respond("ATFCSD 300000"))
        assertEquals("OK", vehicle.respond("ATFCSM 1"))
        assertEquals("OK", vehicle.respond("ATFCSM 0"))
        val transport = RecordingDemo()
        val elm = session(transport)
        transport.connect()
        assertEquals("OK", elm.command("ATSH 7C6").trim())
        val reading = ClusterOdometer.parse(elm.command(ClusterOdometer.REQUEST))
        assertEquals(92_810, reading!!.km)
        assertEquals("OK", elm.command("ATSH 7DF").trim())
        // 기본 헤더로 물으면 계기판은 답하지 않는다.
        assertTrue(elm.command(ClusterOdometer.REQUEST).uppercase().contains("NODATA"))
        // 실제 조회 경로(헤더 전환 → FC → 조회 → 복구)도 확인한다.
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
        assertTrue(text.contains("총주행거리 응답 없음"))
        assertTrue(text.contains("62B0021122334455667788"))
        assertTrue(ClusterOdometer.lastResult.contains("응답 없음"))
        assertTrue(ClusterOdometer.lastResult.contains("7C6"))
        assertTrue(ClusterOdometer.lastRawReply.contains("7C6 22B002"))
        assertTrue(ClusterOdometer.lastRawReply.contains("62B0021122334455667788"))
    }

    // ------------------------------------------------------------------ manufacturer gate

    @Test
    fun skipsHyundaiProbesForOtherManufacturers() {
        for (manufacturer in listOf(
            VinDecoder.Manufacturer.KGM_SSANGYONG,
            VinDecoder.Manufacturer.CHEVROLET_GM,
            VinDecoder.Manufacturer.RENAULT_KOREA,
            VinDecoder.Manufacturer.TOYOTA,
            VinDecoder.Manufacturer.BMW
        )) {
            val adapter = FakeAdapter { "NODATA" }
            val elm = session(adapter)
            assertNull(manufacturer.name, ClusterOdometer.read(elm, manufacturer))
            assertTrue("${manufacturer.name}: ${adapter.commands}", adapter.commands.isEmpty())
            assertTrue(ClusterOdometer.lastResult.contains("타 제조사(${manufacturer.label})"))
            assertTrue(ClusterOdometer.lastResult.contains("표준 OBD 01 A6만 조회"))
            assertTrue(elm.log.asText().contains("타 제조사(${manufacturer.label}) — 표준 OBD 01 A6만 조회"))
        }
    }

    @Test
    fun probesOnlyForHyundaiKiaGenesisAndUnknown() {
        assertTrue(ClusterOdometer.usesHyundaiProbes(VinDecoder.Manufacturer.HYUNDAI))
        assertTrue(ClusterOdometer.usesHyundaiProbes(VinDecoder.Manufacturer.KIA))
        assertTrue(ClusterOdometer.usesHyundaiProbes(VinDecoder.Manufacturer.GENESIS))
        // VIN을 못 읽은 경우(UNKNOWN)는 지민님 모닝 호환을 위해 프로브를 허용한다.
        assertTrue(ClusterOdometer.usesHyundaiProbes(VinDecoder.Manufacturer.UNKNOWN))
        assertFalse(ClusterOdometer.usesHyundaiProbes(VinDecoder.Manufacturer.KGM_SSANGYONG))
        assertFalse(ClusterOdometer.usesHyundaiProbes(VinDecoder.Manufacturer.CHEVROLET_GM))
        assertFalse(ClusterOdometer.usesHyundaiProbes(VinDecoder.Manufacturer.RENAULT_KOREA))
    }

    @Test
    fun hyundaiAndKiaStillUseClusterProbe() {
        for (manufacturer in listOf(
            VinDecoder.Manufacturer.HYUNDAI,
            VinDecoder.Manufacturer.KIA,
            VinDecoder.Manufacturer.GENESIS,
            VinDecoder.Manufacturer.UNKNOWN
        )) {
            val adapter = FakeAdapter { command ->
                when {
                    command.startsWith("ATSH") -> "OK"
                    command == ClusterOdometer.REQUEST -> konaFrames
                    else -> "NODATA"
                }
            }
            val reading = ClusterOdometer.read(session(adapter), manufacturer)
            assertEquals(manufacturer.name, 92_810, reading!!.km)
            assertTrue(adapter.commands.contains("ATSH 7C6"))
            assertTrue(adapter.commands.last() == "ATSH 7DF")
        }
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
