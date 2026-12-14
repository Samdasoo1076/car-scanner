package com.leejimin.carscanner.core

import java.util.Locale

/**
 * 백그라운드 연결 유지에 쓰는 순수 로직.
 *
 * 화면(또는 CSV 녹화)이 없어도 연결 유지 서비스가 켜져 있으면 어댑터 폴링을 멈추지 않고
 * RPM·속도·냉각수 같은 핵심 PID만 계속 읽는다. 그 값으로 상단 알림 한 줄을 갱신하고,
 * 트립(주행 통계·연비)도 그대로 이어서 쌓는다.
 *
 * Android API를 쓰지 않으므로 JVM 단위 테스트로 검증한다. 서비스 자체는
 * [VehicleKeepAliveService]에 있다.
 */
object KeepAlive {

    /** 포그라운드 서비스 알림 id. */
    const val NOTIFICATION_ID = 4102

    /** 알림 채널 id. 조용한(IMPORTANCE_LOW) 채널 하나만 쓴다. */
    const val CHANNEL_ID = "vehicle-keep-alive"

    /** 알림의 [연결 끊기] 액션. */
    const val ACTION_DISCONNECT = "com.leejimin.carscanner.action.DISCONNECT"

    /** 알림을 눌렀을 때 MainActivity로 보내는 액션(이미 떠 있으면 그대로 재사용). */
    const val ACTION_OPEN = "com.leejimin.carscanner.action.OPEN"

    /** 알림 갱신 최소 간격. Android는 1초보다 잦은 갱신을 스로틀링하므로 그 근처로 맞춘다. */
    const val NOTIFICATION_INTERVAL_MS = 1_000L

    /** 화면도 녹화도 연결 유지도 없을 때의 대기 시간. */
    const val IDLE_SLEEP_MS = 400L

    /** 백그라운드 연결 유지 중 폴링 주기. 어댑터가 절전에 들지 않을 만큼만 자주 묻는다. */
    const val BACKGROUND_INTERVAL_MS = 900L

    /** 백그라운드에서도 배터리 전압(AT RV)은 이 간격으로 다시 확인한다. */
    const val BACKGROUND_VOLTAGE_MS = 5_000L

    /**
     * 백그라운드 유지 중 이 시간 동안 어떤 센서도 답하지 않으면 연결이 죽은 것으로 본다.
     * 시동을 끄고 내린 뒤 어댑터가 응답을 멈춘 채 알림만 남는 일을 막는다.
     */
    const val STALE_TIMEOUT_MS = 120_000L

    /** 마지막 응답 이후 [STALE_TIMEOUT_MS]가 지났는지. 아직 응답 기록이 없으면(0) 아니다. */
    fun isStale(lastAnswerAtMs: Long, nowMs: Long): Boolean =
        lastAnswerAtMs > 0 && nowMs - lastAnswerAtMs >= STALE_TIMEOUT_MS

    /**
     * 백그라운드에서도 계속 읽는 핵심 PID: RPM · 속도 · 냉각수 온도.
     * 연결을 깨어 있게 하고 주행 통계·냉각수 기록을 이어 가는 최소 조합이다(알림에는 RPM·전압만 보인다).
     */
    val CORE_PIDS = listOf(0x0C, 0x0D, 0x05)

    /**
     * 백그라운드에서도 함께 읽는 연비 입력(MAP · MAF · 흡기 온도).
     * T맵을 보는 동안 달린 주행도 차계부 실연비가 어긋나지 않게 하려면 이 값이 계속 새로워야 한다.
     */
    val FUEL_PIDS = listOf(0x0B, 0x10, 0x0F)

    /** 지금 무엇을 할지. 화면이 보이면 전부, 아니면 연결 유지를 보며 핵심만, 아니면 대기. */
    enum class Mode { VISIBLE, KEEP_ALIVE, IDLE }

    fun mode(hasVisibleScreen: Boolean, recording: Boolean, keepAlive: Boolean): Mode = when {
        hasVisibleScreen || recording -> Mode.VISIBLE
        keepAlive -> Mode.KEEP_ALIVE
        else -> Mode.IDLE
    }

    /** 백그라운드에서는 포그라운드보다 느리게 돈다(배터리·어댑터 부담을 줄인다). */
    fun intervalMs(mode: Mode, foregroundIntervalMs: Long): Long = when (mode) {
        Mode.KEEP_ALIVE -> maxOf(BACKGROUND_INTERVAL_MS, foregroundIntervalMs)
        else -> foregroundIntervalMs
    }

    /** 차량이 지원하는 PID 중 백그라운드에서 읽을 것들. */
    fun backgroundPids(supported: Set<Int>): List<Int> =
        (CORE_PIDS + FUEL_PIDS).filter { it in supported }

    // ------------------------------------------------------------------ 알림 문구

    /**
     * 알림 한 줄. 지민님 요청대로 운전 중 정말 필요한 두 값만 보여 준다.
     * 예: `1,850 RPM · 14.1V`. 아직 읽지 못한 값은 `--`로 자리를 지켜, 값이 들어오면 같은 자리에서 바뀐다.
     */
    fun contentText(rpm: Double?, voltage: Double?): String =
        listOf(rpmText(rpm), voltageText(voltage)).joinToString(" · ")

    fun rpmText(rpm: Double?): String =
        rpm?.let { String.format(Locale.US, "%,d RPM", Math.round(it)) } ?: "-- RPM"

    fun voltageText(voltage: Double?): String =
        voltage?.let { String.format(Locale.US, "%.1fV", it) } ?: "--V"

    fun title(demo: Boolean): String = if (demo) "Car Scanner · 데모 주행 중" else "Car Scanner · 연결 유지"

    /**
     * 알림 갱신 스로틀. 샘플은 0.2~0.9초마다 오지만 알림은 [minIntervalMs]보다 자주 갱신하지 않는다.
     * 시험에서 시계를 직접 넣을 수 있게 순수 클래스로 둔다.
     */
    class Throttle(private val minIntervalMs: Long = NOTIFICATION_INTERVAL_MS) {
        private var lastAt = NOT_SENT

        fun shouldPublish(nowMs: Long): Boolean {
            if (lastAt != NOT_SENT && nowMs - lastAt < minIntervalMs) return false
            lastAt = nowMs
            return true
        }

        fun reset() {
            lastAt = NOT_SENT
        }

        private companion object {
            const val NOT_SENT = Long.MIN_VALUE
        }
    }
}
