package com.screenguardian.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// ── Color Palette: Deep Indigo + Teal accent ──────────────────────────
// Professional, calm, trustworthy. Used consistently across both screens.

val Indigo900 = Color(0xFF1A1A2E)
val Indigo800 = Color(0xFF16213E)
val Indigo700 = Color(0xFF0F3460)
val Teal400 = Color(0xFF00BFA6)
val Teal500 = Color(0xFF00897B)
val Amber400 = Color(0xFFFFB74D)
val Red400 = Color(0xFFEF5350)
val Grey900 = Color(0xFF121212)
val Grey800 = Color(0xFF1E1E1E)
val Grey700 = Color(0xFF2C2C2C)
val Grey500 = Color(0xFF757575)
val White = Color(0xFFFFFFFF)

private val DarkColorScheme = darkColorScheme(
    primary = Teal400,
    onPrimary = Grey900,
    primaryContainer = Indigo700,
    onPrimaryContainer = White,
    secondary = Amber400,
    onSecondary = Grey900,
    tertiary = Red400,
    error = Red400,
    background = Grey900,
    onBackground = White,
    surface = Grey800,
    onSurface = White,
    surfaceVariant = Grey700,
    onSurfaceVariant = Color(0xFFB0B0B0),
    outline = Grey500,
)

private val LightColorScheme = lightColorScheme(
    primary = Teal500,
    onPrimary = White,
    secondary = Amber400,
    tertiary = Red400,
    error = Red400,
    background = Color(0xFFF5F5FA),
    onBackground = Indigo900,
    surface = White,
    onSurface = Indigo900,
    surfaceVariant = Color(0xFFEEEEEE),
    onSurfaceVariant = Grey500,
    outline = Color(0xFFBDBDBD),
)

@Composable
fun ScreenGuardianTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        content = content
    )
}
