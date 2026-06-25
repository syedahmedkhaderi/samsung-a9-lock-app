package com.screenguardian.ui

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.screenguardian.Constants
import com.screenguardian.manager.AdminPasswordManager
import com.screenguardian.manager.LockdownManager
import kotlinx.coroutines.delay

/**
 * Main dashboard / setup screen.
 *
 * Shows:
 * - Today's screen time with a progress bar
 * - Configured time limit
 * - Permission status (usage access, overlay, device admin)
 * - Device owner status
 * - Time limit adjustment
 * - Change PIN
 * - Test lockdown button (for parents)
 */
@Composable
fun MainScreen(
    usageSeconds: Long,
    limitSeconds: Long,
    isDeviceOwner: Boolean,
    isDeviceAdmin: Boolean,
    hasUsageStats: Boolean,
    hasOverlayPermission: Boolean,
    isDefaultPin: Boolean = false,
    onSetTimeLimit: (Long) -> Unit,
    onSetPin: (String) -> Boolean,
    onVerifyPinForSettings: (String) -> Boolean,
    onTestLockdown: () -> Unit,
    onEnableDeviceAdmin: () -> Unit,
    onRequestUsageStats: () -> Unit,
    onRequestOverlay: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "ScreenGuardian",
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
        )

        Text(
            text = "Parental Screen Time Control",
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 24.dp)
        )

        // ── Default PIN warning banner ───────────────────────────────
        if (isDefaultPin) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = Color(0xFFFF4444).copy(alpha = 0.15f)
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Warning,
                        contentDescription = null,
                        tint = Color(0xFFFF4444),
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.size(12.dp))
                    Column {
                        Text(
                            "PIN is still the default!",
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFFF4444),
                            fontSize = 14.sp
                        )
                        Text(
                            "Change it in Settings before giving tablet to your child.",
                            fontSize = 12.sp,
                            color = Color(0xFFFF8888)
                        )
                    }
                }
            }
        }

        // ── Usage progress card ──────────────────────────────────────
        UsageCard(usageSeconds, limitSeconds)

        Spacer(modifier = Modifier.height(24.dp))

        // ── Permissions status ───────────────────────────────────────
        PermissionsCard(
            isDeviceOwner = isDeviceOwner,
            isDeviceAdmin = isDeviceAdmin,
            hasUsageStats = hasUsageStats,
            hasOverlayPermission = hasOverlayPermission,
            onEnableDeviceAdmin = onEnableDeviceAdmin,
            onRequestUsageStats = onRequestUsageStats,
            onRequestOverlay = onRequestOverlay
        )

        Spacer(modifier = Modifier.height(24.dp))

        // ── Settings ─────────────────────────────────────────────────
        SettingsCard(
            limitSeconds = limitSeconds,
            onSetTimeLimit = onSetTimeLimit,
            onSetPin = onSetPin,
            onVerifyPinForSettings = onVerifyPinForSettings,
            onTestLockdown = onTestLockdown,
            isDeviceOwner = isDeviceOwner
        )

        Spacer(modifier = Modifier.height(32.dp))

        Text(
            text = "Built for Samsung Tab A9+ · Device Owner Mode",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(bottom = 16.dp)
        )
    }
}

