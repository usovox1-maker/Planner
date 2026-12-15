package ru.planner.standalone

import android.app.Activity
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
data class ShoppingList(@PrimaryKey val id: String, val title: String)

@Entity(tableName = "shopping_items", foreignKeys = [ForeignKey(entity = ShoppingList::class, parentColumns = ["id"], childColumns = ["listId"], onDelete = ForeignKey.CASCADE)], indices = [Index("listId")])
data class ShoppingItem(@PrimaryKey val id: String, val listId: String, val title: String, val quantity: String, val unit: String, val category: String, val bought: Boolean = false)

@Entity(tableName = "product_categories")
data class ProductCategory(@PrimaryKey val name: String, val category: String)

@Entity(tableName = "purchase_history", indices = [Index("name")])
data class PurchaseHistory(@PrimaryKey val itemId: String, val name: String, val title: String, val quantity: String, val unit: String, val category: String, val purchasedAt: Long)

@Dao
interface ShoppingDao {
    @Query("SELECT * FROM shopping_lists ORDER BY title")
    fun lists(): Flow<List<ShoppingList>>
    @Query("SELECT * FROM shopping_items WHERE listId = :id ORDER BY bought, category, title")
    fun items(id: String): Flow<List<ShoppingItem>>
    @Insert suspend fun addList(list: ShoppingList)
    @Insert suspend fun addItem(item: ShoppingItem)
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
    @Query("SELECT * FROM shopping_items WHERE id = :id")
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
fun Shopping(dao: ShoppingDao) {
    val lists by remember(dao) { dao.lists() }.collectAsStateWithLifecycle(emptyList())
    var selected by rememberSaveable { mutableStateOf("") }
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
    val activity = LocalContext.current as? Activity
    DisposableEffect(activity, storeMode) {
        if (storeMode) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { if (storeMode) activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    val products by remember(selected) { dao.items(selected) }.collectAsStateWithLifecycle(emptyList())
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
                FilterChip(selected = selected == list.id, onClick = { selected = list.id }, label = { Text(list.title) })
            }
        }
        if (lists.any { it.id == selected }) {
            item {
                Text(lists.first { it.id == selected }.title, style = MaterialTheme.typography.titleLarge)
                Row { Text("В магазине", Modifier.weight(1f)); Switch(storeMode, { storeMode = it }) }
                Text("Куплено: ${products.count { it.bought }} из ${products.size}")
                LinearProgressIndicator(progress = { if (products.isEmpty()) 0f else products.count { it.bought }.toFloat() / products.size }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(title, { title = it }, label = { Text("Продукт") }, modifier = Modifier.fillMaxWidth())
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
            products.filterNot { it.bought }.groupBy { it.category }.forEach { (group, entries) ->
                item { Text(group, style = MaterialTheme.typography.titleMedium) }
                items(entries, key = { it.id }) { product ->
                    Column {
                        ProductRow(product, storeMode) { scope.launch { try { dao.setBought(product.id, true); error = false } catch (e: Exception) { error = true } } }
                        if (!storeMode) TextButton(onClick = { editingId = product.id; editedCategory = product.category }) { Text("Изменить группу") }
                    }
                }
            }
            item { Text("Купленные", style = MaterialTheme.typography.titleMedium) }
            items(products.filter { it.bought }, key = { it.id }) { product -> ProductRow(product, storeMode) { scope.launch { try { dao.setBought(product.id, false); error = false } catch (e: Exception) { error = true } } } }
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
