package ru.planner.standalone

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.planner.standalone.data.PlannerSettings
import ru.planner.standalone.data.PlannerSettingsStore
import ru.planner.standalone.ui.theme.PlannerTheme

private enum class MainSection(val title: String, val marker: String) {
    Plan("План", "П"),
    Purchases("Покупки", "К"),
    Notes("Заметки", "З"),
    Recipes("Рецепты", "Р"),
    More("Ещё", "···")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val settingsStore = remember { PlannerSettingsStore(applicationContext) }
            val settings by settingsStore.settings.collectAsState(initial = PlannerSettings())
            val scope = rememberCoroutineScope()

            PlannerTheme(
                darkTheme = settings.darkTheme,
                textScale = settings.textScale
            ) {
                PlannerApp(
                    darkTheme = settings.darkTheme,
                    textScale = settings.textScale,
                    onThemeChange = { enabled ->
                        scope.launch { settingsStore.setDarkTheme(enabled) }
                    },
                    onTextScaleChange = { scale ->
                        scope.launch { settingsStore.setTextScale(scale) }
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlannerApp(
    darkTheme: Boolean,
    textScale: Float,
    onThemeChange: (Boolean) -> Unit,
    onTextScaleChange: (Float) -> Unit
) {
    var selected by remember { mutableIntStateOf(0) }
    val section = MainSection.entries[selected]

    Scaffold(
        topBar = {
            TopAppBar(title = { Text(section.title) })
        },
        bottomBar = {
            NavigationBar {
                MainSection.entries.forEachIndexed { index, item ->
                    NavigationBarItem(
                        selected = selected == index,
                        onClick = { selected = index },
                        icon = { Text(item.marker) },
                        label = { Text(item.title) },
                        alwaysShowLabel = true
                    )
                }
            }
        }
    ) { padding ->
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            color = MaterialTheme.colorScheme.background
        ) {
            when (section) {
                MainSection.Plan -> PlaceholderScreen(
                    title = "План",
                    description = "Здесь появятся календарь и дела на день, неделю и месяц."
                )
                MainSection.Purchases -> PlaceholderScreen(
                    title = "Покупки",
                    description = "Покупки будут привязаны к выбранной дате в Плане."
                )
                MainSection.Notes -> PlaceholderScreen(
                    title = "Заметки",
                    description = "Заметки с форматированием текста."
                )
                MainSection.Recipes -> PlaceholderScreen(
                    title = "Рецепты",
                    description = "Кулинарная книга, рецепты и список ингредиентов."
                )
                MainSection.More -> MoreScreen(
                    darkTheme = darkTheme,
                    textScale = textScale,
                    onThemeChange = onThemeChange,
                    onTextScaleChange = onTextScaleChange
                )
            }
        }
    }
}

@Composable
private fun PlaceholderScreen(title: String, description: String) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Text(description, style = MaterialTheme.typography.bodyLarge)
        Text(
            "Базовая оболочка создана. Функции будут добавляться по этапам.",
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
private fun MoreScreen(
    darkTheme: Boolean,
    textScale: Float,
    onThemeChange: (Boolean) -> Unit,
    onTextScaleChange: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Ещё", style = MaterialTheme.typography.headlineMedium)
        Text("Фильмы · Дни рождения · Цикл · Настройки")
        Text("Тема", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(onClick = { onThemeChange(false) }, enabled = darkTheme) {
                Text("Светлая")
            }
            Button(onClick = { onThemeChange(true) }, enabled = !darkTheme) {
                Text("Тёмная")
            }
        }
        Text("Размер текста: ${(textScale * 100).toInt()}%", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { onTextScaleChange(textScale - 0.05f) },
                enabled = textScale > 0.5f
            ) { Text("−") }
            Button(
                onClick = { onTextScaleChange(textScale + 0.05f) },
                enabled = textScale < 1.5f
            ) { Text("+") }
        }
        Text(
            "Тема и размер текста сохраняются на устройстве. Диапазон размера — 50–150%, шаг — 5%.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}
