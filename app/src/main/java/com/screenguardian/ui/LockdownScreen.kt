package com.screenguardian.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LockClock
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Calendar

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

    LaunchedEffect(Unit) {
        while (true) {
            timeUntilReset = getSecondsUntilMidnight()
            delay(1000)
        }
    }

    LaunchedEffect(showPinDialog) {
        if (showPinDialog) {
            while (showPinDialog) {
                lockoutRemaining = lockoutRemainingSeconds()
                delay(1000)
            }
        }
    }

    LaunchedEffect(tapCount) {
        if (tapCount >= 5) {
            showPinDialog = true
            tapCount = 0
        }
    }

    // Pulsing animation for the lock icon
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0D1117), Color(0xFF161B22))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(32.dp)
        ) {
            // Pulsing lock icon — tappable for admin unlock
            Box(
                modifier = Modifier
                    .size(100.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1F2937).copy(alpha = 0.6f))
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { tapCount++ },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.LockClock,
                    contentDescription = "Locked",
                    modifier = Modifier.size(52.dp),
                    tint = Color(0xFFEF5350).copy(alpha = pulseAlpha)
                )
            }

            Spacer(modifier = Modifier.height(32.dp))

            Text(
                text = "Time's Up",
                color = Color.White,
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Screen time limit reached.\nThe tablet will unlock tomorrow.",
                color = Color(0xFF8B949E),
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
                lineHeight = 22.sp
            )

            Spacer(modifier = Modifier.height(40.dp))

            // Countdown card
            CountdownCard(seconds = timeUntilReset)

            Spacer(modifier = Modifier.height(48.dp))

            Text(
                text = "Need more time? Ask a parent.",
                color = Color(0xFF484F58),
                fontSize = 13.sp
            )
        }

        if (showPinDialog) {
            AlertDialog(
                onDismissRequest = {
                    showPinDialog = false; pinInput = ""; pinError = false
                },
                containerColor = Color(0xFF1F2937),
                titleContentColor = Color.White,
                title = { Text("Parent Unlock", fontWeight = FontWeight.SemiBold) },
                text = {
                    Column {
                        if (lockoutRemaining > 0) {
                            Text(
                                "Too many attempts. Wait ${lockoutRemaining}s.",
                                color = Color(0xFFEF5350), fontSize = 14.sp,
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
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                isError = pinError, singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedBorderColor = Color(0xFF00BFA6),
                                    unfocusedBorderColor = Color(0xFF484F58),
                                    cursorColor = Color(0xFF00BFA6),
                                    focusedLabelColor = Color(0xFF00BFA6),
                                    unfocusedLabelColor = Color(0xFF8B949E)
                                )
                            )
                            if (pinError) {
                                Text("Incorrect PIN", color = Color(0xFFEF5350),
                                    fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            if (pinInput.isNotEmpty()) {
                                if (!onVerifyPin(pinInput)) { pinError = true; pinInput = "" }
                            }
                        },
                        enabled = lockoutRemaining <= 0 && pinInput.isNotEmpty()
                    ) { Text("UNLOCK", color = Color(0xFF00BFA6), fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showPinDialog = false; pinInput = ""; pinError = false
                    }) { Text("CANCEL", color = Color(0xFF8B949E)) }
                }
            )
        }
    }
}

@Composable
fun CountdownCard(seconds: Long) {
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val secs = seconds % 60

    Box(
        modifier = Modifier
            .background(
                Brush.horizontalGradient(
                    listOf(Color(0xFF1F2937), Color(0xFF161B22))
                ),
                RoundedCornerShape(20.dp)
            )
            .padding(horizontal = 56.dp, vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Unlocks In", color = Color(0xFF484F58), fontSize = 12.sp,
                letterSpacing = 2.sp, fontWeight = FontWeight.Medium)
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = String.format("%02d:%02d:%02d", hours, minutes, secs),
                color = Color.White, fontSize = 48.sp,
                fontWeight = FontWeight.Thin, letterSpacing = 3.sp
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
