package com.leejimin.carscanner.core

/**
 * A small but realistic 2016 Kia Morning 1.0 (TA, Kappa MPI) simulator.
 *
 * Produces the same ASCII an ELM327 puts on the wire, including a 46-second city driving loop so the
 * gauges, acceleration tests and trip statistics all move without a car. Used by [DemoTransport] and
 * by the unit tests.
 */
class DemoVehicle(@Suppress("UNUSED_PARAMETER") seed: Long = 20160601L) {

    private var startedNanos = System.nanoTime()
    private var cleared = false

    /** Tests can pin the driving-loop clock instead of waiting in real time. */
    @Volatile var clockSource: (() -> Double)? = null

    private val vin = "KNAB2511BGT123456"

    /** 현재 ELM327 헤더(ATSH). 계기판 클러스터는 7C6으로 물어야만 답한다. */
    @Volatile private var header: String = "7DF"

    /** 2016 모닝 계기판에 들어 있는 총 주행거리(km). */
    private val odometerKm = 92_810

    private val confirmed = listOf("P0133", "P0171")
    private val pending = listOf("P0300")
    private val permanent = listOf("P0420")

    private val baseA = linkedSetOf(
        0x01, 0x03, 0x04, 0x05, 0x06, 0x07, 0x0A, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F,
        0x10, 0x11, 0x14, 0x15, 0x1C, 0x1F, 0x20
    )
    private val baseB = linkedSetOf(0x21, 0x2F, 0x30, 0x31, 0x33, 0x3C, 0x3D, 0x40)
    private val baseC = linkedSetOf(0x41, 0x42, 0x43, 0x45, 0x46, 0x4C, 0x51, 0x5C, 0x5E)

    fun reset() {
        startedNanos = System.nanoTime()
        cleared = false
        header = "7DF"
    }

    fun supportedPids(): Set<Int> = LinkedHashSet<Int>().apply {
        addAll(baseA); addAll(baseB); addAll(baseC)
    }

    fun elapsedSeconds(): Double = clockSource?.invoke() ?: ((System.nanoTime() - startedNanos) / 1_000_000_000.0)

    // ---------------------------------------------------------------- driving model

    private data class Drive(
        val speed: Double,
        val rpm: Double,
        val throttle: Double,
        val load: Double,
        val map: Double,
        val coolant: Double,
        val intake: Double,
        val oil: Double,
        val fuelLevel: Double,
        val o2: Double,
        val timing: Double,
        val maf: Double,
        val fuelRate: Double
    )

    private fun drive(t: Double): Drive {
        val cycle = t % 46.0
        val speed: Double = when {
            cycle < 3 -> 0.0
            cycle < 10 -> (cycle - 3) / 7.0 * 60.0
            cycle < 18 -> 60.0 + 1.5 * Math.sin((cycle - 10) * 1.1)
            cycle < 26 -> 60.0 + (cycle - 18) / 8.0 * 40.0
            cycle < 34 -> 100.0 + 1.2 * Math.sin((cycle - 26) * 0.9)
            cycle < 42 -> 100.0 - (cycle - 34) / 8.0 * 100.0
            else -> 0.0
        }.coerceAtLeast(0.0)

        val accelerating = (cycle in 3.0..10.0) || (cycle in 18.0..26.0)
        val braking = cycle in 34.0..42.0
        val throttle = when {
            cycle < 3 || cycle >= 42 -> 3.6
            braking -> 2.0
            accelerating -> 46.0 + 22.0 * Math.sin((cycle % 7.0) / 7.0 * Math.PI)
            else -> 13.0 + 3.0 * Math.sin(cycle * 0.7)
        }
        val load = (18.0 + throttle * 0.86).coerceIn(12.0, 92.0)
        val map = (28.0 + load * 0.74).coerceIn(24.0, 99.0)
        val coolant = 20.0 + 68.0 * (1.0 - Math.exp(-t / 90.0))
        val intake = 11.0 + 8.0 * (coolant / 88.0) + 1.5 * Math.sin(t * 0.13)
        val oil = 20.0 + 75.0 * (1.0 - Math.exp(-t / 180.0))

        val gear: Double = when {
            speed < 1.0 -> 0.0
            speed < 28 -> 105.0
            speed < 50 -> 66.0
            speed < 72 -> 48.0
            speed < 92 -> 37.0
            else -> 29.0
        }
        val rpm = when {
            speed < 1.0 -> 748.0 + 8.0 * Math.sin(t * 2.3)
            else -> (speed * gear + 690.0).coerceIn(780.0, 6200.0)
        }
        val maf = FuelMath.airMassGramsPerSecond(map, rpm, intake, DISPLACEMENT_CC, 0.86)
            ?: (rpm * 0.006)
        val fuelRate = FuelMath.litersPerHourFromMaf(maf) ?: 0.7
        val o2 = if (rpm < 800) 0.47 + 0.33 * Math.sin(t * 3.1) else 0.5 + 0.28 * Math.sin(t * 6.3)
        val timing = 7.0 + load * 0.16
        val fuelLevel = 62.0 - (t / 3600.0) * 1.4

        return Drive(
            speed, rpm, throttle, load, map, coolant, intake, oil, fuelLevel,
            o2.coerceIn(0.05, 0.92), timing, maf, fuelRate
        )
    }

