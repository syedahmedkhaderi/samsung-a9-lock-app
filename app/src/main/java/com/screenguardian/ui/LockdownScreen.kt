package com.screenguardian.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Calendar

/**
 * The lockdown "brick" screen.
 *
 * Full-screen, dark, cannot be dismissed. Shows:
 * - Lock icon (tap 5 times to reveal PIN dialog)
 * - "Screen time limit reached" message
 * - Countdown timer until midnight auto-reset
 * - Admin PIN unlock dialog (with rate-limiting feedback)
 *
 * @param onVerifyPin Callback that returns true if the PIN is correct.
 *                     The activity is responsible for calling performUnlock()
 *                     when this returns true.
 * @param lockoutRemainingSeconds Provider for lockout remaining (0 = not locked out).
 */
@Composable
fun LockdownScreen(
    onVerifyPin: (String) -> Boolean,
    lockoutRemainingSeconds: () -> Long
) {
    var showPinDialog by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf(false) }
    var timeUntilReset by remember { mutableLongStateOf(getSecondsUntilMidnight()) }
    var tapCount by remember { mutableIntStateOf(0) }
    var lockoutRemaining by remember { mutableLongStateOf(0L) }

    // Countdown timer — updates every second
    LaunchedEffect(Unit) {
        while (true) {
            timeUntilReset = getSecondsUntilMidnight()
            delay(1000)
        }
    }

    // Check lockout status when PIN dialog is open
    LaunchedEffect(showPinDialog) {
        if (showPinDialog) {
            while (showPinDialog) {
                lockoutRemaining = lockoutRemainingSeconds()
                delay(1000)
            }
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
            // Lock icon — tappable for admin unlock
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = "Locked",
                modifier = Modifier
                    .size(72.dp)
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { tapCount++ },
                tint = Color(0xFF666666)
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
                titleContentColor = Color.White,
                title = {
                    Text("Parent Unlock", fontWeight = FontWeight.Bold)
                },
                text = {
                    Column {
                        if (lockoutRemaining > 0) {
                            Text(
                                "Too many incorrect attempts.\n" +
                                "Try again in ${lockoutRemaining}s.",
                                color = Color(0xFFFF4444),
                                fontSize = 14.sp,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        } else {
                            OutlinedTextField(
                                value = pinInput,
                                onValueChange = {
                                    if (it.length <= 8 && it.all { c -> c.isDigit() }) pinInput = it
                                },
                                label = { Text("Enter PIN") },
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.NumberPassword
                                ),
                                isError = pinError,
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedBorderColor = Color(0xFF4CAF50),
                                    unfocusedBorderColor = Color(0xFF444444),
                                    cursorColor = Color(0xFF4CAF50),
                                    focusedLabelColor = Color(0xFF4CAF50),
                                    unfocusedLabelColor = Color(0xFF888888)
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
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            if (pinInput.isNotEmpty()) {
                                val accepted = onVerifyPin(pinInput)
                                if (accepted) {
                                    // Activity will finish()
                                } else {
                                    pinError = true
                                    pinInput = ""
                                }
                            }
                        },
                        enabled = lockoutRemaining <= 0 && pinInput.isNotEmpty()
                    ) {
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
            .padding(horizontal = 48.dp, vertical = 32.dp),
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
                color = Color.White,
                fontSize = 48.sp,
                fontWeight = FontWeight.Thin,
                letterSpacing = 4.sp
            )
        }
    }
}

fun getSecondsUntilMidnight(): Long {
    val now = Calendar.getInstance()
    val midnight = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, 1)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return ((midnight.timeInMillis - now.timeInMillis) / 1000L).coerceAtLeast(0)
}
