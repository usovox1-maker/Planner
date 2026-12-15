package ru.planner.standalone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun TrashButton(title: String, enabled: Boolean = true, move: suspend (TrashDao, Long) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    TextButton(enabled = enabled && !busy, onClick = { confirm = true; error = false }) { Text("В корзину") }
    if (confirm) AlertDialog(onDismissRequest = { if (!busy) confirm = false },
        title = { Text("Переместить в корзину?") }, text = { Text(title) },
        confirmButton = { TextButton(enabled = !busy, onClick = {
            busy = true
            scope.launch {
                try { move(PlannerDb.get(context).trash(), System.currentTimeMillis()); ReminderWorker.refresh(context); confirm = false }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = true }
                finally { busy = false }
            }
        }) { Text("Удалить") } }, dismissButton = { TextButton(enabled = !busy, onClick = { confirm = false }) { Text("Отмена") } })
    if (error) Text("Не удалось переместить в корзину", color = MaterialTheme.colorScheme.error)
}
