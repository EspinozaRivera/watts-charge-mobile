package com.wattscharge.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.wattscharge.app.data.ChargingPreferences
import com.wattscharge.app.power.BatteryReader
import com.wattscharge.app.service.ChargingMonitorController
import com.wattscharge.app.service.ChargingTriggerJobService

/**
 * Triggered by Android only when the charger is connected/disconnected (or on boot).
 * Disabled via PackageManager whenever the user turns monitoring off in the app.
 */
class PowerConnectionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val prefs = ChargingPreferences(context)
        if (!prefs.isMonitoringEnabled) return

        when (intent.action) {
            Intent.ACTION_POWER_CONNECTED -> {
                prefs.resetSessionPeak()
                ChargingMonitorController.startServiceSafely(context, fromPowerConnected = true)
            }
            Intent.ACTION_POWER_DISCONNECTED -> {
                prefs.resetSessionPeak()
                ChargingMonitorController.stopServiceAndClear(context)
            }
            Intent.ACTION_BOOT_COMPLETED -> {
                ChargingTriggerJobService.schedule(context)
                val snapshot = BatteryReader(context).readSnapshot(prefs.currentUnitMode)
                if (snapshot.isCharging) {
                    ChargingMonitorController.startServiceSafely(context, fromPowerConnected = true)
                }
            }
        }
    }
}
