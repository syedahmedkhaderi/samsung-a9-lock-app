package com.screenguardian

import android.content.Context

/**
 * Centralized constants and preference keys.
 *
 * All SharedPreferences keys live here so we never typo them and never
 * read/write conflicting values from different classes.
 */
object Constants {

    const val PREF_NAME = "screenguardian"
    const val PREF_NAME_SECURE = "sg_secure"

    // Preference keys
    const val KEY_LOCKDOWN_ACTIVE = "lockdown_active"
    const val KEY_LAST_KNOWN_USAGE = "last_known_usage"
    const val KEY_LAST_RESET_DAY = "last_reset_day"
    const val KEY_TIME_LIMIT_SECONDS = "time_limit_seconds"
    const val KEY_LOCKDOWN_ENTERED_AT = "lockdown_entered_at"
    const val KEY_PIN_FAILED_ATTEMPTS = "pin_failed_attempts"
    const val KEY_PIN_LOCKOUT_UNTIL = "pin_lockout_until"

    // Defaults
    const val DEFAULT_TIME_LIMIT_SECONDS = 7200L // 2 hours
    const val DEFAULT_PIN = "33557993" // CHANGE THIS before deploying

    // Broadcast actions
    const val ACTION_TIME_UPDATE = "com.screenguardian.TIME_UPDATE"
    const val ACTION_MIDNIGHT_RESET = "com.screenguardian.MIDNIGHT_RESET"
    const val ACTION_LOCKDOWN_TRIGGERED = "com.screenguardian.LOCKDOWN_TRIGGERED"
    const val ACTION_LOCKDOWN_EXITED = "com.screenguardian.LOCKDOWN_EXITED"

    // Broadcast extras
    const val EXTRA_ELAPSED_SECONDS = "elapsed_seconds"
    const val EXTRA_LIMIT_SECONDS = "limit_seconds"

    // PIN security
    const val MAX_PIN_ATTEMPTS = 5
    const val PIN_LOCKOUT_DURATION_MS = 60_000L // 1 minute lockout after 5 failures
    const val KEY_PIN_IS_DEFAULT = "pin_is_default" // true until parent changes PIN

    // Grace period after parent unlock (prevents immediate re-lock)
    const val KEY_GRACE_UNTIL = "grace_until"
    const val GRACE_PERIOD_MS = 30 * 60 * 1000L // 30 minutes of extra time after parent unlock

    /**
     * Reads the currently configured time limit.
     */
    fun getTimeLimitSeconds(context: Context): Long {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_TIME_LIMIT_SECONDS, DEFAULT_TIME_LIMIT_SECONDS)
    }

    /**
     * Stores a new time limit.
     */
    fun setTimeLimitSeconds(context: Context, seconds: Long) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_TIME_LIMIT_SECONDS, seconds)
            .apply()
    }

    /**
     * Returns true if the app was restarted on a different calendar day than the
     * last reset — meaning the daily counter should have been reset.
     */
    fun isStaleDay(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val lastReset = prefs.getLong(KEY_LAST_RESET_DAY, 0L)
        if (lastReset == 0L) return false

        val lastCal = java.util.Calendar.getInstance().apply { timeInMillis = lastReset }
        val nowCal = java.util.Calendar.getInstance()
        return lastCal.get(java.util.Calendar.DAY_OF_YEAR) !=
               nowCal.get(java.util.Calendar.DAY_OF_YEAR) ||
               lastCal.get(java.util.Calendar.YEAR) != nowCal.get(java.util.Calendar.YEAR)
    }
}
