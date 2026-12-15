package ru.planner.standalone

import android.os.Bundle
import android.content.Intent
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    private var sharedUrl by mutableStateOf("")
    private var widgetRequest by mutableStateOf("")
    private fun receive(intent: Intent?) {
        widgetRequest = intent?.getStringExtra("planner_widget").orEmpty().takeIf { it in listOf("today", "calendar", "shopping", "quick") }.orEmpty()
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
        if (savedInstanceState == null) receive(intent) else { sharedUrl = savedInstanceState.getString("sharedUrl").orEmpty(); widgetRequest = savedInstanceState.getString("widgetRequest").orEmpty() }
        ReminderWorker.schedule(this)
        val db = PlannerDb.get(this)
        lifecycleScope.launch {
            try { withContext(Dispatchers.IO) { BackupPreferences.applyPending(this@MainActivity, db) } }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { android.widget.Toast.makeText(this@MainActivity, "Не удалось применить настройки копии", android.widget.Toast.LENGTH_LONG).show() }
            setContent { Planner(db.tasks(), db.shopping(), db.notes(), db.recipes(), db.movies(), db.birthdays(), sharedUrl, { sharedUrl = "" }, widgetRequest) { widgetRequest = "" } }
        }
    }
    override fun onResume() {
        super.onResume()
        ReminderWorker.refresh(this)
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("sharedUrl", sharedUrl)
        outState.putString("widgetRequest", widgetRequest)
        super.onSaveInstanceState(outState)
    }
}

private val sections = listOf("План", "Покупки", "Заметки", "Рецепты", "Меню")
@Composable
fun Planner(dao: TaskDao, shopping: ShoppingDao, notes: NoteDao, recipes: RecipeDao, movies: MovieDao, birthdays: BirthdayDao, sharedUrl: String, consumeShare: () -> Unit, widgetRequest: String = "", consumeWidget: () -> Unit = {}) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val settings = remember { AppearanceSettings(context) }
    val systemDark = isSystemInDarkTheme()
    val dark = when (settings.theme) { "light" -> false; "dark" -> true; else -> systemDark }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val adjusted = androidx.compose.ui.unit.Density(density.density, if (settings.scale == 0) density.fontScale else settings.scale / 100f)
    val colors = if (dark) darkColorScheme(primary = Color(0xFFA5DFAD), background = Color(0xFF172B24), primaryContainer = Color(0xFF40594B), onPrimaryContainer = Color(0xFFF0F5EB), surface = Color(0xFF253B32), onSurface = Color(0xFFF0F5EB))
    else lightColorScheme(primary = Color(0xFF467B50), background = Color(0xFFF2F5EB), primaryContainer = Color(0xFFCBDDC3), onPrimaryContainer = Color(0xFF254B32), surface = Color.White, onSurface = Color(0xFF254B32))
    var selected by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(sharedUrl) { if (sharedUrl.isNotBlank()) selected = 3 }
    var addMenu by remember { mutableStateOf(false) }
    var request by rememberSaveable { mutableStateOf("") }
    val consumeAdd = { request = "" }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    fun add(kind: String) {
        searchOpen = false
        selected = when(kind) { "task" -> 0; "purchase" -> 1; "note","movie" -> 2; "recipe" -> 3; else -> 4 }
        request = kind
        addMenu = false
    }
    LaunchedEffect(widgetRequest) {
        if (widgetRequest.isNotBlank()) {
            searchOpen = false
            selected = if (widgetRequest == "shopping") 1 else 0
            if (widgetRequest == "quick") request = "task"
            if (widgetRequest == "calendar" || widgetRequest == "today") request = widgetRequest
            consumeWidget()
        }
    }
    val sectionState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides adjusted) {
    MaterialTheme(colorScheme = colors) {
        Scaffold(containerColor = colors.background, topBar = {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { searchOpen = true }) { Text("Поиск") }
            }
        }, floatingActionButton = {
            if (!searchOpen && selected != 4) QuickAddButton({ add(listOf("task","purchase","note","recipe")[selected]) }, { addMenu = true })
            else if (!searchOpen) QuickAddButton({ addMenu = true }, { addMenu = true })
        }, bottomBar = {
            NavigationBar { settings.order.filter { it == 4 || it !in settings.hidden }.forEach { i ->
                val name = sections[i]
                NavigationBarItem(alwaysShowLabel = true, selected = selected == i, onClick = { selected = i }, icon = { Text(listOf("✓", "▤", "≡", "◇", "⋯")[i]) }, label = { Text(name, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) })
            } }
        }) { padding ->
            BoxWithConstraints(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
                val wide = maxWidth >= 600.dp
                if (addMenu) AlertDialog(onDismissRequest = { addMenu = false }, title = { Text("Создать") }, text = {
                    Column { listOf("task" to "Задачу","purchase" to "Покупку","note" to "Заметку","recipe" to "Рецепт","movie" to "Фильм","birthday" to "День рождения").forEach { (kind,label) -> TextButton(onClick = { add(kind) }) { Text(label) } } }
                }, confirmButton = { TextButton(onClick = { addMenu = false }) { Text("Отмена") } })
                if (searchOpen) GlobalSearch(dao, shopping, notes, recipes, movies, birthdays) { searchOpen = false }
                else sectionState.SaveableStateProvider(selected) {
                    if (selected == 0) Plan(dao, birthdays, wide, request, consumeAdd)
                    else if (selected == 1) Shopping(shopping, request, consumeAdd)
                    else if (selected == 2) NotesHome(notes, movies, wide, request, consumeAdd)
                    else if (selected == 3) Recipes(recipes, shopping, wide, sharedUrl, consumeShare, request, consumeAdd)
                    else CycleMenu(birthdays, settings, { selected = it }, request, consumeAdd)
                }
            }
        }
    }
    }
}

