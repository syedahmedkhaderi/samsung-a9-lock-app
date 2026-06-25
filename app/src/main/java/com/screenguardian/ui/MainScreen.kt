package com.screenguardian.ui

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // App header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 20.dp, bottom = 6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Shield, contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(24.dp))
            }
            Spacer(modifier = Modifier.size(12.dp))
            Text("ScreenGuardian", fontSize = 24.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground)
        }
        Text("Parental Screen Time Control", fontSize = 13.sp,
            color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(bottom = 20.dp))

        // Default PIN warning
        if (isDefaultPin) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFFEF5350).copy(alpha = 0.12f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Warning, null, tint = Color(0xFFEF5350), modifier = Modifier.size(22.dp))
                    Spacer(modifier = Modifier.size(12.dp))
                    Column {
                        Text("Change the default PIN", fontWeight = FontWeight.Bold,
                            color = Color(0xFFEF5350), fontSize = 14.sp)
                        Text("Open Settings below to set your own PIN.", fontSize = 12.sp,
                            color = Color(0xFFFFCDD2))
                    }
                }
            }
        }

        // Usage card
        UsageCard(usageSeconds, limitSeconds)
        Spacer(modifier = Modifier.height(16.dp))

        // Permissions card
        PermissionsCard(isDeviceOwner, isDeviceAdmin, hasUsageStats, hasOverlayPermission,
            onEnableDeviceAdmin, onRequestUsageStats, onRequestOverlay)
        Spacer(modifier = Modifier.height(16.dp))

        // Settings card
        SettingsCard(limitSeconds, onSetTimeLimit, onSetPin, onVerifyPinForSettings, onTestLockdown)
        Spacer(modifier = Modifier.height(24.dp))

        Text("Samsung Tab A9+ · Kiosk Mode", fontSize = 11.sp,
            color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(bottom = 16.dp))
    }
}

@Composable
private fun UsageCard(usageSeconds: Long, limitSeconds: Long) {
    val progress = if (limitSeconds > 0) (usageSeconds.toFloat() / limitSeconds.toFloat()).coerceIn(0f, 1f) else 0f
    val hours = usageSeconds / 3600
    val minutes = (usageSeconds % 3600) / 60
    val limitH = limitSeconds / 3600
    val limitM = (limitSeconds % 3600) / 60
    val barColor = when {
        progress >= 1f -> MaterialTheme.colorScheme.error
        progress >= 0.8f -> Color(0xFFFFB74D)
        else -> MaterialTheme.colorScheme.primary
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Schedule, null, tint = barColor, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.size(8.dp))
                Text("Today's Screen Time", fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text("${hours}h ${minutes}m", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = barColor)
            Text("of ${limitH}h ${limitM}m limit", fontSize = 14.sp, color = MaterialTheme.colorScheme.outline)
            Spacer(modifier = Modifier.height(14.dp))
            LinearProgressIndicator(
                progress = { progress }, modifier = Modifier.fillMaxWidth(),
                color = barColor, trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
    }
}

@Composable
private fun PermissionsCard(
    isDeviceOwner: Boolean, isDeviceAdmin: Boolean,
    hasUsageStats: Boolean, hasOverlayPermission: Boolean,
    onEnableDeviceAdmin: () -> Unit, onRequestUsageStats: () -> Unit, onRequestOverlay: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text("Permissions", fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(bottom = 12.dp))
            PermRow("Usage Access", hasUsageStats, if (!hasUsageStats) onRequestUsageStats else null)
            PermRow("Display Over Apps", hasOverlayPermission, if (!hasOverlayPermission) onRequestOverlay else null)
            PermRow("Device Admin", isDeviceAdmin, if (!isDeviceAdmin) onEnableDeviceAdmin else null)
            PermRow("Device Owner", isDeviceOwner, null)
            if (!isDeviceOwner) {
                Spacer(modifier = Modifier.height(8.dp))
                Text("To enable: factory reset, then run\nadb shell dpm set-device-owner com.screenguardian/.receiver.DeviceAdminReceiver",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.error,
                    lineHeight = 16.sp)
            }
        }
    }
}

@Composable
private fun PermRow(label: String, granted: Boolean, onClick: (() -> Unit)?) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (granted) Icons.Filled.CheckCircle else Icons.Filled.Warning, null,
            tint = if (granted) MaterialTheme.colorScheme.primary else Color(0xFFFFB74D),
            modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.size(10.dp))
        Text(label, fontSize = 14.sp, modifier = Modifier.weight(1f))
        if (!granted && onClick != null) {
            TextButton(onClick = onClick) { Text("Grant", fontSize = 12.sp) }
        }
    }
}

