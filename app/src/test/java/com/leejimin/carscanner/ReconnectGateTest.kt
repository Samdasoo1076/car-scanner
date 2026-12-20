package com.leejimin.carscanner

import com.leejimin.carscanner.core.ReconnectGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 재연결 게이트 (1.2.4).
 *
 * 저가형 ELM327(파란 미니 SPP)은 이전 소켓을 닫은 직후 바로 새 연결을 걸면 실패하기 쉽다.
 * 새 연결 워커가 connect() 전에 ① 이전 워커 종료를 최대 1500ms 기다리고
 * ② 직전 소켓 해제 시각에서 최소 350ms 쿨다운이 남았으면 남은 시간만 기다리며,
 * ③ 그 사이 다른 연결로 교체됐으면(generation 변경) 즉시 중단하는지 확인한다.
 */
class ReconnectGateTest {

    @Test
    fun `기본 대기 시간은 이전 워커 1500ms 쿨다운 350ms다`() {
        assertEquals(1500L, ReconnectGate.WORKER_WAIT_MS)
        assertEquals(350L, ReconnectGate.SOCKET_COOLDOWN_MS)
    }

    @Test
    fun `이전 워커도 소켓 해제 시각도 없으면 바로 통과한다`() {
        val sleeps = ArrayList<Long>()
        val ready = ReconnectGate.awaitReady(
            previousWorker = null,
            releasedAt = 0L,
            now = { 10_000L },
            isCurrent = { true },
            sleep = { sleeps.add(it) }
        )
        assertTrue(ready)
        assertTrue(sleeps.isEmpty())
    }

    @Test
    fun `이전 워커가 살아 있으면 끝날 때까지 기다린다`() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val worker = Thread {
            started.countDown()
            try { release.await() } catch (_: InterruptedException) { }
        }
        worker.start()
        assertTrue(started.await(1, TimeUnit.SECONDS))
        val releaser = Thread {
            Thread.sleep(120)
            release.countDown()
        }
        releaser.start()

        val t0 = System.nanoTime()
        val ready = ReconnectGate.awaitReady(
            previousWorker = worker,
            releasedAt = 0L,
            now = { (System.nanoTime() - t0) / 1_000_000 },
            isCurrent = { true },
            sleep = { },
            workerWaitMs = 1500L
        )
        val elapsed = (System.nanoTime() - t0) / 1_000_000

