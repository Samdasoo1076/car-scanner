package com.leejimin.carscanner.core

/**
 * 총 주행거리 저장소(`prefs.odometerBase` · `prefs.odometerSynced`)의 데모 값 오염 방지 규칙.
 *
 * 1.2.4 이하에는 데모 주행(`DemoVehicle`의 2016 모닝 계기판 고정값 **92,810km**)이
 * `saveTripNow()` → `snapshot()` → `enqueueTrip()` 경로로 `prefs.odometerBase`에 저장될 수 있었다.
 * 한 번 이 값이 박히면 실차 OBD에서 `82,405km`처럼 **더 작은** 실측값을 읽어도
 * "기존 값보다 클 때만 저장" 규칙 때문에 영영 92,810km가 남아(계기판엔 82,405인데 앱은 92,810),
 * 서버 반영값(`odometerSynced`)까지 92,810으로 막히는 일이 생겼다.
 *
 * 그래서 실제 저장·표시 판단을 이 순수 Kotlin 헬퍼로 모으고 다음을 지킨다.
 * - **데모 세션은 어떤 경로로도 저장하지 않는다**(`demo = true`면 모든 함수가 현재 값을 그대로 돌려준다).
 * - 기존 기준값이 데모 고정값 [DEMO_ODOMETER_KM]이면 **실차 실측값이 더 작아도 즉시 교체**한다.
 * - 정상 기준값이면 더 큰 실측값만 받고, 더 작은 이상값은 무시한다.
 *   단, 사용자가 차계부에서 직접 저장한 값([applyUserSave] · [afterSave]의 `manual = true`)은 작아도 그대로 덮어쓴다.
 * - 진짜 차 주행거리가 우연히 92,810km일 수도 있으므로, **사용자가 직접 저장한 적이 있거나**
 *   (`userSaved`) **실차 OBD에서 92,810km를 실제로 읽어 온 적이 있을 때**(`obdMeasured`)만
 *   92,810을 진짜 값으로 믿는다. 그 외의 92,810은 과거 데모 버그가 남긴 오염값으로 보고
 *   앱 시작·실차 연결 시 [cleanPollutedOnStartup]으로 비운다(실측값이 들어오면 그때 다시 채워진다).
 *
 * Android API를 쓰지 않으므로 JVM 단위 테스트에서 그대로 돌린다.
 */
object OdometerGuard {

    /** `DemoVehicle` 계기판 시뮬레이터(`7C6` · `22 B0 02`)가 돌려주는 2016 모닝 총 주행거리(km). */
    const val DEMO_ODOMETER_KM = 92_810

    /**
     * 저장소에 들어 있는 총 주행거리 관련 값 한 벌.
     *
     * @property base `prefs.odometerBase` — 마지막으로 확인한(또는 저장한) 누적 주행거리. -1이면 없음.
     * @property synced `prefs.odometerSynced` — 서버(가계부)에 마지막으로 반영된 값. -1이면 아직 모름.
     * @property userSaved 사용자가 차계부에서 직접 총 주행거리를 저장한 적이 있는지.
     * @property obdMeasured 실차 OBD에서 읽은 실측값으로 갱신한 적이 있는지(데모 제외).
     */
    data class Stored(
        val base: Int = -1,
        val synced: Int = -1,
        val userSaved: Boolean = false,
        val obdMeasured: Boolean = false
    )

    /** 주행 스냅샷([TripSnapshots.build])에 실을 총 주행거리 한 쌍. */
    data class SnapshotOdometer(val startKm: Int?, val measuredKm: Int?)

    private fun plausible(km: Int?): Boolean =
        km != null && km in ClusterOdometer.KM_MIN..ClusterOdometer.KM_MAX

    /**
     * 이 값이 진짜일 수도 있는 92,810인지, 과거 데모 버그가 남긴 오염값인지.
     * 사용자가 직접 저장했거나 실차 OBD에서 실제로 읽어 온 적이 있으면 진짜로 본다.
     */
    fun isPolluted(km: Int, state: Stored): Boolean =
        km == DEMO_ODOMETER_KM && !state.userSaved && !state.obdMeasured

