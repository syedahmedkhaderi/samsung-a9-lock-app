package com.screenguardian

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.screenguardian.service.ScreenTimeService
import com.screenguardian.worker.DailyResetWorker

/**
 * Application entry point. Creates notification channels, starts the persistent
 * tracking infrastructure, and schedules the daily midnight reset.
 */
class ScreenGuardianApp : Application() {

    override fun onCreate() {
        super.onCreate()

        createNotificationChannels()

        // Schedule midnight reset
        DailyResetWorker.scheduleDailyReset(this)
    }

    private fun createNotificationChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Tracking channel — low importance, no sound, persistent
        val trackingChannel = NotificationChannel(
            ScreenTimeService.CHANNEL_ID_TRACKING,
            getString(R.string.notification_channel_tracking),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Ongoing screen time tracking"
            setShowBadge(false)
        }

        // Lockdown channel — high importance for lockdown alerts
        val lockdownChannel = NotificationChannel(
            ScreenTimeService.CHANNEL_ID_LOCKDOWN,
            getString(R.string.notification_channel_lockdown),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Lockdown alerts"
        }

        nm.createNotificationChannel(trackingChannel)
        nm.createNotificationChannel(lockdownChannel)
    }
}