        assertTrue(ready)
        assertFalse(worker.isAlive)
        assertTrue("이전 워커가 끝날 때까지 기다려야 한다 (${elapsed}ms)", elapsed >= 80)
        assertTrue("제한 시간 안에 끝났어야 한다 (${elapsed}ms)", elapsed < 1000)
        releaser.join(500)
    }

    @Test
    fun `이전 워커가 제한 시간 안에 안 끝나면 제한 시간만 기다리고 진행한다`() {
        val worker = Thread {
            try { Thread.sleep(3000) } catch (_: InterruptedException) { }
        }
        worker.start()

        val t0 = System.nanoTime()
        val ready = ReconnectGate.awaitReady(
            previousWorker = worker,
            releasedAt = 0L,
            now = { (System.nanoTime() - t0) / 1_000_000 },
            isCurrent = { true },
            sleep = { },
            workerWaitMs = 80L
        )
        val elapsed = (System.nanoTime() - t0) / 1_000_000

        assertTrue(ready)
        assertTrue(worker.isAlive)
        assertTrue("제한 시간 근처에서만 기다려야 한다 (${elapsed}ms)", elapsed in 60..500)
        worker.interrupt()
        worker.join(500)
    }

    @Test
    fun `해제 직후에는 쿨다운 전체 350ms를 쉰다`() {
        var clock = 1_000L
        val sleeps = ArrayList<Long>()
        val ready = ReconnectGate.awaitReady(
            previousWorker = null,
            releasedAt = 1_000L,
            now = { clock },
            isCurrent = { true },
            sleep = { sleeps.add(it); clock += it }
        )
        assertTrue(ready)
        assertEquals(listOf(350L), sleeps)
        assertEquals(1_350L, clock)
    }

    @Test
    fun `이미 시간이 지났으면 남은 시간만 쉰다`() {
        var clock = 1_200L
        val sleeps = ArrayList<Long>()
        val ready = ReconnectGate.awaitReady(
            previousWorker = null,
            releasedAt = 1_000L,
            now = { clock },
            isCurrent = { true },
            sleep = { sleeps.add(it); clock += it }
        )
        assertTrue(ready)
        assertEquals(listOf(150L), sleeps)
        assertEquals(1_350L, clock)
    }

    @Test
    fun `쿨다운이 지났으면 쉬지 않는다`() {
        val sleeps = ArrayList<Long>()
        val ready = ReconnectGate.awaitReady(
            previousWorker = null,
            releasedAt = 1_000L,
            now = { 1_350L },
            isCurrent = { true },
            sleep = { sleeps.add(it) }
        )
        assertTrue(ready)
        assertTrue(sleeps.isEmpty())
    }

    @Test
    fun `이전 워커를 기다린 시간도 쿨다운에 반영된다`() {
        val t0 = System.nanoTime()
        val releasedAt = 1L // 같은 기준 시계의 1ms 지점에서 소켓을 닫았다고 본다.
        val worker = Thread { Thread.sleep(180) }
        worker.start()
        val sleeps = ArrayList<Long>()
        val ready = ReconnectGate.awaitReady(
            previousWorker = worker,
            releasedAt = releasedAt,
            now = { (System.nanoTime() - t0) / 1_000_000 + 1 },
            isCurrent = { true },
            sleep = { sleeps.add(it); Thread.sleep(it) },
            workerWaitMs = 1500L
        )
        val elapsed = (System.nanoTime() - t0) / 1_000_000

        assertTrue(ready)
        assertEquals(1, sleeps.size)
        assertTrue("쿨다운 남은 시간만 쉬어야 한다 (${sleeps[0]}ms)", sleeps[0] in 100L..349L)
        assertTrue("해제 뒤 최소 350ms는 지나야 한다 (${elapsed}ms)", elapsed >= 330)
        assertTrue("불필요하게 오래 기다리면 안 된다 (${elapsed}ms)", elapsed < 800)
    }

    @Test
    fun `이미 교체됐으면 이전 워커를 기다리지 않고 즉시 false를 돌려준다`() {
        val worker = Thread {
            try { Thread.sleep(3000) } catch (_: InterruptedException) { }
        }
        worker.start()
        val sleeps = ArrayList<Long>()
        val t0 = System.nanoTime()
        val ready = ReconnectGate.awaitReady(
            previousWorker = worker,
            releasedAt = 0L,
            now = { 0L },
            isCurrent = { false },
            sleep = { sleeps.add(it) }
        )
        val elapsed = (System.nanoTime() - t0) / 1_000_000

        assertFalse(ready)
        assertTrue(sleeps.isEmpty())
        assertTrue("기다리지 않고 바로 빠져나와야 한다 (${elapsed}ms)", elapsed < 100)
        worker.interrupt()
        worker.join(500)
    }

    @Test
    fun `이전 워커를 기다린 뒤 교체됐으면 쿨다운 없이 false를 돌려준다`() {
        var checks = 0
        val sleeps = ArrayList<Long>()
        val ready = ReconnectGate.awaitReady(
            previousWorker = null,
            releasedAt = 1_000L,
            now = { 1_000L },
            isCurrent = { checks++; checks == 1 },
            sleep = { sleeps.add(it) }
        )
        assertFalse(ready)
        assertTrue(sleeps.isEmpty())
    }

    @Test
    fun `쿨다운 대기 중 인터럽트되면 즉시 깨어난다`() {
        val inSleep = CountDownLatch(1)
        var interrupted = false
        val thread = Thread {
            try {
                ReconnectGate.awaitReady(
                    previousWorker = null,
                    releasedAt = 1_000L,
                    now = { 1_000L },
                    isCurrent = { true },
                    sleep = { inSleep.countDown(); Thread.sleep(it) }
                )
            } catch (e: InterruptedException) {
                interrupted = true
            }
        }
        thread.start()
        assertTrue(inSleep.await(1, TimeUnit.SECONDS))
        val t0 = System.nanoTime()
        thread.interrupt()
        thread.join(1000)
        val elapsed = (System.nanoTime() - t0) / 1_000_000

        assertTrue(interrupted)
        assertTrue("인터럽트 뒤 즉시 깨어나야 한다 (${elapsed}ms)", elapsed < 250)
    }

    @Test
    fun `자기 자신이 이전 워커로 넘어와도 교착되지 않는다`() {
        val ready = ReconnectGate.awaitReady(
            previousWorker = Thread.currentThread(),
            releasedAt = 0L,
            now = { 0L },
            isCurrent = { true },
            sleep = { }
        )
        assertTrue(ready)
    }
}
