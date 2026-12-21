package ru.planner.standalone.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity

private val LightColors = lightColorScheme(
    primary = Color(0xFF0B4F4A),
    onPrimary = Color.White,
    secondary = Color(0xFF477B73),
    background = Color(0xFFF6F4EE),
    surface = Color.White,
    onSurface = Color(0xFF171A18),
    outline = Color(0xFF77736A)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF5DBDB0),
    onPrimary = Color(0xFF062420),
    secondary = Color(0xFF84D6CA),
    background = Color(0xFF111514),
    surface = Color(0xFF1A201F),
    onSurface = Color(0xFFECEBE6),
    outline = Color(0xFF7E8580)
)

@Composable
fun PlannerTheme(
    darkTheme: Boolean,
    textScale: Float,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides density.copy(fontScale = textScale.coerceIn(0.5f, 1.5f))
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            content = content
        )
    }
}
