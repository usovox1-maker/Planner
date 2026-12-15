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
    private fun stored(id: Int = 1) = database.openHelper.writableDatabase.query("SELECT encrypted FROM private_cycle_data WHERE id = ?", arrayOf(id)).use { if (it.moveToFirst()) it.getBlob(0) else null }
    private val file = AtomicFile(File(context.filesDir, "cycle_records.enc"))
    private val alias = "planner_cycle_records_v1"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(!file.baseFile.exists() && stored() == null && stored(2) == null)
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
    fun savePeriod(start: LocalDate, duration: Int) = synchronized(lock) {
        val all=readAll()
        val days=(0 until duration.coerceIn(1,14)).map{start.plusDays(it.toLong()).toString()}.toSet()
        require(all.none{it.date in days && it.deletedAt>0}) { "Restore or remove trashed dates first" }
        val records=all.associateBy{it.date}
        val added=days.map{d->records[d]?.let{it.copy(bleeding=if(it.bleeding=="Нет")"Средняя" else it.bleeding)} ?: CycleEntry(d,"Средняя","","")}
        write(all.filterNot{it.date in days}+added);removeLegacyAfterCommit()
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
    fun options(): CycleOptions = synchronized(lock) {
        val bytes = stored(2) ?: return@synchronized CycleOptions()
        val plain = decrypt(bytes)
        try { CycleOptions.fromJson(JSONObject(plain.toString(Charsets.UTF_8))) } finally { plain.fill(0) }
    }
    fun saveOptions(options: CycleOptions) = synchronized(lock) { encryptWrite(2,options.json().toString()) }
    fun clearAll() = synchronized(lock) {
        database.openHelper.writableDatabase.execSQL("DELETE FROM private_cycle_data")
        file.delete()
    }
    private fun decrypt(bytes: ByteArray): ByteArray {
        require(bytes.size >= 29 && bytes[0] == 1.toByte())
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes.copyOfRange(1,13)))
        return cipher.doFinal(bytes.copyOfRange(13,bytes.size))
    }
    private fun encryptWrite(id: Int, value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        require(cipher.iv.size == 12)
        val plain = value.toByteArray(Charsets.UTF_8)
        val encrypted = try { cipher.doFinal(plain) } finally { plain.fill(0) }
        database.openHelper.writableDatabase.execSQL("INSERT OR REPLACE INTO private_cycle_data(id, encrypted) VALUES (?, ?)", arrayOf(id, byteArrayOf(1) + cipher.iv + encrypted))
    }
    private fun write(entries: List<CycleEntry>) {
        val array = JSONArray()
        entries.forEach { array.put(JSONObject().put("date", it.date).put("bleeding", it.bleeding).put("symptoms", it.symptoms).put("note", it.note).put("deletedAt", it.deletedAt)) }
        encryptWrite(1,array.toString())
    }

}

// Explicit user opt-in only; callers outside the secure section receive neutral dates, never records.
internal data class CycleProjection(val dates:Set<LocalDate> = emptySet(),val remind:Boolean=false)
internal fun cycleProjection(context:Context,today:LocalDate):CycleProjection {
    if(!CycleSecurity(context).configured)return CycleProjection()
    val vault=CycleVault(context)
    val options=vault.options()
    if(!options.showPlan && options.reminder<0)return CycleProjection()
    val estimate=CycleStats.estimate(vault.read(),options,today)
    val next=estimate.nextOnOrAfter(today)?:return CycleProjection()
    val dates=if(options.showPlan) (0..365).map{today.plusDays(it.toLong())}.filter{estimate.expected(it)}.toSet() else emptySet()
    val remind=options.reminder>=0 && !today.isBefore(next.minusDays(options.reminder.toLong())) && !today.isAfter(next)
    return CycleProjection(dates,remind)
}

