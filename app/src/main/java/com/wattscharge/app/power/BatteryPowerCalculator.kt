package com.wattscharge.app.power

import kotlin.math.abs
import kotlin.math.roundToInt

enum class CurrentUnitMode {
    AUTO,
    MICRO_AMPS,
    MILLI_AMPS
}

enum class ChargeSource {
    AC,
    USB,
    WIRELESS,
    NONE
}

data class ChargingSnapshot(
    val isCharging: Boolean,
    val watts: Double,
    val displayWatts: Int,
    val voltageVolts: Double,
    val currentMa: Double,
    val batteryPercent: Int,
    val temperatureC: Double,
    val chargeSource: ChargeSource
)

/**
 * Pure power calculation and smoothing logic for battery charging telemetry.
 * Handles Android OEM differences in current units (µA vs mA) and sign conventions.
 */
class BatteryPowerCalculator(
    private val smoothingWindow: Int = 3
) {
    private val recentWatts = ArrayDeque<Double>(smoothingWindow)
    private var detectedMicroAmpsInSession = false

    fun reset() {
        recentWatts.clear()
        detectedMicroAmpsInSession = false
    }

    fun calculate(
        isCharging: Boolean,
        isBatteryFull: Boolean,
        rawCurrent: Int,
        rawVoltageMv: Int,
        batteryPercent: Int,
        temperatureTenthsC: Int,
        chargeSource: ChargeSource,
        unitMode: CurrentUnitMode = CurrentUnitMode.AUTO
    ): ChargingSnapshot {
        val voltageVolts = normalizeVoltageVolts(rawVoltageMv)
        val temperatureC = temperatureTenthsC / 10.0

        if (!isCharging || chargeSource == ChargeSource.NONE) {
            reset()
            return ChargingSnapshot(
                isCharging = false,
                watts = 0.0,
                displayWatts = 0,
                voltageVolts = voltageVolts,
                currentMa = 0.0,
                batteryPercent = batteryPercent.coerceIn(0, 100),
                temperatureC = temperatureC,
                chargeSource = ChargeSource.NONE
            )
        }

        val currentMa = normalizeCurrentMa(
            rawCurrent = rawCurrent,
            isBatteryFull = isBatteryFull,
            unitMode = unitMode
        )

        val instantWatts = (voltageVolts * currentMa) / 1000.0
        val smoothedWatts = addAndAverage(instantWatts)

        return ChargingSnapshot(
            isCharging = true,
            watts = smoothedWatts,
            displayWatts = smoothedWatts.roundToInt().coerceAtLeast(0),
            voltageVolts = voltageVolts,
            currentMa = currentMa,
            batteryPercent = batteryPercent.coerceIn(0, 100),
            temperatureC = temperatureC,
            chargeSource = chargeSource
        )
    }

    internal fun normalizeVoltageVolts(rawVoltageMv: Int): Double {
        if (rawVoltageMv <= 0) return 0.0
        // Some rare kernels report volts directly (e.g. 4) instead of millivolts (e.g. 4200).
        return if (rawVoltageMv <= 20) rawVoltageMv.toDouble() else rawVoltageMv / 1000.0
    }

    internal fun normalizeCurrentMa(
        rawCurrent: Int,
        isBatteryFull: Boolean,
        unitMode: CurrentUnitMode
    ): Double {
        if (rawCurrent == Int.MIN_VALUE || rawCurrent == 0) return 0.0
        val magnitude = abs(rawCurrent.toDouble())

        return when (unitMode) {
            CurrentUnitMode.MICRO_AMPS -> magnitude / 1000.0
            CurrentUnitMode.MILLI_AMPS -> magnitude
            CurrentUnitMode.AUTO -> {
                if (magnitude >= MICRO_AMP_THRESHOLD) {
                    detectedMicroAmpsInSession = true
                    magnitude / 1000.0
                } else if (detectedMicroAmpsInSession || isBatteryFull) {
                    magnitude / 1000.0
                } else {
                    magnitude
                }
            }
        }
    }

    private fun addAndAverage(watts: Double): Double {
        if (recentWatts.size >= smoothingWindow) {
            recentWatts.removeFirst()
        }
        recentWatts.addLast(watts)
        return recentWatts.average()
    }

    companion object {
        // Values >= 15,000 are microamperes (15 mA+). Modern Android devices report in µA.
        private const val MICRO_AMP_THRESHOLD = 15_000.0
    }
}
