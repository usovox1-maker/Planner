package ru.planner.standalone.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF0B4F4A),
    onPrimary = Color.White,
    background = Color(0xFFF6F4EE),
    surface = Color.White,
    onSurface = Color(0xFF171A19),
    secondaryContainer = Color(0xFFD7E8E4)
)
private val DarkColors = darkColorScheme(
    primary = Color(0xFF5DBDB0),
    onPrimary = Color(0xFF062420),
    background = Color(0xFF111514),
    surface = Color(0xFF1A201F),
    onSurface = Color(0xFFECEBE6),
    secondaryContainer = Color(0xFF173431)
)

@Composable
fun PlannerTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) DarkColors else LightColors, content = content)
}
