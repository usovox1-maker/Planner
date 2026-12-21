package ru.planner.standalone

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.NoteAlt
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.planner.standalone.data.SettingsStore
import ru.planner.standalone.ui.theme.PlannerTheme

private enum class Destination(val label: String) {
    Plan("План"), Purchases("Покупки"), Notes("Заметки"), Recipes("Рецепты"), More("Ещё")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = SettingsStore(applicationContext)
        setContent {
            val darkTheme by settings.darkTheme.collectAsState(initial = false)
            PlannerTheme(darkTheme = darkTheme) { PlannerApp() }
        }
    }
}

@Composable
private fun PlannerApp() {
    var destination by rememberSaveable { mutableStateOf(Destination.Plan) }
    var moreSection by rememberSaveable { mutableStateOf("Фильмы") }
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 700

    Scaffold(
        bottomBar = {
            if (!wide) NavigationBar {
                Destination.entries.forEach { item ->
                    NavigationBarItem(
                        selected = destination == item,
                        onClick = { destination = item },
                        icon = { Icon(destinationIcon(item), contentDescription = null) },
                        label = { Text(item.label) }
                    )
                }
            }
        }
    ) { padding ->
        Row(Modifier.fillMaxSize().padding(padding)) {
            if (wide) NavigationRail {
                Destination.entries.forEach { item ->
                    NavigationRailItem(
                        selected = destination == item,
                        onClick = { destination = item },
                        icon = { Icon(destinationIcon(item), contentDescription = null) },
                        label = { Text(item.label) }
                    )
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                when (destination) {
                    Destination.Plan -> SectionScreen("План", "Здесь появятся календарь и задачи.")
                    Destination.Purchases -> SectionScreen("Покупки", "Покупки будут привязаны к выбранной дате плана.")
                    Destination.Notes -> SectionScreen("Заметки", "Личные заметки и форматирование.")
                    Destination.Recipes -> SectionScreen("Рецепты", "Домашняя кулинарная книга Chester.")
                    Destination.More -> MoreScreen(moreSection) { moreSection = it }
                }
            }
        }
    }
}

@Composable
private fun destinationIcon(destination: Destination) = when (destination) {
    Destination.Plan -> Icons.Default.CalendarMonth
    Destination.Purchases -> Icons.Default.Checklist
    Destination.Notes -> Icons.Default.NoteAlt
    Destination.Recipes -> Icons.Default.Restaurant
    Destination.More -> Icons.Default.Menu
}

@Composable
private fun MoreScreen(selected: String, onSelect: (String) -> Unit) {
    val items = listOf("Фильмы", "Дни рождения", "Цикл", "Настройки")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Text("Ещё", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(16.dp))
        items.forEach { item ->
            ElevatedCard(Modifier.fillMaxWidth().padding(bottom = 8.dp), onClick = { onSelect(item) }) {
                Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(item, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (selected == item) Icon(Icons.Default.ExpandMore, contentDescription = "Выбрано")
                }
            }
        }
        SectionScreen(selected, when (selected) {
            "Фильмы" -> "Коллекция фильмов и сериалов."
            "Дни рождения" -> "Календарь и ближайшие дни рождения."
            "Цикл" -> "Закрытый раздел с PIN и биометрией."
            else -> "Тема, уведомления, размер текста и защита."
        })
    }
}

@Composable
private fun SectionScreen(title: String, description: String) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text(description, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
