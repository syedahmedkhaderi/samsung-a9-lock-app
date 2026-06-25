package com.screenguardian.service

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewCompat
import androidx.lifecycle.LifecycleService
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import com.screenguardian.Constants
import com.screenguardian.manager.AdminPasswordManager
import com.screenguardian.manager.LockdownManager
import com.screenguardian.ui.LockdownScreen
import com.screenguardian.ui.theme.ScreenGuardianTheme

class LockdownOverlayService : LifecycleService(), SavedStateRegistryOwner {

    private lateinit var windowManager: WindowManager
    private lateinit var lockdownManager: LockdownManager
    private lateinit var adminPasswordManager: AdminPasswordManager
    private var overlayView: ComposeView? = null
    private val savedStateController = SavedStateRegistryController.create(this)

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    override fun onCreate() {
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        lockdownManager = LockdownManager(this)
        adminPasswordManager = AdminPasswordManager(this)
        showOverlayIfPossible()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        showOverlayIfPossible()
        return START_STICKY
    }

    override fun onDestroy() {
        removeOverlay()
        super.onDestroy()
    }

    private fun showOverlayIfPossible() {
        if (!lockdownManager.isLockdownActive()) {
            stopSelf()
            return
        }
        if (!Settings.canDrawOverlays(this) || overlayView != null) {
            return
        }

        val composeView = ComposeView(this).apply {
            attachLifecycleOwner(this, this@LockdownOverlayService)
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
                            } else {
                                0L
                            }
                        }
                    )
                }
            }
        }

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        windowManager.addView(composeView, params)
        overlayView = composeView
    }

    private fun removeOverlay() {
        overlayView?.let { view ->
            if (ViewCompat.isAttachedToWindow(view)) {
                windowManager.removeViewImmediate(view)
            }
        }
        overlayView = null
    }

    private fun attachLifecycleOwner(view: View, service: LifecycleService) {
        try {
            val clazz = Class.forName("androidx.lifecycle.ViewTreeLifecycleOwner")
            val method = clazz.getMethod("set", View::class.java, androidx.lifecycle.LifecycleOwner::class.java)
            method.invoke(null, view, service)
            val savedStateClazz = Class.forName("androidx.savedstate.ViewTreeSavedStateRegistryOwner")
            val savedStateMethod = savedStateClazz.getMethod(
                "set",
                View::class.java,
                androidx.savedstate.SavedStateRegistryOwner::class.java
            )
            savedStateMethod.invoke(null, view, this)
        } catch (e: Exception) {
            throw IllegalStateException("Failed to attach Compose overlay owners", e)
        }
    }

    private fun performUnlock() {
        lockdownManager.exitLockdown()
        getSharedPreferences(Constants.PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(Constants.KEY_GRACE_UNTIL, System.currentTimeMillis() + Constants.GRACE_PERIOD_MS)
            .apply()
        stopSelf()
    }

    companion object {
        fun start(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            context.startService(Intent(context, LockdownOverlayService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LockdownOverlayService::class.java))
        }
    }
}
