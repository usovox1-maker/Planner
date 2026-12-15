package ru.planner.standalone

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun BackupScreen(back: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val security = remember { CycleSecurity(context.applicationContext) }
    val backup = remember { PlannerBackup(context.applicationContext) }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var merge by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var replaceConfirm by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val valid = password.length in 8..256 && (!security.configured || pin.length in 6..12)
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    BackHandler { if (!busy) back() }
    fun execute(uri: android.net.Uri?, export: Boolean) {
        if (uri == null) return
        if (!valid || (export && password != confirmation)) {
            message = "Введите пароль и подтверждение заново"; return
        }
        val secret = password.toCharArray()
        val candidate = pin
        val combine = merge
        password = ""; confirmation = ""; pin = ""; busy = true; message = ""
        scope.launch {
            try {
                withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                    val authorized = security.configured && security.verify(candidate)
                    if (security.configured && !authorized) throw SecurityException()
                    if (export) backup.export(uri, secret, authorized) else backup.restore(uri, secret, combine, authorized)
                }
                if (!export) {
                    ReminderWorker.refresh(context)
                    if (!combine) {
                        android.widget.Toast.makeText(context, "Данные восстановлены", android.widget.Toast.LENGTH_LONG).show()
                        activity?.recreate()
                    }
                }
                message = if (export) "Защищённая копия сохранена" else "Данные восстановлены"
            } catch (e: CancellationException) { throw e }
            catch (e: BackupPreferencesPending) { ReminderWorker.refresh(context); message = "Записи восстановлены. Настройки будут применены при следующем запуске." }
            catch (e: BackupNeedsPin) { message = "Копия содержит записи цикла. Сначала настройте PIN в разделе «Цикл», затем повторите восстановление." }
            catch (e: SecurityException) { message = "Не удалось подтвердить PIN или открыть файл" }
            catch (e: Exception) { message = if (export) "Не удалось создать копию. Проверьте доступ к файлу, медиа и размер данных." else "Не удалось восстановить копию. Проверьте пароль, целостность файла и версию." }
            finally { secret.fill('\u0000'); busy = false }
        }
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { execute(it, true) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { execute(it, false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TextButton(enabled = !busy, onClick = back) { Text("Назад") }
        Text("Резервная копия", style = MaterialTheme.typography.headlineLarge)
        Text("Копия записей и фотографий защищена отдельным паролем. Без пароля восстановление невозможно. Поддерживаются до 1 ГБ медиа в одной копии (до 20 МБ на фото).")
        OutlinedTextField(password, { password = it.take(256) }, enabled = !busy, label = { Text("Пароль копии (от 8 символов)") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        if (security.configured) OutlinedTextField(pin, { pin = it.filter { c -> c in '0'..'9' }.take(12) }, enabled = !busy, label = { Text("PIN раздела «Цикл»") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(confirmation, { confirmation = it.take(256) }, enabled = !busy, label = { Text("Повторите пароль для экспорта") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        PlannerButton(enabled = !busy && valid && password == confirmation, onClick = { create.launch("planner-${java.time.LocalDate.now()}.planner") }) { Text("Создать копию") }
        HorizontalDivider()
        Text("Восстановление", style = MaterialTheme.typography.titleMedium)
        Row { RadioButton(merge, { merge = true }, enabled = !busy); Text("Объединить (сохранить существующие записи)", Modifier.padding(top = 12.dp)) }
        Row { RadioButton(!merge, { merge = false }, enabled = !busy); Text("Заменить данные", Modifier.padding(top = 12.dp)) }
        OutlinedButton(enabled = !busy && valid, onClick = { if (merge) open.launch(arrayOf("application/octet-stream", "*/*")) else replaceConfirm = true }) { Text("Выбрать файл копии") }
        if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (message.isNotEmpty()) Text(message)
    }
    if (replaceConfirm) AlertDialog(onDismissRequest = { replaceConfirm = false }, title = { Text("Заменить все записи?") },
        text = { Text("Текущие записи будут заменены данными из выбранной копии. Рекомендуется сначала создать резервную копию.") },
        confirmButton = { TextButton(onClick = { replaceConfirm = false; open.launch(arrayOf("application/octet-stream", "*/*")) }) { Text("Продолжить") } },
        dismissButton = { TextButton(onClick = { replaceConfirm = false }) { Text("Отмена") } })
}
