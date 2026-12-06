package com.leejimin.carscanner

import com.leejimin.carscanner.core.DemoTransport
import com.leejimin.carscanner.core.DemoVehicle
import com.leejimin.carscanner.core.Elm327Session
import com.leejimin.carscanner.core.ObdFrame
import com.leejimin.carscanner.core.ObdTransport
import com.leejimin.carscanner.core.PidRegistry
import com.leejimin.carscanner.core.TransportKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoSessionTest {

    /** A clone that echoes commands, prints SEARCHING, pads with NUL and answers `?` to ATAT1. */
    private class NoisyCloneTransport : ObdTransport {
        private val vehicle = DemoVehicle()
        private var pending: String? = null
        override val displayName = "noisy clone"
        override val kind = TransportKind.DEMO
        override val isConnected = true
        override fun connect() {}
        override fun disconnect() {}
        override fun write(bytes: ByteArray) {
            pending = String(bytes, Charsets.US_ASCII).trim().uppercase()
        }
        override fun read(timeoutMs: Long): ByteArray {
            val cmd = pending ?: return ByteArray(0)
            pending = null
            val reply = if (cmd == "ATAT1") "?" else vehicle.respond(cmd)
            val text = cmd + "\r" + "SEARCHING...\r" + "\u0000" + reply.replace("\r", "\r\u0000") + "\r\r>"
            return text.toByteArray(Charsets.US_ASCII)
        }
        override fun flush() {}
    }

    @Test
    fun demoAnswersIdentityAndVoltage() {
        val vehicle = DemoVehicle()
        assertTrue(vehicle.respond("ATI").startsWith("ELM327"))
        assertEquals("14.1V", vehicle.respond("ATRV"))
        assertEquals("A6", vehicle.respond("ATDPN"))
        assertEquals("OK", vehicle.respond("ATE0"))
        assertEquals("?", vehicle.respond("ATXYZ"))
    }

    @Test
    fun demoBitmapMatchesItsOwnSupportList() {
        val vehicle = DemoVehicle()
        val payload = ObdFrame.firstPayload(vehicle.respond("0100"), 0x01, 0x00)!!
        val advertised = PidRegistry.supportedFromBitmap(0x00, payload)
        assertTrue(advertised.contains(0x0C))
        assertTrue(advertised.contains(0x20))
        assertFalse(advertised.contains(0x02))
        val second = PidRegistry.supportedFromBitmap(0x20, ObdFrame.firstPayload(vehicle.respond("0120"), 0x01, 0x20)!!)
        assertTrue(second.contains(0x2F))
        assertTrue(second.contains(0x40))
    }

    @Test
    fun everyAdvertisedPidAnswersWithData() {
        val vehicle = DemoVehicle()
        val supported = vehicle.supportedPids()
        for (pid in supported) {
            val reply = vehicle.respond("01" + "%02X".format(pid))
            assertFalse("PID %02X -> $reply".format(pid), reply.contains("NODATA"))
            val payload = ObdFrame.firstPayload(reply, 0x01, pid)
            assertNotNull("PID %02X payload".format(pid), payload)
            val def = PidRegistry.def(pid)
            if (def != null) {
                assertNotNull("PID %02X decode".format(pid), def.decode(payload!!))
            }
        }
        assertEquals("NODATA", vehicle.respond("0102"))
    }

    @Test
    fun demoFreezeFrameCarriesTheFaultSnapshot() {
        val vehicle = DemoVehicle()
        val bitmap = ObdFrame.firstPayload(vehicle.respond("0200"), 0x02, 0x00)!!
        assertTrue(PidRegistry.supportedFromBitmap(0x00, bitmap).contains(0x0C))
        val payload = ObdFrame.firstPayload(vehicle.respond("020C00"), 0x02, 0x0C)!!
        assertEquals(0, payload[0]) // frame number
        assertEquals(2360.0, PidRegistry.def(0x0C)!!.decode(payload.copyOfRange(1, payload.size))!!, 0.001)
    }

    @Test
    fun demoBuildsMultiframeVin() {
        val vehicle = DemoVehicle()
        val payload = ObdFrame.firstPayload(vehicle.respond("0902"), 0x09, 0x02)!!
        val vin = payload.drop(1).map { it.toChar() }.joinToString("")
        assertEquals("KNAB2511BGT123456", vin)
    }

    @Test
    fun demoClearingRemovesCodesAndLamp() {
        val vehicle = DemoVehicle()
        assertTrue(ObdFrame.dtcPayload(vehicle.respond("03"), 0x03)!!.isNotEmpty())
        assertEquals("44", vehicle.respond("04"))
        val cleared = ObdFrame.dtcPayload(vehicle.respond("03"), 0x03)!!
        assertTrue(com.leejimin.carscanner.core.DtcDatabase.decodeAll(cleared).isEmpty())
        val monitor = vehicle.respond("0101")
        val bytes = ObdFrame.firstPayload(monitor, 0x01, 0x01)!!
        assertEquals(0, bytes[0] and 0x80)
    }

    @Test
    fun sessionInitialisesAgainstDemoAdapter() {
        val transport = DemoTransport()
        val session = Elm327Session(transport)
        session.connect()
        assertTrue(session.initialize())
        assertTrue(session.adapterId.contains("ELM327"))
        assertEquals(14.1, session.voltage!!, 0.01)
        assertTrue(session.protocolName.contains("CAN"))
        assertTrue(session.protocolName.contains("자동"))
        assertTrue(session.supportedPids.contains(0x0C))
        assertTrue(session.supportedPids.contains(0x5E))
        assertTrue(session.supportedPids.size >= 25)
        val rpm = session.readPid(0x0C)!!
        assertTrue("rpm=$rpm", rpm in 600.0..6500.0)
        val speed = session.readPid(0x0D)!!
        assertTrue("speed=$speed", speed in 0.0..120.0)
        session.disconnect()
        assertFalse(session.isConnected)
    }

    @Test
    fun sessionReadsCodesVinAndFreezeFrame() {
        val session = Elm327Session(DemoTransport())
        session.connect()
        assertTrue(session.initialize())
        assertEquals(listOf("P0133", "P0171"), session.readDtcBlock(3))
        assertEquals(listOf("P0300"), session.readDtcBlock(7))
        assertEquals(listOf("P0420"), session.readDtcBlock(10))
        assertEquals("KNAB2511BGT123456", session.readVin())
        val monitor = session.readMonitorStatus()!!
        assertTrue(monitor.milOn)
        assertEquals(2, monitor.dtcCount)
        val pids = session.readFreezeFramePids()
        assertTrue(pids.contains(0x0C))
        val frame = session.readFreezeFrame(0x0C)!!
        assertEquals(2360.0, PidRegistry.def(0x0C)!!.decode(frame)!!, 0.001)
        assertTrue(session.clearDtcs())
        assertTrue(session.readDtcBlock(3).isEmpty())
        assertNull(session.readFreezeFrame(0x0C))
        session.disconnect()
    }

    /** A v2.1 clone that answers 0100 with SEARCHING... first and the bitmap ~250 ms later. */
    private class SlowSearchTransport : ObdTransport {
        private val vehicle = DemoVehicle()
        private var pending: String? = null
        private var step = 0
        private var writtenAt = 0L
        override val displayName = "slow searching clone"
        override val kind = TransportKind.DEMO
        override val isConnected = true
        override fun connect() {}
        override fun disconnect() {}
        override fun write(bytes: ByteArray) {
            pending = String(bytes, Charsets.US_ASCII).trim().uppercase()
            step = 0
            writtenAt = System.currentTimeMillis()
        }
        override fun read(timeoutMs: Long): ByteArray {
            val cmd = pending ?: return ByteArray(0)
            if (step == 0) {
                step = 1
                return (cmd + "\rSEARCHING...\r").toByteArray(Charsets.US_ASCII)
            }
            if (cmd == "0100" && System.currentTimeMillis() - writtenAt < 250) {
                Thread.sleep(20)
                return ByteArray(0)
            }
            if (step == 1) {
                step = 2
                return (vehicle.respond(cmd) + "\r\r>").toByteArray(Charsets.US_ASCII)
            }
            return ByteArray(0)
        }
        override fun flush() {}
    }

    /** Sends the VIN ISO-TP frames 180 ms apart, like a slow clone. */
    private class MultiFrameVinTransport : ObdTransport {
        private var pending: String? = null
        private var step = 0
        private var writtenAt = 0L
        override val displayName = "multiframe clone"
        override val kind = TransportKind.DEMO
        override val isConnected = true
        override fun connect() {}
        override fun disconnect() {}
        override fun write(bytes: ByteArray) {
            pending = String(bytes, Charsets.US_ASCII).trim().uppercase()
            step = 0
            writtenAt = System.currentTimeMillis()
        }
        override fun read(timeoutMs: Long): ByteArray {
            val cmd = pending ?: return ByteArray(0)
            if (cmd != "0902") return (cmd + "\r?\r\r>").toByteArray(Charsets.US_ASCII)
            val wait = System.currentTimeMillis() - writtenAt < 180
            if (step > 0 && wait) {
                Thread.sleep(10)
                return ByteArray(0)
            }
            val chunk = when (step) {
                0 -> "0902\r10 14 49 02 01 4B 4E 41\r"
                1 -> "21 42 32 35 31 31 42 47\r"
                2 -> "22 54 31 32 33 34 35 36\r\r>"
                else -> ""
            }
            step++
            writtenAt = System.currentTimeMillis()
            return chunk.toByteArray(Charsets.US_ASCII)
        }
        override fun flush() {}
    }

    @Test
    fun keepsReadingIsoTpFramesThatArriveSlowly() {
        val session = Elm327Session(MultiFrameVinTransport(), com.leejimin.carscanner.core.ElmConfig(minGapMs = 0))
        session.connect()
        assertEquals("KNAB2511BGT123456", session.readVin())
        session.disconnect()
    }

    @Test
    fun searchingLineDoesNotEndTheReadBeforeDataArrives() {
        val session = Elm327Session(SlowSearchTransport(), com.leejimin.carscanner.core.ElmConfig(minGapMs = 0))
        session.connect()
        assertTrue(session.initialize())
        assertTrue("supported=${session.supportedPids}", session.supportedPids.contains(0x0C))
        assertTrue(session.supportedPids.size >= 25)
        session.disconnect()
    }

    @Test
    fun noisyCloneStillInitialisesAndReads() {
        val session = Elm327Session(NoisyCloneTransport())
        session.connect()
        assertTrue(session.initialize())
        assertTrue(session.adapterId.contains("ELM327"))
        assertTrue(session.supportedPids.contains(0x0D))
        assertTrue(session.readPid(0x0D)!! in 0.0..120.0)
        session.disconnect()
    }

    @Test
    fun sessionRejectsUnsupportedPid() {
        val session = Elm327Session(DemoTransport())
        session.connect()
        session.initialize()
        assertNull(session.readPidBytes(0x02))
        session.disconnect()
    }

    @Test
    fun protocolNamesAreReadable() {
        val session = Elm327Session(DemoTransport())
        assertTrue(session.describeProtocol("A6").contains("15765"))
        assertTrue(session.describeProtocol("6").contains("500k"))
        assertTrue(session.describeProtocol("3").contains("9141"))
        assertTrue(session.describeProtocol("").contains("확인 불가"))
    }
}
