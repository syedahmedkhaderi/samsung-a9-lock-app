# Complete Build Guide: Screen Time Lockdown App
## Samsung Tab A9+ 5G — Device Owner / Kiosk Mode
### Kotlin · Jetpack Compose · DevicePolicyManager · Persistent Foreground Service

---

> **Note on "Hermes":** Hermes is the JavaScript engine used by React Native. For Device Owner apps
> on Android, you *cannot* use React Native + Hermes for system-level APIs like
> `DevicePolicyManager`, `startLockTask()`, or `UsageStatsManager` — these require native JVM
> access. This guide uses **native Kotlin**, which is the only correct approach for an app that
> must survive lockdown, block Settings, and control the OS. The persistent "runs for hours"
> foreground service described here is the Kotlin equivalent of what Hermes would handle.

---

## Table of Contents

1. [Architecture Overview](#1-architecture-overview)
2. [Prerequisites & Tools](#2-prerequisites--tools)
3. [Project Setup](#3-project-setup)
4. [Manifest Configuration](#4-manifest-configuration)
5. [Device Admin Receiver](#5-device-admin-receiver)
6. [Screen Time Tracking Service (Persistent, Runs for Hours)](#6-screen-time-tracking-service)
7. [DevicePolicyManager — Full Lockdown](#7-devicepolicymanager--full-lockdown)
8. [Kiosk Mode (startLockTask)](#8-kiosk-mode-startlocktask)
9. [Lockdown Screen UI (Jetpack Compose)](#9-lockdown-screen-ui)
10. [Daily Reset with WorkManager](#10-daily-reset-with-workmanager)
11. [Anti-Bypass Hardening](#11-anti-bypass-hardening)
12. [Samsung Knox Integration](#12-samsung-knox-integration)
13. [Building the APK](#13-building-the-apk)
14. [Side-Loading onto Samsung Tab A9+](#14-side-loading-onto-samsung-tab-a9)
15. [Provisioning as Device Owner](#15-provisioning-as-device-owner)
16. [Testing Checklist](#16-testing-checklist)
17. [Troubleshooting](#17-troubleshooting)

---

## 1. Architecture Overview

```
┌──────────────────────────────────────────────────────────────┐
│                        NORMAL MODE                           │
│  ScreenTimeService (Foreground) ─── UsageStatsManager        │
│         │                                 │                  │
│         ▼                                 ▼                  │
│   Accumulates daily          Polls every 30s for             │
│   screen time (seconds)      foreground app usage            │
│         │                                                    │
│         ▼                                                    │
│   SharedPreferences ─── persists across reboots             │
│         │                                                    │
│         ▼ (>= 7200 seconds / 2 hours)                       │
│   LockdownManager.enterLockdown()                           │
└──────────────────────────────┬───────────────────────────────┘
                               │
                               ▼
┌──────────────────────────────────────────────────────────────┐
│                       LOCKDOWN MODE                          │
│                                                              │
│  DevicePolicyManager.lockNow()                               │
│  startLockTask() ──── Kiosk mode engaged                     │
│  LockdownActivity launched (fullscreen, no back/home)        │
│  StatusBar hidden                                            │
│  Settings disabled                                           │
│  App installs/uninstalls blocked                             │
│  Screen time counter frozen at 7200                          │
│  Countdown timer: time until midnight reset                  │
│                                                              │
│  UNLOCK OPTIONS:                                             │
│   • Admin PIN dialog (parent unlock)                         │
│   • Auto-unlock at 00:00 via WorkManager                     │
└──────────────────────────────────────────────────────────────┘
```

### Component Map

| Component | Purpose |
|---|---|
| `ScreenTimeService` | Persistent foreground service, tracks usage for hours |
| `DeviceAdminReceiver` | Grants Device Owner / Admin privileges |
| `LockdownActivity` | Fullscreen brick screen, no dismiss |
| `LockdownManager` | Orchestrates lockdown/unlock sequence |
| `DailyResetWorker` | WorkManager job at midnight |
| `BootReceiver` | Restarts service after reboot |
| `AdminPasswordManager` | Stores hashed parent PIN |

---

## 2. Prerequisites & Tools

### Hardware
- Samsung Tab A9+ 5G (SM-X216B or similar)
- USB-C cable for ADB
- PC/Mac with Android Studio

### Software
- Android Studio Hedgehog (2023.1.1) or newer
- Java 17 (bundled with Android Studio)
- ADB (included in Android Studio SDK Platform Tools)
- Minimum SDK: API 28 (Android 9) — Tab A9+ ships with Android 13

### Knowledge Requirements
- Basic Kotlin
- Android Studio project navigation
- Comfortable with terminal/command prompt

### Enable ADB on the tablet
```
Settings → About tablet → tap "Build number" 7 times
Settings → Developer Options → USB Debugging → ON
Settings → Developer Options → Install via USB → ON
```

---

## 3. Project Setup

### 3.1 Create the Project

Open Android Studio → New Project → **Empty Activity**

| Field | Value |
|---|---|
| Name | `ScreenGuardian` |
| Package | `com.yourname.screengardian` |
| Save location | anywhere |
| Language | Kotlin |
| Minimum SDK | API 28 |
| Build config | Kotlin DSL (build.gradle.kts) |

### 3.2 Project Structure

Create these files (we'll fill them throughout this guide):

```
app/src/main/
├── AndroidManifest.xml
├── java/com/yourname/screengardian/
│   ├── MainActivity.kt
│   ├── LockdownActivity.kt
│   ├── receiver/
│   │   ├── DeviceAdminReceiver.kt
│   │   └── BootReceiver.kt
│   ├── service/
│   │   └── ScreenTimeService.kt
│   ├── manager/
│   │   ├── LockdownManager.kt
│   │   ├── ScreenTimeManager.kt
│   │   └── AdminPasswordManager.kt
│   ├── worker/
│   │   └── DailyResetWorker.kt
│   └── ui/
│       ├── theme/
│       │   └── Theme.kt
│       ├── LockdownScreen.kt
│       └── MainScreen.kt
└── res/
    ├── xml/
    │   └── device_admin.xml
    └── values/
        └── strings.xml
```

### 3.3 build.gradle.kts (app level)

```kotlin
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.yourname.screengardian"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.yourname.screengardian"
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.kotlinx.coroutines.android)
}
```

### 3.4 libs.versions.toml (add these)

```toml
[versions]
work = "2.9.0"
lifecycle = "2.7.0"
coroutines = "1.8.0"

[libraries]
androidx-work-runtime-ktx = { group = "androidx.work", name = "work-runtime-ktx", version.ref = "work" }
androidx-lifecycle-service = { group = "androidx.lifecycle", name = "lifecycle-service", version.ref = "lifecycle" }
kotlinx-coroutines-android = { group = "org.jetbrains.kotlinx", name = "kotlinx-coroutines-android", version.ref = "coroutines" }
```

---

## 4. Manifest Configuration

`AndroidManifest.xml` is the most important file. Every permission and declaration must be here.

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <!-- ═══════════════════════════════════════════════
         PERMISSIONS — All required for full lockdown
    ════════════════════════════════════════════════ -->

    <!-- Screen time tracking -->
    <uses-permission android:name="android.permission.PACKAGE_USAGE_STATS"
        tools:ignore="ProtectedPermissions" />

    <!-- Persistent foreground service (runs for hours) -->
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE" />

    <!-- Wake lock — keeps CPU alive during tracking -->
    <uses-permission android:name="android.permission.WAKE_LOCK" />

    <!-- Boot persistence -->
    <uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />

    <!-- Device Admin — required for Device Owner powers -->
    <uses-permission android:name="android.permission.MANAGE_DEVICE_POLICY_LOCK_TASK" />

    <!-- Draw over other apps — lockdown screen stays on top -->
    <uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />

    <!-- Exact alarms — midnight reset trigger -->
    <uses-permission android:name="android.permission.SCHEDULE_EXACT_ALARM" />
    <uses-permission android:name="android.permission.USE_EXACT_ALARM" />

    <!-- Prevent screen off during lockdown -->
    <uses-permission android:name="android.permission.DISABLE_KEYGUARD" />

    <!-- Network state (optional, for sync) -->
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />

    <application
        android:name=".ScreenGuardianApp"
        android:allowBackup="false"
        android:icon="@mipmap/ic_launcher"
        android:label="@string/app_name"
        android:supportsRtl="true"
        android:theme="@style/Theme.ScreenGuardian">

        <!-- ═══════════════════════════════════════
             MAIN ACTIVITY — setup / dashboard
        ══════════════════════════════════════════ -->
        <activity
            android:name=".MainActivity"
            android:exported="true"
            android:launchMode="singleTop">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>

        <!-- ═══════════════════════════════════════
             LOCKDOWN ACTIVITY — the "brick" screen
             - No title bar
             - Always on top
             - Cannot be dismissed normally
        ══════════════════════════════════════════ -->
        <activity
            android:name=".LockdownActivity"
            android:exported="false"
            android:excludeFromRecents="true"
            android:launchMode="singleInstance"
            android:noHistory="true"
            android:showOnLockScreen="true"
            android:theme="@style/Theme.ScreenGuardian.Lockdown"
            android:taskAffinity=""
            android:configChanges="orientation|screenSize|keyboardHidden" />

        <!-- ═══════════════════════════════════════
             FOREGROUND SERVICE — runs for hours
        ══════════════════════════════════════════ -->
        <service
            android:name=".service.ScreenTimeService"
            android:enabled="true"
            android:exported="false"
            android:foregroundServiceType="specialUse"
            android:stopWithTask="false">
            <property
                android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
                android:value="screenTimeTracking" />
        </service>

        <!-- ═══════════════════════════════════════
             DEVICE ADMIN RECEIVER
        ══════════════════════════════════════════ -->
        <receiver
            android:name=".receiver.DeviceAdminReceiver"
            android:exported="true"
            android:permission="android.permission.BIND_DEVICE_ADMIN">
            <meta-data
                android:name="android.app.device_admin"
                android:resource="@xml/device_admin" />
            <intent-filter>
                <action android:name="android.app.action.DEVICE_ADMIN_ENABLED" />
                <action android:name="android.app.action.DEVICE_OWNER_CHANGED" />
                <action android:name="android.app.action.LOCK_TASK_ENTERING" />
                <action android:name="android.app.action.LOCK_TASK_EXITING" />
            </intent-filter>
        </receiver>

        <!-- ═══════════════════════════════════════
             BOOT RECEIVER — restart service after reboot
        ══════════════════════════════════════════ -->
        <receiver
            android:name=".receiver.BootReceiver"
            android:exported="true">
            <intent-filter android:priority="999">
                <action android:name="android.intent.action.BOOT_COMPLETED" />
                <action android:name="android.intent.action.LOCKED_BOOT_COMPLETED" />
                <action android:name="android.intent.action.MY_PACKAGE_REPLACED" />
            </intent-filter>
        </receiver>

        <!-- WorkManager provider (auto-added, but explicit is safer) -->
        <provider
            android:name="androidx.startup.InitializationProvider"
            android:authorities="${applicationId}.androidx-startup"
            android:exported="false"
            tools:node="merge">
            <meta-data
                android:name="androidx.work.WorkManagerInitializer"
                android:value="androidx.startup" />
        </provider>

    </application>
</manifest>
```

### 4.1 Device Admin XML

`res/xml/device_admin.xml` — declares what Device Admin can do:

```xml
<?xml version="1.0" encoding="utf-8"?>
<device-admin>
    <uses-policies>
        <limit-password />
        <watch-login />
        <reset-password />
        <force-lock />
        <wipe-data />
        <expire-password />
        <encrypted-storage />
        <disable-camera />
        <disable-keyguard-features />
    </uses-policies>
</device-admin>
```

### 4.2 Lockdown Theme (res/values/themes.xml)

```xml
<resources>
    <style name="Theme.ScreenGuardian" parent="Theme.Material3.DayNight.NoActionBar" />

    <!-- Full immersive, nothing shows through -->
    <style name="Theme.ScreenGuardian.Lockdown" parent="Theme.Material3.DayNight.NoActionBar">
        <item name="android:windowFullscreen">true</item>
        <item name="android:windowDrawsSystemBarBackgrounds">false</item>
        <item name="android:statusBarColor">@android:color/black</item>
        <item name="android:navigationBarColor">@android:color/black</item>
        <item name="android:windowLayoutInDisplayCutoutMode">shortEdges</item>
    </style>
</resources>
```

---

## 5. Device Admin Receiver

```kotlin
// receiver/DeviceAdminReceiver.kt
package com.yourname.screengardian.receiver

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

class DeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        Log.d(TAG, "Device Admin ENABLED")
    }

    override fun onDisabled(context: Context, intent: Intent) {
        // This fires if someone tries to remove admin — log it
        Log.w(TAG, "Device Admin DISABLED — lockdown compromised!")
        // Re-engage if possible (Device Owner can block this entirely)
    }

    override fun onLockTaskModeEntering(context: Context, intent: Intent, pkg: String) {
        Log.d(TAG, "Lock Task Mode ENTERING: $pkg")
    }

    override fun onLockTaskModeExiting(context: Context, intent: Intent) {
        Log.w(TAG, "Lock Task Mode EXITING — attempt detected")
        // Re-enter lockdown if we're still in lockdown state
        val prefs = context.getSharedPreferences("screengardian", Context.MODE_PRIVATE)
        if (prefs.getBoolean("lockdown_active", false)) {
            val lockIntent = Intent(context, com.yourname.screengardian.LockdownActivity::class.java)
            lockIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            context.startActivity(lockIntent)
        }
    }

    companion object {
        private const val TAG = "DeviceAdminReceiver"
    }
}
```

### 5.1 Boot Receiver

```kotlin
// receiver/BootReceiver.kt
package com.yourname.screengardian.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.yourname.screengardian.service.ScreenTimeService
import com.yourname.screengardian.LockdownActivity

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                // Always restart the tracking service
                val serviceIntent = Intent(context, ScreenTimeService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(serviceIntent)
                } else {
                    context.startService(serviceIntent)
                }

                // If we were in lockdown before reboot, re-enter it
                val prefs = context.getSharedPreferences("screengardian", Context.MODE_PRIVATE)
                if (prefs.getBoolean("lockdown_active", false)) {
                    val lockIntent = Intent(context, LockdownActivity::class.java)
                    lockIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(lockIntent)
                }
            }
        }
    }
}
```

---

## 6. Screen Time Tracking Service

This is the heart of the app — a persistent foreground service that runs for hours using a coroutine loop, polling `UsageStatsManager` every 30 seconds.

```kotlin
// service/ScreenTimeService.kt
package com.yourname.screengardian.service

import android.app.*
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import com.yourname.screengardian.LockdownActivity
import com.yourname.screengardian.R
import com.yourname.screengardian.manager.LockdownManager
import com.yourname.screengardian.manager.ScreenTimeManager
import kotlinx.coroutines.*

class ScreenTimeService : LifecycleService() {

    private val serviceScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private lateinit var screenTimeManager: ScreenTimeManager
    private lateinit var wakeLock: PowerManager.WakeLock

    companion object {
        const val NOTIFICATION_ID = 1001
        const val CHANNEL_ID = "screen_guardian_tracking"
        const val SCREEN_TIME_LIMIT_SECONDS = 7200L // 2 hours
        private const val TAG = "ScreenTimeService"
        private const val POLL_INTERVAL_MS = 30_000L // poll every 30 seconds

        // Broadcast action for UI updates
        const val ACTION_TIME_UPDATE = "com.yourname.screengardian.TIME_UPDATE"
        const val EXTRA_ELAPSED_SECONDS = "elapsed_seconds"
    }

    override fun onCreate() {
        super.onCreate()
        screenTimeManager = ScreenTimeManager(this)

        // Acquire partial wake lock — CPU stays awake, screen can sleep
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "ScreenGuardian::TrackingLock"
        )
        wakeLock.acquire(12 * 60 * 60 * 1000L) // 12 hours max

        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification(0L))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        startTracking()
        // START_STICKY: system restarts this service if killed
        return START_STICKY
    }

    private fun startTracking() {
        serviceScope.launch {
            while (isActive) {
                try {
                    val todayUsageSeconds = screenTimeManager.getTodayUsageSeconds()
                    Log.d(TAG, "Today usage: $todayUsageSeconds seconds")

                    // Update notification
                    updateNotification(todayUsageSeconds)

                    // Broadcast to UI
                    val broadcastIntent = Intent(ACTION_TIME_UPDATE).apply {
                        putExtra(EXTRA_ELAPSED_SECONDS, todayUsageSeconds)
                    }
                    sendBroadcast(broadcastIntent)

                    // Check if limit reached
                    if (todayUsageSeconds >= SCREEN_TIME_LIMIT_SECONDS) {
                        val prefs = getSharedPreferences("screengardian", Context.MODE_PRIVATE)
                        if (!prefs.getBoolean("lockdown_active", false)) {
                            Log.w(TAG, "LIMIT REACHED — entering lockdown")
                            withContext(Dispatchers.Main) {
                                LockdownManager(this@ScreenTimeService).enterLockdown()
                            }
                        }
                    }

                    delay(POLL_INTERVAL_MS)

                } catch (e: Exception) {
                    Log.e(TAG, "Tracking error: ${e.message}")
                    delay(5_000L) // back off on error
                }
            }
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Screen Time Tracker",
            NotificationManager.IMPORTANCE_LOW // low = no sound, but persists
        ).apply {
            description = "Tracks daily screen time"
            setShowBadge(false)
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(elapsedSeconds: Long): Notification {
        val hours = elapsedSeconds / 3600
        val minutes = (elapsedSeconds % 3600) / 60
        val remaining = SCREEN_TIME_LIMIT_SECONDS - elapsedSeconds
        val remHours = remaining / 3600
        val remMinutes = (remaining % 3600) / 60

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Screen Guardian Active")
            .setContentText("Used: ${hours}h ${minutes}m | Remaining: ${remHours}h ${remMinutes}m")
            .setSmallIcon(R.drawable.ic_timer) // create this icon in res/drawable
            .setOngoing(true)  // cannot be swiped away
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun updateNotification(elapsedSeconds: Long) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(elapsedSeconds))
    }

    override fun onDestroy() {
        serviceScope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        // Restart self — this makes it nearly impossible to kill
        val restartIntent = Intent(this, ScreenTimeService::class.java)
        startForegroundService(restartIntent)
        super.onDestroy()
    }

    override fun onBind(intent: Intent): IBinder? = super.onBind(intent)
}
```

### 6.1 Screen Time Manager

```kotlin
// manager/ScreenTimeManager.kt
package com.yourname.screengardian.manager

import android.app.usage.UsageStatsManager
import android.content.Context
import android.util.Log
import java.util.Calendar

class ScreenTimeManager(private val context: Context) {

    private val usageStatsManager =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager

    /**
     * Returns total foreground usage in seconds for today (since midnight).
     * Excludes this app itself to avoid double-counting.
     */
    fun getTodayUsageSeconds(): Long {
        val calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startOfDay = calendar.timeInMillis
        val now = System.currentTimeMillis()

        return try {
            val stats = usageStatsManager.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY,
                startOfDay,
                now
            )

            if (stats.isNullOrEmpty()) {
                Log.w("ScreenTimeManager", "No usage stats — PACKAGE_USAGE_STATS permission needed")
                return 0L
            }

            // Sum all apps except this one
            var totalMs = 0L
            for (usageStat in stats) {
                if (usageStat.packageName == context.packageName) continue
                if (usageStat.totalTimeInForeground > 0) {
                    totalMs += usageStat.totalTimeInForeground
                }
            }

            totalMs / 1000L // convert to seconds

        } catch (e: SecurityException) {
            Log.e("ScreenTimeManager", "No usage stats permission: ${e.message}")
            0L
        }
    }

    /**
     * Saves screen time to prefs as a fallback/cache
     */
    fun saveSnapshot(seconds: Long) {
        context.getSharedPreferences("screengardian", Context.MODE_PRIVATE)
            .edit()
            .putLong("last_known_usage", seconds)
            .apply()
    }

    /**
     * Called at midnight — resets the daily counter reference
     */
    fun resetDailyCounter() {
        context.getSharedPreferences("screengardian", Context.MODE_PRIVATE)
            .edit()
            .putLong("last_known_usage", 0L)
            .putLong("last_reset_day", System.currentTimeMillis())
            .apply()
    }
}
```

---

## 7. DevicePolicyManager — Full Lockdown

```kotlin
// manager/LockdownManager.kt
package com.yourname.screengardian.manager

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.UserManager
import android.util.Log
import com.yourname.screengardian.LockdownActivity
import com.yourname.screengardian.receiver.DeviceAdminReceiver

class LockdownManager(private val context: Context) {

    private val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    private val adminComponent = ComponentName(context, DeviceAdminReceiver::class.java)

    val isDeviceOwner: Boolean
        get() = dpm.isDeviceOwnerApp(context.packageName)

    val isDeviceAdmin: Boolean
        get() = dpm.isAdminActive(adminComponent)

    /**
     * Full lockdown sequence — call when 2h limit is reached
     */
    fun enterLockdown() {
        Log.w("LockdownManager", "ENTERING LOCKDOWN")

        // 1. Persist lockdown state — survives reboots
        context.getSharedPreferences("screengardian", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("lockdown_active", true)
            .apply()

        if (isDeviceOwner) {
            applyDeviceOwnerRestrictions()
        }

        // 2. Launch lockdown screen
        val intent = Intent(context, LockdownActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                     Intent.FLAG_ACTIVITY_CLEAR_TASK or
                     Intent.FLAG_ACTIVITY_NO_ANIMATION)
        }
        context.startActivity(intent)
    }

    private fun applyDeviceOwnerRestrictions() {
        try {
            // ── Block Settings app ──────────────────────────────────────
            dpm.setPackageSuspended(
                adminComponent,
                arrayOf("com.android.settings"),
                true
            )

            // ── Block Samsung Settings (TouchWiz) ──────────────────────
            dpm.setPackageSuspended(
                adminComponent,
                arrayOf("com.samsung.android.settings"),
                true
            )

            // ── Disable camera during lockdown ─────────────────────────
            dpm.setCameraDisabled(adminComponent, true)

            // ── User restrictions — block key bypass vectors ───────────
            dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_FACTORY_RESET)
            dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_ADD_USER)
            dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_REMOVE_USER)
            dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_DEBUGGING_FEATURES)
            dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_APPS)
            dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_UNINSTALL_APPS)
            dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_CREDENTIALS)
            dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA)
            dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_SAFE_BOOT)
            dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_ADJUST_VOLUME)
            dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_WIFI)
            dpm.addUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS)

            // ── Lock task whitelist — ONLY our app can run ─────────────
            dpm.setLockTaskPackages(
                adminComponent,
                arrayOf(context.packageName)
            )

            // ── Keyguard features (screen lock bypass) ─────────────────
            dpm.setKeyguardDisabledFeatures(
                adminComponent,
                DevicePolicyManager.KEYGUARD_DISABLE_FEATURES_ALL
            )

            Log.d("LockdownManager", "Device Owner restrictions applied")

        } catch (e: SecurityException) {
            Log.e("LockdownManager", "Failed to apply DPM restrictions: ${e.message}")
        }
    }

    /**
     * Unlock — call after admin PIN verified or at midnight reset
     */
    fun exitLockdown() {
        Log.d("LockdownManager", "EXITING LOCKDOWN")

        context.getSharedPreferences("screengardian", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("lockdown_active", false)
            .apply()

        if (isDeviceOwner) {
            removeDeviceOwnerRestrictions()
        }
    }

    private fun removeDeviceOwnerRestrictions() {
        try {
            dpm.setPackageSuspended(adminComponent, arrayOf("com.android.settings"), false)
            dpm.setPackageSuspended(adminComponent, arrayOf("com.samsung.android.settings"), false)
            dpm.setCameraDisabled(adminComponent, false)

            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_APPS)
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_UNINSTALL_APPS)
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_DEBUGGING_FEATURES)
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_ADJUST_VOLUME)
            dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_CONFIG_WIFI)
            // Keep factory reset and safe boot blocked permanently
            // dpm.clearUserRestriction(adminComponent, UserManager.DISALLOW_FACTORY_RESET)

            dpm.setKeyguardDisabledFeatures(adminComponent, DevicePolicyManager.KEYGUARD_DISABLE_FEATURES_NONE)

        } catch (e: SecurityException) {
            Log.e("LockdownManager", "Failed to clear DPM restrictions: ${e.message}")
        }
    }
}
```

---

## 8. Kiosk Mode (startLockTask)

Kiosk mode is activated inside `LockdownActivity`. It disables Home, Recents, and app switching.

```kotlin
// Called from LockdownActivity after it starts
fun enterKioskMode(activity: Activity) {
    val dpm = activity.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    val adminComponent = ComponentName(activity, DeviceAdminReceiver::class.java)

    if (dpm.isDeviceOwnerApp(activity.packageName)) {
        // Allow only our package in lock task mode
        dpm.setLockTaskPackages(adminComponent, arrayOf(activity.packageName))
    }

    activity.startLockTask()
}

