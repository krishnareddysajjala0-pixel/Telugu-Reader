package com.thraitha.granthalu.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DevotionalColorScheme = lightColorScheme(
    primary = Color(0xFF8B261D),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFDE6D8),
    onPrimaryContainer = Color(0xFF4A100A),
    secondary = Color(0xFFD97706),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFEF3C7),
    onSecondaryContainer = Color(0xFF5C2D03),
    background = Color(0xFFFFFBF4),
    onBackground = Color(0xFF231915),
    surface = Color(0xFFFFFBF4),
    onSurface = Color(0xFF231915),
    surfaceVariant = Color(0xFFF4EAE0),
    onSurfaceVariant = Color(0xFF5B4A41),
    outline = Color(0xFFD8C5B8)
)

@Composable
fun ThraithaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DevotionalColorScheme,
        content = content
    )
}
