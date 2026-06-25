package com.screenguardian

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.screenguardian.manager.AdminPasswordManager
import com.screenguardian.manager.LockdownManager
import com.screenguardian.ui.LockdownScreen
import com.screenguardian.ui.theme.ScreenGuardianTheme

/**
 * The lockdown "brick" screen.
 *
 * Uses multiple overlapping defense layers:
 * 1. Immersive fullscreen (system bars hidden permanently via BEHAVIOR_DEFAULT)
 * 2. Top overlay window — blocks notification shade swipe-down
 * 3. Bottom overlay window — blocks navigation gestures/buttons completely
 * 4. Left/right edge overlays — block back-gesture navigation
 * 5. Aggressive re-launch on any focus loss
 * 6. SCREEN_ON receiver — re-asserts lockdown when screen wakes
 *
 * Admin unlock: tap the lock icon 5 times to open the PIN dialog.
 */
class LockdownActivity : ComponentActivity() {

    private lateinit var lockdownManager: LockdownManager
    private lateinit var adminPasswordManager: AdminPasswordManager

    private var kioskModeActive = false
    private val overlayViews = mutableListOf<View>()
    private val handler = Handler(Looper.getMainLooper())

    // ─────────────────────────────────────────────────────────────────────
    //  Receivers
    // ─────────────────────────────────────────────────────────────────────

