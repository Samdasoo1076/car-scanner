package com.leejimin.carscanner

import com.leejimin.carscanner.core.DemoTransport
import com.leejimin.carscanner.core.Elm327Session
import com.leejimin.carscanner.core.ElmConfig
import com.leejimin.carscanner.core.KeepAlive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 백그라운드 연결 유지: 폴링 모드 판단, 백그라운드 PID 목록, 알림 문구(RPM·전압), 갱신 스로틀.
 */
class KeepAliveTest {

    // ---------------------------------------------------------------- 폴링 모드

    @Test
    fun visibleScreenPollsEverything() {
        assertEquals(KeepAlive.Mode.VISIBLE, KeepAlive.mode(hasVisibleScreen = true, recording = false, keepAlive = false))
        assertEquals(KeepAlive.Mode.VISIBLE, KeepAlive.mode(hasVisibleScreen = true, recording = false, keepAlive = true))
    }

    @Test
    fun recordingKeepsPollingEvenWithoutListeners() {
        assertEquals(KeepAlive.Mode.VISIBLE, KeepAlive.mode(hasVisibleScreen = false, recording = true, keepAlive = false))
    }

    @Test
    fun backgroundWithKeepAliveStillPolls() {
        assertEquals(KeepAlive.Mode.KEEP_ALIVE, KeepAlive.mode(hasVisibleScreen = false, recording = false, keepAlive = true))
    }

    @Test
    fun backgroundWithoutKeepAliveSleeps() {
        assertEquals(KeepAlive.Mode.IDLE, KeepAlive.mode(hasVisibleScreen = false, recording = false, keepAlive = false))
    }

    @Test
    fun backgroundIntervalIsSlowerThanForeground() {
        assertEquals(220L, KeepAlive.intervalMs(KeepAlive.Mode.VISIBLE, 220L))
        assertEquals(KeepAlive.BACKGROUND_INTERVAL_MS, KeepAlive.intervalMs(KeepAlive.Mode.KEEP_ALIVE, 220L))
        // 포그라운드 주기가 더 느리게 설정돼 있으면 그 값을 그대로 존중한다.
        assertEquals(1_500L, KeepAlive.intervalMs(KeepAlive.Mode.KEEP_ALIVE, 1_500L))
    }

    // ---------------------------------------------------------------- 백그라운드 PID

    @Test
    fun corePidsAreRpmSpeedCoolant() {
        assertEquals(listOf(0x0C, 0x0D, 0x05), KeepAlive.CORE_PIDS)
    }

    @Test
    fun backgroundPidsOnlyIncludeSupportedOnes() {
        // 모닝(데모)이 RPM·속도·냉각수·MAP·흡기온을 광고하고 MAF는 없다고 가정.
        val supported = setOf(0x0C, 0x0D, 0x05, 0x0B, 0x0F)
        assertEquals(listOf(0x0C, 0x0D, 0x05, 0x0B, 0x0F), KeepAlive.backgroundPids(supported))
    }

    @Test
    fun backgroundPidsSkipMissingSensors() {
        assertEquals(listOf(0x0C, 0x0D), KeepAlive.backgroundPids(setOf(0x0C, 0x0D)))
        assertTrue(KeepAlive.backgroundPids(emptySet()).isEmpty())
    }

    @Test
    fun fuelInputsAreInTheBackgroundSet() {
        // T맵을 보는 동안 달린 주행도 실연비가 어긋나지 않게 MAP·MAF·흡기온을 함께 읽는다.
        assertEquals(listOf(0x0B, 0x10, 0x0F), KeepAlive.FUEL_PIDS)
    }

    // ---------------------------------------------------------------- 알림 문구 (RPM·전압만)

    @Test
    fun notificationShowsRpmAndVoltageOnly() {
        assertEquals("1,850 RPM · 14.1V", KeepAlive.contentText(1850.0, 14.1))
    }

    @Test
    fun notificationFormatsIdleAndRounding() {
        assertEquals("0 RPM · 12.4V", KeepAlive.contentText(0.0, 12.4))
        assertEquals("820 RPM · 14.2V", KeepAlive.contentText(820.4, 14.24))
        assertEquals("6,500 RPM · 13.0V", KeepAlive.contentText(6500.0, 13.0))
    }

