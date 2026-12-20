package com.leejimin.carscanner.core

/**
 * 재연결 게이트.
 *
 * 저가형 ELM327(파란 미니 SPP)은 이전 소켓을 닫은 직후 바로 새 연결을 걸면 실패하기 쉽다.
 * 기존 `Vehicle.connect()`는 `stopInternal()`에서 이전 워커에 interrupt만 걸고 끝나기를 기다리지 않았고,
 * 새 연결 워커는 `session.disconnect()` 직후 곧장 `connect()`를 호출했다.
 *
 * 이제 새 연결의 워커 스레드가 실제 `connect()`에 들어가기 전에
 * ① 이전 워커 스레드가 끝날 때까지 짧은 제한 시간([WORKER_WAIT_MS]) 동안 기다리고,
 * ② 직전 소켓 해제 시각에서 최소 쿨다운([SOCKET_COOLDOWN_MS])이 지나지 않았으면 남은 시간만 기다린다.
 * 기다리는 동안 새 연결로 교체되면([isCurrent]가 false) 즉시 중단한다.
 *
 * 메인(UI) 스레드를 막지 않도록 반드시 새 연결의 워커 스레드에서 부른다.
 */
object ReconnectGate {

    /** 이전 워커 스레드 종료를 기다려 주는 최대 시간. */
    const val WORKER_WAIT_MS = 1500L

    /** 직전 소켓 해제 뒤 새 연결까지 최소한 비워 두는 시간. */
    const val SOCKET_COOLDOWN_MS = 350L

    /**
     * @param previousWorker 직전 연결의 워커 스레드. 없으면 null.
     * @param releasedAt 직전 소켓을 닫은 시각. 모르면 0.
     * @param now 단조 시계 (예: `SystemClock.elapsedRealtime()`).
     * @param isCurrent 이 연결이 아직 최신인지 (`generation == myGeneration`).
     * @param sleep 대기 함수. 인터럽트되면 InterruptedException을 던진다.
     * @param workerWaitMs 이전 워커 종료를 기다리는 최대 시간.
     * @param cooldownMs 소켓 해제 뒤 최소 쿨다운.
     * @return 계속 연결해도 되면 true, 이미 다른 연결로 교체됐으면 false.
     */
    fun awaitReady(
        previousWorker: Thread?,
        releasedAt: Long,
        now: () -> Long,
        isCurrent: () -> Boolean,
        sleep: (Long) -> Unit = { Thread.sleep(it) },
        workerWaitMs: Long = WORKER_WAIT_MS,
        cooldownMs: Long = SOCKET_COOLDOWN_MS
    ): Boolean {
        if (!isCurrent()) return false
        val startedAt = now()

        // ① 이전 워커 종료를 제한 시간 동안만 기다린다. join도 인터럽트로 즉시 깨어난다.
        if (previousWorker != null && previousWorker !== Thread.currentThread() && previousWorker.isAlive) {
            val remaining = workerWaitMs - (now() - startedAt)
            if (remaining > 0) previousWorker.join(remaining)
        }
        if (!isCurrent()) return false

        // ② 해제 시각 기준으로 쿨다운이 남아 있으면 남은 시간만큼만 기다린다.
        if (releasedAt > 0L) {
            val remaining = cooldownMs - (now() - releasedAt)
            if (remaining > 0) sleep(remaining)
        }
        return isCurrent()
    }
}
