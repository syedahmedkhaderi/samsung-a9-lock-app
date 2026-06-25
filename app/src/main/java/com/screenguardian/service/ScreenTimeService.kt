package com.screenguardian.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.screenguardian.Constants
import com.screenguardian.LockdownActivity
import com.screenguardian.R
import com.screenguardian.manager.LockdownManager
import com.screenguardian.manager.ScreenTimeManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Persistent foreground service that polls [UsageStatsManager] every 30 seconds
 * to track cumulative daily screen time.
 *
 * When the configured limit is reached, it triggers [LockdownManager.enterLockdown].
 *
 * Design notes:
 * - START_STICKY so the system restarts it if killed
 * - Partial wake lock so the CPU stays alive during screen-off
 * - onDestroy restarts itself (defense in depth)
 * - BootReceiver restarts it after device reboot
 */
class ScreenTimeService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private lateinit var screenTimeManager: ScreenTimeManager
    private lateinit var wakeLock: PowerManager.WakeLock
    private var trackingJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        screenTimeManager = ScreenTimeManager(this)

        // Acquire partial wake lock — CPU stays awake even if screen sleeps
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            WAKE_LOCK_TAG
        )
        wakeLock.setReferenceCounted(false)
        // Acquire with a timeout; we re-acquire periodically in the tracking loop
        safeAcquireWakeLock()

        startForegroundCompat(NOTIFICATION_ID, buildNotification(0L))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startTracking()
        return START_STICKY // system restarts this service if killed
    }

    private fun startTracking() {
        if (trackingJob?.isActive == true) {
            Log.d(TAG, "Tracking already running, skipping duplicate start")
            return
        }

        // Main tracking loop — polls usage stats and triggers lockdown
        trackingJob = serviceScope.launch {
            while (isActive) {
                try {
                    // Re-acquire wake lock if it has expired
                    if (!wakeLock.isHeld) {
                        safeAcquireWakeLock()
                    }

                    // Handle stale day
                    if (Constants.isStaleDay(this@ScreenTimeService)) {
                        Log.d(TAG, "New day detected, resetting counter")
                        screenTimeManager.resetDailyCounter()
                    }

                    val limit = Constants.getTimeLimitSeconds(this@ScreenTimeService)
                    val todayUsageSeconds = screenTimeManager.getTodayUsageSeconds()
                    Log.d(TAG, "Today usage: ${todayUsageSeconds}s / limit: ${limit}s")

                    updateNotification(todayUsageSeconds, limit)

                    val broadcastIntent = Intent(Constants.ACTION_TIME_UPDATE).apply {
                        putExtra(Constants.EXTRA_ELAPSED_SECONDS, todayUsageSeconds)
                        putExtra(Constants.EXTRA_LIMIT_SECONDS, limit)
                        setPackage(packageName)
                    }
                    sendBroadcast(broadcastIntent)

                    val prefs = getSharedPreferences(Constants.PREF_NAME, Context.MODE_PRIVATE)
                    val graceUntil = prefs.getLong(Constants.KEY_GRACE_UNTIL, 0L)
                    val inGracePeriod = System.currentTimeMillis() < graceUntil

                    val lockdownManager = LockdownManager(this@ScreenTimeService)

                    // ── Trigger lockdown when limit reached ──
                    if (todayUsageSeconds >= limit && !inGracePeriod) {
                        if (!lockdownManager.isLockdownActive()) {
                            Log.w(TAG, "LIMIT REACHED — entering lockdown")
                            withContext(Dispatchers.Main) {
                                lockdownManager.enterLockdown()
                            }
                        }
                    }

                    // ── Guard mode: when lockdown is active, continuously verify
                    //    the lockdown activity is in the foreground. If the user
                    //    somehow escaped to another app, immediately re-launch.
                    if (lockdownManager.isLockdownActive()) {
                        withContext(Dispatchers.Main) {
                            LockdownOverlayService.start(this@ScreenTimeService)
                            reassertLockdown()
                        }
                    }

                    // Poll faster during lockdown for tighter containment
                    val interval = if (lockdownManager.isLockdownActive()) 1000L else POLL_INTERVAL_MS
                    delay(interval)

                } catch (e: Exception) {
                    Log.e(TAG, "Tracking error: ${e.message}")
                    delay(ERROR_BACKOFF_MS)
                }
            }
        }
    }

    /**
     * Checks if our LockdownActivity is the foreground app. If not, immediately
     * re-launches it. This runs on the main thread during the polling loop
     * when lockdown is active.
     */
    private fun reassertLockdown() {
        try {
            // Check if LockdownActivity is in the foreground by checking the
            // usage stats for the current foreground app
            val usageStats = getSystemService(Context.USAGE_STATS_SERVICE) as android.app.usage.UsageStatsManager
            val now = System.currentTimeMillis()
            val stats = usageStats.queryUsageStats(android.app.usage.UsageStatsManager.INTERVAL_BEST, now - 5000, now)
            val foregroundPackage = stats?.maxByOrNull { it.lastTimeUsed }?.packageName

            if (foregroundPackage != null && foregroundPackage != packageName) {
                Log.w(TAG, "REASSERT: Foreground is $foregroundPackage — re-launching lockdown")
                val intent = Intent(this, LockdownActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                }
                startActivity(intent)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Reassert check failed: ${e.message}")
        }
    }

    // ─────────────────────────────────────────────────────────────────────
    //  Notification
    // ─────────────────────────────────────────────────────────────────────

    private fun buildNotification(elapsedSeconds: Long, limit: Long = Constants.DEFAULT_TIME_LIMIT_SECONDS): Notification {
        val hours = elapsedSeconds / 3600
        val minutes = (elapsedSeconds % 3600) / 60
        val remaining = (limit - elapsedSeconds).coerceAtLeast(0)
        val remHours = remaining / 3600
        val remMinutes = (remaining % 3600) / 60

        val contentText = if (remaining == 0L) {
            getString(R.string.tracking_notification_text_locked)
        } else {
            "Used: ${hours}h ${minutes}m | Remaining: ${remHours}h ${remMinutes}m"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID_TRACKING)
            .setContentTitle(getString(R.string.tracking_notification_title))
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_timer)
            .setOngoing(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun updateNotification(elapsedSeconds: Long, limit: Long) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(elapsedSeconds, limit))
    }

    private fun startForegroundCompat(id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // API 34+ requires explicit foreground service type
            startForeground(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(id, notification)
        }
    }

    // ─────────────────────────────────────────────────────────────────────
    //  Wake lock
    // ─────────────────────────────────────────────────────────────────────

    private fun safeAcquireWakeLock() {
        try {
            if (!wakeLock.isHeld) {
                wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Wake lock acquire failed: ${e.message}")
        }
    }

    // ─────────────────────────────────────────────────────────────────────
    //  Lifecycle
    // ─────────────────────────────────────────────────────────────────────

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
        if (this::wakeLock.isInitialized && wakeLock.isHeld) {
            wakeLock.release()
        }

        // Restart self — defense in depth against being killed.
        // On Android 12+, starting a FGS from background is restricted, but this
        // path is primarily hit when the system kills the service (not the user),
        // which allows a brief exemption window. We wrap in try-catch regardless.
        val restartIntent = Intent(this, ScreenTimeService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(restartIntent)
            } else {
                startService(restartIntent)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to restart service in onDestroy: ${e.message}")
            // Fall back: START_STICKY will cause the system to recreate the service
        }
    }

    override fun onBind(intent: Intent): IBinder? = null

    companion object {
        fun start(context: Context) {
            val serviceIntent = Intent(context, ScreenTimeService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent)
            } else {
                context.startService(serviceIntent)
            }
        }

        private const val TAG = "ScreenTimeService"
        const val NOTIFICATION_ID = 1001
        const val CHANNEL_ID_TRACKING = "screen_guardian_tracking"
        const val CHANNEL_ID_LOCKDOWN = "screen_guardian_lockdown"

        private const val POLL_INTERVAL_MS = 30_000L // 30 seconds
        private const val ERROR_BACKOFF_MS = 5_000L
        private const val WAKE_LOCK_TAG = "ScreenGuardian::TrackingLock"
        private const val WAKE_LOCK_TIMEOUT_MS = 12 * 60 * 60 * 1000L // 12 hours
    }
}
