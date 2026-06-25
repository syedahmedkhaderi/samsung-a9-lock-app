package com.screenguardian

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.screenguardian.manager.AdminPasswordManager
import com.screenguardian.manager.LockdownManager
import com.screenguardian.manager.ScreenTimeManager
import com.screenguardian.receiver.DeviceAdminReceiver
import com.screenguardian.service.ScreenTimeService
import com.screenguardian.ui.MainScreen
import com.screenguardian.ui.hasUsageStatsPermission
import com.screenguardian.ui.theme.ScreenGuardianTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Main dashboard activity — setup, permissions, and monitoring.
 *
 * Shows the parent dashboard with screen time usage, permissions status,
 * and settings. Not shown during lockdown.
 */
class MainActivity : ComponentActivity() {

    private lateinit var lockdownManager: LockdownManager
    private lateinit var adminPasswordManager: AdminPasswordManager
    private lateinit var screenTimeManager: ScreenTimeManager

    private var usageSeconds by mutableLongStateOf(0L)
    private var limitSeconds by mutableLongStateOf(Constants.DEFAULT_TIME_LIMIT_SECONDS)
    private var isDeviceOwner by mutableStateOf(false)
    private var isDeviceAdmin by mutableStateOf(false)
    private var hasUsageStats by mutableStateOf(false)
    private var hasOverlayPermission by mutableStateOf(false)
    private var isDefaultPin by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        lockdownManager = LockdownManager(this)
        adminPasswordManager = AdminPasswordManager(this)
        screenTimeManager = ScreenTimeManager(this)
        ScreenTimeService.start(this)

        // If lockdown is active, immediately redirect to lockdown screen
        if (lockdownManager.isLockdownActive()) {
            val intent = Intent(this, LockdownActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            startActivity(intent)
            finish()
            return
        }

        setContent {
            ScreenGuardianTheme {
                MainScreen(
                    usageSeconds = usageSeconds,
                    limitSeconds = limitSeconds,
                    isDeviceOwner = isDeviceOwner,
                    isDeviceAdmin = isDeviceAdmin,
                    hasUsageStats = hasUsageStats,
                    hasOverlayPermission = hasOverlayPermission,
                    isDefaultPin = isDefaultPin,
                    onSetTimeLimit = { newLimit ->
                        Constants.setTimeLimitSeconds(this, newLimit)
                        limitSeconds = newLimit
                        Toast.makeText(this, "Limit updated", Toast.LENGTH_SHORT).show()
                    },
                    onSetPin = { newPin ->
                        // Auth already verified in the UI gate
                        if (adminPasswordManager.setPin(newPin)) {
                            Toast.makeText(this, "PIN changed", Toast.LENGTH_SHORT).show()
                            isDefaultPin = false
                            true
                        } else {
                            Toast.makeText(this, "Invalid PIN", Toast.LENGTH_SHORT).show()
                            false
                        }
                    },
                    onVerifyPinForSettings = { pin ->
                        adminPasswordManager.verify(pin)
                    },
                    onTestLockdown = {
                        lockdownManager.enterLockdown()
                    },
                    onEnableDeviceAdmin = {
                        enableDeviceAdmin()
                    },
                    onRequestUsageStats = {
                        startActivity(Intent(AndroidSettings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                    },
                    onRequestOverlay = {
                        startActivity(Intent(
                            AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        ))
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Redirect to lockdown if active (e.g., triggered while dashboard was open)
        if (lockdownManager.isLockdownActive()) {
            val intent = Intent(this, LockdownActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            startActivity(intent)
            finish()
            return
        }
        refreshStatus()
        startPolling()
    }

    override fun onPause() {
        super.onPause()
        stopPolling()
    }

    private var isPolling = false

    private fun startPolling() {
        if (isPolling) return
        isPolling = true
        lifecycleScope.launch {
            while (isPolling) {
                refreshStatus()
                delay(5000) // refresh every 5 seconds while on dashboard
            }
        }
    }

    private fun stopPolling() {
        isPolling = false
    }

    private fun refreshStatus() {
        lifecycleScope.launch(Dispatchers.IO) {
            limitSeconds = Constants.getTimeLimitSeconds(this@MainActivity)
            usageSeconds = screenTimeManager.getTodayUsageSeconds()
            isDeviceOwner = lockdownManager.isDeviceOwner
            isDeviceAdmin = lockdownManager.isDeviceAdmin
            hasUsageStats = hasUsageStatsPermission(this@MainActivity)
            hasOverlayPermission = AndroidSettings.canDrawOverlays(this@MainActivity)
            isDefaultPin = adminPasswordManager.isDefaultPin()
        }
    }

    private fun enableDeviceAdmin() {
        val adminComponent = ComponentName(this, DeviceAdminReceiver::class.java)
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                getString(R.string.device_admin_description)
            )
        }
        startActivity(intent)
    }
}