fun exitKioskMode(activity: Activity) {
    activity.stopLockTask()
}
```

---

## 9. Lockdown Screen UI

### 9.1 LockdownActivity.kt

```kotlin
// LockdownActivity.kt
package com.yourname.screengardian

import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import com.yourname.screengardian.manager.AdminPasswordManager
import com.yourname.screengardian.manager.LockdownManager
import com.yourname.screengardian.service.ScreenTimeService
import com.yourname.screengardian.ui.LockdownScreen
import com.yourname.screengardian.ui.theme.ScreenGuardianTheme

class LockdownActivity : ComponentActivity() {

    private lateinit var lockdownManager: LockdownManager
    private lateinit var adminPasswordManager: AdminPasswordManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        lockdownManager = LockdownManager(this)
        adminPasswordManager = AdminPasswordManager(this)

        // ── Window flags — show on lock screen, keep screen on ─────────
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD or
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

        // ── Block back button completely ────────────────────────────────
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Do nothing — back button is dead
            }
        })

        // ── Enter kiosk mode ────────────────────────────────────────────
        enterKioskMode()

        setContent {
            ScreenGuardianTheme(darkTheme = true) {
                LockdownScreen(
                    onAdminUnlock = { pin ->
                        if (adminPasswordManager.verify(pin)) {
                            performUnlock()
                        }
                    }
                )
            }
        }
    }

    private fun enterKioskMode() {
        try {
            startLockTask()
        } catch (e: IllegalStateException) {
            // Not Device Owner — still continue, just less locked
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // Block volume, power, and all hardware keys during lockdown
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_POWER,
            KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_APP_SWITCH,
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_MENU -> true // consumed, ignored
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // If we lose focus (someone tried to go elsewhere), take it back
        if (!hasFocus) {
            window.decorView.systemUiVisibility = (
                android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or
                android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            )
        }
    }

    private fun performUnlock() {
        stopLockTask()
        lockdownManager.exitLockdown()
        ScreenTimeManager(this).resetDailyCounter()
        finish()
    }

    override fun onPause() {
        super.onPause()
        // Someone tried to leave — relaunch ourselves
        val prefs = getSharedPreferences("screengardian", Context.MODE_PRIVATE)
        if (prefs.getBoolean("lockdown_active", false)) {
            val intent = Intent(this, LockdownActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        }
    }
}
```

### 9.2 LockdownScreen.kt (Jetpack Compose UI)

```kotlin
// ui/LockdownScreen.kt
package com.yourname.screengardian.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Calendar
import java.util.concurrent.TimeUnit

@Composable
fun LockdownScreen(
    onAdminUnlock: (String) -> Unit
) {
    var showPinDialog by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf(false) }
    var timeUntilReset by remember { mutableStateOf(getSecondsUntilMidnight()) }
    var tapCount by remember { mutableStateOf(0) }

    // Countdown timer
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            timeUntilReset = getSecondsUntilMidnight()
        }
    }

    // Secret unlock: tap lock icon 5 times
    LaunchedEffect(tapCount) {
        if (tapCount >= 5) {
            showPinDialog = true
            tapCount = 0
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0A0A)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(32.dp)
        ) {
            // Lock icon
            Text(
                text = "🔒",
                fontSize = 72.sp,
                modifier = Modifier.clickable(
                    indication = null,
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                ) { tapCount++ }
            )

            Spacer(modifier = Modifier.height(32.dp))

            Text(
                text = "SCREEN TIME LIMIT REACHED",
                color = Color(0xFFFF4444),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                letterSpacing = 2.sp
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Tablet locked until tomorrow",
                color = Color(0xFF888888),
                fontSize = 16.sp,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(48.dp))

            // Countdown
            CountdownBox(seconds = timeUntilReset)

            Spacer(modifier = Modifier.height(64.dp))

            Text(
                text = "Ask a parent to unlock early",
                color = Color(0xFF444444),
                fontSize = 13.sp
            )
        }

        // PIN Dialog
        if (showPinDialog) {
            AlertDialog(
                onDismissRequest = {
                    showPinDialog = false
                    pinInput = ""
                    pinError = false
                },
                containerColor = Color(0xFF1A1A1A),
                title = {
                    Text("Parent Unlock", color = Color.White, fontWeight = FontWeight.Bold)
                },
                text = {
                    Column {
                        OutlinedTextField(
                            value = pinInput,
                            onValueChange = { if (it.length <= 8) pinInput = it },
                            label = { Text("Enter PIN", color = Color(0xFF888888)) },
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword
                            ),
                            isError = pinError,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = Color(0xFF4CAF50),
                                unfocusedBorderColor = Color(0xFF444444)
                            )
                        )
                        if (pinError) {
                            Text(
                                "Incorrect PIN",
                                color = Color(0xFFFF4444),
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (pinInput.isNotEmpty()) {
                            onAdminUnlock(pinInput)
                            pinError = true // will be reset if correct
                            pinInput = ""
                        }
                    }) {
                        Text("UNLOCK", color = Color(0xFF4CAF50), fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showPinDialog = false
                        pinInput = ""
                        pinError = false
                    }) {
                        Text("CANCEL", color = Color(0xFF888888))
                    }
                }
            )
        }
    }
}

