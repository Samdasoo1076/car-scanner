package com.leejimin.carscanner.core

/**
 * Fuel consumption maths.
 *
 * A 2016 Kia Morning 1.0 (Kappa) is usually a MAP (Speed-Density) car, so when the car reports no
 * MAF the intake air mass is modelled from MAP, RPM and intake temperature. MAF is used first when
 * the ECU does provide it.
 */
object FuelMath {

    const val STOICHIOMETRIC_AFR = 14.7      // gasoline, lambda = 1
    const val GASOLINE_GRAMS_PER_LITER = 745.0
    const val BSFC_GRAMS_PER_HP_HOUR = 227.0
    const val DEFAULT_VOLUMETRIC_EFFICIENCY = 0.85
    const val AIR_GAS_CONSTANT = 287.05

    /** Air mass flow (g/s) from MAP/RPM/IAT for a four-stroke engine. */
    fun airMassGramsPerSecond(
        mapKpa: Double,
        rpm: Double,
        intakeTempC: Double,
        displacementCc: Double,
        volumetricEfficiency: Double = DEFAULT_VOLUMETRIC_EFFICIENCY
    ): Double? {
        if (mapKpa <= 0 || rpm <= 0 || displacementCc <= 0) return null
        if (intakeTempC < -60 || intakeTempC > 150) return null
        val pressurePa = mapKpa * 1000.0
        val tempK = intakeTempC + 273.15
        val density = pressurePa / (AIR_GAS_CONSTANT * tempK)          // kg/m3
        val cyclesPerSecond = rpm / 120.0                               // 2 revolutions per cycle
        val displacementM3 = displacementCc / 1_000_000.0
        val kgPerSecond = density * cyclesPerSecond * displacementM3 * volumetricEfficiency
        return kgPerSecond * 1000.0
    }

    /** Fuel volume (L/h) for an air mass flow at stoichiometry. */
    fun litersPerHourFromAir(airGramsPerSecond: Double?): Double? {
        if (airGramsPerSecond == null || airGramsPerSecond <= 0) return null
        val fuelGramsPerSecond = airGramsPerSecond / STOICHIOMETRIC_AFR
        return fuelGramsPerSecond * 3600.0 / GASOLINE_GRAMS_PER_LITER
    }

    fun litersPerHourFromMaf(mafGramsPerSecond: Double?): Double? = litersPerHourFromAir(mafGramsPerSecond)

    fun litersPerHourFromSpeedDensity(
        mapKpa: Double?,
        rpm: Double?,
        intakeTempC: Double?,
        displacementCc: Double,
        volumetricEfficiency: Double = DEFAULT_VOLUMETRIC_EFFICIENCY
    ): Double? {
        if (mapKpa == null || rpm == null || intakeTempC == null) return null
        return litersPerHourFromAir(airMassGramsPerSecond(mapKpa, rpm, intakeTempC, displacementCc, volumetricEfficiency))
    }

    enum class Source(val label: String) { MAF("MAF"), SPEED_DENSITY("MAP"), NONE("없음") }

    data class Rate(val litersPerHour: Double, val source: Source)

    /** Chooses MAF when the car reports it, otherwise Speed-Density. */
    fun fuelRate(
        mafGramsPerSecond: Double?,
        mapKpa: Double?,
        rpm: Double?,
        intakeTempC: Double?,
        displacementCc: Double
    ): Rate? {
        litersPerHourFromMaf(mafGramsPerSecond)?.let { return Rate(it, Source.MAF) }
        litersPerHourFromSpeedDensity(mapKpa, rpm, intakeTempC, displacementCc)?.let {
            return Rate(it, Source.SPEED_DENSITY)
        }
        return null
    }

    /** km/L, null when the car is standing still (division by a zero fuel-per-distance). */
    fun kilometersPerLiter(speedKmh: Double?, litersPerHour: Double?): Double? {
        if (speedKmh == null || litersPerHour == null) return null
        if (speedKmh < 1.0 || litersPerHour <= 0.001) return null
        return speedKmh / litersPerHour
    }

    fun litersPer100Km(speedKmh: Double?, litersPerHour: Double?): Double? {
        if (speedKmh == null || litersPerHour == null) return null
        if (speedKmh < 1.0) return null
        return litersPerHour * 100.0 / speedKmh
    }

    /** Rough crank horsepower from fuel flow (BSFC estimate), null at idle-level flow. */
    fun horsepower(litersPerHour: Double?): Double? {
        if (litersPerHour == null || litersPerHour <= 0.05) return null
        val gramsPerHour = litersPerHour * GASOLINE_GRAMS_PER_LITER
        return gramsPerHour / BSFC_GRAMS_PER_HP_HOUR
    }

    /** Litres consumed at a given instantaneous rate for a time slice. */
    fun litersForSlice(litersPerHour: Double, seconds: Double): Double =
        if (litersPerHour <= 0 || seconds <= 0) 0.0 else litersPerHour * seconds / 3600.0
}