    /** 화면·스냅샷에 써도 되는 저장 기준값. 비어 있거나 오염값이면 null. */
    fun trustedBase(state: Stored): Int? =
        state.base.takeIf { it >= 0 && !isPolluted(it, state) }

    /** 기준값이 없거나 데모 고정값 오염이면 실측값을 그대로 받고, 아니면 더 클 때만 올린다. */
    private fun baseAfterMeasured(current: Stored, km: Int): Int = when {
        current.base < 0 -> km
        current.base == DEMO_ODOMETER_KM -> km   // 오염값이면 실측값이 더 작아도 교체
        km > current.base -> km
        else -> current.base
    }

    /**
     * 실차 OBD(또는 실차 주행 스냅샷)에서 읽은 총 주행거리 [measuredKm]을 반영한다.
     *
     * - `demo = true`면 데모 고정값이든 실측값이든 **저장하지 않는다**(현재 값 그대로).
     * - 기존 `base`가 데모 고정값 92,810 오염이면 실측값이 더 작아도 즉시 `base = measuredKm`.
     * - `synced`가 92,810 오염이면 -1(서버 미반영)로 되돌려 실측값이 다시 가계부로 올라가게 한다.
     * - 정상 기준값보다 작은 이상값은 무시하고 현재 값을 그대로 돌려준다.
     * - 반영했으면 `obdMeasured = true`로 표시해, 실차에서 정말 92,810을 읽은 경우 앱 시작 정리에서 지워지지 않게 한다.
     */
    fun applyMeasured(current: Stored, measuredKm: Int?, demo: Boolean): Stored {
        if (demo || !plausible(measuredKm)) return current
        val km = measuredKm!!
        val pollutedBase = current.base == DEMO_ODOMETER_KM
        val base = baseAfterMeasured(current, km)
        // 값이 그대로면(더 작은 이상값 무시, 또는 이미 같은 실측값) 아무것도 바꾸지 않는다.
        // 단 base 가 데모 고정값이면 실측이 같은 92,810이어도 실제 OBD 값으로 확인된 것이므로 표시를 남긴다.
        if (base == current.base && !pollutedBase) return current
        val synced = if (current.synced == DEMO_ODOMETER_KM) -1 else current.synced
        return current.copy(base = base, synced = synced, obdMeasured = true)
    }

    /**
     * 주행 스냅샷의 총 주행거리를 저장 기준값에 반영한다.
     * 데모 스냅샷(`demo = true`)은 절대 반영하지 않는다 — 1.2.4 이하에서 92,810이 `odometerBase`에
     * 박혔던 경로가 바로 `enqueueTrip()`의 이 반영이었다.
     */
    fun applyTripSnapshot(current: Stored, snapshotOdometerKm: Int?, demo: Boolean): Stored =
        if (demo) current else applyMeasured(current, snapshotOdometerKm, demo = false)

    /**
     * 사용자가 차계부(`CarBookPage` → `CarSync.saveOdometer`)에서 직접 저장한 총 주행거리.
     * 기존 값보다 작아도 그대로 `base`·`synced`를 덮어쓰고, `userSaved = true`로 표시한다.
     */
    fun applyUserSave(current: Stored, km: Int): Stored {
        if (km < 0 || km > ClusterOdometer.KM_MAX) return current
        return current.copy(base = km, synced = km, userSaved = true)
    }

    /**
     * 가계부(`tools_car_odometer_save`) 저장 응답을 받은 뒤의 값.
     *
     * @param manual 사용자가 직접 입력해 저장했으면 true(작아도 덮어쓰기), OBD 실측 자동 반영이면 false
     *   (기준값은 [applyMeasured] 규칙을 따르고, 서버에 반영됐으므로 `synced`는 저장값으로 맞춘다).
     */
    fun afterSave(current: Stored, savedKm: Int?, manual: Boolean): Stored {
        if (!plausible(savedKm)) return current
        val km = savedKm!!
        if (manual) return current.copy(base = km, synced = km, userSaved = true)
        return current.copy(base = baseAfterMeasured(current, km), synced = km, obdMeasured = true)
    }

