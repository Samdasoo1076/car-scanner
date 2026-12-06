package com.leejimin.carscanner.core

/** Trip statistics accumulated from the polled samples. */
class TripComputer {

    var startedAtMs: Long = System.currentTimeMillis()
        private set
    var endedAtMs: Long = startedAtMs
        private set

    var distanceKm: Double = 0.0
        private set
    var fuelLiters: Double = 0.0
        private set
    var maxSpeedKmh: Double = 0.0
        private set
    var maxRpm: Double = 0.0
        private set
    var speedSum: Double = 0.0
        private set
    var sampleCount: Int = 0
        private set

    @Synchronized
    fun reset(nowMs: Long = System.currentTimeMillis()) {
        startedAtMs = nowMs
        endedAtMs = nowMs
        distanceKm = 0.0
        fuelLiters = 0.0
        maxSpeedKmh = 0.0
        maxRpm = 0.0
        speedSum = 0.0
        sampleCount = 0
    }

    @Synchronized
    fun onSample(speedKmh: Double?, rpm: Double?, litersPerHour: Double?, dtSeconds: Double, nowMs: Long = System.currentTimeMillis()) {
        endedAtMs = nowMs
        val dt = dtSeconds.coerceIn(0.0, 10.0)
        if (sampleCount > 0 && speedKmh != null) {
            distanceKm += speedKmh * dt / 3600.0
            speedSum += speedKmh * dt
        }
        if (litersPerHour != null) fuelLiters += FuelMath.litersForSlice(litersPerHour, dt)
        if (speedKmh != null && speedKmh > maxSpeedKmh) maxSpeedKmh = speedKmh
        if (rpm != null && rpm > maxRpm) maxRpm = rpm
        sampleCount++
    }

    val elapsedSeconds: Double
        @Synchronized get() = ((endedAtMs - startedAtMs) / 1000.0).coerceAtLeast(0.0)

    val averageSpeedKmh: Double?
        @Synchronized get() {
            val seconds = elapsedSeconds
            if (seconds < 1.0) return null
            return distanceKm / (seconds / 3600.0)
        }

    val averageKilometersPerLiter: Double?
        @Synchronized get() {
            if (distanceKm < 0.01 || fuelLiters <= 0.0) return null
            return distanceKm / fuelLiters
        }
}
