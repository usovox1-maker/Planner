package ru.planner.standalone

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class CycleEntry(val date: String, val bleeding: String, val symptoms: String, val note: String, val deletedAt: Long = 0)

internal class CycleVault(context: Context) {
    private val database = PlannerDb.get(context)
    private fun stored() = database.openHelper.writableDatabase.query("SELECT encrypted FROM private_cycle_data WHERE id = 1").use { if (it.moveToFirst()) it.getBlob(0) else null }
    private val file = AtomicFile(File(context.filesDir, "cycle_records.enc"))
    private val alias = "planner_cycle_records_v1"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(!file.baseFile.exists() && stored() == null)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    companion object { private val lock = Any() }
    fun read(): List<CycleEntry> = synchronized(lock) { readAll().filter { it.deletedAt == 0L } }
    private fun readAll(): List<CycleEntry> {
        val bytes = stored() ?: if (file.baseFile.exists()) file.readFully() else return emptyList()
        require(bytes.size >= 29 && bytes[0] == 1.toByte())
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(1, 13)))
        val plain = cipher.doFinal(bytes.copyOfRange(13, bytes.size))
        return try {
            val array = JSONArray(plain.toString(Charsets.UTF_8))
            (0 until array.length()).map { i ->
                val item = array.getJSONObject(i)
                CycleEntry(item.getString("date"), item.getString("bleeding"), item.getString("symptoms"), item.getString("note"), item.optLong("deletedAt", 0L))
            }
        } finally { plain.fill(0) }
    }
    fun save(entry: CycleEntry) = synchronized(lock) {
        require(readAll().none { it.date == entry.date && it.deletedAt > 0 }) { "Restore or remove trashed date first" }
        write(readAll().filterNot { it.date == entry.date } + entry); removeLegacyAfterCommit()
    }
    fun trashed(now: Long): List<CycleEntry> = synchronized(lock) {
        val all = readAll()
        val retained = all.filter { it.deletedAt == 0L || it.deletedAt > TrashRetention.cutoff(now) }
        if (retained.size != all.size) write(retained)
        retained.filter { it.deletedAt > 0 }
    }
    fun trash(date: String, now: Long) = synchronized(lock) {
        write(readAll().map { if (it.date == date && it.deletedAt == 0L) it.copy(deletedAt = now) else it })
    }
    fun restore(date: String, now: Long) = synchronized(lock) {
        write(readAll().map { if (it.date == date && it.deletedAt > 0 && it.deletedAt > TrashRetention.cutoff(now)) it.copy(deletedAt = 0) else it })
    }
    fun purge(date: String) = synchronized(lock) {
        write(readAll().filterNot { it.date == date && it.deletedAt > 0 })
    }
    // Called only after successful PIN authorization by BackupScreen.
    fun backupEntries(): List<CycleEntry> = synchronized(lock) { readAll() }
    fun restoreBackup(entries: List<CycleEntry>, merge: Boolean) = synchronized(lock) {
        val combined = if (merge) (entries + readAll()).associateBy { it.date }.values.toList() else entries
        write(combined)
    }
    fun removeLegacyAfterCommit(): Unit = synchronized(lock) {
        if (stored() != null) file.delete()
        Unit
    }
    private fun write(entries: List<CycleEntry>) {
        val array = JSONArray()
        entries.forEach { array.put(JSONObject().put("date", it.date).put("bleeding", it.bleeding).put("symptoms", it.symptoms).put("note", it.note).put("deletedAt", it.deletedAt)) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        require(cipher.iv.size == 12)
        val plain = array.toString().toByteArray(Charsets.UTF_8)
        val encrypted = try { cipher.doFinal(plain) } finally { plain.fill(0) }
        database.openHelper.writableDatabase.execSQL("INSERT OR REPLACE INTO private_cycle_data(id, encrypted) VALUES (1, ?)", arrayOf(byteArrayOf(1) + cipher.iv + encrypted))
    }
}

