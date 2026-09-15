package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val DexColorScheme = darkColorScheme(
    primary = DexOrange,
    onPrimary = Color(0xFF1E1000),
    primaryContainer = Color(0xFF422300),
    onPrimaryContainer = Color(0xFFFFDCC1),
    secondary = DexBlue,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF0F3658),
    onSecondaryContainer = Color(0xFFD1E4FF),
    tertiary = DexCyan,
    onTertiary = Color(0xFF00363D),
    background = DexNavyBackground,
    onBackground = DexTextPrimary,
    surface = DexNavySurface,
    onSurface = DexTextPrimary,
    surfaceVariant = DexNavySurfaceVariant,
    onSurfaceVariant = DexTextSecondary,
    outline = DexNavyBorder,
    outlineVariant = Color(0xFF1D3950),
    error = DexError,
    onError = Color.White
)

@Composable
fun DexLogisticsTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = DexColorScheme,
        typography = Typography,
        content = content
    )
}

@Composable
fun DexCargoTheme(
    content: @Composable () -> Unit
) {
    DexLogisticsTheme(content = content)
}

@Composable
fun MyApplicationTheme(
    content: @Composable () -> Unit
) {
    DexLogisticsTheme(content = content)
}
