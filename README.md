# ScreenGuardian — Screen Time Lockdown for Samsung Tab A9+

A parental control app that enforces a daily screen time limit on an Android
tablet. When the limit is reached, the device enters full **lockdown mode** —
a black screen that cannot be dismissed, bypassed, or escaped until midnight
or until a parent enters their PIN.

Built for **Samsung Tab A9+ 5G (SM-X216B)** running Android 13+.

---

## How It Works

```
NORMAL MODE                          LOCKDOWN MODE
────────────                         ────────────
ScreenTimeService polls               Black fullscreen overlay
UsageStatsManager every 30s           No Home / Back / Recents
                                      Camera disabled
Usage >= 2 hours?  ────────►         Settings suspended
                  enterLockdown()     App installs blocked
                                      PIN dialog (tap lock 5x)
                                      Auto-unlock at midnight
```

---

## Prerequisites

- Samsung Tab A9+ 5G (or any Android 9+ tablet)
- USB-C cable
- Mac or PC with:
  - Java 17 JDK
  - Android SDK (Platform 35, Build Tools 35.0.0)
  - ADB (Android Debug Bridge)

---

## Quick Start (One-Command Build)

### On Mac (with Homebrew)

```bash
# Install JDK 17 and Android tools (one-time)
brew install openjdk@17
brew install --cask android-commandlinetools android-platform-tools

# Set up environment
export JAVA_HOME="/opt/homebrew/opt/openjdk@17"
export ANDROID_HOME="/opt/homebrew/share/android-commandlinetools"

# Accept SDK licenses and install platform/build-tools
yes | sdkmanager --sdk_root="$ANDROID_HOME" "platforms;android-35" "build-tools;35.0.0"
```

### Build the APK

```bash
cd /path/to/Screentimelockdown

# Debug APK (quick, for testing)
./gradlew assembleDebug
# Output: app/build/outputs/apk/debug/app-debug.apk

# Release APK (signed, for permanent install)
./gradlew assembleRelease
# Output: app/build/outputs/apk/release/app-release.apk
```

---

## Setting Up the Tablet

### Step 1: Enable Developer Options

On the tablet:
```
Settings → About tablet → Tap "Build number" 7 times
Settings → Developer Options → USB Debugging → ON
Settings → Developer Options → Install via USB → ON
```

### Step 2: Install the APK

Connect the tablet to your computer via USB:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Step 3: Grant Permissions

Open **ScreenGuardian** on the tablet. The dashboard will show 4 permission
status items. Tap "Grant" on each:

1. **Usage Access** — Settings → Special app access → Usage access → ScreenGuardian → Allow
2. **Display Over Apps** — Settings → Special app access → Appear on top → ScreenGuardian → Allow
3. **Device Admin** — System dialog → Activate
4. **Device Owner** — requires ADB command (Step 4 below)

### Step 4: Set Up Device Owner (CRITICAL)

Device Owner is what gives the app full control. Without it, lockdown is just
a screen overlay — with it, the tablet is truly locked down.

**Requirement:** The tablet must have NO Google account signed in. If it does,
factory reset first:
```
Settings → General management → Reset → Factory data reset
```
After reset, **skip the Google sign-in** during setup.

Connect tablet to your computer:

```bash
# Verify device is connected
adb devices

# Set Device Owner
adb shell dpm set-device-owner com.screenguardian/.receiver.DeviceAdminReceiver
```

You should see:
```
Success: Device owner set to package com.screenguardian
Active admin set to component {com.screenguardian/com.screenguardian.receiver.DeviceAdminReceiver}
```

Verify:
```bash
adb shell dpm list-owners
```

### Step 5: Change the PIN

**IMPORTANT:** The default PIN is `1234`. Change it before giving the tablet
to your child.

1. Open ScreenGuardian
2. Go to Settings → Change PIN
3. Enter a 4-8 digit PIN
4. The red warning banner should disappear

### Step 6: Set the Time Limit

In Settings → Daily Limit, choose 1-12 hours. Default is 2 hours.

### Step 7: Test Lockdown