    // ---------------------------------------------------------------- ELM327 replies

    fun respond(command: String): String {
        val cmd = command.trim().uppercase().replace(" ", "")
        if (cmd.isEmpty()) return ""
        if (cmd.startsWith("AT")) return respondAt(cmd)
        val t = elapsedSeconds()
        val d = drive(t)

        if (cmd.startsWith("03")) return dtcBlock(0x43, if (cleared) emptyList() else confirmed)
        if (cmd.startsWith("07")) return dtcBlock(0x47, if (cleared) emptyList() else pending)
        if (cmd.startsWith("0A")) return dtcBlock(0x4A, if (cleared) emptyList() else permanent)
        if (cmd == "04") {
            cleared = true
            return "44"
        }
        if (cmd.startsWith("02")) return freezeFrame(cmd, t)
        if (cmd.startsWith("09")) return vinBlock(cmd)
        if (cmd.startsWith("22")) return clusterBlock(cmd)

        if (cmd.length < 4 || !cmd.startsWith("01")) return "?"
        val pid = cmd.substring(2, 4).toIntOrNull(16) ?: return "?"
        return if (pid in supportedPids() || pid == 0x00 || pid == 0x20 || pid == 0x40 || pid == 0x60) {
            pidLine(pid, d, t)
        } else {
            "NODATA"
        }
    }

    private fun respondAt(cmd: String): String {
        if (cmd.startsWith("ATSH")) {
            header = cmd.removePrefix("ATSH").trim()
            return "OK"
        }
        return when {
            cmd == "ATZ" || cmd == "ATI" -> "ELM327 v1.5"
            cmd == "ATRV" -> "14.1V"
            cmd == "ATDPN" -> "A6"
            cmd == "ATDP" -> "AUTO, ISO 15765-4 (CAN 11/500)"
            cmd == "AT@1" -> "OBDII TO RS232 INTERPRETER"
            cmd == "ATE0" || cmd == "ATL0" || cmd == "ATS0" || cmd == "ATH0" || cmd == "ATAT1" || cmd == "ATAT0" ||
                cmd == "ATSP0" || cmd == "ATSP0 " || cmd == "ATAL" || cmd == "ATST62" || cmd == "ATD" ||
                cmd == "ATPC" -> "OK"
            // 명시적 Flow Control 설정(계기판·엔진 ECU 조회)도 클론처럼 OK로 받아 준다.
            cmd.startsWith("ATFCSH") || cmd.startsWith("ATFCSD") || cmd.startsWith("ATFCSM") -> "OK"
            else -> "?"
        }
    }

