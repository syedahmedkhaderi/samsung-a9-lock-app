package com.screenguardian.receiver

import android.app.admin.DeviceAdminReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import com.screenguardian.Constants
import com.screenguardian.LockdownActivity
import com.screenguardian.R

/**
 * Device Admin / Device Owner receiver.
 *
 * Handles lifecycle callbacks from the system:
 * - onEnabled / onDisabled: admin status changes
 * - onLockTaskModeEntering / Exiting: kiosk mode state changes
 *
 * The most important callback is [onLockTaskModeExiting] — if a user somehow
 * exits kiosk mode while lockdown is active, we immediately re-launch the
 * lockdown screen.
 */
class DeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Log.d(TAG, "Device Admin ENABLED")
        Toast.makeText(context, "Device Admin enabled", Toast.LENGTH_SHORT).show()
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        Log.w(TAG, "Device Admin DISABLED — lockdown compromised!")
        Toast.makeText(context, "Device Admin disabled", Toast.LENGTH_LONG).show()
    }

    override fun onLockTaskModeEntering(context: Context, intent: Intent, pkg: String) {
        super.onLockTaskModeEntering(context, intent, pkg)
        Log.d(TAG, "Lock Task Mode ENTERING: $pkg")
    }

    override fun onLockTaskModeExiting(context: Context, intent: Intent) {
        super.onLockTaskModeExiting(context, intent)
        Log.w(TAG, "Lock Task Mode EXITING — re-engaging if lockdown active")

        val prefs = context.getSharedPreferences(Constants.PREF_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(Constants.KEY_LOCKDOWN_ACTIVE, false)) {
            // Re-enter lockdown if we're still supposed to be locked down
            val lockIntent = Intent(context, LockdownActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            context.startActivity(lockIntent)
        }
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        return context.getString(R.string.device_admin_description)
    }

    companion object {
        private const val TAG = "DeviceAdminReceiver"

        fun getComponentName(context: Context): ComponentName {
            return ComponentName(context, DeviceAdminReceiver::class.java)
        }
    }
}