Tap "Test Lockdown" on the dashboard. The tablet should lock immediately.
Test that:
- Home button does nothing
- Back button does nothing
- Recents button does nothing
- Volume buttons do nothing

To unlock: tap the lock icon 5 times → enter your PIN.

### Step 8: Lock Down ADB (Optional, Last Step)

After everything works, disable ADB so the child can't use it:

```bash
adb shell settings put global adb_enabled 0
```

**WARNING:** Do this LAST. Once ADB is disabled, you cannot use it again
without factory resetting the device.

---

## Architecture

| Component | File | Purpose |
|---|---|---|
| ScreenGuardianApp | `ScreenGuardianApp.kt` | App entry point, starts service + scheduler |
| MainActivity | `MainActivity.kt` | Parent dashboard, setup, permissions |
| LockdownActivity | `LockdownActivity.kt` | Lockdown brick screen, kiosk mode |
| ScreenTimeService | `service/ScreenTimeService.kt` | Persistent foreground service, polls every 30s |
| LockdownManager | `manager/LockdownManager.kt` | Orchestrates lockdown/unlock, DPM restrictions |
| ScreenTimeManager | `manager/ScreenTimeManager.kt` | Queries UsageStatsManager |
| AdminPasswordManager | `manager/AdminPasswordManager.kt` | PIN hashing (PBKDF2), verification, rate-limiting |
| DailyResetWorker | `worker/DailyResetWorker.kt` | Midnight auto-reset via WorkManager |
| DeviceAdminReceiver | `receiver/DeviceAdminReceiver.kt` | Device Admin / Device Owner callbacks |
| BootReceiver | `receiver/BootReceiver.kt` | Restarts service after reboot |
| Constants | `Constants.kt` | Centralized preference keys and defaults |

### UI Components (Jetpack Compose)

| Component | Purpose |
|---|---|
| MainScreen | Dashboard with usage bar, permissions, settings |
| LockdownScreen | Black brick screen with countdown and PIN dialog |

---

## Security Features

- **PIN hashing:** PBKDF2 with HMAC-SHA256, 100,000 iterations + random salt
- **PIN rate-limiting:** 5 failed attempts → 1-minute lockout
- **Broadcast hardening:** All internal broadcasts are package-restricted
- **Anti-bypass restrictions (Device Owner):**
  - Settings app suspended
  - App installs/uninstalls blocked
  - USB debugging blocked
  - Camera disabled
  - Factory reset blocked
  - Safe boot blocked
  - Volume changes blocked
  - WiFi/mobile network config blocked
- **Persistence:** Lockdown state survives reboots (BootReceiver re-engages)
- **Service persistence:** START_STICKY + self-restart in onDestroy
- **Kiosk mode:** Lock task mode blocks Home, Recents, notifications

---

## What Cannot Be Blocked

Even with Device Owner, these remain impossible to block:

| Vector | Why |
|---|---|
| Hardware factory reset (volume + power) | Bootloader-level, below OS |
| Flashing custom ROM via Odin | Below OS level |
| Removing battery (old devices) | Hardware |

For normal family use, none of these are realistic concerns.

---

## Troubleshooting

### "Device Owner set failed"
Factory reset first. Only one Device Owner can exist.

### "UsageStats returns empty"
Grant Usage Access: Settings → Special app access → Usage access → ScreenGuardian.

### "startLockTask fails"
Must be Device Owner. Run `adb shell dpm list-owners` to confirm.

### "Service keeps getting killed"
Samsung Adaptive Battery kills background apps. Fix:
```
Settings → Battery → Background usage limits → Never sleeping apps → Add ScreenGuardian
Settings → Apps → ScreenGuardian → Battery → Unrestricted
```

### Monitor logs
```bash
adb logcat -s ScreenTimeService LockdownManager DeviceAdminReceiver DailyResetWorker
```

---

## Tech Stack

- **Language:** Kotlin
- **UI:** Jetpack Compose (Material 3)
- **Min SDK:** 28 (Android 9)
- **Target SDK:** 35 (Android 15)
- **Build:** Gradle 8.9, AGP 8.7.3
- **Key APIs:** DevicePolicyManager, UsageStatsManager, WorkManager, Lock Task Mode