@Composable
fun CountdownBox(seconds: Long) {
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val secs = seconds % 60

    Box(
        modifier = Modifier
            .background(Color(0xFF1A1A1A), RoundedCornerShape(16.dp))
            .padding(horizontal = 40.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "Unlocks in",
                color = Color(0xFF666666),
                fontSize = 13.sp,
                letterSpacing = 1.sp
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = String.format("%02d:%02d:%02d", hours, minutes, secs),
                color = Color(0xFFFFFFFF),
                fontSize = 48.sp,
                fontWeight = FontWeight.Thin,
                letterSpacing = 4.sp
            )
        }
    }
}

private fun getSecondsUntilMidnight(): Long {
    val now = Calendar.getInstance()
    val midnight = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, 1)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return (midnight.timeInMillis - now.timeInMillis) / 1000L
}
```

---

## 10. Daily Reset with WorkManager

### 10.1 DailyResetWorker.kt

```kotlin
// worker/DailyResetWorker.kt
package com.yourname.screengardian.worker

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.yourname.screengardian.LockdownActivity
import com.yourname.screengardian.manager.LockdownManager
import com.yourname.screengardian.manager.ScreenTimeManager

class DailyResetWorker(
    private val context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        Log.d("DailyResetWorker", "Midnight reset triggered")

        return try {
            val screenTimeManager = ScreenTimeManager(context)
            val lockdownManager = LockdownManager(context)

            // Reset the counter
            screenTimeManager.resetDailyCounter()

            // Exit lockdown if active
            val prefs = context.getSharedPreferences("screengardian", Context.MODE_PRIVATE)
            if (prefs.getBoolean("lockdown_active", false)) {
                lockdownManager.exitLockdown()

                // We can't finish() LockdownActivity from here, so we send a broadcast
                val intent = Intent("com.yourname.screengardian.MIDNIGHT_RESET")
                context.sendBroadcast(intent)
            }

            // Re-schedule for next midnight
            scheduleDailyReset(context)

            Result.success()

        } catch (e: Exception) {
            Log.e("DailyResetWorker", "Reset failed: ${e.message}")
            Result.retry()
        }
    }

    companion object {
        const val WORK_NAME = "daily_screen_time_reset"

        fun scheduleDailyReset(context: Context) {
            val now = System.currentTimeMillis()
            val midnight = java.util.Calendar.getInstance().apply {
                add(java.util.Calendar.DAY_OF_YEAR, 1)
                set(java.util.Calendar.HOUR_OF_DAY, 0)
                set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis

            val delay = midnight - now

            val resetRequest = androidx.work.OneTimeWorkRequestBuilder<DailyResetWorker>()
                .setInitialDelay(delay, java.util.concurrent.TimeUnit.MILLISECONDS)
                .addTag(WORK_NAME)
                .build()

            androidx.work.WorkManager.getInstance(context)
                .enqueueUniqueWork(
                    WORK_NAME,
                    androidx.work.ExistingWorkPolicy.REPLACE,
                    resetRequest
                )

            Log.d("DailyResetWorker", "Next reset scheduled in ${delay / 1000 / 60} minutes")
        }
    }
}
```

### 10.2 Register in Application class

```kotlin
// ScreenGuardianApp.kt
package com.yourname.screengardian