    private fun dtcBlock(header: Int, codes: List<String>): String {
        val bytes = ArrayList<Int>()
        bytes.add(header)
        for (code in codes) {
            val a = ((code[0].let { "PCBU".indexOf(it) } shl 6) or
                ((code[1] - '0') shl 4) or hexValue(code[2]))
            val b = (hexValue(code[3]) shl 4) or hexValue(code[4])
            bytes.add(a)
            bytes.add(b)
        }
        while (bytes.size < 8) bytes.add(0)
        return Hex.fromBytes(bytes.toIntArray())
    }

    private val faultMoment = Drive(
        speed = 54.0, rpm = 2360.0, throttle = 21.6, load = 38.5, map = 42.0, coolant = 86.0,
        intake = 31.0, oil = 74.0, fuelLevel = 61.0, o2 = 0.68, timing = 16.5, maf = 7.8,
        fuelRate = 2.0
    )

    private fun freezeFrame(cmd: String, t: Double): String {
        if (cleared) return "NODATA"
        if (cmd == "0200") {
            val supported = setOf(0x04, 0x05, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x14)
            return "42 00 " + Hex.fromBytes(PidRegistry.encodeBitmap(0x00, supported))
        }
        if (cmd.length < 4) return "?"
        val pid = cmd.substring(2, 4).toIntOrNull(16) ?: return "?"
        val data = frameData(pid, faultMoment, t) ?: return "NODATA"
        return "42 " + hex2(pid) + " 00 " + Hex.fromBytes(data)
    }

    /** 현대/기아 계기판(7C6) 총 주행거리 조회 `22 B0 02`. 다른 헤더로 물으면 `NO DATA`. */
    private fun clusterBlock(cmd: String): String {
        if (cmd != "22B002") return "NODATA"
        if (header != "7C6") return "NODATA"
        val payload = IntArray(15)
        payload[0] = 0x62; payload[1] = 0xB0; payload[2] = 0x02
        payload[3] = 0x60
        payload[8] = 0xB7
        payload[9] = (odometerKm shr 16) and 0xFF
        payload[10] = (odometerKm shr 8) and 0xFF
        payload[11] = odometerKm and 0xFF
        return isoFrames(payload)
    }

    /** ISO-TP 멀티프레임을 ELM327 출력 형태(`10 0F …` / `21 …`)로 만든다. */
    private fun isoFrames(payload: IntArray): String {
        val out = StringBuilder()
        val length = payload.size
        out.append(hex2(0x10 or ((length shr 8) and 0x0F))).append(' ').append(hex2(length and 0xFF))
        var index = 0
        var take = 6
        while (index < payload.size && take > 0) {
            out.append(' ').append(hex2(payload[index])); index++; take--
        }
        var frame = 1
        while (index < payload.size) {
            out.append('\r').append(hex2(0x20 or (frame and 0x0F)))
            take = 7
            while (index < payload.size && take > 0) {
                out.append(' ').append(hex2(payload[index])); index++; take--
            }
            frame++
        }
        return out.toString()
    }

    private fun vinBlock(cmd: String): String {
        if (!cmd.startsWith("0902")) return "?"
        val payload = ArrayList<Int>()
        payload.add(0x49); payload.add(0x02); payload.add(0x01)
        for (c in vin) payload.add(c.code)
        return isoFrames(payload.toIntArray())
    }

    private fun pidLine(pid: Int, d: Drive, t: Double): String {
        if (pid == 0x00) return "41 00 " + Hex.fromBytes(PidRegistry.encodeBitmap(0x00, baseA))
        if (pid == 0x20) return "41 20 " + Hex.fromBytes(PidRegistry.encodeBitmap(0x20, baseB))
        if (pid == 0x40) return "41 40 " + Hex.fromBytes(PidRegistry.encodeBitmap(0x40, baseC))
        if (pid == 0x60) return "41 60 00 00 00 00"
        val data = frameData(pid, d, t) ?: return "NODATA"
        return "41 " + hex2(pid) + " " + Hex.fromBytes(data)
    }

