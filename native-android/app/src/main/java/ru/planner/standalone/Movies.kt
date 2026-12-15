package ru.planner.standalone

import androidx.compose.foundation.layout.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.util.UUID
import java.time.LocalDate

@Entity(tableName = "movies")
data class Movie(@PrimaryKey val id: String, val title: String, val year: String, val genre: String, val description: String, val status: String, val rating: Int, val comment: String, val source: String, val watchedAt: String, @ColumnInfo(defaultValue = "''") val poster: String = "", @ColumnInfo(defaultValue = "0") val deletedAt: Long = 0)

@Dao
interface MovieDao {
    @Query("SELECT * FROM movies WHERE deletedAt = 0 ORDER BY title")
    fun movies(): Flow<List<Movie>>
    @Upsert suspend fun save(movie: Movie)
}

@Composable
fun NotesHome(notes: NoteDao, movies: MovieDao, wide: Boolean, request: String = "", consumeAdd: () -> Unit = {}) {
    var films by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(request) { when (request) { "movie" -> films=true; "note" -> films=false; "show-movies" -> {films=true;consumeAdd()}; "show-notes" -> {films=false;consumeAdd()}; else -> Unit } }
    val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    Column {
        Row {
            FilterChip(!films, { films = false }, label = { Text("Заметки") })
            Spacer(Modifier.width(8.dp))
            FilterChip(films, { films = true }, label = { Text("Фильмы") })
        }
        Box(Modifier.weight(1f)) {
            holder.SaveableStateProvider(films) {
                if (films) Movies(movies, wide, request, consumeAdd) else Notes(notes, wide, request, consumeAdd)
            }
        }
    }
}

