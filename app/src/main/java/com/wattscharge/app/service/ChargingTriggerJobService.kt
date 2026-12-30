package com.wattscharge.app.service

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.wattscharge.app.data.ChargingPreferences

/**
 * Zero-battery OS-native trigger using Android's JobScheduler with setRequiresCharging(true).
 * Acts as a reliable companion to PowerConnectionReceiver across OEMs (Samsung, Xiaomi, Pixel)
 * where implicit broadcasts or background starts can be delayed.
 */
class ChargingTriggerJobService : JobService() {

    override fun onStartJob(params: JobParameters?): Boolean {
        val prefs = ChargingPreferences(this)
        if (prefs.isMonitoringEnabled) {
            ChargingMonitorController.startServiceSafely(this, fromPowerConnected = true)
        }
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        // Re-arm when charging stops so it triggers again on the next plug-in.
        val prefs = ChargingPreferences(this)
        if (prefs.isMonitoringEnabled) {
            schedule(this)
        }
        return false
    }

    companion object {
        private const val JOB_ID = 4201

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
                ?: return
            val component = ComponentName(context, ChargingTriggerJobService::class.java)
            val jobInfo = JobInfo.Builder(JOB_ID, component)
                .setRequiresCharging(true)
                .setPersisted(true)
                .build()
            scheduler.schedule(jobInfo)
        }

        fun cancel(context: Context) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
                ?: return
            scheduler.cancel(JOB_ID)
        }
    }
}
