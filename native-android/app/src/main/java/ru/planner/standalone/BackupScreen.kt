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
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val valid = password.length in 8..256 && (!security.configured || pin.length in 6..12)
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    BackHandler { if (!busy) back() }
    fun execute(uri: android.net.Uri?) {
        if (uri == null) return
        if (!valid || password != confirmation) {
            message = "Введите пароль и подтверждение заново"; return
        }
        val secret = password.toCharArray()
        val candidate = pin
        password = ""; confirmation = ""; pin = ""; busy = true; message = ""
        scope.launch {
            try {
                withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                    val authorized = security.configured && security.verify(candidate)
                    if (security.configured && !authorized) throw SecurityException()
                    backup.export(uri, secret, authorized)
                }
                message = "Защищённая копия сохранена"
            } catch (e: CancellationException) { throw e }
            catch (e: SecurityException) { message = "Не удалось подтвердить PIN или сохранить файл" }
            catch (e: Exception) { message = "Не удалось создать копию. Проверьте доступ к файлу, медиа и размер данных." }
            finally { secret.fill('\\u0000'); busy = false }
        }
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { execute(it) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TextButton(enabled = !busy, onClick = back) { Text("Назад") }
        Text("Резервная копия", style = MaterialTheme.typography.headlineLarge)
        Text("Создаётся только вручную. Копия записей и фотографий защищена отдельным паролем; если настроен PIN раздела «Цикл», он потребуется для включения его закрытых данных.")
        OutlinedTextField(password, { password = it.take(256) }, enabled = !busy, label = { Text("Пароль копии (от 8 символов)") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        if (security.configured) OutlinedTextField(pin, { pin = it.filter { c -> c in '0'..'9' }.take(12) }, enabled = !busy, label = { Text("PIN раздела «Цикл»") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(confirmation, { confirmation = it.take(256) }, enabled = !busy, label = { Text("Повторите пароль") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        PlannerButton(enabled = !busy && valid && password == confirmation, onClick = { create.launch("planner-${java.time.LocalDate.now()}.planner") }) { Text("Создать копию") }
        if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (message.isNotEmpty()) Text(message)
    }
}