@Composable
fun CycleRecords(modifier: Modifier = Modifier, trashInitiallyOpen: Boolean = false, close: () -> Unit = {}, changePin: () -> Unit = {}, resetPin: () -> Unit = {}) {
    val context = LocalContext.current
    val vault = remember { CycleVault(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf(emptyList<CycleEntry>()) }
    var options by remember { mutableStateOf(CycleOptions()) }
    var optionsOpen by remember { mutableStateOf(false) }
    var editorOpen by remember { mutableStateOf(false) }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var month by remember { mutableStateOf(java.time.YearMonth.now()) }
    var bleeding by remember { mutableStateOf("Нет") }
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
        bleeding = entry?.bleeding ?: "Нет"
    }
    LaunchedEffect(vault) {
        try { entries = withContext(Dispatchers.IO) { vault.trashed(System.currentTimeMillis()); vault.read() }; options = withContext(Dispatchers.IO) { vault.options() }; select(date, entries); ready = true }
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
    val today = LocalDate.now()
    val estimate = remember(entries, options, today) { CycleStats.estimate(entries, options, today) }
    if (optionsOpen) CycleSettingsDialog(options,estimate,{optionsOpen=false},{
        val updated=it
        busy=true
        scope.launch {
            try { withContext(Dispatchers.IO){vault.saveOptions(updated)}; options=updated; optionsOpen=false }
            catch(e:Exception){error="Не удалось сохранить настройки"}
            finally{busy=false}
        }
    }, {optionsOpen=false;changePin()}, {optionsOpen=false;resetPin()},busy)
    val summary: @Composable () -> Unit = {
        PlannerCard {
            Text("Сводка",style=MaterialTheme.typography.titleLarge)
            Text("Сегодня",style=MaterialTheme.typography.labelLarge)
            val start=estimate.start
            val markedToday=entries.any{it.date==today.toString()&&it.bleeding!="Нет"}
            Text(if(start==null) "Отметьте первый день месячных" else "День цикла " + (java.time.temporal.ChronoUnit.DAYS.between(start,today)+1) + if(markedToday) ", месячные" else "",style=MaterialTheme.typography.titleMedium)
            Text("Следующие",style=MaterialTheme.typography.labelLarge)
            val next=estimate.nextOnOrAfter(today)
            Text(if(next==null) "Пока нет данных" else if(next<today) "Ожидаемая дата прошла — отметьте новый цикл" else "Примерно " + cycleDate(next) + ", через " + java.time.temporal.ChronoUnit.DAYS.between(today,next) + " дн.",style=MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Column(Modifier.weight(1f)){Text("Средний цикл");Text("${estimate.length} дней",style=MaterialTheme.typography.titleLarge)}
                Column(Modifier.weight(1f)){Text("Месячные");Text("${estimate.duration} дней",style=MaterialTheme.typography.titleLarge)}
            }
            OutlinedButton(onClick={optionsOpen=true},enabled=ready&&!busy,modifier=Modifier.fillMaxWidth()){Text("Настройки")}
            OutlinedButton(onClick=close,modifier=Modifier.fillMaxWidth()){Text("Закрыть раздел")}
        }
    }
    val calendar: @Composable () -> Unit = {
        CycleCalendar(month,date,entries,estimate,ready&&!busy,{month=it},{select(it,entries);editorOpen=true},{select(today,entries)})
    }
    val history: @Composable () -> Unit = {
        PlannerCard {
            Text("История циклов",style=MaterialTheme.typography.titleLarge)
            if(estimate.runs.isEmpty()) Text("Пока нет отмеченных дней")
            estimate.runs.asReversed().forEach { run ->
                val index=estimate.runs.indexOf(run)
                Text(cycleDate(run.first())+" — "+cycleDate(run.last()),style=MaterialTheme.typography.titleMedium)
                val interval=estimate.runs.getOrNull(index+1)?.let { java.time.temporal.ChronoUnit.DAYS.between(run.first(),it.first()) }
                Text("Месячные: ${run.size} дн. "+if(interval==null)"Последний отмеченный цикл." else "Цикл: $interval дн.")
                if(index>0) HorizontalDivider()
            }
        }
    }
    val editor: @Composable () -> Unit = {
    PlannerCard {
        Text("Запись за день",style=MaterialTheme.typography.titleLarge)
        run {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = ready && !busy, onClick = { select(date.minusDays(1), entries) }) { Text("‹") }
                Text(cycleDate(date), modifier = Modifier.weight(1f).padding(top = 12.dp))
                OutlinedButton(enabled = ready && !busy, onClick = { select(date.plusDays(1), entries) }) { Text("›") }
            }
        }
        run { Text("Менструация", style = MaterialTheme.typography.titleMedium) }
        listOf("Нет", "Слабая", "Средняя", "Обильная").forEach { value ->
            FilterChip(bleeding == value, { bleeding = value }, enabled = ready && !busy, label = { Text(value) })
        }
        PlannerButton(enabled=ready&&!busy&&!date.isAfter(today),onClick={
            busy=true
            scope.launch {
                try { entries=withContext(Dispatchers.IO){vault.savePeriod(date,estimate.duration);vault.read()}; select(date,entries);editorOpen=false;error="" }
                catch(e:Exception){error="Не удалось отметить месячные. Проверьте защищённую корзину."}
                finally{busy=false}
            }
        },modifier=Modifier.fillMaxWidth()){Text("Первый день месячных · заполнить ${estimate.duration} дн.")}
        run {
            PlannerButton(enabled = ready && !busy, onClick = {
                val previous=entries.firstOrNull{it.date==date.toString()}; val entry = CycleEntry(date.toString(), bleeding, previous?.symptoms.orEmpty(), previous?.note.orEmpty())
                busy = true
                scope.launch {
                    try {
                        entries = withContext(Dispatchers.IO) { vault.save(entry); vault.read() }
                        error = ""; editorOpen=false
                    } catch (e: Exception) { error = "Не удалось сохранить запись" }
                    finally { busy = false }
                }
            }) { Text("Сохранить день") }
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        }
        run {
            TextButton(enabled = ready && !busy, onClick = { editorOpen=false;trashOpen = true }) { Text("Защищённая корзина") }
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
    }
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth >= 540.dp) Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){summary();calendar();history()}
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){editor()}
        } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            summary(); calendar()
            PlannerButton(enabled=ready&&!busy,onClick={editorOpen=true},modifier=Modifier.fillMaxWidth()){Text("Записать выбранный день")}
            history()
            TextButton(enabled=ready&&!busy,onClick={trashOpen=true}){Text("Защищённая корзина")}
            if(editorOpen) androidx.compose.ui.window.Dialog(onDismissRequest={if(!busy)editorOpen=false}){
                Surface(shape=androidx.compose.foundation.shape.RoundedCornerShape(18.dp),color=MaterialTheme.colorScheme.surface){
                    Column(Modifier.padding(12.dp).heightIn(max=600.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        editor()
                        OutlinedButton(enabled=!busy,onClick={select(date,entries);editorOpen=false},modifier=Modifier.fillMaxWidth()){Text("Закрыть запись")}
                    }
                }
            }
        }
    }
}
