package com.leejimin.carscanner.core

import java.io.IOException

/**
 * Classic SPP(SPP_UUID) 소켓 연결 순서.
 *
 * 저가형 ELM327 클론은 SPP 서비스 레코드가 깨져 있어 표준 `createRfcommSocketToServiceRecord(SPP_UUID)`가
 * 소켓 생성 단계에서 실패하거나, 소켓은 만들어지는데 실제 `connect()`에서 실패한다. 예전 구현은 소켓 생성만
 * try/catch로 감싸서 `connect()` 실패 시 리플렉션 `createRfcommSocket(1)` 폴백이 아예 실행되지 않았다.
 *
 * 여기서는 "소켓 생성 + connect()"를 한 번의 시도로 묶고, 어느 단계에서 실패해도 그 소켓을 반드시 닫은 뒤
 * [FALLBACK_DELAY_MS] 만큼 쉬고(인터럽트되면 즉시 중단) 채널 1 소켓으로 폴백한다.
 * Android 클래스에 기대지 않는 순수 Kotlin 헬퍼라 단위 테스트로 순서·닫기·대기·인터럽트를 검증한다.
 */
object SppConnect {

    /** 표준 SPP_UUID 시도가 실패한 뒤 채널 1 폴백 전에 쉬는 시간. */
    const val FALLBACK_DELAY_MS = 350L

    /**
     * 표준 소켓으로 연결을 시도하고, 실패하면 채널 1 소켓으로 한 번 더 시도한다.
     *
     * @param openStandard 표준 SPP_UUID 소켓을 만든다 (실패 시 예외).
     * @param openChannel1 리플렉션 `createRfcommSocket(1)` 소켓을 만든다 (실패 시 예외).
     * @param connect 만든 소켓의 `connect()`를 호출한다 (실패 시 예외).
     * @param close 실패한 소켓을 닫는다.
     * @param sleep 대기 함수. 기본은 [Thread.sleep]이며 인터럽트 시 InterruptedException을 던진다.
     * @param fallbackDelayMs 폴백 전 대기 시간.
     * @return 연결된 소켓. 표준 시도가 성공했으면 그 소켓, 폴백이 성공했으면 채널 1 소켓.
     * @throws InterruptedException 대기 중 인터럽트되면 폴백을 시도하지 않고 그대로 던진다.
     * @throws IOException 두 시도가 모두 실패하면 두 원인을 담아 던진다.
     */
    fun <T> connectWithFallback(
        openStandard: () -> T,
        openChannel1: () -> T,
        connect: (T) -> Unit,
        close: (T) -> Unit,
        sleep: (Long) -> Unit = { Thread.sleep(it) },
        fallbackDelayMs: Long = FALLBACK_DELAY_MS
    ): T {
        var standardFailure: Exception? = null
        try {
            return attempt(openStandard, connect, close)
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            standardFailure = e
        }
        // 인터럽트되면 여기서 InterruptedException이 그대로 올라가 폴백을 시도하지 않는다.
        sleep(fallbackDelayMs)
        try {
            return attempt(openChannel1, connect, close)
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            throw IOException(
                "SPP 소켓 연결에 실패했습니다 (기본 채널: ${standardFailure?.message ?: "원인 없음"} / " +
                    "채널 1: ${e.message ?: "원인 없음"})",
                e
            )
        }
    }

    /** 소켓 생성과 connect()를 한 시도로 묶는다. 어느 단계에서 실패해도 열린 소켓을 닫는다. */
    private fun <T> attempt(open: () -> T, connect: (T) -> Unit, close: (T) -> Unit): T {
        var socket: T? = null
        try {
            val created = open()
            socket = created
            connect(created)
            return created
        } catch (e: Throwable) {
            val opened = socket
            if (opened != null) {
                try { close(opened) } catch (_: Exception) {}
            }
            throw e
        }
    }
}
