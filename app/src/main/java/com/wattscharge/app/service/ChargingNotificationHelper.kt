package com.wattscharge.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.wattscharge.app.R
import com.wattscharge.app.power.ChargeSource
import com.wattscharge.app.power.ChargingSnapshot
import com.wattscharge.app.ui.IconLayout
import com.wattscharge.app.ui.MainActivity
import com.wattscharge.app.ui.WattsIconGenerator
import java.util.Locale
import kotlin.math.roundToInt

class ChargingNotificationHelper(private val context: Context) {

    private val notificationManager: NotificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private val iconGenerator = WattsIconGenerator()

    fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notification_channel_description)
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        notificationManager.createNotificationChannel(channel)
    }

    fun buildNotification(
        snapshot: ChargingSnapshot,
        peakWatts: Double,
        iconLayout: IconLayout
    ): Notification {
        ensureChannel()

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disableIntent = Intent(context, ChargingMonitorService::class.java).apply {
            action = ChargingMonitorService.ACTION_DISABLE_FROM_NOTIFICATION
        }
        val disablePendingIntent = PendingIntent.getService(
            context,
            1,
            disableIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val sourceLabel = when (snapshot.chargeSource) {
            ChargeSource.AC -> context.getString(R.string.source_ac)
            ChargeSource.USB -> context.getString(R.string.source_usb)
            ChargeSource.WIRELESS -> context.getString(R.string.source_wireless)
            ChargeSource.NONE -> ""
        }

        val title = context.getString(
            R.string.notification_title_format,
            snapshot.displayWatts,
            sourceLabel
        ).trim()

        val details = String.format(
            Locale.getDefault(),
            "%d%% • %.2f V • %d mA • %.1f °C",
            snapshot.batteryPercent,
            snapshot.voltageVolts,
            snapshot.currentMa.roundToInt(),
            snapshot.temperatureC
        )

        val subText = if (peakWatts >= 1.0) {
            context.getString(R.string.notification_peak_format, peakWatts)
        } else {
            null
        }

        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(iconGenerator.getIconForWatts(snapshot.displayWatts, iconLayout))
            .setContentTitle(title)
            .setContentText(details)
            .setContentIntent(openAppPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(
                Notification.Action.Builder(
                    null,
                    context.getString(R.string.action_disable),
                    disablePendingIntent
                ).build()
            )

        if (subText != null) {
            builder.setSubText(subText)
        }

        return builder.build()
    }

    fun showNotification(
        snapshot: ChargingSnapshot,
        peakWatts: Double,
        iconLayout: IconLayout
    ) {
        notificationManager.notify(NOTIFICATION_ID, buildNotification(snapshot, peakWatts, iconLayout))
    }

    fun cancelNotification() {
        notificationManager.cancel(NOTIFICATION_ID)
    }

    companion object {
        const val CHANNEL_ID = "watts_charge_live_indicator"
        const val NOTIFICATION_ID = 1001
    }
}
