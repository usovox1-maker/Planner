package ru.planner.standalone

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import java.time.LocalDate

@Entity(tableName = "movies")
data class Movie(@PrimaryKey val id: String, val title: String, val year: String, val genre: String, val description: String, val status: String, val rating: Int, val comment: String, val source: String, val watchedAt: String)

@Dao
interface MovieDao {
    @Query("SELECT * FROM movies ORDER BY title")
    fun movies(): Flow<List<Movie>>
    @Upsert suspend fun save(movie: Movie)
}

@Composable
fun NotesHome(notes: NoteDao, movies: MovieDao, wide: Boolean) {
    var films by rememberSaveable { mutableStateOf(false) }
    val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    Column {
        Row {
            FilterChip(!films, { films = false }, label = { Text("Заметки") })
            Spacer(Modifier.width(8.dp))
            FilterChip(films, { films = true }, label = { Text("Фильмы") })
        }
        Box(Modifier.weight(1f)) {
            holder.SaveableStateProvider(films) {
                if (films) Movies(movies, wide) else Notes(notes, wide)
            }
        }
    }
}

@Composable
fun Movies(dao: MovieDao, wide: Boolean) {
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
    fun open(movie: Movie?) {
        id = movie?.id ?: UUID.randomUUID().toString()
        title = movie?.title.orEmpty(); year = movie?.year.orEmpty(); genre = movie?.genre.orEmpty()
        description = movie?.description.orEmpty(); status = movie?.status ?: statuses.first()
        rating = movie?.rating ?: 0; comment = movie?.comment.orEmpty(); source = movie?.source.orEmpty()
        watchedAt = movie?.watchedAt.orEmpty(); error = ""; editing = true
    }
    val listing: @Composable () -> Unit = {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("Фильмы", style = MaterialTheme.typography.headlineLarge) }
            item { OutlinedTextField(query, { query = it }, label = { Text("Поиск") }, modifier = Modifier.fillMaxWidth()) }
            item { Button(enabled = !editing, onClick = { open(null) }) { Text("Добавить фильм") } }
            item { FilterChip(filter.isBlank(), { filter = "" }, label = { Text("Все фильмы") }) }
            items(statuses) { value -> FilterChip(filter == value, { filter = value }, label = { Text(value) }) }
            val visible = movies.filter { (filter.isBlank() || it.status == filter) && (it.title.contains(query, true) || it.genre.contains(query, true)) }
            if (visible.isEmpty()) item { Text("Нет фильмов") }
            items(visible, key = { it.id }) { movie ->
                OutlinedButton(enabled = !editing, onClick = { open(movie) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(movie.title, style = MaterialTheme.typography.titleMedium)
                        Text(listOf(movie.year, movie.status).filter { it.isNotBlank() }.joinToString(" · "))
                        if (movie.watchedAt.isNotBlank()) Text("Просмотрено: " + movie.watchedAt)
                    }
                }
            }
        }
    }
    val editor: @Composable () -> Unit = {
        if (editing) LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("Карточка фильма", style = MaterialTheme.typography.titleLarge) }
            item { OutlinedTextField(title, { title = it }, label = { Text("Название") }, modifier = Modifier.fillMaxWidth()) }
            item { OutlinedTextField(year, { year = it }, label = { Text("Год") }); OutlinedTextField(genre, { genre = it }, label = { Text("Жанр") }) }
            item { OutlinedTextField(description, { description = it }, label = { Text("Описание") }, minLines = 3, modifier = Modifier.fillMaxWidth()) }
            items(statuses) { value -> FilterChip(status == value, {
                status = value
                if (value == "Просмотрено" && watchedAt.isBlank()) watchedAt = LocalDate.now().toString()
            }, label = { Text(value) }) }
            item { Text(if (rating == 0) "Без оценки" else "Оценка: " + rating + "/10"); Slider(rating.toFloat(), { rating = it.toInt() }, valueRange = 0f..10f, steps = 9) }
            item { OutlinedTextField(comment, { comment = it }, label = { Text("Личные заметки") }, modifier = Modifier.fillMaxWidth()) }
            item { OutlinedTextField(source, { source = it }, label = { Text("Ссылка") }, modifier = Modifier.fillMaxWidth()) }
            item { if (watchedAt.isNotBlank()) Text("Дата просмотра: " + watchedAt) }
            item {
                Button(enabled = !busy && title.isNotBlank(), onClick = {
                    val movie = Movie(id, title.trim(), year, genre, description, status, rating, comment, source, watchedAt)
                    busy = true
                    scope.launch { try { dao.save(movie); editing = false; error = "" } catch (e: Exception) { error = "Не удалось сохранить фильм" } finally { busy = false } }
                }) { Text("Сохранить") }
                TextButton(enabled = !busy, onClick = { editing = false }) { Text("Отмена") }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        } else Text("Выбери фильм")
    }
    if (wide) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.weight(1f)) { listing() }; Box(Modifier.weight(1f)) { editor() }
    } else if (editing) editor() else listing()
}
