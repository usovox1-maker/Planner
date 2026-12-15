package ru.planner.standalone

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*

@Composable
fun VoiceInput(onText: (String) -> Unit) {
    var error by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(onText)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }?.let(latest)
        }
    }
    TextButton(onClick = {
        try {
            launcher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true))
        } catch (_: Exception) { error = true }
    }) { Text("🎙") }
    if (error) AlertDialog(onDismissRequest = { error = false }, title = { Text("Голосовой ввод недоступен") },
        text = { Text("Проверь наличие службы распознавания речи и русского языкового пакета. Ручной ввод доступен всегда.") },
        confirmButton = { TextButton(onClick = { error = false }) { Text("Закрыть") } })
}

object VoiceProducts {
    fun parse(text: String): List<Ingredient> = text.split(Regex("""[;\n]|,(?!\d)|\s+и\s+"""))
        .map { it.trim() }.filter { it.isNotBlank() }.map { Ingredients.importedLine(it) }
}