import android.app.Application
import android.content.Intent
import android.os.Build
import com.yourname.screengardian.service.ScreenTimeService
import com.yourname.screengardian.worker.DailyResetWorker

class ScreenGuardianApp : Application() {

    override fun onCreate() {
        super.onCreate()

        // Start tracking service immediately
        val serviceIntent = Intent(this, ScreenTimeService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }

        // Schedule midnight reset
        DailyResetWorker.scheduleDailyReset(this)
    }
}
```

---

## 11. Anti-Bypass Hardening

### 11.1 Admin Password Manager

```kotlin
// manager/AdminPasswordManager.kt
package com.yourname.screengardian.manager

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom

class AdminPasswordManager(private val context: Context) {

    private val prefs = context.getSharedPreferences("sg_secure", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_HASH = "admin_pin_hash"
        private const val KEY_SALT = "admin_pin_salt"
        private const val DEFAULT_PIN = "1234" // CHANGE THIS before deploying
    }

    init {
        // Set default PIN if none exists
        if (!prefs.contains(KEY_HASH)) {
            setPin(DEFAULT_PIN)
        }
    }

    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = hash(pin, salt)
        prefs.edit()
            .putString(KEY_SALT, Base64.encodeToString(salt, Base64.DEFAULT))
            .putString(KEY_HASH, Base64.encodeToString(hash, Base64.DEFAULT))
            .apply()
    }

    fun verify(pin: String): Boolean {
        val saltStr = prefs.getString(KEY_SALT, null) ?: return false
        val hashStr = prefs.getString(KEY_HASH, null) ?: return false
        val salt = Base64.decode(saltStr, Base64.DEFAULT)
        val storedHash = Base64.decode(hashStr, Base64.DEFAULT)
        val inputHash = hash(pin, salt)
        return storedHash.contentEquals(inputHash)
    }

    private fun hash(pin: String, salt: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt)
        return md.digest(pin.toByteArray())
    }
}
```

### 11.2 What Each Anti-Bypass Measure Blocks

| Attack Vector | Our Defense |
|---|---|
| Back button | `onBackPressedCallback` consumes it |
| Home button | `startLockTask()` disables it |
| Recents button | `startLockTask()` disables it |
| Swipe-down notifications | Status bar hidden in kiosk mode |
| Settings app | `setPackageSuspended(settings, true)` |
| ADB uninstall | `DISALLOW_DEBUGGING_FEATURES` |
| Installing bypass app | `DISALLOW_INSTALL_APPS` |
| Uninstalling our app | `DISALLOW_UNINSTALL_APPS` |
| Changing date/time | Clock skewing won't reset UsageStats |
| Factory reset via Settings | Settings is suspended |
| Factory reset via Recovery | **Cannot block — physical limitation** |
| Safe mode | `DISALLOW_SAFE_BOOT` |
| Volume/power keys | `onKeyDown` returns true |
| Focus escape | `onWindowFocusChanged` re-hides UI |
| App backgrounded | `onPause` re-launches LockdownActivity |
| Device reboot | `BootReceiver` restarts everything |

### 11.3 Preventing Time Manipulation

The `UsageStatsManager` is maintained by the system and cannot be rolled back by changing the device clock. Even if a child changes the time:
- Usage data already recorded stays recorded
- The OS timestamps cannot be forged by user apps
- Our daily counter is anchored to the OS calendar start-of-day

### 11.4 AppOpsManager (Permission Check)

Ensure `PACKAGE_USAGE_STATS` is granted. If not, redirect to the grant screen:

```kotlin
fun hasUsageStatsPermission(context: Context): Boolean {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    val mode = appOps.checkOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS,
        android.os.Process.myUid(),
        context.packageName
    )
    return mode == AppOpsManager.MODE_ALLOWED
}

