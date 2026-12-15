package ru.planner.standalone

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

object TaskPriorities {
    fun label(value: Int) = when(value) { 3 -> "Высокий"; 2 -> "Средний"; 1 -> "Низкий"; else -> "Без приоритета" }
    fun validTime(value: String): Boolean = value.isBlank() || (Regex("""\d{2}:\d{2}""").matches(value) && runCatching { LocalTime.parse(value) }.isSuccess)
}

@Composable
fun TaskRow(task: Task, complete: (Boolean) -> Unit, edit: () -> Unit) {
    val color = when(task.priority) { 3 -> Color(0xFFB84A4A); 2 -> Color(0xFFC17B28); 1 -> Color(0xFF467B50); else -> MaterialTheme.colorScheme.outline }
    PlannerCard { Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Checkbox(task.completed, complete)
        Column(Modifier.weight(1f).clickable(onClick = edit).padding(vertical = 8.dp)) {
            Text(task.title, style = MaterialTheme.typography.titleMedium)
            Text(listOf(task.time, TaskPriorities.label(task.priority)).filter { it.isNotBlank() }.joinToString(" · "), color = color)
            if (task.seriesId.isNotBlank()) Text("Повторяющаяся задача", style = MaterialTheme.typography.labelSmall)
            if (task.originalDay.isNotBlank() && task.originalDay != task.day) Text("Исходная дата: " + task.originalDay)
            if (task.description.isNotBlank()) Text(task.description, maxLines = 2)
        }
        }
        Row { TextButton(onClick = edit) { Text("Изменить") }; TrashButton(task.title) { dao, now -> dao.trashTask(task.id, now) } }
    }
}

@Composable
fun TaskEditor(task: Task?, day: String, onCancel: () -> Unit, onSave: suspend (Task, String) -> Unit, onStop: (suspend () -> Unit)? = null) {
    var title by rememberSaveable(task?.id) { mutableStateOf(task?.title.orEmpty()) }
    var description by rememberSaveable(task?.id) { mutableStateOf(task?.description.orEmpty()) }
    var date by rememberSaveable(task?.id) { mutableStateOf(task?.day ?: day) }
    var time by rememberSaveable(task?.id) { mutableStateOf(task?.time.orEmpty()) }
    var priority by rememberSaveable(task?.id) { mutableIntStateOf(task?.priority ?: 0) }
    var rule by rememberSaveable { mutableStateOf("none") }
    var confirmStop by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    if (confirmStop && onStop != null) AlertDialog(onDismissRequest = { if (!busy) confirmStop = false },
        title = { Text("Остановить повторения?") },
        text = { Text("Будущие невыполненные повторения после выбранной даты будут удалены. Выполненные записи сохранятся.") },
        confirmButton = { TextButton(enabled = !busy, onClick = {
            busy = true
            scope.launch {
                try { onStop(); confirmStop = false }
                catch (e: Exception) { error = "Не удалось остановить серию"; confirmStop = false }
                finally { busy = false }
            }
        }) { Text("Остановить") } },
        dismissButton = { TextButton(enabled = !busy, onClick = { confirmStop = false }) { Text("Отмена") } })
    else AlertDialog(onDismissRequest = { if (!busy) onCancel() }, title = { Text(if (task == null) "Новая задача" else "Редактирование") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, modifier = Modifier.fillMaxWidth(), trailingIcon = { VoiceInput { spoken -> title = if (title.isBlank()) spoken else title + " " + spoken } }, enabled = !busy, label = { Text("Название") })
                OutlinedTextField(description, { description = it }, modifier = Modifier.fillMaxWidth(), trailingIcon = { VoiceInput { spoken -> description = if (description.isBlank()) spoken else description + " " + spoken } }, enabled = !busy, label = { Text("Описание") })
                OutlinedTextField(date, { date = it }, enabled = !busy, label = { Text("Дата (ГГГГ-ММ-ДД)") })
                OutlinedTextField(time, { time = it }, enabled = !busy, label = { Text("Время (ЧЧ:ММ, необязательно)") })
                (0..3).forEach { value -> FilterChip(priority == value, { priority = value }, enabled = !busy, label = { Text(TaskPriorities.label(value)) }) }
                if (task == null) {
                    Text("Повторение")
                    Recurrences.rules.forEach { (value, label) -> FilterChip(rule == value, { rule = value }, enabled = !busy, label = { Text(label) }) }
                } else if (task.seriesId.isNotBlank()) Text("Изменяется только это повторение")
                if (onStop != null) TextButton(enabled = !busy, onClick = { confirmStop = true }) { Text("Остановить будущие повторения") }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        }, confirmButton = {
            TextButton(enabled = !busy && title.isNotBlank(), onClick = {
                val parsed = runCatching { LocalDate.parse(date.trim()) }.getOrNull()
                if (parsed == null || !TaskPriorities.validTime(time.trim())) error = "Проверь дату и время"
                else {
                    val saved = Task(task?.id ?: UUID.randomUUID().toString(), title.trim(), parsed.toString(), task?.completed ?: false, description, time.trim(), priority, task?.seriesId.orEmpty(), task?.originalDay.orEmpty())
                    busy = true
                    scope.launch { try { onSave(saved, rule) } catch (e: Exception) { error = "Не удалось сохранить" } finally { busy = false } }
                }
            }) { Text("Сохранить") }
        }, dismissButton = { TextButton(enabled = !busy, onClick = onCancel) { Text("Отмена") } })
}
