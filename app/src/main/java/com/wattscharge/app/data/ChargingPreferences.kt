package com.wattscharge.app.data

import android.content.Context
import android.content.SharedPreferences
import com.wattscharge.app.power.CurrentUnitMode
import com.wattscharge.app.ui.IconLayout

class ChargingPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var isMonitoringEnabled: Boolean
        get() = prefs.getBoolean(KEY_MONITORING_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_MONITORING_ENABLED, value).apply()

    var updateIntervalMs: Long
        get() = prefs.getLong(KEY_UPDATE_INTERVAL_MS, DEFAULT_INTERVAL_MS)
        set(value) = prefs.edit().putLong(KEY_UPDATE_INTERVAL_MS, value.coerceIn(MIN_INTERVAL_MS, MAX_INTERVAL_MS)).apply()

    var currentUnitMode: CurrentUnitMode
        get() {
            val saved = prefs.getString(KEY_CURRENT_UNIT_MODE, CurrentUnitMode.AUTO.name)
            return CurrentUnitMode.entries.firstOrNull { it.name == saved } ?: CurrentUnitMode.AUTO
        }
        set(value) = prefs.edit().putString(KEY_CURRENT_UNIT_MODE, value.name).apply()

    var iconLayout: IconLayout
        get() {
            val saved = prefs.getString(KEY_ICON_LAYOUT, IconLayout.UNIT_BOTTOM.name)
            return IconLayout.entries.firstOrNull { it.name == saved } ?: IconLayout.UNIT_BOTTOM
        }
        set(value) = prefs.edit().putString(KEY_ICON_LAYOUT, value.name).apply()

    var sessionPeakWatts: Double
        get() = java.lang.Double.longBitsToDouble(prefs.getLong(KEY_SESSION_PEAK_WATTS, 0L))
        set(value) = prefs.edit().putLong(KEY_SESSION_PEAK_WATTS, java.lang.Double.doubleToRawLongBits(value)).apply()

    fun resetSessionPeak() {
        sessionPeakWatts = 0.0
    }

    companion object {
        private const val PREFS_NAME = "watts_charge_prefs"
        private const val KEY_MONITORING_ENABLED = "monitoring_enabled"
        private const val KEY_UPDATE_INTERVAL_MS = "update_interval_ms"
        private const val KEY_CURRENT_UNIT_MODE = "current_unit_mode"
        private const val KEY_ICON_LAYOUT = "icon_layout"
        private const val KEY_SESSION_PEAK_WATTS = "session_peak_watts"

        const val INTERVAL_FAST_MS = 3_000L
        const val DEFAULT_INTERVAL_MS = 5_000L
        const val INTERVAL_ECO_MS = 10_000L
        private const val MIN_INTERVAL_MS = 2_000L
        private const val MAX_INTERVAL_MS = 30_000L
    }
}