@Composable
fun Movies(dao: MovieDao, wide: Boolean, request: String = "", consumeAdd: () -> Unit = {}) {
    val movies by remember(dao) { dao.movies() }.collectAsStateWithLifecycle(emptyList())
    val statuses = listOf("Хочу посмотреть", "Смотрю", "Просмотрено")
    var filter by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf(false) }
    var id by rememberSaveable { mutableStateOf("") }
    var title by rememberSaveable { mutableStateOf("") }
    var year by rememberSaveable { mutableStateOf("") }
    var genre by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf(statuses.first()) }
    var rating by rememberSaveable { mutableIntStateOf(0) }
    var comment by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf("") }
    var watchedAt by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var poster by rememberSaveable { mutableStateOf("") }
    var importing by rememberSaveable { mutableStateOf(false) }
    var url by rememberSaveable { mutableStateOf("") }
    fun open(movie: Movie?) {
        id = movie?.id ?: UUID.randomUUID().toString()
        title = movie?.title.orEmpty(); year = movie?.year.orEmpty(); genre = movie?.genre.orEmpty()
        description = movie?.description.orEmpty(); status = movie?.status ?: statuses.first()
        rating = movie?.rating ?: 0; comment = movie?.comment.orEmpty(); source = movie?.source.orEmpty()
        poster = movie?.poster.orEmpty(); watchedAt = movie?.watchedAt.orEmpty(); error = ""; editing = true
    }
    LaunchedEffect(request) { if (request == "movie") { if (!editing) open(null); consumeAdd() } }
    BackHandler(enabled = editing && !busy && !importing) { editing = false }
    if (importing) AlertDialog(onDismissRequest = { if (!busy) importing = false },
        title = { Text("Импорт фильма по ссылке") },
        text = { Column {
            Text("Вставьте ссылку на страницу фильма, не на поисковую выдачу.")
            OutlinedTextField(url, { url = it; error = "" }, enabled = !busy, singleLine = true, label = { Text("Ссылка на фильм") }, modifier = Modifier.fillMaxWidth(), trailingIcon = { TextButton(onClick = { val clip = context.getSystemService(android.content.ClipboardManager::class.java).primaryClip; url = clip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty() }) { Text("Вставить") } })
            if (busy) LinearProgressIndicator()
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        } },
        confirmButton = { TextButton(enabled = !busy && SharedRecipeLink.extract(url) != null, onClick = {
            val address = SharedRecipeLink.extract(url) ?: return@TextButton
            if (movies.any { it.source.trimEnd('/') == address.trimEnd('/') }) error = "Фильм с этой ссылкой уже есть"
            else {
                busy = true
                scope.launch {
                    try {
                        val result = withContext(Dispatchers.IO) { MovieImporter.fetch(address) }
                        if (movies.any { it.title.equals(result.title, true) && it.year.isNotBlank() && it.year == result.year }) {
                            error = "Фильм с таким названием и годом уже есть"
                        } else {
                            val local = withContext(Dispatchers.IO) { runCatching { RecipeImporter.savePhoto(context, result.poster, "movie_posters", address) }.getOrDefault("") }
                            open(null)
                            title = result.title; year = result.year; genre = result.genre; description = result.description; source = address; poster = local
                            importing = false
                        }
                    } catch (e: Exception) { error = "Не удалось импортировать: " + (e.message?.take(160) ?: "проверьте сеть и ссылку") }
                    finally { busy = false }
                }
            }
        }) { Text("Импортировать") } },
        dismissButton = { TextButton(enabled = !busy, onClick = { importing = false; error = "" }) { Text("Отмена") } })
    val listingScroll = rememberLazyListState()
    val editorScroll = rememberLazyListState()
    val listing: @Composable () -> Unit = {
        LazyColumn(state = listingScroll, modifier = Modifier.testTag("movie-list"), contentPadding = PaddingValues(top=8.dp,bottom=84.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("Фильмы", style = MaterialTheme.typography.headlineLarge) }
            item { OutlinedTextField(query, { query = it }, label = { Text("Поиск фильмов") }, modifier = Modifier.fillMaxWidth(), trailingIcon = { VoiceInput { query = it } }) }
            item { PlannerCard {
                Text("Добавление фильма", style = MaterialTheme.typography.titleMedium)
                PlannerButton(enabled = !editing && !busy, onClick = { url = ""; error = ""; importing = true }, modifier = Modifier.fillMaxWidth().testTag("movie-import-link")) { Text("Импорт по ссылке") }
                OutlinedButton(enabled = !editing && !busy, onClick = { open(null) }, modifier = Modifier.fillMaxWidth()) { Text("Добавить фильм") }
            } }
            item { FilterChip(filter.isBlank(), { filter = "" }, label = { Text("Все фильмы") }) }
            items(statuses) { value -> FilterChip(filter == value, { filter = value }, label = { Text(value) }) }
            val visible = movies.filter { (filter.isBlank() || it.status == filter) && (it.title.contains(query, true) || it.genre.contains(query, true)) }
            if (visible.isEmpty()) item { EmptyState("Нет фильмов", "Добавьте фильм или импортируйте по ссылке.") }
            items(visible, key = { it.id }) { movie ->
                OutlinedButton(enabled = !editing, onClick = { open(movie) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth()) {
                        MoviePoster(movie.poster)
                        Text(movie.title, style = MaterialTheme.typography.titleMedium)
                        Text(listOf(movie.year, movie.status).filter { it.isNotBlank() }.joinToString(" · "))
                        if (movie.watchedAt.isNotBlank()) Text("Просмотрено: " + movie.watchedAt)
                    }
                }
                TrashButton(movie.title, !editing) { trash, now -> trash.trashMovie(movie.id, now) }
            }
        }
    }
    val editor: @Composable () -> Unit = {
        if (editing) LazyColumn(state = editorScroll, contentPadding = PaddingValues(bottom=84.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                EditorHeader("Карточка фильма", busy, title.isNotBlank(), { editing = false }) {
                    val movie = Movie(id, title.trim(), year, genre, description, status, rating, comment, source, watchedAt, poster)
                    busy = true
                    scope.launch { try { dao.save(movie); editing = false; error = "" } catch (e: Exception) { error = "Не удалось сохранить фильм" } finally { busy = false } }
                }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
            item { MoviePoster(poster) }
            item { OutlinedTextField(title, { title = it }, trailingIcon = { VoiceInput { spoken -> title = if (title.isBlank()) spoken else title + " " + spoken } }, label = { Text("Название") }, modifier = Modifier.fillMaxWidth()) }
            item { OutlinedTextField(year, { year = it }, label = { Text("Год") }); OutlinedTextField(genre, { genre = it }, label = { Text("Жанр") }, trailingIcon = { VoiceInput { genre = it } }) }
            item { OutlinedTextField(description, { description = it }, label = { Text("Описание") }, trailingIcon = { VoiceInput { description = it } }, minLines = 3, modifier = Modifier.fillMaxWidth()) }
            items(statuses) { value -> FilterChip(status == value, {
                status = value
                if (value == "Просмотрено" && watchedAt.isBlank()) watchedAt = LocalDate.now().toString()
            }, label = { Text(value) }) }
            item { Text(if (rating == 0) "Без оценки" else "Оценка: " + rating + "/10"); Slider(rating.toFloat(), { rating = it.toInt() }, valueRange = 0f..10f, steps = 9) }
            item { OutlinedTextField(comment, { comment = it }, trailingIcon = { VoiceInput { spoken -> comment = if (comment.isBlank()) spoken else comment + " " + spoken } }, label = { Text("Личные заметки") }, modifier = Modifier.fillMaxWidth()) }
            item { OutlinedTextField(source, { source = it }, label = { Text("Ссылка") }, modifier = Modifier.fillMaxWidth()) }
            item { if (watchedAt.isNotBlank()) Text("Дата просмотра: " + watchedAt) }
        } else Text("Выбери фильм")
    }
    if (wide) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.weight(1f)) { listing() }; Box(Modifier.weight(1f)) { editor() }
    } else if (editing) editor() else listing()
}

@Composable
private fun MoviePoster(name: String) {
    val context = LocalContext.current
    var bitmap by remember(name) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(name) {
        bitmap = withContext(Dispatchers.IO) {
            if (name.isBlank()) null else BitmapFactory.decodeFile(File(File(context.filesDir, "movie_posters"), name).path, BitmapFactory.Options().apply { inSampleSize = 2 })
        }
    }
    bitmap?.let { Image(it.asImageBitmap(), "Постер фильма", Modifier.heightIn(max = 180.dp)) }
}
