package ru.planner.standalone
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
object TrashRetention {
    const val DAY = 86400000L
    const val PERIOD = 30 * DAY
    fun cutoff(now: Long) = now - PERIOD
    fun remaining(deleted: Long, now: Long) = ((deleted + PERIOD - now).coerceAtLeast(0) + DAY - 1) / DAY
}
@Composable
fun TrashScreen(dao: TrashDao, back: () -> Unit, openPrivate: () -> Unit) {
    BackHandler(onBack = back)
    val entries by remember(dao) { dao.entries() }.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    var confirm by remember { mutableStateOf<TrashedEntry?>(null) }
    var clearAll by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(dao) { while (true) { now = System.currentTimeMillis(); try { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { MediaCleanup.purge(context, null, null, TrashRetention.cutoff(now)) } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = true }; kotlinx.coroutines.delay(60000) } }
    val visible = entries.filter { it.deletedAt > TrashRetention.cutoff(now) }
    fun perform(action: suspend () -> Unit) { scope.launch { try { action(); ReminderWorker.refresh(context); error = false } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = true } } }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { TextButton(onClick = back) { Text("Назад") }; Text("Корзина", style = MaterialTheme.typography.headlineLarge); Text("Записи хранятся 30 дней") }
        item { TextButton(onClick = openPrivate) { Text("Защищённая корзина · Цикл") } }
        item { Row { TextButton(enabled = visible.isNotEmpty(), onClick = { perform { dao.restore(null, null, TrashRetention.cutoff(System.currentTimeMillis())) } }) { Text("Восстановить всё") }; TextButton(enabled = visible.isNotEmpty(), onClick = { clearAll = true }) { Text("Очистить корзину") } } }
        if (error) item { Text("Не удалось выполнить операцию", color = MaterialTheme.colorScheme.error) }
        if (visible.isEmpty()) item { Text("Корзина пуста") }
        items(visible, key = { it.kind + ":" + it.id }) { note ->
            OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                Text(trashSection(note.kind), style = MaterialTheme.typography.labelMedium)
                Text(note.title.ifBlank { "Без названия" })
                Text("Осталось дней: " + TrashRetention.remaining(note.deletedAt, now))
                Row { TextButton(onClick = { perform { dao.restore(note.kind, note.id, TrashRetention.cutoff(System.currentTimeMillis())) } }) { Text("Восстановить") }; TextButton(onClick = { confirm = note }) { Text("Удалить") } }
            } }
        }
    }
    if (clearAll || confirm != null) AlertDialog(onDismissRequest = { confirm = null; clearAll = false }, title = { Text("Удалить навсегда?") }, text = { Text("Восстановить записи будет невозможно. При удалении списка покупок удаляются и его продукты.") }, confirmButton = { TextButton(onClick = { val target = confirm; perform { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { MediaCleanup.purge(context, target?.kind, target?.id, Long.MAX_VALUE) }; confirm = null; clearAll = false } }) { Text("Удалить") } }, dismissButton = { TextButton(onClick = { confirm = null; clearAll = false }) { Text("Отмена") } })
}

private fun trashSection(kind: String) = when (kind) {
    "tasks" -> "План"
    "shopping_lists" -> "Списки покупок"
    "shopping_items" -> "Покупки"
    "note_folders" -> "Папки заметок"
    "notes" -> "Заметки"
    "recipe_groups" -> "Группы рецептов"
    "recipes" -> "Рецепты"
    "movies" -> "Фильмы"
    "birthdays" -> "Дни рождения"
    else -> kind
}
