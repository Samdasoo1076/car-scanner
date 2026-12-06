package com.leejimin.carscanner.core

/**
 * Stopwatch for 0-60 / 0-100 km/h and 0-200 / 0-400 m runs.
 *
 * Arming waits for the car to move; the launch is detected at 1 km/h so a traffic-light start is
 * timed from the wheels actually turning, and thresholds are interpolated between samples.
 */
class AccelerationTimer {

    enum class Test(val label: String, val targetSpeedKmh: Double?, val targetDistanceM: Double?) {
        ZERO_60("0-60 km/h", 60.0, null),
        ZERO_100("0-100 km/h", 100.0, null),
        METERS_200("0-200 m", null, 200.0),
        METERS_400("0-400 m", null, 400.0)
    }

    enum class State { IDLE, ARMED, RUNNING, DONE }

    data class Progress(
        val state: State,
        val elapsedSeconds: Double,
        val speedKmh: Double,
        val distanceMeters: Double,
        val results: Map<Test, Double>
    )

    private var state = State.IDLE
    private var startMs = 0L
    private var lastMs = 0L
    private var previousSpeed = 0.0
    private var distance = 0.0
    private var lastSpeed = 0.0
    private val results = LinkedHashMap<Test, Double>()

    val currentState: State get() = state

    fun arm(nowMs: Long) {
        state = State.ARMED
        startMs = 0L
        lastMs = nowMs
        previousSpeed = 0.0
        distance = 0.0
        results.clear()
    }

    fun cancel() {
        state = State.IDLE
        results.clear()
        distance = 0.0
    }

    fun resultFor(test: Test): Double? = results[test]

    fun progress(): Progress = Progress(
        state,
        if (state == State.RUNNING || state == State.DONE) elapsedSeconds() else 0.0,
        lastSpeed,
        distance,
        LinkedHashMap(results)
    )

    private fun elapsedSeconds(): Double = if (startMs == 0L) 0.0 else (lastMs - startMs) / 1000.0

    @Synchronized
    fun update(speedKmh: Double, nowMs: Long): Progress {
        lastSpeed = speedKmh
        when (state) {
            State.IDLE, State.DONE -> Unit
            State.ARMED -> {
                if (speedKmh >= 1.0) {
                    state = State.RUNNING
                    startMs = nowMs
                    lastMs = nowMs
                    previousSpeed = speedKmh
                    distance = 0.0
                } else {
                    lastMs = nowMs
                }
            }
            State.RUNNING -> {
                val dt = ((nowMs - lastMs) / 1000.0).coerceIn(0.0, 5.0)
                distance += speedKmh / 3.6 * dt
                for (test in Test.values()) {
                    if (test in results) continue
                    val speedTarget = test.targetSpeedKmh
                    if (speedTarget != null && speedKmh >= speedTarget && previousSpeed < speedTarget) {
                        val span = speedKmh - previousSpeed
                        val fraction = if (span <= 0.0001) 1.0 else (speedTarget - previousSpeed) / span
                        results[test] = (lastMs - startMs) / 1000.0 + dt * fraction.coerceIn(0.0, 1.0)
                    }
                    val distanceTarget = test.targetDistanceM
                    if (distanceTarget != null && distance >= distanceTarget) {
                        results[test] = (nowMs - startMs) / 1000.0
                    }
                }
                lastMs = nowMs
                previousSpeed = speedKmh
                if (results.size == Test.values().size) state = State.DONE
            }
        }
        return progress()
    }
}
