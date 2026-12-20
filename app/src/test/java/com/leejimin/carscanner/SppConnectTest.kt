package com.leejimin.carscanner

import com.leejimin.carscanner.core.SppConnect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Classic SPP 연결 폴백 순서 (1.2.4).
 *
 * 예전 `BluetoothClassicTransport.createSocket()`는 소켓 생성만 try/catch로 감싸서, 실제로 가장 자주
 * 실패하는 `created.connect()`에서 예외가 나면 리플렉션 채널 1 폴백이 아예 실행되지 않았다.
 * 여기서는 표준 SPP_UUID 시도(소켓 생성 + connect) → 실패 소켓 닫기 → 350ms 대기 → 채널 1 시도를 검증한다.
 */
class SppConnectTest {

    private class FakeSocket(val label: String) {
        var connected = false
        var closed = false
    }

    @Test
    fun `폴백 대기 시간은 350ms다`() {
        assertEquals(350L, SppConnect.FALLBACK_DELAY_MS)
    }

    @Test
    fun `표준 SPP 연결이 성공하면 폴백과 대기 없이 그 소켓을 돌려준다`() {
        val standard = FakeSocket("standard")
        val channel1 = FakeSocket("channel1")
        val sleeps = ArrayList<Long>()
        var openedChannel1 = false

        val result = SppConnect.connectWithFallback(
            openStandard = { standard },
            openChannel1 = { openedChannel1 = true; channel1 },
            connect = { it.connected = true },
            close = { it.closed = true },
            sleep = { sleeps.add(it) }
        )

        assertSame(standard, result)
        assertTrue(standard.connected)
        assertFalse(standard.closed)
        assertFalse(openedChannel1)
        assertTrue(sleeps.isEmpty())
    }

    @Test
    fun `표준 소켓 생성이 실패하면 350ms 쉬고 채널 1로 폴백한다`() {
        val channel1 = FakeSocket("channel1")
        val events = ArrayList<String>()
        val sleeps = ArrayList<Long>()

        val result = SppConnect.connectWithFallback(
            openStandard = { events.add("open-standard"); throw IOException("no service record") },
            openChannel1 = { events.add("open-channel1"); channel1 },
            connect = { events.add("connect-${it.label}"); it.connected = true },
            close = { events.add("close-${it.label}"); it.closed = true },
            sleep = { events.add("sleep-$it"); sleeps.add(it) }
        )

        assertSame(channel1, result)
        assertTrue(channel1.connected)
        assertFalse(channel1.closed)
        assertEquals(listOf(350L), sleeps)
        assertEquals(listOf("open-standard", "sleep-350", "open-channel1", "connect-channel1"), events)
    }

    @Test
    fun `표준 connect가 실패하면 소켓을 닫고 350ms 뒤 채널 1 connect로 폴백한다`() {
        // 이번 수정의 핵심: connect() 예외에서도 반드시 폴백이 실행되고, 실패 소켓은 닫힌다.
        val standard = FakeSocket("standard")
        val channel1 = FakeSocket("channel1")
        val events = ArrayList<String>()
        val sleeps = ArrayList<Long>()

        val result = SppConnect.connectWithFallback(
            openStandard = { events.add("open-standard"); standard },
            openChannel1 = { events.add("open-channel1"); channel1 },
            connect = { socket ->
                events.add("connect-${socket.label}")
                if (socket === standard) throw IOException("read failed, socket might closed or timeout")
                socket.connected = true
            },
            close = { events.add("close-${it.label}"); it.closed = true },
            sleep = { events.add("sleep-$it"); sleeps.add(it) }
        )

        assertSame(channel1, result)
        assertTrue(standard.closed)
        assertFalse(standard.connected)
        assertTrue(channel1.connected)
        assertFalse(channel1.closed)
        assertEquals(listOf(350L), sleeps)
        assertEquals(
            listOf(
                "open-standard", "connect-standard", "close-standard",
                "sleep-350", "open-channel1", "connect-channel1"
            ),
            events
        )
    }

    @Test
    fun `채널 1 connect도 실패하면 닫고 두 원인을 담은 IOException을 던진다`() {
        val standard = FakeSocket("standard")
        val channel1 = FakeSocket("channel1")
        val sleeps = ArrayList<Long>()

        var failure: Throwable? = null
        try {
            SppConnect.connectWithFallback(
                openStandard = { standard },
                openChannel1 = { channel1 },
                connect = { throw IOException(if (it === standard) "기본 실패" else "채널1 실패") },
                close = { it.closed = true },
                sleep = { sleeps.add(it) }
            )
        } catch (e: Throwable) {
            failure = e
        }

        assertTrue(failure is IOException)
        val message = failure?.message.orEmpty()
        assertTrue(message, message.contains("기본 실패"))
        assertTrue(message, message.contains("채널1 실패"))
        assertTrue(standard.closed)
        assertTrue(channel1.closed)
        assertEquals(listOf(350L), sleeps)
    }

    @Test
    fun `채널 1 소켓 생성까지 실패하면 IOException을 던진다`() {
        var failure: Throwable? = null
        try {
            SppConnect.connectWithFallback(
                openStandard = { throw IOException("기본 없음") },
                openChannel1 = { throw NoSuchMethodException("createRfcommSocket") },
                connect = { },
                close = { },
                sleep = { }
            )
        } catch (e: Throwable) {
            failure = e
        }

        assertTrue(failure is IOException)
        val message = failure?.message.orEmpty()
        assertTrue(message, message.contains("기본 없음"))
        assertTrue(message, message.contains("createRfcommSocket"))
    }

    @Test
    fun `폴백 대기 중 인터럽트되면 채널 1을 열지 않고 즉시 중단한다`() {
        val inSleep = CountDownLatch(1)
        val channel1Opened = AtomicBoolean(false)
        var interrupted = false
        var failure: Throwable? = null
        val thread = Thread {
            try {
                SppConnect.connectWithFallback(
                    openStandard = { throw IOException("no service record") },
                    openChannel1 = { channel1Opened.set(true); FakeSocket("channel1") },
                    connect = { },
                    close = { },
                    sleep = { inSleep.countDown(); Thread.sleep(it) }
                )
            } catch (e: InterruptedException) {
                interrupted = true
            } catch (e: Throwable) {
                failure = e
            }
        }
        thread.start()
        assertTrue(inSleep.await(2, TimeUnit.SECONDS))
        val started = System.nanoTime()
        thread.interrupt()
        thread.join(1000)
        val elapsedMs = (System.nanoTime() - started) / 1_000_000

        assertTrue(interrupted)
        assertNull(failure)
        assertFalse(channel1Opened.get())
        assertTrue("인터럽트 뒤 즉시 깨어나야 한다 (${elapsedMs}ms)", elapsedMs < 250)
    }
}
