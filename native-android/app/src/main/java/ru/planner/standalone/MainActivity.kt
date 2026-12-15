package ru.planner.standalone

import android.os.Bundle
import android.content.Intent
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    private var sharedUrl by mutableStateOf("")
    private fun receive(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            sharedUrl = SharedRecipeLink.extract(intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()).orEmpty()
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receive(intent)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) receive(intent) else sharedUrl = savedInstanceState.getString("sharedUrl").orEmpty()
        val db = PlannerDb.get(this)
        setContent { Planner(db.tasks(), db.shopping(), db.notes(), db.recipes(), db.movies(), db.birthdays(), sharedUrl) { sharedUrl = "" } }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("sharedUrl", sharedUrl)
        super.onSaveInstanceState(outState)
    }
}

private val sections = listOf("План", "Покупки", "Заметки", "Рецепты", "Меню")
@Composable
fun Planner(dao: TaskDao, shopping: ShoppingDao, notes: NoteDao, recipes: RecipeDao, movies: MovieDao, birthdays: BirthdayDao, sharedUrl: String, consumeShare: () -> Unit) {
    val dark = isSystemInDarkTheme()
    val colors = if (dark) darkColorScheme(primary = Color(0xFFA5DFAD), background = Color(0xFF172B24), surface = Color(0xFF253B32), onSurface = Color(0xFFF0F5EB))
    else lightColorScheme(primary = Color(0xFF467B50), background = Color(0xFFF2F5EB), surface = Color.White, onSurface = Color(0xFF254B32))
    var selected by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(sharedUrl) { if (sharedUrl.isNotBlank()) selected = 3 }
    val sectionState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    MaterialTheme(colorScheme = colors) {
        Scaffold(containerColor = colors.background, bottomBar = {
            NavigationBar { sections.forEachIndexed { i, name ->
                NavigationBarItem(selected = selected == i, onClick = { selected = i }, icon = { Text(listOf("✓", "▤", "≡", "◇", "⋯")[i]) }, label = { Text(name) })
            } }
        }) { padding ->
            BoxWithConstraints(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
                val wide = maxWidth >= 600.dp
                sectionState.SaveableStateProvider(selected) {
                    if (selected == 0) Plan(dao, birthdays, wide)
                    else if (selected == 1) Shopping(shopping)
                    else if (selected == 2) NotesHome(notes, movies, wide)
                    else if (selected == 3) Recipes(recipes, shopping, wide, sharedUrl, consumeShare)
                    else CycleMenu(birthdays)
                }
            }
        }
    }
}

