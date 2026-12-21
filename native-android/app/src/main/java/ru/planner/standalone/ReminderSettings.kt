package ru.planner.standalone
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun ReminderSettings(close: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("reminder_settings", Context.MODE_PRIVATE) }
    var time by remember { mutableStateOf(prefs.getString("birthday_time", "09:00").orEmpty()) }
    AlertDialog(onDismissRequest = close, title = { Text("Напоминания") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(time, { time = it }, label = { Text("Время дня рождения (ЧЧ:ММ)") })
            Text("Уведомления приходят накануне и в день рождения.")
            if (Build.VERSION.SDK_INT >= 31 && !ReminderAlarm.allowed(context)) {
                Text("Без специального разрешения время уведомления может отличаться.")
                TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + context.packageName))) }) { Text("Разрешить точные напоминания") }
            }
        }
    }, confirmButton = {
        TextButton(enabled = time.isNotBlank() && TaskPriorities.validTime(time), onClick = {
            prefs.edit().putString("birthday_time", time).putInt("birthday_lead", 1).apply()
            ReminderWorker.refresh(context)
            close()
        }) { Text("Сохранить") }
    }, dismissButton = { TextButton(onClick = close) { Text("Отмена") } })
}
