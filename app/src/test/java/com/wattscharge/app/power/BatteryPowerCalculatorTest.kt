package com.wattscharge.app.power

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryPowerCalculatorTest {

    @Test
    fun `calculates watts accurately from standard microamps and millivolts`() {
        val calculator = BatteryPowerCalculator(smoothingWindow = 1)
        // 4.2V * 4500mA (4,500,000 µA) = 18.9 W -> rounds to 19 w
        val snapshot = calculator.calculate(
            isCharging = true,
            isBatteryFull = false,
            rawCurrent = 4_500_000,
            rawVoltageMv = 4200,
            batteryPercent = 52,
            temperatureTenthsC = 345,
            chargeSource = ChargeSource.AC,
            unitMode = CurrentUnitMode.AUTO
        )

        assertTrue(snapshot.isCharging)
        assertEquals(18.9, snapshot.watts, 0.01)
        assertEquals(19, snapshot.displayWatts)
        assertEquals(4.2, snapshot.voltageVolts, 0.001)
        assertEquals(4500.0, snapshot.currentMa, 0.1)
        assertEquals(34.5, snapshot.temperatureC, 0.01)
    }

    @Test
    fun `handles inverted negative sign from some OEM kernels while charging`() {
        val calculator = BatteryPowerCalculator(smoothingWindow = 1)
        // Some OEMs report negative current during charging (-3,000,000 µA)
        val snapshot = calculator.calculate(
            isCharging = true,
            isBatteryFull = false,
            rawCurrent = -3_000_000,
            rawVoltageMv = 4000,
            batteryPercent = 40,
            temperatureTenthsC = 310,
            chargeSource = ChargeSource.AC,
            unitMode = CurrentUnitMode.AUTO
        )

        assertEquals(12.0, snapshot.watts, 0.01)
        assertEquals(12, snapshot.displayWatts)
    }

    @Test
    fun `handles OEM kernels reporting current in milliamps`() {
        val calculator = BatteryPowerCalculator(smoothingWindow = 1)
        // 2500 mA * 4.0 V = 10.0 W
        val snapshot = calculator.calculate(
            isCharging = true,
            isBatteryFull = false,
            rawCurrent = 2500,
            rawVoltageMv = 4000,
            batteryPercent = 60,
            temperatureTenthsC = 300,
            chargeSource = ChargeSource.USB,
            unitMode = CurrentUnitMode.AUTO
        )

        assertEquals(10.0, snapshot.watts, 0.01)
        assertEquals(10, snapshot.displayWatts)
    }

    @Test
    fun `returns zero watts when disconnected`() {
        val calculator = BatteryPowerCalculator(smoothingWindow = 3)
        val snapshot = calculator.calculate(
            isCharging = false,
            isBatteryFull = false,
            rawCurrent = -500_000,
            rawVoltageMv = 3900,
            batteryPercent = 80,
            temperatureTenthsC = 290,
            chargeSource = ChargeSource.NONE
        )

        assertFalse(snapshot.isCharging)
        assertEquals(0.0, snapshot.watts, 0.001)
        assertEquals(0, snapshot.displayWatts)
    }

    @Test
    fun `smooths noisy readings across window`() {
        val calculator = BatteryPowerCalculator(smoothingWindow = 3)
        // 4V * 2A = 8W, then 4V * 4A = 16W, then 4V * 3A = 12W -> avg = 12W
        calculator.calculate(true, false, 2_000_000, 4000, 50, 300, ChargeSource.AC)
        calculator.calculate(true, false, 4_000_000, 4000, 50, 300, ChargeSource.AC)
        val third = calculator.calculate(true, false, 3_000_000, 4000, 50, 300, ChargeSource.AC)

        assertEquals(12.0, third.watts, 0.01)
        assertEquals(12, third.displayWatts)
    }

    @Test
    fun `handles integer min value sentinel safely`() {
        val calculator = BatteryPowerCalculator(smoothingWindow = 1)
        val snapshot = calculator.calculate(
            isCharging = true,
            isBatteryFull = false,
            rawCurrent = Int.MIN_VALUE,
            rawVoltageMv = 4100,
            batteryPercent = 50,
            temperatureTenthsC = 300,
            chargeSource = ChargeSource.AC
        )

        assertEquals(0.0, snapshot.watts, 0.001)
        assertEquals(0, snapshot.displayWatts)
    }
}
