package com.spotshield.browser.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val SpotGreen = Color(0xFF1DB954)
val SpotGreenDim = Color(0xFF14833B)
val SpotBg = Color(0xFF0A0F0D)
val SpotSurface = Color(0xFF121A16)
val SpotSurfaceVariant = Color(0xFF1A2520)
val SpotTextPrimary = Color(0xFFF0F5F2)
val SpotTextSecondary = Color(0xFF9BB0A4)
val SpotError = Color(0xFFCF6679)

private val SpotShieldDarkScheme = darkColorScheme(
    primary = SpotGreen,
    onPrimary = Color.Black,
    secondary = SpotGreenDim,
    onSecondary = Color.White,
    background = SpotBg,
    onBackground = SpotTextPrimary,
    surface = SpotSurface,
    onSurface = SpotTextPrimary,
    surfaceVariant = SpotSurfaceVariant,
    onSurfaceVariant = SpotTextSecondary,
    error = SpotError
)

@Composable
fun SpotShieldTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SpotShieldDarkScheme,
        content = content
    )
}