@Composable
private fun Plan(dao: TaskDao, birthdays: BirthdayDao, wide: Boolean, request: String, consumeAdd: () -> Unit) {
    var day by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(request) { if (request == "task" && editingId == null) { editingId = ""; consumeAdd() } }
    var priorityFilter by rememberSaveable { mutableIntStateOf(-1) }
    var taskQuery by rememberSaveable { mutableStateOf("") }
    var showDone by rememberSaveable { mutableStateOf(false) }
    val flow = remember(day) { dao.observe(day) }
    val tasks by flow.collectAsStateWithLifecycle(initialValue = emptyList())
    val people by remember(birthdays) { birthdays.observe() }.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var month by rememberSaveable { mutableStateOf(day.substring(0,7)) }
    var calendarOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(request) { if (request == "calendar" || request == "today") { day = LocalDate.now().toString(); calendarOpen = request == "calendar"; consumeAdd() } }
    val displayed = java.time.YearMonth.parse(month)
    val monthTasks by remember(month) { dao.observeRange(displayed.atDay(1).toString(), displayed.atEndOfMonth().toString()) }.collectAsStateWithLifecycle(emptyList())
    LaunchedEffect(day) { month = day.substring(0,7) }
    val calendar: @Composable () -> Unit = {
        PlanCalendar(displayed, LocalDate.parse(day), monthTasks, people, { month = it.toString() }, { day = it.toString() })
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("plan_settings", android.content.Context.MODE_PRIVATE) }
    var autoMove by remember { mutableStateOf(prefs.getBoolean("auto_move_overdue", false)) }
    var movedCount by remember { mutableIntStateOf(0) }
    var today by remember { mutableStateOf(LocalDate.now().toString()) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) today = LocalDate.now().toString()
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            today = LocalDate.now().toString()
            kotlinx.coroutines.delay(30000)
        }
    }
    val overdue by remember(today) { dao.overdue(today) }.collectAsStateWithLifecycle(emptyList())
    var maintenanceError by remember { mutableStateOf(false) }
    LaunchedEffect(today, autoMove) {
        try {
            dao.catchUp(today)
            if (autoMove) movedCount = dao.moveOverdue(today)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { maintenanceError = true }
    }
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
            ReminderWorker.refresh(context)
            editingId = null
        }, onStop = if (editTask != null && editTask.seriesId.isNotBlank()) ({ dao.stopSeries(editTask.seriesId, editTask.day); ReminderWorker.refresh(context); editingId = null }) else null)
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
            if (day == today && movedCount > 0) Text("Перенесено задач: " + movedCount)
            if (day == today && overdue.isNotEmpty()) {
                Text("Просроченные задачи: " + overdue.size, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { scope.launch { try { movedCount = dao.moveOverdue(today) } catch (e: Exception) { maintenanceError = true } } }) { Text("Перенести обычные задачи на сегодня") }
            }
            var settingsOpen by remember { mutableStateOf(false) }
            TextButton(onClick = { settingsOpen = true }) { Text("Настройки просроченных задач") }
            if (settingsOpen) AlertDialog(onDismissRequest = { settingsOpen = false }, title = { Text("Просроченные задачи") },
                text = { Column {
                    Row { RadioButton(!autoMove, { autoMove = false; prefs.edit().putBoolean("auto_move_overdue", false).apply() }); Text("Оставлять на исходной дате", Modifier.padding(top = 12.dp)) }
                    Row { RadioButton(autoMove, { autoMove = true; prefs.edit().putBoolean("auto_move_overdue", true).apply() }); Text("Переносить обычные задачи на сегодня", Modifier.padding(top = 12.dp)) }
                    Text("Повторяющиеся задачи не переносятся автоматически.")
                } }, confirmButton = { TextButton(onClick = { settingsOpen = false }) { Text("Готово") } })
            val permissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
            TextButton(onClick = {
                if (android.os.Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    permissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    context.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName))
                }
            }) { Text("Настроить уведомления") }
            var reminderSettings by remember { mutableStateOf(false) }
            TextButton(onClick = { reminderSettings = true }) { Text("Время напоминаний") }
            if (reminderSettings) ReminderSettings { reminderSettings = false }
            Button(onClick = { editingId = "" }) { Text("Добавить задачу") }
            OutlinedTextField(taskQuery, { taskQuery = it }, label = { Text("Поиск задач за день") }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
    val planScroll = rememberLazyListState()
    val list: @Composable () -> Unit = {
        LazyColumn(state = planScroll, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!wide) item(key = "calendar") {
                TextButton(onClick = { calendarOpen = !calendarOpen }) { Text(if (calendarOpen) "Свернуть календарь" else "Показать календарь") }
                if (calendarOpen) calendar()
            }
            item(key = "header") { header() }
            items(tasks.filter { !it.completed && SearchText.matches(taskQuery, it.title, it.description) && (priorityFilter == -1 || it.priority == priorityFilter) }.sortedWith(compareByDescending<Task> { it.priority }.thenBy { it.time.ifBlank { "99:99" } }.thenBy { it.title }), key = { it.id }) { task ->
                TaskRow(task, { scope.launch { dao.complete(task.id, it); ReminderWorker.refresh(context) } }, { editingId = task.id })
            }
            if (day == today && overdue.isNotEmpty()) {
                item { Text("Просроченные", color = MaterialTheme.colorScheme.error) }
                items(overdue, key = { "overdue:" + it.id }) { task ->
                    TextButton(onClick = { day = task.day }) { Text(task.day + " · " + task.title) }
                }
            }
            item { TextButton(onClick = { showDone = !showDone }) { Text("Выполненные (${tasks.count { it.completed }})") } }
            if (showDone) items(tasks.filter { it.completed && SearchText.matches(taskQuery, it.title, it.description) && (priorityFilter == -1 || it.priority == priorityFilter) }, key = { it.id }) { task ->
                TaskRow(task, { scope.launch { dao.complete(task.id, it); ReminderWorker.refresh(context) } }, { editingId = task.id })
            }
        }
    }
    if (wide) Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { calendar() }
        Box(Modifier.weight(1f)) { list() }
    } else list()
}
