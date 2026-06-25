package com.screenguardian.manager

import android.app.usage.UsageStatsManager
import android.content.Context
import android.util.Log
import com.screenguardian.Constants
import java.util.Calendar

/**
 * Queries the system's [UsageStatsManager] to measure foreground screen time
 * for the current day.
 *
 * The stats are maintained by the OS and survive clock manipulation — even if
 * a user changes the system time, already-recorded usage data is not rolled
 * back.
 */
class ScreenTimeManager(private val context: Context) {

    private val usageStatsManager =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager

    /**
     * Returns total foreground usage in seconds for today (since midnight).
     * Excludes this app itself so we do not double-count our own foreground time.
     */
    fun getTodayUsageSeconds(): Long {
        val startOfDay = getStartOfToday()
        val now = System.currentTimeMillis()

        return try {
            val stats = usageStatsManager.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY,
                startOfDay,
                now
            )

            if (stats.isNullOrEmpty()) {
                Log.w(TAG, "No usage stats — PACKAGE_USAGE_STATS permission may not be granted")
                // Fall back to cached value so a transient permission issue doesn't
                // cause a false zero and re-lock the device prematurely.
                return getCachedUsage()
            }

            var totalMs = 0L
            for (usageStat in stats) {
                if (usageStat.packageName == context.packageName) continue
                if (usageStat.totalTimeInForeground > 0) {
                    totalMs += usageStat.totalTimeInForeground
                }
            }

            val totalSeconds = totalMs / 1000L
            saveSnapshot(totalSeconds)
            totalSeconds

        } catch (e: SecurityException) {
            Log.e(TAG, "No usage stats permission: ${e.message}")
            getCachedUsage()
        }
    }

    /**
     * Saves screen time to prefs as a fallback/cache so a temporary stats
     * failure doesn't reset progress to zero.
     */
    fun saveSnapshot(seconds: Long) {
        context.getSharedPreferences(Constants.PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(Constants.KEY_LAST_KNOWN_USAGE, seconds)
            .apply()
    }

    /**
     * Returns the last known usage from the cache (fallback only).
     */
    fun getCachedUsage(): Long {
        return context.getSharedPreferences(Constants.PREF_NAME, Context.MODE_PRIVATE)
            .getLong(Constants.KEY_LAST_KNOWN_USAGE, 0L)
    }

    /**
     * Called at midnight (or any manual reset) — clears the cached daily
     * counter and stamps the reset timestamp.
     */
    fun resetDailyCounter() {
        context.getSharedPreferences(Constants.PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(Constants.KEY_LAST_KNOWN_USAGE, 0L)
            .putLong(Constants.KEY_LAST_RESET_DAY, System.currentTimeMillis())
            .apply()
        Log.d(TAG, "Daily counter reset")
    }

    private fun getStartOfToday(): Long {
        return Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    companion object {
        private const val TAG = "ScreenTimeManager"
    }
}
