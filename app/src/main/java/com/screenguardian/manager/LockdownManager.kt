package com.screenguardian.manager

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.UserManager
import android.util.Log
import com.screenguardian.Constants
import com.screenguardian.LockdownActivity
import com.screenguardian.receiver.DeviceAdminReceiver
import com.screenguardian.service.LockdownOverlayService

/**
 * Orchestrates the full lockdown / unlock sequence using
 * [DevicePolicyManager].
 *
 * In Device Owner mode this applies hard restrictions: suspends Settings,
 * disables camera, blocks installs/uninstalls, disables debugging, etc.
 *
 * In non-Device-Owner mode (Device Admin only) it degrades gracefully —
 * the lockdown screen still launches and overlays, but OS-level blocks
 * like Settings suspension are not possible.
 */
class LockdownManager(private val context: Context) {

    private val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    private val adminComponent = ComponentName(context, DeviceAdminReceiver::class.java)

    val isDeviceOwner: Boolean
        get() = try {
            dpm.isDeviceOwnerApp(context.packageName)
        } catch (e: Exception) {
            false
        }

    val isDeviceAdmin: Boolean
        get() = try {
            dpm.isAdminActive(adminComponent)
        } catch (e: Exception) {
            false
        }

    val isLockTaskMode: Boolean
        get() = try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            am.lockTaskModeState != android.app.ActivityManager.LOCK_TASK_MODE_NONE
        } catch (e: Exception) {
            false
        }

    /**
     * Full lockdown sequence — called when the time limit is reached.
     */
    fun enterLockdown() {
        Log.w(TAG, "ENTERING LOCKDOWN")

        // 1. Persist lockdown state — survives reboots
        setLockdownActive(true)

        // 2. Hide system navigation bar at the OS level
        // This uses Android's hidden policy_control setting which forces
        // immersive mode for all apps, hiding the nav bar + status bar.
        hideSystemNavigation()

        // 3. Apply device owner restrictions if available
        if (isDeviceOwner) {
            applyDeviceOwnerRestrictions()
        }

        // 4. Start the persistent overlay first so the user cannot escape
        // to the launcher by unpinning the activity.
        LockdownOverlayService.start(context)

        // 5. Launch lockdown screen
        val intent = Intent(context, LockdownActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TASK or
                Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
        }
        context.startActivity(intent)

        // 4. Broadcast lockdown event for any listeners (package-restricted)
        context.sendBroadcast(
            Intent(Constants.ACTION_LOCKDOWN_TRIGGERED).setPackage(context.packageName)
        )
    }

    /**
     * Unlock — called after admin PIN verified or midnight reset.
     */
    fun exitLockdown() {
        Log.d(TAG, "EXITING LOCKDOWN")

        setLockdownActive(false)

        // Restore system navigation bar
        restoreSystemNavigation()

        LockdownOverlayService.stop(context)

        if (isDeviceOwner) {
            removeDeviceOwnerRestrictions()
        }

        // Broadcast unlock event (package-restricted)
        context.sendBroadcast(
            Intent(Constants.ACTION_LOCKDOWN_EXITED).setPackage(context.packageName)
        )
    }

    fun isLockdownActive(): Boolean {
        return context.getSharedPreferences(Constants.PREF_NAME, Context.MODE_PRIVATE)
            .getBoolean(Constants.KEY_LOCKDOWN_ACTIVE, false)
    }

    private fun setLockdownActive(active: Boolean) {
        val editor = context.getSharedPreferences(Constants.PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(Constants.KEY_LOCKDOWN_ACTIVE, active)

        if (active) {
            editor.putLong(Constants.KEY_LOCKDOWN_ENTERED_AT, System.currentTimeMillis())
        }

        editor.apply()
    }

    // ─────────────────────────────────────────────────────────────────────
    //  Device Owner Restrictions
    // ─────────────────────────────────────────────────────────────────────

    private fun applyDeviceOwnerRestrictions() {
        try {
            // ── Block Settings apps ────────────────────────────────────
            suspendPackage("com.android.settings", true)
            suspendPackage("com.samsung.android.settings", true)
            suspendPackage("com.samsung.android.app.settings", true)

            // ── Disable camera during lockdown ─────────────────────────
            safeDpmCall { dpm.setCameraDisabled(adminComponent, true) }

            // ── User restrictions — block key bypass vectors ───────────
            val restrictions = listOf(
                UserManager.DISALLOW_FACTORY_RESET,
                UserManager.DISALLOW_ADD_USER,
                UserManager.DISALLOW_REMOVE_USER,
                UserManager.DISALLOW_DEBUGGING_FEATURES,
                UserManager.DISALLOW_INSTALL_APPS,
                UserManager.DISALLOW_UNINSTALL_APPS,
                UserManager.DISALLOW_CONFIG_CREDENTIALS,
                UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA,
                UserManager.DISALLOW_SAFE_BOOT,
                UserManager.DISALLOW_ADJUST_VOLUME,
                UserManager.DISALLOW_CONFIG_WIFI,
                UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS,
                UserManager.DISALLOW_CONFIG_DATE_TIME,    // prevent clock-change exploit
                UserManager.DISALLOW_AIRPLANE_MODE,        // prevent network cutoff
                UserManager.DISALLOW_CONFIG_TETHERING,     // prevent tethering bypass
                UserManager.DISALLOW_CONFIG_VPN            // prevent VPN tricks
            )

            for (restriction in restrictions) {
                safeDpmCall { dpm.addUserRestriction(adminComponent, restriction) }
            }

            // ── Lock task whitelist — ONLY our app can run ─────────────
            safeDpmCall {
                dpm.setLockTaskPackages(adminComponent, arrayOf(context.packageName))
            }

            // ── Keyguard features ──────────────────────────────────────
            safeDpmCall {
                dpm.setKeyguardDisabledFeatures(
                    adminComponent,
                    DevicePolicyManager.KEYGUARD_DISABLE_FEATURES_ALL
                )
            }

            Log.d(TAG, "Device Owner restrictions applied")

        } catch (e: SecurityException) {
            Log.e(TAG, "Failed to apply DPM restrictions: ${e.message}")
        }
    }

    private fun removeDeviceOwnerRestrictions() {
        try {
            suspendPackage("com.android.settings", false)
            suspendPackage("com.samsung.android.settings", false)
            suspendPackage("com.samsung.android.app.settings", false)
            safeDpmCall { dpm.setCameraDisabled(adminComponent, false) }

            // Clear ALL restrictions applied during lockdown EXCEPT these
            // permanent safety restrictions which stay on forever:
            //   - DISALLOW_FACTORY_RESET
            //   - DISALLOW_SAFE_BOOT
            //   - DISALLOW_DEBUGGING_FEATURES (re-enabled by parent if needed)
            val clearable = listOf(
                UserManager.DISALLOW_ADD_USER,
                UserManager.DISALLOW_REMOVE_USER,
                UserManager.DISALLOW_INSTALL_APPS,
                UserManager.DISALLOW_UNINSTALL_APPS,
                UserManager.DISALLOW_CONFIG_CREDENTIALS,
                UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA,
                UserManager.DISALLOW_ADJUST_VOLUME,
                UserManager.DISALLOW_CONFIG_WIFI,
                UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS,
                UserManager.DISALLOW_CONFIG_DATE_TIME,
                UserManager.DISALLOW_AIRPLANE_MODE,
                UserManager.DISALLOW_CONFIG_TETHERING,
                UserManager.DISALLOW_CONFIG_VPN
            )

            for (restriction in clearable) {
                safeDpmCall { dpm.clearUserRestriction(adminComponent, restriction) }
            }

            safeDpmCall {
                dpm.setKeyguardDisabledFeatures(
                    adminComponent,
                    DevicePolicyManager.KEYGUARD_DISABLE_FEATURES_NONE
                )
            }

            Log.d(TAG, "Device Owner restrictions removed")

        } catch (e: SecurityException) {
            Log.e(TAG, "Failed to clear DPM restrictions: ${e.message}")
        }
    }

    /**
     * Suspends a package if the package exists on this device.
     * Samsung One UI may use a different Settings package name.
     */
    private fun suspendPackage(packageName: String, suspend: Boolean) {
        try {
            val pm = context.packageManager
            pm.getPackageInfo(packageName, 0) // throws if not installed

            val packages = arrayOf(packageName)
            // DevicePolicyManager.setPackagesSuspended (plural) — API 24+
            val result = dpm.setPackagesSuspended(adminComponent, packages, suspend)
            // setPackagesSuspended returns the set of packages that were NOT suspended
            if (result.isNotEmpty()) {
                Log.w(TAG, "Could not suspend: ${result.joinToString()}")
            }
        } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
            // Package not on this device — not an error
        } catch (e: SecurityException) {
            Log.e(TAG, "No permission to suspend $packageName: ${e.message}")
        } catch (e: NoSuchMethodError) {
            Log.w(TAG, "setPackagesSuspended not available on this API level")
        }
    }

    /**
     * Wraps a DPM call in a try-catch so one failing restriction doesn't
     * prevent the rest from applying.
     */
    private inline fun safeDpmCall(block: () -> Unit) {
        try {
            block()
        } catch (e: SecurityException) {
            Log.w(TAG, "DPM call failed: ${e.message}")
        } catch (e: Exception) {
            Log.w(TAG, "DPM call error: ${e.message}")
        }
    }

    /**
     * Hides the system navigation bar and status bar at the OS level.
     * Uses Android's hidden policy_control setting, applied via shell command.
     * This is the only reliable way to hide Samsung's TaskbarWindow navigation.
     */
    private fun hideSystemNavigation() {
        try {
            android.provider.Settings.Global.putString(
                context.contentResolver,
                "policy_control",
                "immersive.full=*"
            )
            Log.d(TAG, "policy_control set to immersive.full=* (all apps)")
        } catch (e: SecurityException) {
            Log.w(TAG, "Cannot set policy_control: ${e.message}. Run: adb shell pm grant com.screenguardian android.permission.WRITE_SECURE_SETTINGS")
        } catch (e: Exception) {
            Log.w(TAG, "Cannot set policy_control: ${e.message}")
        }
    }

    /**
     * Restores the system navigation bar by clearing policy_control.
     */
    private fun restoreSystemNavigation() {
        try {
            android.provider.Settings.Global.putString(
                context.contentResolver,
                "policy_control",
                ""
            )
        } catch (e: Exception) {
            // Ignore
        }

        try {
            val proc = Runtime.getRuntime().exec(
                arrayOf("sh", "-c", "settings delete global policy_control")
            )
            proc.waitFor()
        } catch (e: Exception) {
            // Ignore
        }
        Log.d(TAG, "policy_control cleared — nav bar restored")
    }

    companion object {
        private const val TAG = "LockdownManager"
    }
}