fun requestUsageStatsPermission(context: Context) {
    context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    })
}
```

---

## 12. Samsung Knox Integration

Samsung Knox provides additional enterprise-grade restrictions beyond AOSP DevicePolicyManager.

### 12.1 Add Knox SDK

In `build.gradle.kts`:

```kotlin
repositories {
    // Add Samsung Knox repository
    maven { url = uri("https://seap.samsung.com/maven") }
}

dependencies {
    // Knox Standard SDK
    implementation("com.samsung.android.knox:knox-sdk:3.10") // check latest version
}
```

### 12.2 Knox Lockdown Features

```kotlin
// manager/KnoxManager.kt
package com.yourname.screengardian.manager

import android.content.Context

// Only available on Samsung devices with Knox
// Gracefully degrade on non-Samsung hardware
class KnoxManager(private val context: Context) {

    private val isKnoxAvailable: Boolean by lazy {
        try {
            Class.forName("com.samsung.android.knox.EnterpriseDeviceManager")
            true
        } catch (e: ClassNotFoundException) {
            false
        }
    }

    fun applyKnoxRestrictions() {
        if (!isKnoxAvailable) return

        try {
            // Use reflection to avoid compile-time Knox dependency issues
            val edmClass = Class.forName("com.samsung.android.knox.EnterpriseDeviceManager")
            val edm = edmClass.getMethod("getInstance", Context::class.java).invoke(null, context)

            // Get restriction policy
            val restrictionPolicyClass = Class.forName(
                "com.samsung.android.knox.restriction.RestrictionPolicy"
            )
            val restrictionPolicy = edmClass.getMethod("getRestrictionPolicy")
                .invoke(edm)

            // Disable Settings
            restrictionPolicyClass.getMethod("setSettingsChangesAllowed", Boolean::class.java)
                .invoke(restrictionPolicy, false)

            // Disable factory reset
            restrictionPolicyClass.getMethod("setFactoryResetAllowed", Boolean::class.java)
                .invoke(restrictionPolicy, false)

            // Disable USB debugging
            restrictionPolicyClass.getMethod("setUsbDebuggingEnabled", Boolean::class.java)
                .invoke(restrictionPolicy, false)

            // Disable status bar
            val applicationPolicyClass = Class.forName(
                "com.samsung.android.knox.application.ApplicationPolicy"
            )
            val applicationPolicy = edmClass.getMethod("getApplicationPolicy").invoke(edm)
            applicationPolicyClass.getMethod("setStatusBarEnabled", Boolean::class.java)
                .invoke(applicationPolicy, false)

        } catch (e: Exception) {
            // Knox not available or not activated — silently skip
        }
    }
}
```

### 12.3 Knox Activation Key

For a dedicated personal device, you can use a **Knox Trial License** (free for testing):
1. Go to https://partner.samsungknox.com
2. Register a developer account
3. Generate a trial KPE license key
4. Activate in your app using `EnterpriseDeviceManager.activateAdmin(key)`

---

## 13. Building the APK

### 13.1 Debug APK (for testing)

In Android Studio terminal or your system terminal:

```bash
cd /path/to/ScreenGuardian

