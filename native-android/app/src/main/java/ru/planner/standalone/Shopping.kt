package ru.planner.standalone

import androidx.activity.compose.LocalActivity
import android.view.WindowManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.util.UUID

@Entity(tableName = "shopping_lists")
data class ShoppingList(@PrimaryKey val id: String, val title: String, @ColumnInfo(defaultValue = "0") val deletedAt: Long = 0)

@Entity(tableName = "shopping_items", foreignKeys = [ForeignKey(entity = ShoppingList::class, parentColumns = ["id"], childColumns = ["listId"], onDelete = ForeignKey.CASCADE)], indices = [Index("listId")])
data class ShoppingItem(@PrimaryKey val id: String, val listId: String, val title: String, val quantity: String, val unit: String, val category: String, val bought: Boolean = false, @ColumnInfo(defaultValue = "0") val deletedAt: Long = 0)

@Entity(tableName = "product_categories")
data class ProductCategory(@PrimaryKey val name: String, val category: String)

@Entity(tableName = "purchase_history", indices = [Index("name")])
data class PurchaseHistory(@PrimaryKey val itemId: String, val name: String, val title: String, val quantity: String, val unit: String, val category: String, val purchasedAt: Long)

@Dao
interface ShoppingDao {
    @Query("SELECT * FROM shopping_items WHERE deletedAt = 0 AND listId IN (SELECT id FROM shopping_lists WHERE deletedAt = 0) ORDER BY title") fun allItems(): Flow<List<ShoppingItem>>
    @Query("SELECT * FROM shopping_lists WHERE deletedAt = 0 ORDER BY title")
    fun lists(): Flow<List<ShoppingList>>
    @Query("SELECT * FROM shopping_items WHERE deletedAt = 0 AND listId IN (SELECT id FROM shopping_lists WHERE deletedAt = 0) AND listId = :id ORDER BY bought, category, title")
    fun items(id: String): Flow<List<ShoppingItem>>
    @Insert suspend fun addList(list: ShoppingList)
    @Query("SELECT * FROM shopping_items WHERE deletedAt = 0 AND listId IN (SELECT id FROM shopping_lists WHERE deletedAt = 0) AND listId = :id")
    suspend fun snapshot(id: String): List<ShoppingItem>
    @Query("SELECT DISTINCT category FROM shopping_items WHERE deletedAt = 0 AND listId IN (SELECT id FROM shopping_lists WHERE deletedAt = 0) ORDER BY category")
    fun categories(): Flow<List<String>>
    @Transaction
    suspend fun repeatList(source: String, target: ShoppingList) {
        val entries = snapshot(source)
        addList(target)
        entries.forEach { addItem(it.copy(id = UUID.randomUUID().toString(), listId = target.id, bought = false)) }
    }
    @Insert suspend fun addItem(item: ShoppingItem)
    @Update suspend fun updateItem(item: ShoppingItem)
    @Transaction
    suspend fun addIngredients(listId: String, ingredients: List<Ingredient>) {
        val existing = snapshot(listId).filterNot { it.bought }.toMutableList()
        for (ingredient in ingredients) {
            val match = existing.firstNotNullOfOrNull { item ->
                Ingredients.merge(Ingredient(item.title, item.quantity, item.unit), ingredient)?.let { item to it }
            }
            if (match != null) {
                val updated = match.first.copy(quantity = match.second.quantity)
                updateItem(updated)
                existing[existing.indexOf(match.first)] = updated
            } else {
                val group = rememberedCategory(ProductCategories.key(ingredient.title)) ?: ProductCategories.suggest(ingredient.title)
                val item = ShoppingItem(UUID.randomUUID().toString(), listId, ingredient.title, ingredient.quantity, ingredient.unit, group)
                addItem(item)
                existing.add(item)
            }
        }
    }
    @Query("SELECT category FROM product_categories WHERE name = :name")
    suspend fun rememberedCategory(name: String): String?
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun rememberCategory(category: ProductCategory)
    @Query("UPDATE shopping_items SET category = :category WHERE id = :id")
    suspend fun changeCategory(id: String, category: String)
    @Transaction
    suspend fun addCategorized(item: ShoppingItem, explicit: Boolean) {
        addItem(item)
        if (explicit) rememberCategory(ProductCategory(ProductCategories.key(item.title), item.category))
    }
    @Transaction
    suspend fun correctCategory(item: ShoppingItem, category: String) {
        changeCategory(item.id, category)
        rememberCategory(ProductCategory(ProductCategories.key(item.title), category))
    }
    @Query("UPDATE shopping_items SET bought = :bought WHERE id = :id")
    suspend fun mark(id: String, bought: Boolean)
    @Query("SELECT * FROM shopping_items WHERE deletedAt = 0 AND listId IN (SELECT id FROM shopping_lists WHERE deletedAt = 0) AND id = :id")
    suspend fun findItem(id: String): ShoppingItem?
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun recordPurchase(entry: PurchaseHistory)
    @Query("DELETE FROM purchase_history WHERE itemId = :id")
    suspend fun undoPurchase(id: String)
    @Query("SELECT * FROM purchase_history ORDER BY purchasedAt DESC, itemId")
    fun history(): Flow<List<PurchaseHistory>>
    @Query("DELETE FROM purchase_history")
    suspend fun clearHistory()
    @Transaction
    suspend fun setBought(id: String, bought: Boolean) {
        val item = findItem(id) ?: return
        if (item.bought == bought) return
        mark(id, bought)
        if (bought) recordPurchase(PurchaseHistory(id, ProductCategories.key(item.title), item.title, item.quantity, item.unit, item.category, System.currentTimeMillis()))
        else undoPurchase(id)
    }
}

