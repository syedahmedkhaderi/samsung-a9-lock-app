package com.screenguardian

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.screenguardian.manager.AdminPasswordManager
import com.screenguardian.manager.LockdownManager
import com.screenguardian.service.LockdownOverlayService
import com.screenguardian.service.ScreenTimeService
import com.screenguardian.ui.LockdownScreen
import com.screenguardian.ui.theme.ScreenGuardianTheme

class LockdownActivity : ComponentActivity() {

    private lateinit var lockdownManager: LockdownManager
    private lateinit var adminPasswordManager: AdminPasswordManager
    private var kioskModeActive = false
    private val handler = Handler(Looper.getMainLooper())

    private val midnightResetReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Constants.ACTION_MIDNIGHT_RESET) {
                performUnlock()
            }
        }
    }

    private val screenOnReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (lockdownManager.isLockdownActive()) {
                val relaunch = Intent(context, LockdownActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                context.startActivity(relaunch)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lockdownManager = LockdownManager(this)
        adminPasswordManager = AdminPasswordManager(this)
        ScreenTimeService.start(this)
        LockdownOverlayService.start(this)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)

        setShowWhenLocked(true)
        setTurnScreenOn(true)
        val keyguardManager = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            keyguardManager.requestDismissKeyguard(this, null)
        }

        applyImmersiveMode()
        handler.post(immersiveLoop)
        enterKioskMode()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { }
        })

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
                            if (correct) { performUnlock(); true } else { false }
                        }
                    },
                    lockoutRemainingSeconds = {
                        if (adminPasswordManager.isLockedOut())
                            adminPasswordManager.getLockoutRemainingSeconds()
                        else 0L
                    }
                )
            }
        }
    }

    private fun applyImmersiveMode() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
    }

    private val immersiveLoop = object : Runnable {
        override fun run() {
            if (!isFinishing) {
                applyImmersiveMode()
                handler.postDelayed(this, 200)
            }
        }
    }

    private fun enterKioskMode() {
        try {
            startLockTask()
            kioskModeActive = true
        } catch (e: IllegalStateException) {
            kioskModeActive = false
        }
    }

    private fun exitKioskMode() {
        if (kioskModeActive) {
            try { stopLockTask() } catch (e: Exception) { }
            kioskModeActive = false
        }
    }

    private fun performUnlock() {
        exitKioskMode()
        lockdownManager.exitLockdown()
        val prefs = getSharedPreferences(Constants.PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putLong(Constants.KEY_GRACE_UNTIL, System.currentTimeMillis() + Constants.GRACE_PERIOD_MS)
            .apply()
        finish()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
        KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_APP_SWITCH,
        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU -> true
        else -> super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
        KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_APP_SWITCH,
        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU -> true
        else -> super.onKeyUp(keyCode, event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus && !isFinishing) {
            applyImmersiveMode()
            handler.postDelayed({ applyImmersiveMode() }, 50)
        }
    }

    override fun onPause() {
        super.onPause()
        if (!isFinishing && lockdownManager.isLockdownActive()) {
            LockdownOverlayService.start(this)
            val intent = Intent(this, LockdownActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            try { startActivity(intent) } catch (e: Exception) { }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(immersiveLoop)
        try { unregisterReceiver(midnightResetReceiver) } catch (e: Exception) { }
        try { unregisterReceiver(screenOnReceiver) } catch (e: Exception) { }
    }

    companion object { private const val TAG = "LockdownActivity" }
}
