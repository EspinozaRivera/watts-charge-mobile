package com.wattscharge.app.power

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

/**
 * Lightweight reader that pulls voltage, current, status and temperature directly
 * from Android's sticky ACTION_BATTERY_CHANGED intent and BatteryManager.
 */
class BatteryReader(private val context: Context) {

    private val batteryManager: BatteryManager? =
        context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager

    private val calculator = BatteryPowerCalculator()

    fun resetSession() {
        calculator.reset()
    }

    fun readSnapshot(unitMode: CurrentUnitMode, batteryIntent: Intent? = null): ChargingSnapshot {
        val intent = batteryIntent ?: context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )

        if (intent == null) {
            return ChargingSnapshot(
                isCharging = false,
                watts = 0.0,
                displayWatts = 0,
                voltageVolts = 0.0,
                currentMa = 0.0,
                batteryPercent = 0,
                temperatureC = 0.0,
                chargeSource = ChargeSource.NONE
            )
        }

        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val percent = (level * 100) / scale

        val isBatteryFull = status == BatteryManager.BATTERY_STATUS_FULL
        // Consider the device charging whenever a power source is physically connected,
        // even during initial USB-PD handshake when status briefly reports NOT_CHARGING/UNKNOWN.
        val isCharging = plugged != 0

        val chargeSource = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> ChargeSource.AC
            BatteryManager.BATTERY_PLUGGED_USB -> ChargeSource.USB
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> ChargeSource.WIRELESS
            else -> if (plugged != 0) ChargeSource.AC else ChargeSource.NONE
        }

        val rawCurrent = readCurrentRaw()

        return calculator.calculate(
            isCharging = isCharging,
            isBatteryFull = isBatteryFull,
            rawCurrent = rawCurrent,
            rawVoltageMv = voltageMv,
            batteryPercent = percent,
            temperatureTenthsC = tempTenths,
            chargeSource = chargeSource,
            unitMode = unitMode
        )
    }

    private fun readCurrentRaw(): Int {
        val bm = batteryManager ?: return 0
        val currentNow = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        if (currentNow != 0 && currentNow != Int.MIN_VALUE) {
            return currentNow
        }
        val currentAvg = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
        return if (currentAvg != Int.MIN_VALUE) currentAvg else 0
    }
}