    private val midnightResetReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Constants.ACTION_MIDNIGHT_RESET) {
                Log.d(TAG, "Midnight reset received — finishing lockdown")
                performUnlock()
            }
        }
    }

    // Re-assert lockdown when screen turns on (e.g., after power button press)
    private val screenOnReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Log.d(TAG, "Screen state changed: ${intent.action}")
            if (lockdownManager.isLockdownActive()) {
                // Re-launch ourselves to be on top of the lockscreen
                val relaunch = Intent(context, LockdownActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                    )
                }
                context.startActivity(relaunch)
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────
    //  Lifecycle
    // ─────────────────────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        lockdownManager = LockdownManager(this)
        adminPasswordManager = AdminPasswordManager(this)

        // ── Window setup ────────────────────────────────────────────────
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)

        // Show above keyguard so we cover the lockscreen
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        val keyguardManager = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            keyguardManager.requestDismissKeyguard(this, null)
        }

        applyImmersiveMode()
        handler.post(immersiveLoop)

        // Deploy overlays to block system gestures
        deployOverlays()

        // Block back button
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { /* swallowed */ }
        })

        // Try kiosk mode (works if Device Owner)
        enterKioskMode()

        // Register receivers
        val resetFilter = IntentFilter(Constants.ACTION_MIDNIGHT_RESET)
        ContextCompat.registerReceiver(
            this, midnightResetReceiver, resetFilter, ContextCompat.RECEIVER_NOT_EXPORTED
        )

        val screenFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(
            this, screenOnReceiver, screenFilter, ContextCompat.RECEIVER_NOT_EXPORTED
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

    // ─────────────────────────────────────────────────────────────────────
    //  Immersive mode — hide ALL system bars permanently
    // ─────────────────────────────────────────────────────────────────────

    private fun applyImmersiveMode() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
    }

    private val immersiveLoop = object : Runnable {
        override fun run() {
            if (!isFinishing) {
                applyImmersiveMode()
                handler.postDelayed(this, 200)
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────
    //  Overlay windows — block ALL system gesture zones
    // ─────────────────────────────────────────────────────────────────────

    private fun deployOverlays() {
        if (!android.provider.Settings.canDrawOverlays(this)) {
            Log.w(TAG, "No SYSTEM_ALERT_WINDOW — overlays disabled")
            return
        }

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_SYSTEM_ERROR

        val baseFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

        try {
            // Get screen dimensions
            val dm = resources.displayMetrics
            val screenWidth = dm.widthPixels
            val screenHeight = dm.heightPixels

            // ── TOP overlay: covers status bar + notification shade swipe zone ──
            // Tall enough to swallow the entire pull-down gesture
            addOverlay(wm, overlayType, baseFlags, screenWidth, dpToPx(80), Gravity.TOP)

            // ── BOTTOM overlay: covers navigation bar + gesture pill + app buttons ──
            // This is the critical one — tall enough to block ALL bottom gestures
            addOverlay(wm, overlayType, baseFlags, screenWidth, dpToPx(72), Gravity.BOTTOM)

            // ── LEFT edge overlay: blocks back-gesture from left edge ──
            addOverlay(wm, overlayType, baseFlags, dpToPx(24), screenHeight, Gravity.LEFT or Gravity.CENTER_VERTICAL)

            // ── RIGHT edge overlay: blocks back-gesture from right edge ──
            addOverlay(wm, overlayType, baseFlags, dpToPx(24), screenHeight, Gravity.RIGHT or Gravity.CENTER_VERTICAL)

            Log.d(TAG, "All overlays deployed (${overlayViews.size} windows)")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to deploy overlays: ${e.message}")
        }
    }

    private fun addOverlay(
        wm: WindowManager,
        type: Int,
        flags: Int,
        width: Int,
        height: Int,
        gravity: Int
    ) {
        val view = View(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            // Consume ALL touch events so system never sees them
            setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> true
                    MotionEvent.ACTION_MOVE -> true
                    MotionEvent.ACTION_UP -> true
                    MotionEvent.ACTION_CANCEL -> true
                    else -> true
                }
            }
        }

        val params = WindowManager.LayoutParams(
            width, height, type, flags, PixelFormat.OPAQUE
        ).apply {
            this.gravity = gravity
        }

        wm.addView(view, params)
        overlayViews.add(view)
    }

    private fun removeAllOverlays() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        for (view in overlayViews) {
            try { wm.removeView(view) } catch (e: Exception) { }
        }
        overlayViews.clear()
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }

    // ─────────────────────────────────────────────────────────────────────
    //  Kiosk mode
    // ─────────────────────────────────────────────────────────────────────

    private fun enterKioskMode() {
        try {
            startLockTask()
            kioskModeActive = true
            Log.d(TAG, "Lock task mode entered")
        } catch (e: IllegalStateException) {
            Log.w(TAG, "startLockTask failed (not Device Owner): ${e.message}")
            kioskModeActive = false
        }
    }

    private fun exitKioskMode() {
        if (kioskModeActive) {
            try { stopLockTask() } catch (e: Exception) { }
            kioskModeActive = false
        }
    }

    // ─────────────────────────────────────────────────────────────────────
    //  Unlock
    // ─────────────────────────────────────────────────────────────────────

    private fun performUnlock() {
        exitKioskMode()
        lockdownManager.exitLockdown()

        // Grace period prevents immediate re-lock
        val prefs = getSharedPreferences(Constants.PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putLong(Constants.KEY_GRACE_UNTIL, System.currentTimeMillis() + Constants.GRACE_PERIOD_MS)
            .apply()

        finish()
    }

    // ─────────────────────────────────────────────────────────────────────
    //  Key blocking
    // ─────────────────────────────────────────────────────────────────────

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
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

    // ─────────────────────────────────────────────────────────────────────
    //  Focus / pause defense
    // ─────────────────────────────────────────────────────────────────────

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus && !isFinishing) {
            // Immediately re-apply immersive and re-launch
            applyImmersiveMode()
            handler.postDelayed({ applyImmersiveMode() }, 50)
            handler.postDelayed({ applyImmersiveMode() }, 200)
        }
    }

    override fun onPause() {
        super.onPause()
        // If lockdown is still active, immediately re-launch ourselves
        if (!isFinishing && lockdownManager.isLockdownActive()) {
            val intent = Intent(this, LockdownActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
            }
            try { startActivity(intent) } catch (e: Exception) { }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(immersiveLoop)
        removeAllOverlays()
        try { unregisterReceiver(midnightResetReceiver) } catch (e: Exception) { }
        try { unregisterReceiver(screenOnReceiver) } catch (e: Exception) { }
    }

    companion object {
        private const val TAG = "LockdownActivity"
    }
}
