package com.screenguardian.worker

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.screenguardian.Constants
import com.screenguardian.manager.LockdownManager
import com.screenguardian.manager.ScreenTimeManager
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * WorkManager worker that fires at midnight to:
 * 1. Reset the daily screen time counter
 * 2. Exit lockdown if active (auto-unlock)
 * 3. Re-schedule itself for the next midnight
 *
 * WorkManager persists across reboots, so the reset fires reliably even if the
 * device was restarted.
 */
class DailyResetWorker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        Log.d(TAG, "Midnight reset triggered")

        return try {
            val screenTimeManager = ScreenTimeManager(applicationContext)
            val lockdownManager = LockdownManager(applicationContext)

            // 1. Reset the counter
            screenTimeManager.resetDailyCounter()

            // Clear any grace period from a parent unlock
            applicationContext.getSharedPreferences(Constants.PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(Constants.KEY_GRACE_UNTIL)
                .apply()

            // 2. Exit lockdown if active
            if (lockdownManager.isLockdownActive()) {
                lockdownManager.exitLockdown()
                Log.d(TAG, "Lockdown exited by daily reset")

                // Notify the LockdownActivity (if running) to finish itself
                // Package-restricted to prevent spoofing by other apps
                applicationContext.sendBroadcast(
                    Intent(Constants.ACTION_MIDNIGHT_RESET)
                        .setPackage(applicationContext.packageName)
                )
            }

            // 3. Re-schedule for next midnight
            scheduleDailyReset(applicationContext)

            Result.success()

        } catch (e: Exception) {
            Log.e(TAG, "Reset failed: ${e.message}")
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "DailyResetWorker"
        private const val WORK_NAME = "daily_screen_time_reset"

        /**
         * Schedules the next midnight reset.
         * Called from [ScreenGuardianApp.onCreate] and after each reset completes.
         */
        fun scheduleDailyReset(context: Context) {
            val delayMs = getMillisUntilMidnight()

            val resetRequest = OneTimeWorkRequestBuilder<DailyResetWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .addTag(WORK_NAME)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                resetRequest
            )

            Log.d(TAG, "Next reset scheduled in ${delayMs / 1000 / 60} minutes")
        }

        private fun getMillisUntilMidnight(): Long {
            val now = Calendar.getInstance()
            val midnight = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            return (midnight.timeInMillis - now.timeInMillis).coerceAtLeast(1)
        }
    }
}
