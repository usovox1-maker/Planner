package ru.planner.standalone

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.testTag
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/** The protected section never uses a remote speech service or an implicit activity. */
@Composable
fun PrivateVoiceInput(onText: (String) -> Unit) = SpeechControl(privateOnly = true, onText = onText)

@Composable
internal fun SpeechControl(privateOnly: Boolean, onText: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(onText)
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    var listening by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var allowFallback by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    fun stop(cancel: Boolean = true) {
        generation++
        recognizer?.let { if (cancel) runCatching { it.cancel() }; runCatching { it.destroy() } }
        recognizer = null
        listening = false
    }
    fun intent(local: Boolean) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, local)
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    val external = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (!privateOnly && result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }?.let(latest)
        } else if (!privateOnly && result.resultCode != Activity.RESULT_CANCELED) error = "Системное распознавание не вернуло текст."
    }
    fun start(forceSystem: Boolean = false) {
        stop()
        error = ""; allowFallback = false
        val onDevice = !forceSystem && Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        if (privateOnly && !onDevice) {
            error = "Локальное распознавание недоступно. Установите русский офлайн-пакет в настройках распознавания речи."
            return
        }
        if (!onDevice && !SpeechRecognizer.isRecognitionAvailable(context)) {
            if (!privateOnly) try { external.launch(intent(false)) } catch (e: Exception) {
                error = "На телефоне нет доступной службы распознавания речи."
            }
            return
        }
        val attempt = generation
        try {
            val next = if (onDevice && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                else SpeechRecognizer.createSpeechRecognizer(context)
            recognizer = next
            next.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(code: Int) {
                    if (attempt != generation) return
                    stop()
                    error = when (code) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Разрешите доступ к микрофону."
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Речь не распознана. Попробуйте ещё раз."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Нет связи со службой распознавания."
                        SpeechRecognizer.ERROR_AUDIO -> "Не удалось получить звук с микрофона."
                        else -> if (onDevice) "Русское локальное распознавание недоступно или языковой пакет не установлен." else "Служба распознавания завершила работу."
                    }
                    allowFallback = !privateOnly && onDevice && code !in listOf(SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT, SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
                }
                override fun onResults(results: Bundle?) {
                    if (attempt != generation) return
                    val value = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
                    stop(false)
                    if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && !value.isNullOrBlank()) latest(value)
                    else if (value.isNullOrBlank()) error = "Речь не распознана."
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            listening = true
            next.startListening(intent(onDevice))
        } catch (e: Exception) {
            stop()
            error = "Не удалось запустить распознавание речи."
            allowFallback = !privateOnly
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) start()
        else error = "Нет разрешения на микрофон. Включите его в настройках приложения."
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) stop() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); stop() }
    }
    fun begin() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start()
        else permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    IconButton(onClick = { if (listening) runCatching { recognizer?.stopListening() } else begin() }, modifier = Modifier.testTag("voice-input")) {
        Icon(painterResource(R.drawable.ic_microphone), contentDescription = if (listening) "Завершить диктовку" else "Голосовой ввод",
            tint = if (listening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
    }
    if (listening) AlertDialog(onDismissRequest = { stop() }, title = { Text("Слушаю…") },
        text = { Text(if (privateOnly) "Локальный голосовой ввод" else "Произнесите текст на русском языке") },
        confirmButton = { TextButton(onClick = { runCatching { recognizer?.stopListening() } }) { Text("Готово") } },
        dismissButton = { TextButton(onClick = { stop() }) { Text("Отмена") } })
    if (error.isNotBlank()) AlertDialog(onDismissRequest = { error = "" }, title = { Text("Голосовой ввод") },
        text = { Text(error + if (allowFallback) " Можно использовать системную службу; она может отправлять аудио для распознавания." else "") },
        confirmButton = { TextButton(onClick = { if (allowFallback && !privateOnly) start(true) else error = "" }) { Text(if (allowFallback) "Системное распознавание" else "Закрыть") } },
        dismissButton = { if (allowFallback) TextButton(onClick = { error = "" }) { Text("Отмена") } })
}