@Composable
fun CycleRecords(modifier: Modifier = Modifier, trashInitiallyOpen: Boolean = false) {
    val context = LocalContext.current
    val vault = remember { CycleVault(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf(emptyList<CycleEntry>()) }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var month by remember { mutableStateOf(java.time.YearMonth.now()) }
    var bleeding by remember { mutableStateOf("Нет") }
    var symptoms by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var trashOpen by remember { mutableStateOf(trashInitiallyOpen) }
    var trashEntries by remember { mutableStateOf(emptyList<CycleEntry>()) }
    var confirmPurge by remember { mutableStateOf<String?>(null) }
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    fun select(day: LocalDate, records: List<CycleEntry>) {
        date = day
        month = java.time.YearMonth.from(day)
        val entry = records.firstOrNull { it.date == day.toString() }
        bleeding = entry?.bleeding ?: "Нет"; symptoms = entry?.symptoms.orEmpty(); note = entry?.note.orEmpty()
    }
    LaunchedEffect(vault) {
        try { entries = withContext(Dispatchers.IO) { vault.trashed(System.currentTimeMillis()); vault.read() }; select(date, entries); ready = true }
        catch (e: Exception) { error = "Не удалось открыть защищённые записи" }
    }
    if (trashOpen) {
        LaunchedEffect(Unit) {
            try { trashEntries = withContext(Dispatchers.IO) { vault.trashed(System.currentTimeMillis()) } }
            catch (e: Exception) { error = "Не удалось открыть корзину" }
        }
        fun change(action: () -> Unit) {
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { action() }
                    trashEntries = withContext(Dispatchers.IO) { vault.trashed(System.currentTimeMillis()) }
                    entries = withContext(Dispatchers.IO) { vault.read() }
                    select(date, entries); error = ""
                } catch (e: Exception) { error = "Не удалось изменить запись" } finally { busy = false }
            }
        }
        LazyColumn(modifier.fillMaxWidth()) {
            item { TextButton(enabled = !busy, onClick = { trashOpen = false }) { Text("Назад") }; Text("Защищённая корзина · Цикл") }
            if (trashEntries.isEmpty()) item { Text("Корзина пуста") }
            items(trashEntries, key = { it.date }) { entry ->
                Text(entry.date + " · Осталось дней: " + TrashRetention.remaining(entry.deletedAt, System.currentTimeMillis()))
                Row {
                    TextButton(enabled = !busy, onClick = { change { vault.restore(entry.date, System.currentTimeMillis()) } }) { Text("Восстановить") }
                    TextButton(enabled = !busy, onClick = { confirmPurge = entry.date }) { Text("Удалить") }
                }
            }
            if (error.isNotBlank()) item { Text(error, color = MaterialTheme.colorScheme.error) }
        }
        confirmPurge?.let { target ->
            AlertDialog(onDismissRequest = { confirmPurge = null }, title = { Text("Удалить навсегда?") }, text = { Text(target) },
                confirmButton = { TextButton(onClick = { confirmPurge = null; change { vault.purge(target) } }) { Text("Удалить") } },
                dismissButton = { TextButton(onClick = { confirmPurge = null }) { Text("Отмена") } })
        }
        return
    }
    val calendar: @Composable () -> Unit = {
        CycleCalendar(month, date, entries, ready && !busy, { month = it }, { select(it, entries) })
    }
    val editor: @Composable (Modifier) -> Unit = { pane ->
    LazyColumn(pane, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = ready && !busy, onClick = { select(date.minusDays(1), entries) }) { Text("‹") }
                Text(date.toString(), modifier = Modifier.padding(top = 12.dp))
                OutlinedButton(enabled = ready && !busy, onClick = { select(date.plusDays(1), entries) }) { Text("›") }
            }
        }
        item { Text("Менструация", style = MaterialTheme.typography.titleMedium) }
        items(listOf("Нет", "Слабая", "Средняя", "Обильная")) { value ->
            FilterChip(bleeding == value, { bleeding = value }, enabled = ready && !busy, label = { Text(value) })
        }
        item { OutlinedTextField(symptoms, { symptoms = it }, trailingIcon = { PrivateVoiceInput { spoken -> symptoms = if (symptoms.isBlank()) spoken else symptoms + " " + spoken } }, enabled = ready && !busy, label = { Text("Симптомы") }, modifier = Modifier.fillMaxWidth()) }
        item { OutlinedTextField(note, { note = it }, trailingIcon = { PrivateVoiceInput { spoken -> note = if (note.isBlank()) spoken else note + " " + spoken } }, enabled = ready && !busy, label = { Text("Личные заметки") }, modifier = Modifier.fillMaxWidth()) }
        item {
            Button(enabled = ready && !busy, onClick = {
                val entry = CycleEntry(date.toString(), bleeding, symptoms, note)
                busy = true
                scope.launch {
                    try {
                        entries = withContext(Dispatchers.IO) { vault.save(entry); vault.read() }
                        error = ""
                    } catch (e: Exception) { error = "Не удалось сохранить запись" }
                    finally { busy = false }
                }
            }) { Text("Сохранить день") }
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        }
        item {
            TextButton(enabled = ready && !busy, onClick = { trashOpen = true }) { Text("Защищённая корзина") }
            if (entries.any { it.date == date.toString() }) TextButton(enabled = ready && !busy, onClick = {
                val selected = date.toString()
                busy = true
                scope.launch {
                    try { entries = withContext(Dispatchers.IO) { vault.trash(selected, System.currentTimeMillis()); vault.read() }; select(date, entries); error = "" }
                    catch (e: Exception) { error = "Не удалось переместить запись" }
                    finally { busy = false }
                }
            }) { Text("В корзину") }
        }
        item { Text("История", style = MaterialTheme.typography.titleLarge) }
        items(entries.sortedByDescending { it.date }, key = { it.date }) { entry ->
            TextButton(enabled = !busy, onClick = { select(LocalDate.parse(entry.date), entries) }) { Text(entry.date + " · " + entry.bleeding) }
        }
    }
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth >= 600.dp) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) { calendar() }
            editor(Modifier.weight(1f))
        } else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            var expanded by remember { mutableStateOf(false) }
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Свернуть календарь" else "Показать календарь") }
            if (expanded) Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { calendar() }
            editor(Modifier.weight(1f))
        }
    }
}