@Composable
fun Shopping(dao: ShoppingDao, request: String = "", consumeAdd: () -> Unit = {}) {
    val lists by remember(dao) { dao.lists() }.collectAsStateWithLifecycle(emptyList())
    var selected by rememberSaveable { mutableStateOf("") }
    var productQuery by rememberSaveable { mutableStateOf("") }
    var listTitle by rememberSaveable { mutableStateOf("") }
    var title by rememberSaveable { mutableStateOf("") }
    var quantity by rememberSaveable { mutableStateOf("") }
    var unit by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("") }
    var storeMode by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf("") }
    var editedCategory by rememberSaveable { mutableStateOf("") }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var historyQuery by rememberSaveable { mutableStateOf("") }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val history by remember(dao) { dao.history() }.collectAsStateWithLifecycle(emptyList())
    val frequent = remember(history) { history.groupBy { it.name }.values.sortedByDescending { it.size }.map { it.first() } }
    var error by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("shopping_display", android.content.Context.MODE_PRIVATE) }
    var grouped by remember { mutableStateOf(prefs.getBoolean("grouped", true)) }
    var order by remember { mutableStateOf(prefs.getString("order", "[]") ?: "[]") }
    val allGroups by remember(dao) { dao.categories() }.collectAsStateWithLifecycle(emptyList())
    val orderedGroups = remember(order, allGroups) {
        val json = org.json.JSONArray(order)
        ((0 until json.length()).map { json.getString(it) } + allGroups).distinct().filter { it in allGroups }
    }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var collapsed by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var repeatSource by rememberSaveable { mutableStateOf("") }
    var repeatTitle by rememberSaveable { mutableStateOf("") }
    val activity = LocalActivity.current
    DisposableEffect(activity, storeMode) {
        if (storeMode) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { if (storeMode) activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    LaunchedEffect(request) { if (request == "purchase") { showHistory = false; storeMode = false; consumeAdd() } }
    val products by remember(selected) { dao.items(selected) }.collectAsStateWithLifecycle(emptyList())
    if (repeatSource.isNotBlank()) AlertDialog(onDismissRequest = { repeatSource = "" },
        title = { Text("Повторить список") },
        text = { OutlinedTextField(repeatTitle, { repeatTitle = it }, label = { Text("Название нового списка") }) },
        confirmButton = { TextButton(enabled = repeatTitle.isNotBlank(), onClick = {
            val source = repeatSource
            val target = ShoppingList(UUID.randomUUID().toString(), repeatTitle.trim())
            scope.launch { try { dao.repeatList(source, target); selected = target.id; repeatSource = ""; error = false } catch (e: Exception) { error = true } }
        }) { Text("Создать") } },
        dismissButton = { TextButton(onClick = { repeatSource = "" }) { Text("Отмена") } })
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false },
        title = { Text("Очистить историю покупок?") },
        text = { Text("Списки покупок останутся без изменений.") },
        confirmButton = { TextButton(onClick = { scope.launch { try { dao.clearHistory(); confirmClear = false; error = false } catch (e: Exception) { error = true } } }) { Text("Очистить") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Отмена") } })
    val editing = products.firstOrNull { it.id == editingId }
    if (editing != null) AlertDialog(onDismissRequest = { editingId = "" },
        title = { Text("Группа продукта") },
        text = { OutlinedTextField(editedCategory, { editedCategory = it }, label = { Text("Группа") }) },
        confirmButton = { TextButton(enabled = editedCategory.isNotBlank(), onClick = {
            val group = editedCategory.trim()
            scope.launch { try { dao.correctCategory(editing, group); editingId = ""; error = false } catch (e: Exception) { error = true } }
        }) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = { editingId = "" }) { Text("Отмена") } })
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("Покупки", style = MaterialTheme.typography.headlineLarge) }
        if (!storeMode) {
            item { TextButton(onClick = { showSettings = !showSettings }) { Text("Настройки групп") } }
            if (showSettings) {
                item { Row { Text("Группировка", Modifier.weight(1f)); Switch(grouped, { grouped = it; prefs.edit().putBoolean("grouped", it).apply() }) } }
                items(orderedGroups, key = { "order-" + it }) { group ->
                    Row {
                        Text(group, Modifier.weight(1f))
                        val index = orderedGroups.indexOf(group)
                        fun move(delta: Int) {
                            val next = orderedGroups.toMutableList()
                            next.add(index + delta, next.removeAt(index))
                            order = org.json.JSONArray(next).toString()
                            prefs.edit().putString("order", order).apply()
                        }
                        TextButton(enabled = index > 0, onClick = { move(-1) }) { Text("↑") }
                        TextButton(enabled = index < orderedGroups.lastIndex, onClick = { move(1) }) { Text("↓") }
                    }
                }
            }
            item { TextButton(onClick = { showHistory = !showHistory }) { Text(if (showHistory) "Скрыть историю" else "История покупок") } }
            if (showHistory) {
                item {
                    OutlinedTextField(historyQuery, { historyQuery = it }, label = { Text("Поиск в истории") }, modifier = Modifier.fillMaxWidth())
                    TextButton(enabled = history.isNotEmpty(), onClick = { confirmClear = true }) { Text("Очистить историю") }
                    if (history.isEmpty()) Text("История пока пуста")
                }
                items(history.filter { ProductCategories.key(it.title).contains(ProductCategories.key(historyQuery)) }, key = { "history-" + it.itemId }) { entry ->
                    Column {
                        Text(entry.title + " " + entry.quantity + " " + entry.unit)
                        Text(java.time.Instant.ofEpochMilli(entry.purchasedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString(), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                OutlinedTextField(listTitle, { listTitle = it }, label = { Text("Название списка") }, modifier = Modifier.fillMaxWidth())
                Button(enabled = listTitle.isNotBlank(), onClick = {
                    val list = ShoppingList(UUID.randomUUID().toString(), listTitle.trim())
                    scope.launch { try { dao.addList(list); selected = list.id; listTitle = ""; error = false } catch (e: Exception) { error = true } }
                }) { Text("Создать список") }
            }
            items(lists, key = { "list-" + it.id }) { list ->
                Row {
                    FilterChip(selected = selected == list.id, onClick = { selected = list.id }, label = { Text(list.title) }, modifier = Modifier.weight(1f))
                    TextButton(onClick = { repeatSource = list.id; repeatTitle = list.title + " (копия)" }) { Text("Повторить") }
                }
                TrashButton(list.title) { trash, now -> trash.trashShoppingList(list.id, now); if (selected == list.id) selected = "" }
            }
        }
        if (lists.any { it.id == selected }) {
            item {
                Text(lists.first { it.id == selected }.title, style = MaterialTheme.typography.titleLarge)
                Row { Text("В магазине", Modifier.weight(1f)); Switch(storeMode, { storeMode = it }) }
                OutlinedTextField(productQuery, { productQuery = it }, label = { Text("Поиск продуктов") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Куплено: ${products.count { it.bought }} из ${products.size}")
                LinearProgressIndicator(progress = { if (products.isEmpty()) 0f else products.count { it.bought }.toFloat() / products.size }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(title, { title = it }, label = { Text("Продукт") }, modifier = Modifier.fillMaxWidth())
                var voicePreview by rememberSaveable { mutableStateOf("") }
                var voiceOpen by rememberSaveable { mutableStateOf(false) }
                VoiceInput { spoken -> voicePreview = spoken; voiceOpen = true }
                if (voiceOpen) AlertDialog(onDismissRequest = { voiceOpen = false }, title = { Text("Проверить продукты") },
                    text = { Column {
                        Text("Разделяй продукты запятыми или новой строкой. Проверь количество.")
                        OutlinedTextField(voicePreview, { voicePreview = it }, modifier = Modifier.fillMaxWidth())
                        VoiceProducts.parse(voicePreview).forEach { Text(listOf(it.title,it.quantity,it.unit).filter { part -> part.isNotBlank() }.joinToString(" ")) }
                    } }, confirmButton = { TextButton(enabled = selected.isNotBlank() && VoiceProducts.parse(voicePreview).isNotEmpty(), onClick = {
                        val entries = VoiceProducts.parse(voicePreview)
                        val listId = selected
                        scope.launch { try { dao.addIngredients(listId, entries); voiceOpen = false; voicePreview = ""; error = false } catch (e: Exception) { error = true } }
                    }) { Text("Добавить") } }, dismissButton = { TextButton(onClick = { voiceOpen = false }) { Text("Отмена") } })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(quantity, { quantity = it }, label = { Text("Количество") }, modifier = Modifier.weight(1f))
                    OutlinedTextField(unit, { unit = it }, label = { Text("Единица") }, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(category, { category = it }, label = { Text("Группа") }, modifier = Modifier.fillMaxWidth())
                Button(enabled = title.isNotBlank(), onClick = {
                    val name = title.trim()
                    val listId = selected
                    val qty = quantity.trim()
                    val measure = unit.trim()
                    val manual = category.trim()
                    scope.launch { try {
                        val group = manual.ifBlank { dao.rememberedCategory(ProductCategories.key(name)) ?: ProductCategories.suggest(name) }
                        dao.addCategorized(ShoppingItem(UUID.randomUUID().toString(), listId, name, qty, measure, group), manual.isNotBlank()); title = ""; quantity = ""; unit = ""; category = ""; error = false } catch (e: Exception) { error = true } }
                }) { Text("Добавить продукт") }
            }
            if (!storeMode && frequent.isNotEmpty()) {
                item { Text("Часто покупаемые", style = MaterialTheme.typography.titleMedium) }
                items(frequent.filter { title.isBlank() || it.name.contains(ProductCategories.key(title)) }.take(8), key = { "frequent-" + it.name }) { entry ->
                    TextButton(onClick = { title = entry.title; quantity = entry.quantity; unit = entry.unit; category = entry.category }) {
                        Text(listOf(entry.title, entry.quantity, entry.unit).filter { it.isNotBlank() }.joinToString(" "))
                    }
                }
            }
            val filteredProducts = products.filter { SearchText.matches(productQuery, it.title, it.category) }
            val active = filteredProducts.filterNot { it.bought }
            val groupedItems = if (grouped) active.groupBy { it.category }.entries.sortedBy { orderedGroups.indexOf(it.key).let { i -> if (i < 0) Int.MAX_VALUE else i } }.map { it.key to it.value } else listOf("" to active)
            groupedItems.forEach { (group, entries) ->
                if (grouped) item { TextButton(onClick = { collapsed = ArrayList(if (group in collapsed) collapsed.filterNot { it == group } else collapsed + group) }) { Text((if (group in collapsed) "▸ " else "▾ ") + group) } }
                if (!grouped || group !in collapsed) items(entries, key = { it.id }) { product ->
                    Column {
                        ProductRow(product, storeMode) { scope.launch { try { dao.setBought(product.id, true); error = false } catch (e: Exception) { error = true } } }
                        if (!storeMode) {
                            TextButton(onClick = { editingId = product.id; editedCategory = product.category }) { Text("Изменить группу") }
                            TrashButton(product.title) { trash, now -> trash.trashShoppingItem(product.id, now) }
                        }
                    }
                }
            }
            item { Text("Купленные", style = MaterialTheme.typography.titleMedium) }
            items(filteredProducts.filter { it.bought }, key = { it.id }) { product -> ProductRow(product, storeMode) { scope.launch { try { dao.setBought(product.id, false); error = false } catch (e: Exception) { error = true } } }; if (!storeMode) TrashButton(product.title) { trash, now -> trash.trashShoppingItem(product.id, now) } }
        }
        if (error) item { Text("Не удалось сохранить изменение", color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun ProductRow(product: ShoppingItem, storeMode: Boolean, toggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = if (storeMode) 64.dp else 48.dp).clickable(onClick = toggle), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Checkbox(product.bought, onCheckedChange = null)
        Column(Modifier.padding(start = 12.dp)) {
            Text(product.title, style = if (storeMode) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge)
            Text(listOf(product.quantity, product.unit).filter { it.isNotBlank() }.joinToString(" "))
        }
    }
}