@Composable
private fun SettingsCard(
    limitSeconds: Long, onSetTimeLimit: (Long) -> Unit,
    onSetPin: (String) -> Boolean, onVerifyPinForSettings: (String) -> Boolean,
    onTestLockdown: () -> Unit
) {
    var showLimitDialog by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }
    var showAuthDialog by remember { mutableStateOf(false) }
    var showTestConfirm by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf("") }
    var limitInput by remember { mutableStateOf((limitSeconds / 3600).toString()) }
    var authPinInput by remember { mutableStateOf("") }
    var pinInput by remember { mutableStateOf("") }
    var pinConfirmInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf("") }

    Card(modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text("Settings", fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(bottom = 12.dp))

            // Time limit row
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Daily Limit: ${limitSeconds / 3600}h", fontSize = 14.sp, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { pendingAction = "limit"; authPinInput = ""; showAuthDialog = true }) { Text("Change") }
            }
            Spacer(modifier = Modifier.height(8.dp))

            // PIN row
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Parent PIN", fontSize = 14.sp, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { pendingAction = "pin"; authPinInput = ""; showAuthDialog = true }) { Text("Change PIN") }
            }
            Spacer(modifier = Modifier.height(12.dp))

            // Test lockdown
            Button(onClick = { showTestConfirm = true }, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                Text("Test Lockdown")
            }
        }
    }

    // Auth gate dialog
    if (showAuthDialog) {
        AlertDialog(onDismissRequest = { showAuthDialog = false; authPinInput = ""; pendingAction = "" },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Verify PIN") },
            text = {
                Column {
                    Text("Enter current PIN:", fontSize = 13.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(value = authPinInput,
                        onValueChange = { if (it.length <= 8 && it.all { c -> c.isDigit() }) authPinInput = it },
                        label = { Text("Current PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (onVerifyPinForSettings(authPinInput)) {
                        showAuthDialog = false; authPinInput = ""
                        when (pendingAction) {
                            "limit" -> { limitInput = (limitSeconds / 3600).toString(); showLimitDialog = true }
                            "pin" -> { pinInput = ""; pinConfirmInput = ""; pinError = ""; showPinDialog = true }
                        }
                        pendingAction = ""
                    } else { authPinInput = ""; showAuthDialog = false; pendingAction = "" }
                }) { Text("Verify") }
            },
            dismissButton = { TextButton(onClick = { showAuthDialog = false; authPinInput = ""; pendingAction = "" }) { Text("Cancel") } }
        )
    }

    // Time limit dialog
    if (showLimitDialog) {
        AlertDialog(onDismissRequest = { showLimitDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Daily Limit") },
            text = {
                Column {
                    Text("Hours (1-12):")
                    OutlinedTextField(value = limitInput,
                        onValueChange = { limitInput = it.filter { c -> c.isDigit() } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val h = (limitInput.toLongOrNull() ?: 2).coerceIn(1, 12)
                    onSetTimeLimit(h * 3600); showLimitDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showLimitDialog = false }) { Text("Cancel") } }
        )
    }

    // PIN dialog
    if (showPinDialog) {
        AlertDialog(onDismissRequest = { showPinDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Change PIN") },
            text = {
                Column {
                    OutlinedTextField(value = pinInput,
                        onValueChange = { if (it.length <= 8 && it.all { c -> c.isDigit() }) pinInput = it },
                        label = { Text("New PIN (4-8 digits)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), singleLine = true)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(value = pinConfirmInput,
                        onValueChange = { if (it.length <= 8 && it.all { c -> c.isDigit() }) pinConfirmInput = it },
                        label = { Text("Confirm PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), singleLine = true)
                    if (pinError.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(pinError, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    when {
                        pinInput.length < 4 -> pinError = "At least 4 digits"
                        pinInput != pinConfirmInput -> pinError = "PINs don't match"
                        else -> { onSetPin(pinInput); showPinDialog = false }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showPinDialog = false }) { Text("Cancel") } }
        )
    }

    // Test confirm
    if (showTestConfirm) {
        AlertDialog(onDismissRequest = { showTestConfirm = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Test Lockdown?") },
            text = { Text("This will lock the tablet now. Tap the lock icon 5 times and enter your PIN to unlock.") },
            confirmButton = {
                TextButton(onClick = { showTestConfirm = false; onTestLockdown() }) {
                    Text("Lock Now", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { showTestConfirm = false }) { Text("Cancel") } }
        )
    }
}

@Suppress("DEPRECATION")
fun hasUsageStatsPermission(context: Context): Boolean {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
    } else {
        appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
    }
    return mode == AppOpsManager.MODE_ALLOWED
}
