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
fun TrashScreen(dao: NoteDao, back: () -> Unit) {
    BackHandler(onBack = back)
    val entries by remember(dao) { dao.trashed() }.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(dao) { while (true) { now = System.currentTimeMillis(); try { dao.purgeExpired(TrashRetention.cutoff(now)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = true }; kotlinx.coroutines.delay(60000) } }
    val visible = entries.filter { it.deletedAt > TrashRetention.cutoff(now) }
    fun perform(action: suspend () -> Unit) { scope.launch { try { action(); error = false } catch (e: Exception) { error = true } } }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { TextButton(onClick = back) { Text("Назад") }; Text("Корзина", style = MaterialTheme.typography.headlineLarge); Text("Записи хранятся 30 дней") }
        item { Row { TextButton(enabled = visible.isNotEmpty(), onClick = { perform { dao.restoreAll(TrashRetention.cutoff(System.currentTimeMillis())) } }) { Text("Восстановить всё") }; TextButton(enabled = visible.isNotEmpty(), onClick = { confirm = "" }) { Text("Очистить") } } }
        if (error) item { Text("Не удалось выполнить операцию", color = MaterialTheme.colorScheme.error) }
        if (visible.isEmpty()) item { Text("Корзина пуста") }
        items(visible, key = { it.id }) { note ->
            OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                Text("Заметки", style = MaterialTheme.typography.labelMedium)
                Text(note.title.ifBlank { "Без названия" })
                Text(note.body, maxLines = 2)
                Text("Осталось дней: " + TrashRetention.remaining(note.deletedAt, now))
                Row { TextButton(onClick = { perform { dao.restore(note.id, TrashRetention.cutoff(System.currentTimeMillis())) } }) { Text("Восстановить") }; TextButton(onClick = { confirm = note.id }) { Text("Удалить") } }
            } }
        }
    }
    confirm?.let { id -> AlertDialog(onDismissRequest = { confirm = null }, title = { Text("Удалить навсегда?") }, text = { Text("Восстановить записи будет невозможно.") }, confirmButton = { TextButton(onClick = { perform { if (id.isEmpty()) dao.purgeAll() else dao.purge(id); confirm = null } }) { Text("Удалить") } }, dismissButton = { TextButton(onClick = { confirm = null }) { Text("Отмена") } }) }
}
