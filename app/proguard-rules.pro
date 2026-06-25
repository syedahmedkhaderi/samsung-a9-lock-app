# ProGuard rules for ScreenGuardian

# Keep all model classes that may be serialized
-keep class com.screenguardian.** { *; }

# Keep device admin receiver (system instantiates via reflection)
-keep class com.screenguardian.receiver.DeviceAdminReceiver { *; }
-keep class * extends android.app.admin.DeviceAdminReceiver

# Coroutines
-dontwarn kotlinx.coroutines.**

# Compose
-dontwarn androidx.compose.**

# WorkManager
-keep class androidx.work.** { *; }