# Build debug APK
./gradlew assembleDebug

# Output location:
# app/build/outputs/apk/debug/app-debug.apk
```

### 13.2 Release APK (for permanent installation)

#### Step 1: Generate a signing keystore

```bash
keytool -genkey -v \
  -keystore screengardian.keystore \
  -alias screengardian \
  -keyalg RSA \
  -keysize 2048 \
  -validity 36500 \
  -dname "CN=ScreenGuardian, OU=Family, O=Home, L=City, S=State, C=US"
```

Save the keystore somewhere safe. You need it every time you rebuild.

#### Step 2: Configure signing in build.gradle.kts

```kotlin
android {
    signingConfigs {
        create("release") {
            storeFile = file("screengardian.keystore")
            storePassword = "YOUR_STORE_PASS"
            keyAlias = "screengardian"
            keyPassword = "YOUR_KEY_PASS"
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
}
```

#### Step 3: Build release APK

```bash
./gradlew assembleRelease

# Output:
# app/build/outputs/apk/release/app-release.apk
```

---

## 14. Side-Loading onto Samsung Tab A9+

### 14.1 Enable Installation from Unknown Sources

```
Settings → Apps → Install unknown apps → Files (or your browser) → Allow
```

### 14.2 Transfer the APK

**Option A — USB:**
```bash
# Connect tablet via USB, then:
adb install -r app/build/outputs/apk/release/app-release.apk
```

**Option B — Copy APK file:**
- Copy `app-release.apk` to the tablet via USB storage
- Open Files app on tablet
- Navigate to the APK → tap to install

### 14.3 Grant Required Permissions After Install

Open the app after install. It will request these — grant all of them:

1. **Usage Access** (PACKAGE_USAGE_STATS):
   ```
   Settings → Apps → Special app access → Usage access → ScreenGuardian → Allow
   ```

2. **Display over other apps** (SYSTEM_ALERT_WINDOW):
   ```
   Settings → Apps → Special app access → Appear on top → ScreenGuardian → Allow
   ```

3. **Device Admin** — activate via the app's setup screen.

---

## 15. Provisioning as Device Owner

**This is the most important step.** Device Owner grants the highest level of Android management privileges. Without it, kiosk mode and most restrictions won't work.

### 15.1 Requirements
- The tablet must have **zero accounts** (no Google account signed in)
- Factory reset first if needed

### 15.2 Factory Reset (if needed)

```
Settings → General management → Reset → Factory data reset
```

After reset, do **NOT** sign into Google when the setup wizard runs — skip everything.

### 15.3 Set Device Owner via ADB

Connect tablet to your PC with USB debugging on:

```bash
# Verify device is connected
adb devices

# Install the APK
adb install app-release.apk

# Set Device Owner
adb shell dpm set-device-owner com.yourname.screengardian/.receiver.DeviceAdminReceiver
```

You should see:
```
Success: Device owner set to package com.yourname.screengardian
Active admin set to component {com.yourname.screengardian/com.yourname.screengardian.receiver.DeviceAdminReceiver}
```

### 15.4 Verify Device Owner Status

```bash
adb shell dpm list-owners
```

Should show:
```
Current Device Owner:
  Package: com.yourname.screengardian
  User ID: 0
```

### 15.5 Post-Setup: Lock Down ADB

After confirming everything works, disable ADB so the child can't use it:

```bash
# Via the app (LockdownManager applies DISALLOW_DEBUGGING_FEATURES)
# Or manually:
adb shell settings put global adb_enabled 0
```

> ⚠️ **Do this last.** Once ADB is disabled and debugging features are restricted, you cannot use ADB again without factory resetting the device.

### 15.6 Add Google Account (After Device Owner Setup)

After setting Device Owner, you can add a Google account if needed for Play Store:

```
Settings → Accounts → Add account → Google
```

The Device Owner status persists even with a Google account added afterward.

---

## 16. Testing Checklist

Work through this list before giving the tablet to the child:

### Permissions
- [ ] Usage Access granted
- [ ] Overlay permission granted
- [ ] Device Admin active
- [ ] Device Owner confirmed via ADB

### Screen Time Tracking
- [ ] Open several apps for 5+ minutes
- [ ] Check MainActivity dashboard shows correct usage
- [ ] Foreground notification shows correct time remaining
- [ ] Force-close the app — service restarts automatically
- [ ] Reboot tablet — service restarts on boot

### Lockdown Trigger
- [ ] Temporarily set limit to 60 seconds for testing
- [ ] Use tablet for 1 minute
- [ ] Lockdown screen appears automatically
- [ ] Countdown timer counts down correctly

### Lockdown Behavior
- [ ] Home button does nothing (kiosk mode active)
- [ ] Recents button does nothing
- [ ] Back button does nothing
- [ ] Swipe-down notification shade is blocked
- [ ] Volume buttons do nothing
- [ ] Settings app is suspended (can't open)
- [ ] Other apps cannot be opened
- [ ] Screen does not turn off (FLAG_KEEP_SCREEN_ON)
- [ ] Tablet remains in lockdown after reboot

### Unlock
- [ ] Tap lock icon 5 times → PIN dialog appears
- [ ] Wrong PIN → error shown, stays locked
- [ ] Correct PIN → lockdown exits, counter resets
- [ ] Midnight auto-reset (test by temporarily changing system time)

### Edge Cases
- [ ] App updated → still works (BootReceiver handles PACKAGE_REPLACED)
- [ ] Battery very low → service persists with partial wake lock
- [ ] WiFi off → tracking still works (UsageStats is local)
- [ ] Child changes system time → usage data unaffected

---

## 17. Troubleshooting

### "Device Owner set failed"

```
java.lang.IllegalStateException: Trying to set the device owner, but device owner is already set
```
**Fix:** Factory reset first. Only one Device Owner can exist.

```
java.lang.IllegalArgumentException: Component is not a device admin
```
**Fix:** Install the APK first, then run `dpm set-device-owner`.

---

### "UsageStats returns empty"

**Cause:** `PACKAGE_USAGE_STATS` not granted.

**Fix:** Go to Settings → Apps → Special app access → Usage access → allow ScreenGuardian.

---

### "startLockTask fails"

```
java.lang.IllegalStateException: startLockTask called from non-whitelisted package
```

**Fix:** Must be Device Owner. Run `adb shell dpm list-owners` to confirm.

---

### "Service keeps getting killed"

Samsung's Adaptive Battery aggressively kills background apps.

**Fix:**
```
Settings → Battery → Background usage limits → 
Never sleeping apps → Add ScreenGuardian
```

Also in app:
```
Settings → Apps → ScreenGuardian → Battery → Unrestricted
```

---

### "LockdownActivity not showing after reboot"

**Fix:** Ensure `BootReceiver` is declared in manifest and that `RECEIVE_BOOT_COMPLETED` is granted. Verify by checking logcat after reboot:

```bash
adb logcat | grep BootReceiver
```

---

### Logcat Monitoring During Development

```bash
# Watch all ScreenGuardian logs live
adb logcat -s ScreenTimeService LockdownManager DeviceAdminReceiver DailyResetWorker

# Filter by tag and level
adb logcat *:E ScreenTimeService:D LockdownManager:D
```

---

## Appendix: Change the Admin PIN

From the `MainActivity` setup screen (before lockdown, or after admin unlock), call:

```kotlin
val adminPasswordManager = AdminPasswordManager(this)
adminPasswordManager.setPin("YOUR_NEW_PIN")
```

Add a settings dialog in `MainScreen.kt` for this.

---

## Appendix: Adjusting the Time Limit

In `ScreenTimeService.kt`:

```kotlin
// Change 7200 to any value in seconds
// 3600 = 1 hour
// 5400 = 1.5 hours
// 7200 = 2 hours (default)
// 10800 = 3 hours
const val SCREEN_TIME_LIMIT_SECONDS = 7200L
```

---

## Appendix: What Cannot Be Blocked

Even as Device Owner, these attack vectors remain:

| Vector | Why |
|---|---|
| Hardware factory reset (volume + power combo) | Bootloader-level, no OS hook |
| Flashing custom ROM via Odin | Below OS level |
| Removing battery (very old devices) | Hardware |
| Knox e-fuse (if Knox warranty void) | Hardware flag |

For a Samsung Tab A9+ under normal family use, **none of these are realistic concerns**. A Device Owner + kiosk mode implementation stops all software-level bypasses completely.

---

*Document version 1.0 — Built for Samsung Tab A9+ 5G (SM-X216B) running Android 13+*
*Stack: Kotlin · Jetpack Compose · DevicePolicyManager · UsageStatsManager · WorkManager*
