package com.leejimin.carscanner

import com.leejimin.carscanner.core.DemoVehicle
import com.leejimin.carscanner.core.DtcDatabase
import com.leejimin.carscanner.core.FuelMath
import com.leejimin.carscanner.core.ObdFrame
import com.leejimin.carscanner.core.PidRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The demo driving loop is what every screen shows without a car, so pin its shape down. */
class DrivingLoopTest {

    private fun vehicleAt(seconds: Double): DemoVehicle = DemoVehicle().apply { clockSource = { seconds } }

    private fun value(vehicle: DemoVehicle, pid: Int): Double {
        val reply = vehicle.respond("01" + "%02X".format(pid))
        val payload = ObdFrame.firstPayload(reply, 0x01, pid)
        assertNotNull("PID %02X reply=$reply".format(pid), payload)
        return PidRegistry.def(pid)!!.decode(payload!!)!!
    }

    @Test
    fun idlesBeforeLaunch() {
        val vehicle = vehicleAt(1.0)
        assertEquals(0.0, value(vehicle, 0x0D), 0.001)
        assertTrue(value(vehicle, 0x0C) in 700.0..800.0)
        assertTrue(value(vehicle, 0x05) in 20.0..23.0)
    }

    @Test
    fun acceleratesToSixty() {
        val vehicle = vehicleAt(8.0)
        assertTrue("speed=${value(vehicle, 0x0D)}", value(vehicle, 0x0D) in 40.0..45.0)
        assertTrue(value(vehicle, 0x0C) in 1500.0..5000.0)
    }

    @Test
    fun cruisesAtSixty() {
        val vehicle = vehicleAt(14.0)
        assertTrue(value(vehicle, 0x0D) in 57.0..63.0)
        assertTrue(value(vehicle, 0x11) in 5.0..25.0)
    }

    @Test
    fun acceleratesToHundredAndBrakesAgain() {
        val fast = vehicleAt(22.0)
        assertTrue("speed=${value(fast, 0x0D)}", value(fast, 0x0D) in 75.0..85.0)
        val cruise = vehicleAt(30.0)
        assertTrue(value(cruise, 0x0D) in 97.0..103.0)
        val braking = vehicleAt(38.0)
        assertTrue("speed=${value(braking, 0x0D)}", value(braking, 0x0D) in 45.0..55.0)
        val stopped = vehicleAt(44.0)
        assertEquals(0.0, value(stopped, 0x0D), 0.001)
    }

    @Test
    fun coolantWarmsUpOverTime() {
        val cold = value(vehicleAt(5.0), 0x05)
        val warm = value(vehicleAt(240.0), 0x05)
        assertTrue("cold=$cold warm=$warm", warm > cold + 40)
        assertTrue(warm in 80.0..92.0)
    }

    @Test
    fun fuelFlowAndEconomyAreRealistic() {
        val vehicle = vehicleAt(30.0)
        val maf = value(vehicle, 0x10)
        val speed = value(vehicle, 0x0D)
        assertTrue("maf=$maf", maf in 3.0..40.0)
        val lph = FuelMath.litersPerHourFromMaf(maf)!!
        val kml = FuelMath.kilometersPerLiter(speed, lph)!!
        assertTrue("kml=$kml", kml in 6.0..30.0)
    }

    @Test
    fun supportsEnoughPidsForTheWholeUi() {
        val vehicle = DemoVehicle()
        val pids = vehicle.supportedPids()
        assertTrue(pids.size >= 25)
        for (required in listOf(0x04, 0x05, 0x0B, 0x0C, 0x0D, 0x0F, 0x10, 0x11, 0x2F, 0x42, 0x5E)) {
            assertTrue("missing %02X".format(required), required in pids)
        }
    }

    @Test
    fun dtcPayloadWithHeaderByteInDataIsNotCutOff() {
        // P0343: second byte is 0x43, the same value as the Mode 03 response header.
        val response = "43 03 43 00 00 00 00 00"
        val payload = ObdFrame.dtcPayload(response, 0x03)!!
        assertEquals(7, payload.size)
        assertEquals(listOf("P0343"), DtcDatabase.decodeAll(payload))
    }

    @Test
    fun freezeFrameKeepsStoppedValues() {
        val vehicle = vehicleAt(30.0)
        val rpm = ObdFrame.firstPayload(vehicle.respond("020C00"), 0x02, 0x0C)!!
        assertEquals(0, rpm[0])
        assertTrue(PidRegistry.def(0x0C)!!.decode(rpm.copyOfRange(1, rpm.size))!! in 2000.0..2600.0)
    }
}