    private fun frameData(pid: Int, d: Drive, t: Double): IntArray? = when (pid) {
        0x01, 0x41 -> if (cleared) {
            intArrayOf(0x00, 0x00, 0x8A, 0x04)
        } else {
            intArrayOf(0x82, 0x00, 0x9A, 0x44)
        }
        0x03 -> intArrayOf(0x02)
        0x04 -> intArrayOf((d.load * 255.0 / 100.0).toInt().coerceIn(0, 255))
        0x05 -> intArrayOf((d.coolant + 40).toInt().coerceIn(0, 255))
        0x06 -> intArrayOf((((d.load - 50.0) * 0.06 + 100.0) * 1.28).toInt().coerceIn(0, 255))
        0x07 -> intArrayOf((102.5 * 1.28).toInt().coerceIn(0, 255))
        0x0A -> intArrayOf(117)
        0x0B -> intArrayOf(d.map.toInt().coerceIn(0, 255))
        0x0C -> intArrayOf(((d.rpm * 4).toInt() shr 8) and 0xFF, (d.rpm * 4).toInt() and 0xFF)
        0x0D -> intArrayOf(d.speed.toInt().coerceIn(0, 255))
        0x0E -> intArrayOf(((d.timing + 64.0) * 2).toInt().coerceIn(0, 255))
        0x0F -> intArrayOf((d.intake + 40).toInt().coerceIn(0, 255))
        0x10 -> intArrayOf(((d.maf * 100).toInt() shr 8) and 0xFF, (d.maf * 100).toInt() and 0xFF)
        0x11 -> intArrayOf((d.throttle * 255.0 / 100.0).toInt().coerceIn(0, 255))
        0x14 -> intArrayOf((d.o2 * 200).toInt().coerceIn(0, 255))
        0x15 -> intArrayOf(110)
        0x1C -> intArrayOf(1)
        0x1F -> intArrayOf(((t.toInt()) shr 8) and 0xFF, t.toInt() and 0xFF)
        0x21 -> intArrayOf(0, 12)
        0x2F -> intArrayOf((d.fuelLevel * 255.0 / 100.0).toInt().coerceIn(0, 255))
        0x30 -> intArrayOf(42)
        0x31 -> intArrayOf(0x04, 0xD8)
        0x33 -> intArrayOf(101)
        0x3C -> {
            val value = ((240.0 + d.load * 3.4 + 40.0) * 10).toInt()
            intArrayOf((value shr 8) and 0xFF, value and 0xFF)
        }
        0x3D -> {
            val value = ((230.0 + d.load * 3.0 + 40.0) * 10).toInt()
            intArrayOf((value shr 8) and 0xFF, value and 0xFF)
        }
        0x42 -> {
            val millivolts = (14.1 * 1000).toInt()
            intArrayOf((millivolts shr 8) and 0xFF, millivolts and 0xFF)
        }
        0x43 -> intArrayOf(0x00, (d.load * 255.0 / 100.0).toInt().coerceIn(0, 255))
        0x45 -> intArrayOf((d.throttle * 255.0 / 100.0).toInt().coerceIn(0, 255))
        0x46 -> intArrayOf(52)
        0x4C -> intArrayOf((d.throttle * 255.0 / 100.0).toInt().coerceIn(0, 255))
        0x51 -> intArrayOf(1)
        0x5C -> intArrayOf((d.oil + 40).toInt().coerceIn(0, 255))
        0x5E -> intArrayOf(((d.fuelRate * 20).toInt() shr 8) and 0xFF, (d.fuelRate * 20).toInt() and 0xFF)
        else -> null
    }

    private fun hexValue(c: Char): Int = Character.digit(c, 16).coerceAtLeast(0)

    private fun hex2(value: Int): String = "%02X".format(value and 0xFF)

    companion object {
        const val DISPLACEMENT_CC = 998.0
    }
}
