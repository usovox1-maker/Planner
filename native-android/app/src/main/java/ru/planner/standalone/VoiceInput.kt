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
    private val numbers = mapOf("один" to 1,"одна" to 1,"одно" to 1,"два" to 2,"две" to 2,"три" to 3,"четыре" to 4,"пять" to 5,"шесть" to 6,"семь" to 7,"восемь" to 8,"девять" to 9,"десять" to 10,"одиннадцать" to 11,"двенадцать" to 12,"тринадцать" to 13,"четырнадцать" to 14,"пятнадцать" to 15,"шестнадцать" to 16,"семнадцать" to 17,"восемнадцать" to 18,"девятнадцать" to 19,"двадцать" to 20,"тридцать" to 30,"сорок" to 40,"пятьдесят" to 50,"шестьдесят" to 60,"семьдесят" to 70,"восемьдесят" to 80,"девяносто" to 90,"сто" to 100,"двести" to 200,"триста" to 300,"четыреста" to 400,"пятьсот" to 500,"шестьсот" to 600,"семьсот" to 700,"восемьсот" to 800,"девятьсот" to 900)
    private val fractions = mapOf("полтора" to "1,5","полторы" to "1,5","половина" to "0,5","пол" to "0,5")
    private val unit = """килограмм(?:а|ов)?|грамм(?:а|ов)?|миллилитр(?:а|ов)?|литр(?:а|ов)?|штук(?:а|и)?|кг|мл|г|л|шт"""
    private val words = (numbers.keys + fractions.keys).sortedByDescending { it.length }.joinToString("|")
    private val phrase = Regex("""(?<![\p{L}\d])((?:$words)(?:\s+(?:$words))*)(?=\s+(?:$unit)(?![\p{L}]))""", RegexOption.IGNORE_CASE)
    private fun quantity(raw: String): String {
        val parts = raw.lowercase().split(Regex("""\s+"""))
        if (parts.size == 1) fractions[parts.first()]?.let { return it }
        val values = parts.map { numbers[it] ?: return raw }
        if (values.zipWithNext().any { (a,b) -> a <= b || a < 20 }) return raw
        return values.sum().toString()
    }
    fun parse(text: String): List<Ingredient> = text.split(Regex("""[;\n]|,(?!\d)|\s+и\s+"""))
        .map { it.trim() }.filter { it.isNotBlank() }.map { line ->
            Ingredients.importedLine(phrase.replace(line) { quantity(it.groupValues[1]) })
        }
}
