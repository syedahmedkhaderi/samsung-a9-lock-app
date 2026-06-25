package com.screenguardian

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import com.screenguardian.receiver.DeviceAdminReceiver
import com.screenguardian.service.ScreenTimeService

/**
 * Hidden backdoor activity for uninstalling ScreenGuardian.
 *
 * NOT accessible from launcher or any visible UI.
 * Trigger via ADB only:
 *
 *   adb shell am start -n com.screenguardian/.UninstallActivity --es secret "SG_REMOVE_2024"
 */
class UninstallActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val secret = intent.getStringExtra(EXTRA_SECRET)

        if (secret != SECRET_CODE) {
            Log.w(TAG, "Uninstall attempt with wrong/no secret")
            Toast.makeText(this, "Access denied", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        Log.w(TAG, "Uninstall backdoor activated")

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 64)
        }

        layout.addView(TextView(this).apply {
            text = "ScreenGuardian Uninstall"
            textSize = 22f
            setPadding(0, 0, 0, 24)
        })

        layout.addView(TextView(this).apply {
            text = "This will remove Device Admin and uninstall ScreenGuardian.\n\n" +
                   "The tablet will no longer be locked down.\n\nAre you sure?"
            textSize = 15f
            setPadding(0, 0, 0, 32)
        })

        layout.addView(Button(this).apply {
            text = "Confirm Uninstall"
            setOnClickListener { performUninstall() }
        })

        layout.addView(Button(this).apply {
            text = "Cancel"
            setOnClickListener { finish() }
        })

        setContentView(layout)
    }

    private fun performUninstall() {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val adminComponent = ComponentName(this, DeviceAdminReceiver::class.java)

        try {
            if (dpm.isAdminActive(adminComponent)) {
                dpm.removeActiveAdmin(adminComponent)
                Log.d(TAG, "Device Admin removed")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to remove admin: ${e.message}")
        }

        getSharedPreferences(Constants.PREF_NAME, Context.MODE_PRIVATE).edit().clear().apply()
        getSharedPreferences(Constants.PREF_NAME_SECURE, Context.MODE_PRIVATE).edit().clear().apply()

        stopService(Intent(this, ScreenTimeService::class.java))

        Handler(Looper.getMainLooper()).postDelayed({
            val uninstallIntent = Intent(Intent.ACTION_DELETE).apply {
                data = Uri.parse("package:$packageName")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(uninstallIntent)
            finish()
        }, 1000)

        Toast.makeText(this, "Removing admin...", Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val TAG = "UninstallActivity"
        const val EXTRA_SECRET = "secret"
        const val SECRET_CODE = "SG_REMOVE_2024"
    }
}
