package com.wattscharge.app.service

import android.app.ForegroundServiceStartNotAllowedException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.wattscharge.app.data.ChargingPreferences
import com.wattscharge.app.power.BatteryReader
import com.wattscharge.app.receiver.PowerConnectionReceiver

object ChargingMonitorController {

    fun setMonitoringEnabled(context: Context, enabled: Boolean) {
        val appContext = context.applicationContext
        val prefs = ChargingPreferences(appContext)
        prefs.isMonitoringEnabled = enabled

        // Enable or completely disable the manifest receiver and charging job
        // so Android never wakes the app when disabled.
        setReceiverEnabled(appContext, enabled)

        if (enabled) {
            ChargingTriggerJobService.schedule(appContext)
            val reader = BatteryReader(appContext)
            val snapshot = reader.readSnapshot(prefs.currentUnitMode)
            if (snapshot.isCharging) {
                startServiceSafely(appContext, fromPowerConnected = false)
            }
        } else {
            ChargingTriggerJobService.cancel(appContext)
            prefs.resetSessionPeak()
            stopServiceAndClear(appContext)
        }

        requestTileRefresh(appContext)
    }

    fun startServiceSafely(context: Context, fromPowerConnected: Boolean = false) {
        val appContext = context.applicationContext
        val prefs = ChargingPreferences(appContext)
        if (!prefs.isMonitoringEnabled) return

        val serviceIntent = Intent(appContext, ChargingMonitorService::class.java).apply {
            action = ChargingMonitorService.ACTION_START_MONITORING
            putExtra(ChargingMonitorService.EXTRA_FROM_POWER_CONNECTED, fromPowerConnected)
        }

        try {
            ContextCompat.startForegroundService(appContext, serviceIntent)
        } catch (e: Exception) {
            // On Android 12+, background FGS start can be restricted if battery optimization is active.
            // Fall back to posting a status bar notification so the user still sees watts.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            ) {
                val snapshot = BatteryReader(appContext).readSnapshot(prefs.currentUnitMode)
                if (snapshot.isCharging || fromPowerConnected) {
                    ChargingNotificationHelper(appContext)
                        .showNotification(snapshot, prefs.sessionPeakWatts, prefs.iconLayout)
                }
            }
        }
    }

    fun ensureArmedIfEnabled(context: Context) {
        val appContext = context.applicationContext
        if (!ChargingPreferences(appContext).isMonitoringEnabled) return
        setReceiverEnabled(appContext, true)
        ChargingTriggerJobService.schedule(appContext)
    }

    fun refreshNotificationIfCharging(context: Context) {
        val appContext = context.applicationContext
        val prefs = ChargingPreferences(appContext)
        if (!prefs.isMonitoringEnabled) return
        val snapshot = BatteryReader(appContext).readSnapshot(prefs.currentUnitMode)
        if (snapshot.isCharging) {
            startServiceSafely(appContext, fromPowerConnected = false)
        }
    }

    fun stopServiceAndClear(context: Context) {
        val appContext = context.applicationContext
        appContext.stopService(Intent(appContext, ChargingMonitorService::class.java))
        ChargingNotificationHelper(appContext).cancelNotification()
        if (ChargingPreferences(appContext).isMonitoringEnabled) {
            ChargingTriggerJobService.schedule(appContext)
        }
    }

    private fun setReceiverEnabled(context: Context, enabled: Boolean) {
        val component = ComponentName(context, PowerConnectionReceiver::class.java)
        val newState = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        context.packageManager.setComponentEnabledSetting(
            component,
            newState,
            PackageManager.DONT_KILL_APP
        )
    }

    private fun requestTileRefresh(context: Context) {
        try {
            TileService.requestListeningState(
                context,
                ComponentName(context, WattsTileService::class.java)
            )
        } catch (_: Exception) {
            // Safe to ignore if Quick Settings tile is not added.
        }
    }
}