@Composable
private fun Plan(dao: TaskDao, birthdays: BirthdayDao, wide: Boolean) {
    var day by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var priorityFilter by rememberSaveable { mutableIntStateOf(-1) }
    var showDone by rememberSaveable { mutableStateOf(false) }
    val flow = remember(day) { dao.observe(day) }
    val tasks by flow.collectAsStateWithLifecycle(initialValue = emptyList())
    val people by remember(birthdays) { birthdays.observe() }.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var month by rememberSaveable { mutableStateOf(day.substring(0,7)) }
    var calendarOpen by rememberSaveable { mutableStateOf(false) }
    val displayed = java.time.YearMonth.parse(month)
    val monthTasks by remember(month) { dao.observeRange(displayed.atDay(1).toString(), displayed.atEndOfMonth().toString()) }.collectAsStateWithLifecycle(emptyList())
    LaunchedEffect(day) { month = day.substring(0,7) }
    val calendar: @Composable () -> Unit = {
        PlanCalendar(displayed, LocalDate.parse(day), monthTasks, people, { month = it.toString() }, { day = it.toString() })
    }
    val today = LocalDate.now().toString()
    val overdue by remember(today) { dao.overdue(today) }.collectAsStateWithLifecycle(emptyList())
    var maintenanceError by remember { mutableStateOf(false) }
    LaunchedEffect(month, day) {
        try {
            dao.materialize(displayed.atDay(1).toString(), displayed.atEndOfMonth().toString())
            dao.materialize(day, day)
            maintenanceError = false
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { maintenanceError = true }
    }
    val editTask = tasks.firstOrNull { it.id == editingId }
    if (editingId == "" || editTask != null) {
        TaskEditor(editTask, day, onCancel = { editingId = null }, onSave = { task, rule ->
            if (editTask != null) dao.update(task) else if (rule == "none") dao.insert(task) else {
                dao.createRecurring(task, rule)
                dao.materialize(displayed.atDay(1).toString(), displayed.atEndOfMonth().toString())
            }
            editingId = null
        })
    }
    val header: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("План", style = MaterialTheme.typography.headlineLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { day = LocalDate.parse(day).minusDays(1).toString() }) { Text("‹") }
                Text(day, modifier = Modifier.weight(1f).padding(top = 12.dp))
                OutlinedButton(onClick = { day = LocalDate.parse(day).plusDays(1).toString() }) { Text("›") }
            }
            Holidays.names(LocalDate.parse(day)).forEach { Text(it, color = MaterialTheme.colorScheme.error) }
            people.filter { BirthdayDates.occurrence(it, LocalDate.parse(day).year).toString() == day }.forEach { Text("День рождения: " + it.name, color = MaterialTheme.colorScheme.primary) }
            Text(if (tasks.isEmpty()) "Нет задач" else "Выполнено: ${tasks.count { it.completed }} из ${tasks.size}")
            LinearProgressIndicator(progress = { if (tasks.isEmpty()) 0f else tasks.count { it.completed }.toFloat() / tasks.size }, modifier = Modifier.fillMaxWidth())
            if (maintenanceError) Text("Не удалось обновить повторения", color = MaterialTheme.colorScheme.error)
            if (day == today && overdue.isNotEmpty()) {
                Text("Просроченные задачи: " + overdue.size, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { scope.launch { try { dao.moveOverdue(today) } catch (e: Exception) { maintenanceError = true } } }) { Text("Перенести обычные задачи на сегодня") }
            }
            Button(onClick = { editingId = "" }) { Text("Добавить задачу") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Приоритет:", Modifier.padding(top = 12.dp))
                var expanded by remember { mutableStateOf(false) }
                Box {
                    TextButton(onClick = { expanded = true }) { Text(if (priorityFilter == -1) "Все" else TaskPriorities.label(priorityFilter)) }
                    DropdownMenu(expanded, { expanded = false }) {
                        (-1..3).forEach { value -> DropdownMenuItem(text = { Text(if (value == -1) "Все" else TaskPriorities.label(value)) }, onClick = { priorityFilter = value; expanded = false }) }
                    }
                }
            }
        }
    }
    val list: @Composable () -> Unit = {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(tasks.filter { !it.completed && (priorityFilter == -1 || it.priority == priorityFilter) }.sortedWith(compareByDescending<Task> { it.priority }.thenBy { it.time.ifBlank { "99:99" } }.thenBy { it.title }), key = { it.id }) { task ->
                TaskRow(task, { scope.launch { dao.complete(task.id, it) } }, { editingId = task.id })
            }
            if (day == today && overdue.isNotEmpty()) {
                item { Text("Просроченные", color = MaterialTheme.colorScheme.error) }
                items(overdue, key = { "overdue:" + it.id }) { task ->
                    TextButton(onClick = { day = task.day }) { Text(task.day + " · " + task.title) }
                }
            }
            item { TextButton(onClick = { showDone = !showDone }) { Text("Выполненные (${tasks.count { it.completed }})") } }
            if (showDone) items(tasks.filter { it.completed && (priorityFilter == -1 || it.priority == priorityFilter) }, key = { it.id }) { task ->
                TaskRow(task, { scope.launch { dao.complete(task.id, it) } }, { editingId = task.id })
            }
        }
    }
    if (wide) Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(Modifier.weight(1f)) { calendar() }; Column(Modifier.weight(1f)) { header(); Box(Modifier.weight(1f)) { list() } }
    } else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(onClick = { calendarOpen = !calendarOpen }) { Text(if (calendarOpen) "Свернуть календарь" else "Показать календарь") }
        if (calendarOpen) calendar()
        header(); Box(Modifier.weight(1f)) { list() }
    }
}
