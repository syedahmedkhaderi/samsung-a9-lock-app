package com.screenguardian.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.screenguardian.Constants
import com.screenguardian.LockdownActivity
import com.screenguardian.service.ScreenTimeService

/**
 * Boot and package-replaced receiver.
 *
 * Restarts the tracking service after:
 * - Device boot (BOOT_COMPLETED / LOCKED_BOOT_COMPLETED)
 * - App update (MY_PACKAGE_REPLACED)
 *
 * If lockdown was active before the reboot, it re-launches the lockdown screen
 * so the device returns to locked state immediately.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                Log.d(TAG, "Received: ${intent.action}")

                // Always restart the tracking service
                val serviceIntent = Intent(context, ScreenTimeService::class.java)
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(serviceIntent)
                    } else {
                        context.startService(serviceIntent)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to start service: ${e.message}")
                }

                // If we were in lockdown before reboot, re-enter it
                val prefs = context.getSharedPreferences(Constants.PREF_NAME, Context.MODE_PRIVATE)
                if (prefs.getBoolean(Constants.KEY_LOCKDOWN_ACTIVE, false)) {
                    Log.w(TAG, "Lockdown was active — re-entering")
                    val lockIntent = Intent(context, LockdownActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    try {
                        context.startActivity(lockIntent)
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to start LockdownActivity: ${e.message}")
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "BootReceiver"
    }
}