    /**
     * 앱 시작·실차 연결 시작 때 과거 버전이 남긴 오염값을 정리한다.
     * 사용자가 직접 저장한 적도 없고(`userSaved = false`) 실차 OBD 실측으로 확인된 적도 없는(`obdMeasured = false`)
     * 92,810만 -1로 비운다. 진짜 92,810은 위 두 표시 중 하나가 있어 그대로 남는다.
     */
    fun cleanPollutedOnStartup(current: Stored, demo: Boolean): Stored {
        if (demo) return current
        val polluted = !current.userSaved && !current.obdMeasured
        val pollutedBase = polluted && current.base == DEMO_ODOMETER_KM
        val pollutedSynced = polluted && current.synced == DEMO_ODOMETER_KM
        if (!pollutedBase && !pollutedSynced) return current
        return current.copy(
            base = if (pollutedBase) -1 else current.base,
            synced = if (pollutedSynced) -1 else current.synced
        )
    }

    /** 가계부 대시보드가 알려 준 서버 측 총 주행거리. 오염된 92,810은 기준값·반영값에 옮기지 않는다. */
    fun applyServerReported(current: Stored, serverKm: Int?): Stored {
        if (!plausible(serverKm)) return current
        val km = serverKm!!
        if (isPolluted(km, current)) return current
        val base = if (km > current.base) km else current.base
        val synced = if (km > current.synced) km else current.synced
        if (base == current.base && synced == current.synced) return current
        return current.copy(base = base, synced = synced)
    }

    /** 주행 기록 업로드가 성공했을 때 서버에 반영된 총 주행거리(`odometerSynced`). 오염된 데모값은 무시한다. */
    fun applyUploaded(current: Stored, uploadedKm: Int?): Stored {
        if (!plausible(uploadedKm)) return current
        val km = uploadedKm!!
        if (isPolluted(km, current)) return current
        return if (km > current.synced) current.copy(synced = km) else current
    }

    /** 앱을 열었을 때 지난번에 못 올린 총 주행거리가 남아 있는지. 오염된 `synced`는 없는 것으로 본다. */
    fun needsSync(state: Stored): Boolean {
        val base = trustedBase(state) ?: return false
        val synced = if (isPolluted(state.synced, state)) -1 else state.synced
        return synced < 0 || base > synced
    }

    /**
     * 주행 스냅샷에 실을 총 주행거리.
     * - 데모: 시작값·실측값 모두 null — 가짜 92,810km가 스냅샷(대기열·서버)에 실리지 않는다.
     * - 실차: 시작값은 신뢰할 수 있는 저장 기준값(오염값 제외), 실측값은 이번 주행에서 읽은 값.
     */
    fun snapshotOdometer(demo: Boolean, stored: Stored, measuredKm: Int?): SnapshotOdometer {
        if (demo) return SnapshotOdometer(null, null)
        return SnapshotOdometer(
            startKm = trustedBase(stored),
            measuredKm = measuredKm?.takeIf { plausible(it) }
        )
    }

    /**
     * 화면에 보여 줄 총 주행거리.
     * - 데모 세션: 데모 계기판 값([measuredKm])만 보여 주고 저장값으로 대체하지 않는다.
     * - 실차: 이번 연결에서 읽은 실측값 → 신뢰할 수 있는 저장 기준값 → 서버 대시보드 값(오염값 제외) 순.
     */
    fun displayKm(demo: Boolean, measuredKm: Int?, stored: Stored, dashboardKm: Int? = null): Int? {
        if (demo) return measuredKm
        measuredKm?.let { return it }
        trustedBase(stored)?.let { return it }
        if (plausible(dashboardKm) && !isPolluted(dashboardKm!!, stored)) return dashboardKm
        return null
    }
}
