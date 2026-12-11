package com.rokuro3.tadoku.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Navy = Color(0xFF1F3A5F)
val Amber = Color(0xFFF2A541)
val Paper = Color(0xFFFBF8F1)

private val Light = lightColorScheme(
    primary = Navy,
    onPrimary = Color.White,
    secondary = Amber,
    onSecondary = Color(0xFF2B1A00),
    background = Paper,
    surface = Paper,
    surfaceVariant = Color(0xFFEDE7DA),
    onBackground = Color(0xFF1B1B1F),
    onSurface = Color(0xFF1B1B1F),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF9CC2F0),
    onPrimary = Color(0xFF0B1B2E),
    secondary = Amber,
    onSecondary = Color(0xFF2B1A00),
    background = Color(0xFF14171C),
    surface = Color(0xFF14171C),
    surfaceVariant = Color(0xFF262B33),
    onBackground = Color(0xFFE6E2D9),
    onSurface = Color(0xFFE6E2D9),
)

@Composable
fun TadokuTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
