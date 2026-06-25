package com.screenguardian

import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.screenguardian.manager.AdminPasswordManager
import com.screenguardian.manager.LockdownManager
import com.screenguardian.manager.ScreenTimeManager
import com.screenguardian.ui.LockdownScreen
import com.screenguardian.ui.theme.ScreenGuardianTheme

/**
 * The lockdown "brick" activity.
 *
 * This is the full-screen overlay that covers the device when the screen time
 * limit is reached. It:
 * - Shows over the keyguard (lock screen)
 * - Keeps the screen on
 * - Enters kiosk/lock-task mode if Device Owner (blocks Home, Recents)
 * - Blocks the back button
 * - Blocks hardware keys (volume, power, etc.)
 * - Re-launches itself if it loses focus
 * - Listens for the midnight reset broadcast to auto-finish
 *
 * Admin unlock: tap the lock icon 5 times to open the PIN dialog.
 */
class LockdownActivity : ComponentActivity() {

    private lateinit var lockdownManager: LockdownManager
    private lateinit var adminPasswordManager: AdminPasswordManager

    private var kioskModeActive = false

    private val midnightResetReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Constants.ACTION_MIDNIGHT_RESET) {
                Log.d(TAG, "Midnight reset received — finishing lockdown")
                performUnlock(skipPinVerify = true)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        lockdownManager = LockdownManager(this)
        adminPasswordManager = AdminPasswordManager(this)

        // ── Window flags — show on lock screen, keep screen on ─────────
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )

        // ── Show above keyguard (Android 8+) ───────────────────────────
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            val keyguardManager = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
            keyguardManager.requestDismissKeyguard(this, null)
        }

        // ── Immersive sticky UI ────────────────────────────────────────
        applyImmersiveMode()

        // ── Block back button completely ────────────────────────────────
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Do nothing — back button is dead
            }
        })

        // ── Enter kiosk mode (lock task) ────────────────────────────────
        enterKioskMode()

        // ── Register for midnight reset ────────────────────────────────
        val filter = IntentFilter(Constants.ACTION_MIDNIGHT_RESET)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(midnightResetReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(midnightResetReceiver, filter)
        }

        setContent {
            var lockoutRemaining by androidx.compose.runtime.remember {
                mutableLongStateOf(0L)
            }

            ScreenGuardianTheme(darkTheme = true) {
                LockdownScreen(
                    onVerifyPin = { pin ->
                        if (adminPasswordManager.isLockedOut()) {
                            false
                        } else {
                            val correct = adminPasswordManager.verify(pin)
                            if (correct) {
                                performUnlock(skipPinVerify = true)
                                true
                            } else {
                                false
                            }
                        }
                    },
                    lockoutRemainingSeconds = {
                        if (adminPasswordManager.isLockedOut()) {
                            adminPasswordManager.getLockoutRemainingSeconds()
                        } else 0L
                    }
                )
            }
        }
    }

    private fun applyImmersiveMode() {
        window.decorView.systemUiVisibility = (
            android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or
            android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        )
    }

    private fun enterKioskMode() {
        try {
            startLockTask()
            kioskModeActive = true
            Log.d(TAG, "Kiosk mode (lock task) entered")
        } catch (e: IllegalStateException) {
            Log.w(TAG, "startLockTask failed (not Device Owner or already running): ${e.message}")
            kioskModeActive = false
        }
    }

    private fun exitKioskMode() {
        if (kioskModeActive) {
            try {
                stopLockTask()
            } catch (e: Exception) {
                Log.w(TAG, "stopLockTask failed: ${e.message}")
            }
            kioskModeActive = false
        }
    }

    /**
     * Unlocks the device:
     * 1. Exits kiosk mode
     * 2. Clears lockdown state
     * 3. Resets the daily counter (so it doesn't immediately re-lock)
     * 4. Finishes the activity
     */
    private fun performUnlock(skipPinVerify: Boolean = false) {
        exitKioskMode()
        lockdownManager.exitLockdown()
        ScreenTimeManager(this).resetDailyCounter()
        finish()
    }

    // ─────────────────────────────────────────────────────────────────────
    //  Hardware key blocking
    // ─────────────────────────────────────────────────────────────────────

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // Block all hardware keys that could be used to escape
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_APP_SWITCH,
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_MENU -> true
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_APP_SWITCH,
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_MENU -> true
            else -> super.onKeyUp(keyCode, event)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            // If we lose focus, immediately re-apply immersive mode
            applyImmersiveMode()
        }
    }

    override fun onPause() {
        super.onPause()
        // If someone manages to background us while lockdown is still active,
        // re-launch the lockdown activity.
        if (lockdownManager.isLockdownActive()) {
            val intent = Intent(this, LockdownActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            unregisterReceiver(midnightResetReceiver)
        } catch (e: Exception) {
            // Already unregistered
        }
    }

    companion object {
        private const val TAG = "LockdownActivity"
    }
}
