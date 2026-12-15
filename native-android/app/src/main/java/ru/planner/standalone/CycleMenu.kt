package ru.planner.standalone
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.view.WindowManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun CycleMenu() {
    var opened by remember { mutableStateOf(false) }
    if (opened) CycleGate { opened = false }
    else Column {
        Text("Меню", style = MaterialTheme.typography.headlineLarge)
        OutlinedButton(onClick = { opened = true }, modifier = Modifier.fillMaxWidth()) { Text("Цикл · защищённый раздел") }
    }
}
@Composable
private fun CycleGate(back: () -> Unit) {
    val context = LocalContext.current
    val security = remember { CycleSecurity(context.applicationContext) }
    val owner = LocalLifecycleOwner.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    var configured by remember { mutableStateOf(security.configured) }
    var unlocked by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var generation by remember { mutableIntStateOf(0) }
    DisposableEffect(owner, activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { generation++; unlocked = false; pin = ""; confirmation = "" }
        }
        owner.lifecycle.addObserver(observer)
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(onClick = back) { Text("Назад") }
        Text("Цикл", style = MaterialTheme.typography.headlineLarge)
        if (unlocked) {
            Text("Раздел разблокирован")
            Text("Календарь и записи будут добавлены следующим этапом.")
            Button(onClick = { unlocked = false }) { Text("Заблокировать") }
        } else {
            Text(if (configured) "Введи PIN-код" else "Создай PIN-код из 6–12 цифр")
            OutlinedTextField(pin, { pin = it.filter { c -> c in '0'..'9' }.take(12) }, enabled = !busy, label = { Text("PIN-код") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
            if (!configured) OutlinedTextField(confirmation, { confirmation = it.filter { c -> c in '0'..'9' }.take(12) }, enabled = !busy, label = { Text("Повтори PIN-код") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
            Button(enabled = !busy && pin.length >= 6 && (configured || pin == confirmation), onClick = {
                val candidate = pin
                val attemptGeneration = generation
                busy = true; pin = ""; confirmation = ""; error = ""
                scope.launch {
                    try {
                        val result = withContext(Dispatchers.IO) { if (!configured) { security.setup(candidate); true } else security.verify(candidate) }
                        configured = security.configured
                        unlocked = result && generation == attemptGeneration && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                        if (!result) error = if (security.remainingSeconds() > 0) "Повтори через " + security.remainingSeconds() + " сек." else "Неверный PIN-код"
                    } catch (e: Exception) { error = "Не удалось выполнить проверку PIN-кода" }
                    finally { busy = false }
                }
            }) { Text(if (configured) "Войти" else "Создать PIN-код") }
            if (busy) LinearProgressIndicator()
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }
}