    @Test
    fun notificationUsesPlaceholdersBeforeAnyValue() {
        assertEquals("-- RPM · --V", KeepAlive.contentText(null, null))
        assertEquals("-- RPM · 14.1V", KeepAlive.contentText(null, 14.1))
        assertEquals("1,200 RPM · --V", KeepAlive.contentText(1200.0, null))
    }

    @Test
    fun notificationHasNoCoolantOrSpeed() {
        val text = KeepAlive.contentText(1850.0, 14.1)
        assertFalse(text.contains("냉각수"))
        assertFalse(text.contains("km/h"))
        assertFalse(text.contains("°C"))
    }

    @Test
    fun titleSaysWhatIsHappening() {
        assertEquals("Car Scanner · 연결 유지", KeepAlive.title(demo = false))
        assertEquals("Car Scanner · 데모 주행 중", KeepAlive.title(demo = true))
    }

    // ---------------------------------------------------------------- 데모 차량으로 백그라운드 읽기

    /**
     * 화면이 없을 때 실제로 보내는 순서(코어 PID + 연비 입력 → ATRV)가 데모 ELM327에서
     * 그대로 통하는지, 그 값으로 알림 한 줄이 제대로 만들어지는지 확인한다.
     */
    @Test
    fun backgroundPollReadsCoreSensorsFromDemoCar() {
        val elm = Elm327Session(DemoTransport(), ElmConfig(commandTimeoutMs = 300, longTimeoutMs = 6_000))
        elm.connect()
        elm.initialize()
        try {
            val pids = KeepAlive.backgroundPids(elm.supportedPids)
            assertTrue(pids.toString(), pids.containsAll(KeepAlive.CORE_PIDS))
            var rpm: Double? = null
            for (pid in pids) {
                val value = elm.readPid(pid)
                assertNotNull("PID 0x%02X 응답 없음".format(pid), value)
                if (pid == 0x0C) rpm = value
            }
            val coolant = elm.readPid(0x05)
            val speed = elm.readPid(0x0D)
            assertNotNull(coolant)
            assertNotNull(speed)
            val voltage = elm.readVoltage()
            assertNotNull(voltage)
            val line = KeepAlive.contentText(rpm, voltage)
            assertTrue(line, Regex("^\\d{1,3}(,\\d{3})? RPM · \\d{2}\\.\\dV$").matches(line))
            assertFalse(line, line.contains("--"))
        } finally {
            elm.disconnect()
        }
    }

    // ---------------------------------------------------------------- 침묵하는 어댑터

    @Test
    fun staleIsFalseWithoutAnyAnswerYet() {
        assertFalse(KeepAlive.isStale(0L, 999_999L))
    }

    @Test
    fun staleAfterTwoMinutesOfSilence() {
        assertFalse(KeepAlive.isStale(10_000L, 10_000L + KeepAlive.STALE_TIMEOUT_MS - 1))
        assertTrue(KeepAlive.isStale(10_000L, 10_000L + KeepAlive.STALE_TIMEOUT_MS))
        assertTrue(KeepAlive.isStale(10_000L, 10_000L + KeepAlive.STALE_TIMEOUT_MS * 3))
    }

    // ---------------------------------------------------------------- 갱신 스로틀

    @Test
    fun throttleAllowsFirstUpdateImmediately() {
        val throttle = KeepAlive.Throttle()
        assertTrue(throttle.shouldPublish(1_000L))
    }

    @Test
    fun throttleKeepsAtMostOneUpdatePerSecond() {
        val throttle = KeepAlive.Throttle()
        assertTrue(throttle.shouldPublish(1_000L))
        assertFalse(throttle.shouldPublish(1_100L))
        assertFalse(throttle.shouldPublish(1_999L))
        assertTrue(throttle.shouldPublish(2_000L))
        assertFalse(throttle.shouldPublish(2_500L))
        assertTrue(throttle.shouldPublish(3_100L))
    }

    @Test
    fun throttleResetPublishesAgain() {
        val throttle = KeepAlive.Throttle()
        assertTrue(throttle.shouldPublish(5_000L))
        assertFalse(throttle.shouldPublish(5_200L))
        throttle.reset()
        assertTrue(throttle.shouldPublish(5_200L))
    }

    @Test
    fun throttleHonoursCustomInterval() {
        val slow = KeepAlive.Throttle(minIntervalMs = 5_000L)
        assertTrue(slow.shouldPublish(0L))
        assertFalse(slow.shouldPublish(4_999L))
        assertTrue(slow.shouldPublish(5_000L))
    }
}