@Composable
private fun UsageCard(usageSeconds: Long, limitSeconds: Long) {
    val progress = if (limitSeconds > 0) {
        (usageSeconds.toFloat() / limitSeconds.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val hours = usageSeconds / 3600
    val minutes = (usageSeconds % 3600) / 60
    val limitH = limitSeconds / 3600
    val limitM = (limitSeconds % 3600) / 60

    val barColor = when {
        progress >= 1f -> Color(0xFFFF4444)
        progress >= 0.8f -> Color(0xFFFF9800)
        else -> MaterialTheme.colorScheme.primary
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                "Today's Screen Time",
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "${hours}h ${minutes}m / ${limitH}h ${limitM}m",
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                color = barColor
            )
            Spacer(modifier = Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth(),
                color = barColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
    }
}

@Composable
private fun PermissionsCard(
    isDeviceOwner: Boolean,
    isDeviceAdmin: Boolean,
    hasUsageStats: Boolean,
    hasOverlayPermission: Boolean,
    onEnableDeviceAdmin: () -> Unit,
    onRequestUsageStats: () -> Unit,
    onRequestOverlay: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                "Permissions & Status",
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(12.dp))

            PermissionRow(
                label = "Usage Access",
                granted = hasUsageStats,
                onClick = if (!hasUsageStats) onRequestUsageStats else null
            )
            PermissionRow(
                label = "Display Over Apps",
                granted = hasOverlayPermission,
                onClick = if (!hasOverlayPermission) onRequestOverlay else null
            )
            PermissionRow(
                label = "Device Admin",
                granted = isDeviceAdmin,
                onClick = if (!isDeviceAdmin) onEnableDeviceAdmin else null
            )
            PermissionRow(
                label = "Device Owner (required for full lockdown)",
                granted = isDeviceOwner,
                onClick = null
            )

            if (!isDeviceOwner) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "⚠ To enable Device Owner: factory reset the tablet, then run " +
                           "\"adb shell dpm set-device-owner com.screenguardian/.receiver.DeviceAdminReceiver\"",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun PermissionRow(
    label: String,
    granted: Boolean,
    onClick: (() -> Unit)?
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (granted) Icons.Filled.CheckCircle else Icons.Filled.Warning,
            contentDescription = null,
            tint = if (granted) Color(0xFF4CAF50) else Color(0xFFFF9800),
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.size(12.dp))
        Text(
            text = label,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (!granted && onClick != null) {
            TextButton(onClick = onClick) {
                Text("Grant", fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun SettingsCard(
    limitSeconds: Long,
    onSetTimeLimit: (Long) -> Unit,
    onSetPin: (String) -> Boolean,
    onVerifyPinForSettings: (String) -> Boolean,
    onTestLockdown: () -> Unit,
    isDeviceOwner: Boolean
) {
    var showLimitDialog by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }
    var showAuthDialog by remember { mutableStateOf(false) }
    var showTestConfirm by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf("") } // "limit" or "pin"

    var limitInput by remember { mutableStateOf((limitSeconds / 3600).toString()) }
    var authPinInput by remember { mutableStateOf("") }
    var pinInput by remember { mutableStateOf("") }
    var pinConfirmInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf("") }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                "Settings",
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(12.dp))

            // Time limit — requires PIN auth
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Daily Limit: ${limitSeconds / 3600}h ${(limitSeconds % 3600) / 60}m",
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = {
                    pendingAction = "limit"
                    authPinInput = ""
                    showAuthDialog = true
                }) {
                    Text("Change")
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Change PIN — requires current PIN auth
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Parent PIN",
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = {
                    pendingAction = "pin"
                    authPinInput = ""
                    showAuthDialog = true
                }) {
                    Text("Change PIN")
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Test lockdown
            Button(
                onClick = { showTestConfirm = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error
                )
            ) {
                Text("Test Lockdown (Parent Only)")
            }
        }
    }

    // Auth gate dialog — verify current PIN before changing settings
    if (showAuthDialog) {
        AlertDialog(
            onDismissRequest = {
                showAuthDialog = false
                authPinInput = ""
                pendingAction = ""
            },
            title = { Text("Verify PIN") },
            text = {
                Column {
                    Text("Enter current PIN to continue:", fontSize = 13.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = authPinInput,
                        onValueChange = { if (it.length <= 8 && it.all { c -> c.isDigit() }) authPinInput = it },
                        label = { Text("Current PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val verified = onVerifyPinForSettings(authPinInput)
                    if (verified) {
                        showAuthDialog = false
                        authPinInput = ""
                        when (pendingAction) {
                            "limit" -> {
                                limitInput = (limitSeconds / 3600).toString()
                                showLimitDialog = true
                            }
                            "pin" -> {
                                pinInput = ""
                                pinConfirmInput = ""
                                pinError = ""
                                showPinDialog = true
                            }
                        }
                        pendingAction = ""
                    } else {
                        // Just clear — the verify call handled rate-limiting
                        authPinInput = ""
                        showAuthDialog = false
                        pendingAction = ""
                    }
                }) {
                    Text("Verify")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showAuthDialog = false
                    authPinInput = ""
                    pendingAction = ""
                }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Time limit dialog
    if (showLimitDialog) {
        AlertDialog(
            onDismissRequest = { showLimitDialog = false },
            title = { Text("Set Daily Limit") },
            text = {
                Column {
                    Text("Enter limit in hours (1-12):")
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = limitInput,
                        onValueChange = { limitInput = it.filter { c -> c.isDigit() } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val hours = limitInput.toLongOrNull() ?: 2
                    val clamped = hours.coerceIn(1, 12)
                    onSetTimeLimit(clamped * 3600)
                    showLimitDialog = false
                }) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLimitDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // PIN change dialog
    if (showPinDialog) {
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Change Parent PIN") },
            text = {
                Column {
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { if (it.length <= 8 && it.all { c -> c.isDigit() }) pinInput = it },
                        label = { Text("New PIN (4-8 digits)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = pinConfirmInput,
                        onValueChange = { if (it.length <= 8 && it.all { c -> c.isDigit() }) pinConfirmInput = it },
                        label = { Text("Confirm PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true
                    )
                    if (pinError.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(pinError, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    when {
                        pinInput.length < 4 -> pinError = "PIN must be at least 4 digits"
                        pinInput != pinConfirmInput -> pinError = "PINs do not match"
                        else -> {
                            onSetPin(pinInput)
                            showPinDialog = false
                        }
                    }
                }) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Test lockdown confirmation
    if (showTestConfirm) {
        AlertDialog(
            onDismissRequest = { showTestConfirm = false },
            title = { Text("Test Lockdown?") },
            text = {
                Text(
                    "This will immediately lock the tablet. " +
                    "You can unlock with the parent PIN (tap the lock icon 5 times).\n\n" +
                    "Default PIN is the one you set during setup."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showTestConfirm = false
                    onTestLockdown()
                }) {
                    Text("Lock Now", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showTestConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

/**
 * Checks if the app has been granted PACKAGE_USAGE_STATS via the system
 * Settings UI. This permission is not a normal runtime permission — it must
 * be granted via the "Usage Access" screen.
 */
@Suppress("DEPRECATION")
fun hasUsageStatsPermission(context: Context): Boolean {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        )
    } else {
        // checkOpNoThrow is deprecated on Q+ but the only option below Q
        appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        )
    }
    return mode == AppOpsManager.MODE_ALLOWED
}
