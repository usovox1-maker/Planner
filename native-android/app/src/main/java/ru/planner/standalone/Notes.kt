package ru.planner.standalone

import androidx.compose.foundation.layout.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.util.UUID

@Entity(tableName = "note_folders")
data class NoteFolder(@PrimaryKey val id: String, val title: String, @ColumnInfo(defaultValue = "0") val deletedAt: Long = 0)

@Entity(tableName = "notes", foreignKeys = [ForeignKey(entity = NoteFolder::class, parentColumns = ["id"], childColumns = ["folderId"], onDelete = ForeignKey.SET_NULL)], indices = [Index("folderId")])
data class Note(@PrimaryKey val id: String, val folderId: String?, val title: String, val body: String, val updatedAt: Long, @ColumnInfo(defaultValue = "0") val deletedAt: Long = 0)

@Dao
interface NoteDao {
    @Query("SELECT * FROM note_folders WHERE deletedAt = 0 ORDER BY title")
    fun folders(): Flow<List<NoteFolder>>
    @Query("SELECT * FROM notes WHERE deletedAt = 0 ORDER BY updatedAt DESC")
    fun notes(): Flow<List<Note>>
    @Query("SELECT * FROM notes WHERE deletedAt > 0 ORDER BY deletedAt DESC") fun trashed(): Flow<List<Note>>
    @Query("UPDATE notes SET deletedAt = :now WHERE id = :id AND deletedAt = 0") suspend fun trash(id: String, now: Long)
    @Query("UPDATE notes SET deletedAt = 0 WHERE id = :id AND deletedAt > :cutoff") suspend fun restore(id: String, cutoff: Long)
    @Query("UPDATE notes SET deletedAt = 0 WHERE deletedAt > :cutoff") suspend fun restoreAll(cutoff: Long)
    @Query("DELETE FROM notes WHERE deletedAt > 0 AND deletedAt <= :cutoff") suspend fun purgeExpired(cutoff: Long)
    @Query("DELETE FROM notes WHERE id = :id AND deletedAt > 0") suspend fun purge(id: String)
    @Query("DELETE FROM notes WHERE deletedAt > 0") suspend fun purgeAll()
    @Insert suspend fun addFolder(folder: NoteFolder)
    @Upsert suspend fun save(note: Note)
}

