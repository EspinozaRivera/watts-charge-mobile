package com.wattscharge.app.service

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import com.wattscharge.app.data.ChargingPreferences
import com.wattscharge.app.power.BatteryReader
import com.wattscharge.app.power.ChargingSnapshot
import com.wattscharge.app.ui.IconLayout
import kotlin.math.abs

/**
 * Ultra-low-power foreground service that only runs while the device is charging
 * and pauses its polling loop completely while the screen is turned off.
 */
class ChargingMonitorService : Service() {

    private lateinit var prefs: ChargingPreferences
    private lateinit var batteryReader: BatteryReader
    private lateinit var notificationHelper: ChargingNotificationHelper
    private lateinit var powerManager: PowerManager

    private val handler = Handler(Looper.getMainLooper())
    private var isLoopRunning = false
    private var receiverRegistered = false
    private var graceUntilElapsedRealtime = 0L

    private var lastDisplayWatts = -1
    private var lastPercent = -1
    private var lastNotifiedWatts = -1.0
    private var lastLayout: IconLayout? = null

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!isLoopRunning) return

            if (!prefs.isMonitoringEnabled) {
                stopSelfCleanly()
                return
            }

            val inGracePeriod = SystemClock.elapsedRealtime() < graceUntilElapsedRealtime

            // Pause polling while screen is off to save CPU wakeups (after initial plug-in settle).
            if (!powerManager.isInteractive && !inGracePeriod) {
                isLoopRunning = false
                return
            }

            val snapshot = batteryReader.readSnapshot(prefs.currentUnitMode)
            if (!snapshot.isCharging && !inGracePeriod) {
                prefs.resetSessionPeak()
                stopSelfCleanly()
                return
            }

            updateNotificationIfNeeded(snapshot, force = inGracePeriod)
            val delay = if (inGracePeriod) GRACE_POLL_INTERVAL_MS else prefs.updateIntervalMs
            handler.postDelayed(this, delay)
        }
    }

    private val systemEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_DISCONNECTED -> {
                    graceUntilElapsedRealtime = 0L
                    prefs.resetSessionPeak()
                    stopSelfCleanly()
                }
                Intent.ACTION_SCREEN_OFF -> {
                    if (SystemClock.elapsedRealtime() >= graceUntilElapsedRealtime) {
                        pausePolling()
                    }
                }
                Intent.ACTION_SCREEN_ON -> {
                    val snapshot = batteryReader.readSnapshot(prefs.currentUnitMode)
                    if (!snapshot.isCharging) {
                        stopSelfCleanly()
                    } else {
                        updateNotificationIfNeeded(snapshot, force = true)
                        resumePolling(immediateDelayMs = prefs.updateIntervalMs)
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = ChargingPreferences(this)
        batteryReader = BatteryReader(this)
        notificationHelper = ChargingNotificationHelper(this)
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        registerSystemReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISABLE_FROM_NOTIFICATION) {
            ChargingMonitorController.setMonitoringEnabled(this, false)
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        val fromPowerConnected = intent?.getBooleanExtra(EXTRA_FROM_POWER_CONNECTED, false) == true
        if (fromPowerConnected) {
            // Allow time for Android's sticky ACTION_BATTERY_CHANGED intent and USB-PD
            // negotiation to settle after cable insertion before checking isCharging.
            graceUntilElapsedRealtime = SystemClock.elapsedRealtime() + PLUG_IN_GRACE_PERIOD_MS
        }

        val snapshot = batteryReader.readSnapshot(prefs.currentUnitMode)
        val notification = notificationHelper.buildNotification(
            snapshot,
            prefs.sessionPeakWatts,
            prefs.iconLayout
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                ChargingNotificationHelper.NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(ChargingNotificationHelper.NOTIFICATION_ID, notification)
        }

        val inGracePeriod = SystemClock.elapsedRealtime() < graceUntilElapsedRealtime
        if (!prefs.isMonitoringEnabled || (!snapshot.isCharging && !inGracePeriod)) {
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        updateNotificationIfNeeded(snapshot, force = true)

        if (powerManager.isInteractive || inGracePeriod) {
            val nextDelay = if (inGracePeriod) GRACE_POLL_INTERVAL_MS else prefs.updateIntervalMs
            resumePolling(immediateDelayMs = nextDelay)
        }

        return START_STICKY
    }

    override fun onDestroy() {
        pausePolling()
        unregisterSystemReceiver()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun updateNotificationIfNeeded(snapshot: ChargingSnapshot, force: Boolean) {
        if (snapshot.watts > prefs.sessionPeakWatts) {
            prefs.sessionPeakWatts = snapshot.watts
        }

        val currentLayout = prefs.iconLayout
        val wattsChanged = snapshot.displayWatts != lastDisplayWatts ||
            abs(snapshot.watts - lastNotifiedWatts) >= 0.5
        val percentChanged = snapshot.batteryPercent != lastPercent
        val layoutChanged = currentLayout != lastLayout

        if (force || wattsChanged || percentChanged || layoutChanged) {
            lastDisplayWatts = snapshot.displayWatts
            lastPercent = snapshot.batteryPercent
            lastNotifiedWatts = snapshot.watts
            lastLayout = currentLayout
            notificationHelper.showNotification(snapshot, prefs.sessionPeakWatts, currentLayout)
        }
    }

    private fun resumePolling(immediateDelayMs: Long = prefs.updateIntervalMs) {
        isLoopRunning = true
        handler.removeCallbacks(pollRunnable)
        handler.postDelayed(pollRunnable, immediateDelayMs)
    }

    private fun pausePolling() {
        isLoopRunning = false
        handler.removeCallbacks(pollRunnable)
    }

    private fun stopSelfCleanly() {
        pausePolling()
        stopForeground(STOP_FOREGROUND_REMOVE)
        notificationHelper.cancelNotification()
        if (prefs.isMonitoringEnabled) {
            ChargingTriggerJobService.schedule(this)
        }
        stopSelf()
    }

    private fun registerSystemReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        registerReceiver(systemEventReceiver, filter)
        receiverRegistered = true
    }

    private fun unregisterSystemReceiver() {
        if (!receiverRegistered) return
        try {
            unregisterReceiver(systemEventReceiver)
        } catch (_: IllegalArgumentException) {
            // Already unregistered
        }
        receiverRegistered = false
    }

    companion object {
        const val ACTION_START_MONITORING = "com.wattscharge.app.action.START_MONITORING"
        const val ACTION_DISABLE_FROM_NOTIFICATION = "com.wattscharge.app.action.DISABLE_FROM_NOTIFICATION"
        const val EXTRA_FROM_POWER_CONNECTED = "extra_from_power_connected"

        private const val PLUG_IN_GRACE_PERIOD_MS = 6_000L
        private const val GRACE_POLL_INTERVAL_MS = 1_000L
    }
}
