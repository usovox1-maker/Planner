package ru.planner.standalone

import androidx.compose.material3.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight

internal fun plannerColors(dark: Boolean): ColorScheme = if (dark) darkColorScheme(
    primary = Color(0xFFA5DFAD), onPrimary = Color(0xFF172B24), primaryContainer = Color(0xFF40594B), onPrimaryContainer = Color(0xFFF0F5EB),
    secondary = Color(0xFFB7D5BD), onSecondary = Color(0xFF172B24), secondaryContainer = Color(0xFF40594B), onSecondaryContainer = Color(0xFFF0F5EB),
    tertiary = Color(0xFFC7D8C6), onTertiary = Color(0xFF172B24), tertiaryContainer = Color(0xFF40594B), onTertiaryContainer = Color(0xFFF0F5EB),
    background = Color(0xFF172B24), onBackground = Color(0xFFF0F5EB), surface = Color(0xFF253B32), onSurface = Color(0xFFF0F5EB),
    surfaceVariant = Color(0xFF40594B), onSurfaceVariant = Color(0xFFD4E4D5), outline = Color(0xFF8BA697), outlineVariant = Color(0xFF577363),
    surfaceContainer = Color(0xFF253B32), surfaceContainerLow = Color(0xFF253B32), surfaceContainerHigh = Color(0xFF30483C),
    surfaceContainerHighest = Color(0xFF40594B), surfaceContainerLowest = Color(0xFF172B24), surfaceDim = Color(0xFF172B24), surfaceBright = Color(0xFF40594B),
    inverseSurface = Color(0xFFF2F5EB), inverseOnSurface = Color(0xFF254B32), inversePrimary = Color(0xFF467B50)
) else lightColorScheme(
    primary = Color.Black, onPrimary = Color.White, primaryContainer = Color(0xFFCBDDC3), onPrimaryContainer = Color.Black,
    secondary = Color(0xFF52775A), onSecondary = Color.White, secondaryContainer = Color(0xFFCBDDC3), onSecondaryContainer = Color.Black,
    tertiary = Color(0xFF50775B), onTertiary = Color.White, tertiaryContainer = Color(0xFFE3EBDC), onTertiaryContainer = Color.Black,
    background = Color(0xFFF2F5EB), onBackground = Color.Black, surface = Color.White, onSurface = Color.Black,
    surfaceVariant = Color(0xFFE3EBDC), onSurfaceVariant = Color.Black, outline = Color(0xFF536057), outlineVariant = Color(0xFFB4BFB4),
    surfaceContainer = Color.White, surfaceContainerLow = Color.White, surfaceContainerHigh = Color(0xFFE9EFE3),
    surfaceContainerHighest = Color(0xFFE3EBDC), surfaceContainerLowest = Color.White, surfaceDim = Color(0xFFE3EBDC), surfaceBright = Color.White,
    inverseSurface = Color(0xFF253B32), inverseOnSurface = Color(0xFFF0F5EB), inversePrimary = Color(0xFFA5DFAD)
)

internal fun plannerActionColor(colors: ColorScheme): Color =
    if (colors.primary == Color.Black) Color(0xFF32623E) else colors.primary

internal fun plannerTypography(dark: Boolean): Typography {
    val base = Typography()
    return if (dark) base else base.copy(
        bodyLarge = base.bodyLarge.copy(fontWeight = FontWeight.Medium),
        bodyMedium = base.bodyMedium.copy(fontWeight = FontWeight.Medium),
        bodySmall = base.bodySmall.copy(fontWeight = FontWeight.Medium)
    )
}

@Composable
internal fun PlannerButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                           content: @Composable RowScope.() -> Unit) {
    Button(onClick = onClick, modifier = modifier, enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = plannerActionColor(MaterialTheme.colorScheme),
            contentColor = MaterialTheme.colorScheme.onPrimary), content = content)
}

@Composable
fun PlannerCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(modifier.fillMaxWidth(), colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
fun EditorHeader(title: String, busy: Boolean, canSave: Boolean, onCancel: () -> Unit, onSave: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = !busy, onClick = onCancel, modifier = Modifier.weight(1f)) { Text("Отмена") }
            PlannerButton(enabled = !busy && canSave, onClick = onSave, modifier = Modifier.weight(1f)) { Text("Сохранить") }
        }
    }
}

@Composable
fun EmptyState(title: String, description: String) {
    PlannerCard { Text(title, style = MaterialTheme.typography.titleMedium); Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
}
