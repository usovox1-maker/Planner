package ru.planner.standalone

import androidx.room.*
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.MonthDay
import java.time.YearMonth
import java.util.UUID
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Entity(tableName = "birthdays")
data class Birthday(@PrimaryKey val id: String, val name: String, val month: Int, val day: Int, val year: Int?, val comment: String, @ColumnInfo(defaultValue = "0") val deletedAt: Long = 0)

@Dao
interface BirthdayDao {
    @Query("SELECT * FROM birthdays WHERE deletedAt = 0") suspend fun all(): List<Birthday>
    @Query("SELECT * FROM birthdays WHERE deletedAt = 0 ORDER BY month, day, name")
    fun observe(): Flow<List<Birthday>>
    @Upsert suspend fun save(person: Birthday)
}

object BirthdayDates {
    fun occurrence(person: Birthday, year: Int): LocalDate = MonthDay.of(person.month, person.day).atYear(year)
    fun next(person: Birthday, today: LocalDate): LocalDate = occurrence(person, today.year).let { if (it.isBefore(today)) occurrence(person, today.year + 1) else it }
}

@Composable
fun BirthdayScreen(dao: BirthdayDao, back: () -> Unit, request: String = "", consumeAdd: () -> Unit = {}) {
    val people by remember(dao) { dao.observe() }.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    var editing by rememberSaveable { mutableStateOf(false) }
    var id by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var day by rememberSaveable { mutableStateOf("") }
    var month by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var calendarMonth by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    var busy by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf("") }
    val today = LocalDate.now()
    fun open(person: Birthday?) {
        id = person?.id ?: UUID.randomUUID().toString()
        name = person?.name.orEmpty(); day = person?.day?.toString().orEmpty(); month = person?.month?.toString().orEmpty()
        error = ""; editing = true
    }
    LaunchedEffect(request,people) { if (request == "birthday") { if (!editing) open(null); consumeAdd() } else if(request.startsWith("open:b:")) people.firstOrNull{it.id==request.removePrefix("open:b:")}?.let{query="";open(it);consumeAdd()} }
    BackHandler(enabled= !busy) { if(editing) editing=false else back() }
    LazyColumn(contentPadding=PaddingValues(top=8.dp,bottom=84.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { TextButton(onClick = { if (editing) editing = false else back() }, enabled = !busy) { Text("Назад") }; Text("Дни рождения", style = MaterialTheme.typography.headlineLarge) }
        if (editing) {
            item {
                EditorHeader("День рождения", busy, name.isNotBlank(), { editing = false }) {
                    val date = runCatching { LocalDate.of(2000, month.toInt(), day.toInt()) }.getOrNull()
                    if (date == null) error = "Проверь дату рождения"
                    else {
                        busy = true
                        scope.launch {
                            try { dao.save(Birthday(id, name.trim(), date.monthValue, date.dayOfMonth, null, "")); ReminderWorker.refresh(context); editing = false; error = "" }
                            catch (e: Exception) { error = "Не удалось сохранить" }
                            finally { busy = false }
                        }
                    }
                }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
            item { OutlinedTextField(name, { name = it }, trailingIcon = { VoiceInput { spoken -> name = if (name.isBlank()) spoken else name + " " + spoken } }, label = { Text("Имя") }, modifier = Modifier.fillMaxWidth()) }
            item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(day, { day = it.filter(Char::isDigit).take(2) }, label = { Text("День") }, modifier = Modifier.weight(1f))
                OutlinedTextField(month, { month = it.filter(Char::isDigit).take(2) }, label = { Text("Месяц") }, modifier = Modifier.weight(1f))
            } }
        } else {
            item { PlannerButton(onClick = { open(null) }) { Text("Добавить день рождения") } }
            item { OutlinedTextField(query, { query = it }, label = { Text("Поиск") }, modifier = Modifier.fillMaxWidth(), trailingIcon={VoiceInput{query=it}}) }
            item {
                val month = YearMonth.parse(calendarMonth)
                PlannerCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        TextButton(onClick = { calendarMonth = month.minusMonths(1).toString() }) { Text("‹") }
                        Text(month.format(java.time.format.DateTimeFormatter.ofPattern("LLLL yyyy", java.util.Locale.forLanguageTag("ru"))), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { calendarMonth = month.plusMonths(1).toString() }) { Text("›") }
                    }
                    val weekdays = listOf("Пн","Вт","Ср","Чт","Пт","Сб","Вс")
                    Row(Modifier.fillMaxWidth()) { weekdays.forEach { Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall) } }
                    val offset = month.atDay(1).dayOfWeek.value - 1
                    val cells = List(offset) { 0 } + (1..month.lengthOfMonth()).toList()
                    cells.chunked(7).forEach { week ->
                        Row(Modifier.fillMaxWidth()) {
                            repeat(7) { column ->
                                val number = week.getOrNull(column)
                                Box(Modifier.weight(1f).height(38.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                    if (number != null && number > 0) {
                                        Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                                            Text(number.toString(), style = MaterialTheme.typography.bodyMedium)
                                            if (people.any { it.month == month.monthValue && it.day == number }) Text("•", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item { Text("Ближайшие дни рождения", style = MaterialTheme.typography.titleMedium) }
            val visible = people.filter { it.name.contains(query, true) }.sortedBy { BirthdayDates.next(it, today) }
            if (visible.isEmpty()) item { Text("Нет записей") }
            items(visible, key = { it.id }) { person ->
                val next = BirthdayDates.next(person, today)
                OutlinedButton(onClick = { open(person) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(person.name, style = MaterialTheme.typography.titleMedium)
                        Text(next.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM", java.util.Locale.forLanguageTag("ru"))))
                    }
                }
                TrashButton(person.name) { trash, now -> trash.trashBirthday(person.id, now) }
            }
        }
    }
}
