package ru.planner.standalone

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale

data class SearchEntry(val id: String, val section: String, val title: String, val detail: String)
object SearchText {
    fun normalize(value: String) = value.lowercase(Locale.ROOT).replace('ё','е').trim()
    fun matches(query: String, title: String, detail: String): Boolean {
        val text = normalize(title + " " + detail)
        return normalize(query).split(Regex("\\s+")).filter { it.isNotBlank() }.all { it in text }
    }
}

@Composable
fun GlobalSearch(tasks: TaskDao, shopping: ShoppingDao, notes: NoteDao, recipes: RecipeDao, movies: MovieDao, birthdays: BirthdayDao, close: () -> Unit, navigate: (SearchEntry) -> Unit = {}) {
    BackHandler(onBack = close)
    var query by rememberSaveable { mutableStateOf("") }
    var section by rememberSaveable { mutableStateOf("Все") }
    var expanded by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf<SearchEntry?>(null) }
    val t by remember(tasks) { tasks.allTasks() }.collectAsStateWithLifecycle(emptyList())
    val l by remember(shopping) { shopping.lists() }.collectAsStateWithLifecycle(emptyList())
    val p by remember(shopping) { shopping.allItems() }.collectAsStateWithLifecycle(emptyList())
    val n by remember(notes) { notes.notes() }.collectAsStateWithLifecycle(emptyList())
    val r by remember(recipes) { recipes.recipes() }.collectAsStateWithLifecycle(emptyList())
    val m by remember(movies) { movies.movies() }.collectAsStateWithLifecycle(emptyList())
    val b by remember(birthdays) { birthdays.observe() }.collectAsStateWithLifecycle(emptyList())
    val results = remember(t,l,p,n,r,m,b,query,section) {
        if (query.isBlank()) emptyList() else buildList {
            t.forEach { add(SearchEntry("t:"+it.id,"План",it.title,listOf(it.day,it.time,it.description).joinToString("\n"))) }
            l.forEach { add(SearchEntry("l:"+it.id,"Покупки",it.title,"Список покупок")) }
            p.forEach { item -> add(SearchEntry("p:"+item.id,"Покупки",item.title,listOf(item.quantity,item.unit,item.category,decodeRecipeSources(item.recipeSources).joinToString(" "),l.find { it.id == item.listId }?.title.orEmpty()).joinToString(" "))) }
            n.forEach { add(SearchEntry("n:"+it.id,"Заметки",it.title,it.body)) }
            r.forEach { add(SearchEntry("r:"+it.id,"Рецепты",it.title,it.ingredients+"\n"+it.steps)) }
            m.forEach { add(SearchEntry("m:"+it.id,"Фильмы",it.title,listOf(it.year,it.genre,it.description,it.comment).joinToString("\n"))) }
            b.forEach { add(SearchEntry("b:"+it.id,"Дни рождения",it.name,it.day.toString()+"."+it.month+"\n"+it.comment)) }
        }.filter { (section == "Все" || it.section == section) && SearchText.matches(query,it.title,it.detail) }.take(300)
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = close) { Text("Назад") }
        Text("Поиск", style = MaterialTheme.typography.headlineLarge)
        OutlinedTextField(query,{query=it}, trailingIcon = { VoiceInput { spoken -> query = if (query.isBlank()) spoken else query + " " + spoken } }, label={Text("Поиск по приложению")}, modifier=Modifier.fillMaxWidth(), singleLine=true)
        Box {
            TextButton(onClick={expanded=true}) { Text("Раздел: "+section) }
            DropdownMenu(expanded,{expanded=false}) {
                listOf("Все","План","Покупки","Заметки","Рецепты","Фильмы","Дни рождения").forEach { value ->
                    DropdownMenuItem(text={Text(value)},onClick={section=value;expanded=false})
                }
            }
        }
        if (query.isBlank()) Text("Введите слово или часть слова")
        else if (results.isEmpty()) Text("Ничего не найдено")
        else LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            items(results,key={it.id}) { entry ->
                OutlinedCard(onClick={opened=entry},modifier=Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(entry.section,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                        Text(entry.title,style=MaterialTheme.typography.titleMedium)
                        Text(entry.detail,maxLines=2)
                    }
                }
            }
        }
    }
    opened?.let { entry ->
        AlertDialog(onDismissRequest={opened=null},title={Text(entry.title)},text={
            LazyColumn { item { Text(entry.section+"\n\n"+entry.detail) } }
        },confirmButton={TextButton(onClick={opened=null;navigate(entry)}){Text("Открыть раздел")}},dismissButton={TextButton(onClick={opened=null}){Text("Закрыть")}})
    }
}
