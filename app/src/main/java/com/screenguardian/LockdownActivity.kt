package com.screenguardian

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
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.screenguardian.manager.AdminPasswordManager
import com.screenguardian.manager.LockdownManager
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
                performUnlock()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        lockdownManager = LockdownManager(this)
        adminPasswordManager = AdminPasswordManager(this)

        // ── Window flags — keep screen on ───────────────────────────────
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // ── Show above keyguard (Android 8.1+) ─────────────────────────
        // Modern APIs: setShowWhenLocked / setTurnScreenOn
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        val keyguardManager = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            keyguardManager.requestDismissKeyguard(this, null)
        }

        // ── Immersive sticky UI — hide nav bar and status bar permanently ─
        applyImmersiveMode()
        immersiveHandler.post(immersiveRunnable)

        // ── Overlay window to block notification pull-down ───────────────
        // Adds a tiny transparent overlay at the very top of the screen that
        // intercepts the swipe-down gesture before it reaches the system.
        setupStatusBarOverlay()

        // ── Block back button completely ────────────────────────────────
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Do nothing — back button is dead
            }
        })

        // ── Enter kiosk mode (lock task) ────────────────────────────────
        enterKioskMode()

        // ── Register for midnight reset (NOT_EXPORTED — internal broadcast) ─
        val filter = IntentFilter(Constants.ACTION_MIDNIGHT_RESET)
        ContextCompat.registerReceiver(
            this, midnightResetReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED
        )

        setContent {
            ScreenGuardianTheme(darkTheme = true) {
                LockdownScreen(
                    onVerifyPin = { pin ->
                        if (adminPasswordManager.isLockedOut()) {
                            false
                        } else {
                            val correct = adminPasswordManager.verify(pin)
                            if (correct) {
                                performUnlock()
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
        // Hide ALL system bars (status bar + navigation bar) permanently
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        // BEHAVIOR_DEFAULT: system bars are NEVER shown on swipe
        // (BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE allows transient reveal — we don't want that)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_DEFAULT

        // Additional window flags to prevent status bar expansion
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
    }

    /**
     * Continuously re-applies immersive mode. Called on a timer because Android
     * sometimes temporarily restores the system bars (e.g. after a dialog
     * dismisses or an orientation change). This ensures they are immediately
     * hidden again.
     */
    private val immersiveHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val immersiveRunnable = object : Runnable {
        override fun run() {
            if (!isFinishing) {
                applyImmersiveMode()
                immersiveHandler.postDelayed(this, 500) // re-hide every 500ms
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────
    //  Status bar overlay — blocks notification shade pull-down
    // ─────────────────────────────────────────────────────────────────────

    private var statusBarOverlay: android.view.View? = null
    private var navBarOverlay: android.view.View? = null

    private fun setupStatusBarOverlay() {
        if (!android.provider.Settings.canDrawOverlays(this)) {
            Log.w(TAG, "No SYSTEM_ALERT_WINDOW permission — cannot block notification shade")
            return
        }

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_SYSTEM_ERROR

        try {
            // ── Top overlay: blocks notification shade pull-down ─────────
            // Make it tall enough to cover the entire swipe zone
            val topOverlay = android.view.View(this).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                setOnTouchListener { _, _ -> true } // swallow all touches
            }

            val topParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                dpToPx(60), // tall enough to intercept the full swipe gesture
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.graphics.PixelFormat.OPAQUE
            ).apply {
                gravity = android.view.Gravity.TOP
            }

            wm.addView(topOverlay, topParams)
            statusBarOverlay = topOverlay

            // ── Bottom overlay: blocks navigation bar gestures ───────────
            val bottomOverlay = android.view.View(this).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                setOnTouchListener { _, _ -> true }
            }

            val bottomParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                dpToPx(48), // cover the gesture navigation area
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.graphics.PixelFormat.OPAQUE
            ).apply {
                gravity = android.view.Gravity.BOTTOM
            }

            wm.addView(bottomOverlay, bottomParams)
            navBarOverlay = bottomOverlay

            Log.d(TAG, "Status bar + nav bar overlays deployed")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create overlays: ${e.message}")
        }
    }

    private fun removeStatusBarOverlay() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        statusBarOverlay?.let {
            try { wm.removeView(it) } catch (e: Exception) { }
            statusBarOverlay = null
        }
        navBarOverlay?.let {
            try { wm.removeView(it) } catch (e: Exception) { }
            navBarOverlay = null
        }
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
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
     * Unlocks the device after parent PIN verification:
     * 1. Exits kiosk mode
     * 2. Clears lockdown state
     * 3. Finishes the activity
     *
     * NOTE: Does NOT reset the daily counter. The child has already used their
     * full allocation. The counter resets at midnight via DailyResetWorker.
     * If the parent needs more time, they can increase the daily limit.
     */
    private fun performUnlock() {
        exitKioskMode()
        lockdownManager.exitLockdown()

        // Set a grace period so the service doesn't immediately re-lock
        val prefs = getSharedPreferences(Constants.PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putLong(Constants.KEY_GRACE_UNTIL, System.currentTimeMillis() + Constants.GRACE_PERIOD_MS)
            .apply()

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
        // re-launch the lockdown activity. Use SINGLE_TOP to avoid stacking
        // multiple instances. Skip if we're finishing (e.g., from performUnlock).
        if (!isFinishing && lockdownManager.isLockdownActive()) {
            val intent = Intent(this, LockdownActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            try {
                startActivity(intent)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to relaunch lockdown in onPause: ${e.message}")
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        immersiveHandler.removeCallbacks(immersiveRunnable)
        removeStatusBarOverlay()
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