@Composable
fun Notes(dao: NoteDao, wide: Boolean, request: String = "", consumeAdd: () -> Unit = {}) {
    val folders by remember(dao) { dao.folders() }.collectAsStateWithLifecycle(emptyList())
    val notes by remember(dao) { dao.notes() }.collectAsStateWithLifecycle(emptyList())
    var filter by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var folderName by rememberSaveable { mutableStateOf("") }
    var creatingFolder by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var id by rememberSaveable { mutableStateOf("") }
    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var folderId by rememberSaveable { mutableStateOf<String?>(null) }
    var error by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun open(note: Note?) {
        id = note?.id ?: UUID.randomUUID().toString()
        title = note?.title ?: ""
        body = note?.body ?: ""
        folderId = if (note != null) note.folderId else filter.takeIf { it.isNotEmpty() }
        editing = true
    }
    LaunchedEffect(request) { if (request == "note") { if (!editing) open(null); consumeAdd() } }
    BackHandler(enabled = editing && !saving) { editing = false }
    if (creatingFolder) AlertDialog(onDismissRequest = { creatingFolder = false },
        title = { Text("Новая папка") },
        text = { OutlinedTextField(folderName, { folderName = it }, label = { Text("Название") }, trailingIcon = { VoiceInput { folderName = it } }) },
        confirmButton = { TextButton(enabled = folderName.isNotBlank() && !saving, onClick = {
            val folder = NoteFolder(UUID.randomUUID().toString(), folderName.trim())
            saving = true
            scope.launch { try { dao.addFolder(folder); filter = folder.id; folderName = ""; creatingFolder = false; error = false } catch (e: Exception) { error = true } finally { saving = false } }
        }) { Text("Создать") } },
        dismissButton = { TextButton(onClick = { creatingFolder = false }) { Text("Отмена") } })
    var deleteTarget by remember { mutableStateOf<Note?>(null) }
    deleteTarget?.let { note -> AlertDialog(onDismissRequest = { deleteTarget = null }, title = { Text("Переместить в корзину?") }, text = { Text(note.title) }, confirmButton = { TextButton(onClick = { scope.launch { try { dao.trash(note.id, System.currentTimeMillis()); deleteTarget = null } catch (e: Exception) { error = true } } }) { Text("Удалить") } }, dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Отмена") } }) }
    val listingScroll = rememberLazyListState()
    val editorScroll = rememberLazyListState()
    val listing: @Composable () -> Unit = {
        LazyColumn(state = listingScroll, contentPadding = PaddingValues(top=8.dp,bottom=84.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("Заметки", style = MaterialTheme.typography.headlineLarge) }
            item { OutlinedTextField(query, { query = it }, label = { Text("Поиск заметок") }, modifier = Modifier.fillMaxWidth(), trailingIcon = { VoiceInput { query = it } }) }
            item { PlannerButton(enabled = !editing, onClick = { open(null) }) { Text("Новая заметка") } }
            item { TextButton(onClick = { creatingFolder = true }) { Text("Новая папка") } }
            item { FilterChip(filter.isEmpty(), { filter = "" }, label = { Text("Все заметки") }) }
            items(folders, key = { "folder-" + it.id }) { folder ->
                FilterChip(filter == folder.id, { filter = folder.id }, label = { Text(folder.title) })
                TrashButton(folder.title, !editing) { trash, now -> trash.trashNoteFolder(folder.id, now); if (filter == folder.id) filter = "" }
            }
            val visible = notes.filter { (filter.isEmpty() || it.folderId == filter) && (it.title.contains(query, true) || it.body.contains(query, true)) }
            if (visible.isEmpty()) item { EmptyState("Нет заметок", "Создайте заметку или выберите другую папку.") }
            items(visible, key = { it.id }) { note ->
                OutlinedButton(enabled = !editing, onClick = { open(note) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(note.title.ifBlank { "Без названия" }, style = MaterialTheme.typography.titleMedium)
                        Text(note.body, maxLines = 2)
                    }
                }
                TextButton(enabled = !editing, onClick = { deleteTarget = note }) { Text("В корзину") }
            }
        }
    }
    val editor: @Composable () -> Unit = {
        if (editing) Column(Modifier.fillMaxSize()) {
            EditorHeader("Редактор заметки", saving, title.isNotBlank() || body.isNotBlank(), { editing = false }) {
                val note = Note(id, folderId, title.trim(), body, System.currentTimeMillis())
                saving = true
                scope.launch { try { dao.save(note); editing = false; error = false } catch (e: Exception) { error = true } finally { saving = false } }
            }
            if (error) Text("Не удалось сохранить", color = MaterialTheme.colorScheme.error)
            LazyColumn(state = editorScroll, modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom=84.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { OutlinedTextField(title, { title = it }, trailingIcon = { VoiceInput { spoken -> title = if (title.isBlank()) spoken else title + " " + spoken } }, label = { Text("Заголовок") }, modifier = Modifier.fillMaxWidth()) }
            item { OutlinedTextField(body, { body = it }, trailingIcon = { VoiceInput { spoken -> body = if (body.isBlank()) spoken else body + " " + spoken } }, label = { Text("Текст") }, minLines = 5, modifier = Modifier.fillMaxWidth()) }
            item { Text("Папка"); FilterChip(folderId == null, { folderId = null }, label = { Text("Без папки") }) }
            items(folders, key = { it.id }) { folder -> FilterChip(folderId == folder.id, { folderId = folder.id }, label = { Text(folder.title) }) }
            }
        } else EmptyState("Редактор заметки", "Выберите заметку или создайте новую.")
    }
    if (wide) Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(Modifier.weight(1f)) { listing() }
        Box(Modifier.weight(1f)) { editor() }
    } else if (editing) editor() else listing()
}
