package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val TouchKeyDarkColorScheme = darkColorScheme(
    primary = CyanPrimary,
    onPrimary = Color(0xFF090C12),
    primaryContainer = Color(0xFF0E3A3B),
    onPrimaryContainer = CyanPrimary,
    secondary = TechBlue,
    onSecondary = Color(0xFF090C12),
    secondaryContainer = Color(0xFF132F4C),
    onSecondaryContainer = TechBlue,
    tertiary = NeonEmerald,
    background = DarkChassis,
    onBackground = TextPrimary,
    surface = DarkDeck,
    onSurface = TextPrimary,
    surfaceVariant = DarkCard,
    onSurfaceVariant = TextSecondary,
    outline = DarkBorder,
    outlineVariant = Color(0xFF1E2638),
    error = CoralRed,
    onError = Color.White
)

@Composable
fun TouchKeyTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = TouchKeyDarkColorScheme,
        typography = Typography,
        content = content
    )
}

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    TouchKeyTheme(content = content)
}
