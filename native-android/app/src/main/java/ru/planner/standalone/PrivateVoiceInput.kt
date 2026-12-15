package ru.planner.standalone

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import android.provider.Settings
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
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
import kotlinx.coroutines.delay

/** Cycle data must never be sent to an external/online recognizer. */
@Composable
fun PrivateVoiceInput(onText: (String) -> Unit) = SpeechControl(privateOnly = true, onText = onText)

/** Shared voice control for all sections. No audio is persisted by Planner. */
@Composable
internal fun SpeechControl(privateOnly: Boolean, onText: (String) -> Unit) {
    // Application context avoids holding a dialog/window context while a service binds.
    val context = LocalContext.current.applicationContext
    val owner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(onText)
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    var listening by remember { mutableStateOf(false) }
    var choose by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var allowFallback by remember { mutableStateOf(false) }
    var permissionProblem by remember { mutableStateOf(false) }
    var localRequest by remember { mutableStateOf(true) }
    var generation by remember { mutableIntStateOf(0) }
    fun diagnostic(e: Exception) {
        // Never put recognized text, audio, or cycle data into logs.
        Log.w("PlannerVoice", "Voice service failure: " + e.javaClass.simpleName)
    }
    fun stop(cancel: Boolean = true) {
        generation++
        val old = recognizer
        recognizer = null
        listening = false
        if (old != null) {
            if (cancel) try { old.cancel() } catch (e: Exception) { diagnostic(e) }
            try { old.destroy() } catch (e: Exception) { diagnostic(e) }
        }
    }
    fun fail(message: String, fallback: Boolean = false) {
        stop()
        choose = false
        error = message
        allowFallback = fallback && !privateOnly
        permissionProblem = false
    }
    fun speechIntent(local: Boolean) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, local)
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        .putExtra(RecognizerIntent.EXTRA_PROMPT, "Произнесите текст на русском языке")

    fun deliver(value: String?) {
        if (value.isNullOrBlank()) {
            fail("Речь не распознана. Попробуйте ещё раз.")
            return
        }
        try { latest(value.trim()) } catch (e: Exception) {
            diagnostic(e); fail("Не удалось вставить текст. Введите его вручную.")
        }
    }

    val external = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (!privateOnly && result.resultCode == Activity.RESULT_OK) {
            try {
                deliver(result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull())
            } catch (e: Exception) {
                diagnostic(e); fail("Системная диктовка не вернула текст.", true)
            }
        } else if (!privateOnly && result.resultCode != Activity.RESULT_CANCELED) {
            fail("Системная диктовка не вернула текст.", true)
        }
    }

    fun startInline(requestLocal: Boolean) {
        stop()
        error = ""; allowFallback = false; choose = false
        // Every framework/service interaction, including availability checks, is guarded.
        val localOnly = privateOnly || requestLocal
        try {
            val onDevice = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
            if (localOnly && !onDevice) {
                fail("Офлайн-распознавание недоступно. Установите русский языковой пакет в настройках распознавания речи.")
                return
            }
            if (!onDevice && !SpeechRecognizer.isRecognitionAvailable(context)) {
                fail("На телефоне нет доступной службы распознавания речи. Введите текст вручную.")
                return
            }
            val attempt = generation
            val next = if (Build.VERSION.SDK_INT >= 31 && onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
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
                    fail(when (code) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Разрешите доступ к микрофону."
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Речь не распознана. Попробуйте ещё раз."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Нет связи со службой распознавания."
                        SpeechRecognizer.ERROR_AUDIO -> "Не удалось получить звук с микрофона."
                        else -> if (onDevice) "Русское локальное распознавание недоступно или языковой пакет не установлен." else "Служба распознавания завершила работу."
                    })
                }
                override fun onResults(results: Bundle?) {
                    if (attempt != generation) return
                    try {
                        val value = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        stop(false)
                        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) deliver(value)
                    } catch (e: Exception) { diagnostic(e); fail("Не удалось получить текст от службы распознавания.") }
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            listening = true
            next.startListening(speechIntent(onDevice))
        } catch (e: Exception) {
            diagnostic(e); fail("Не удалось запустить распознавание речи. Можно продолжить ручной ввод.")
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) startInline(localRequest)
        else if (!granted) { fail("Нет разрешения на микрофон. Разрешите микрофон в настройках приложения и повторите диктовку."); permissionProblem = true }
    }
    fun requestInline(local: Boolean) {
        localRequest = privateOnly || local
        choose = false; error = ""; allowFallback = false; permissionProblem = false
        try {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                startInline(localRequest)
            else permission.launch(Manifest.permission.RECORD_AUDIO)
        } catch (e: Exception) {
            diagnostic(e); fail("Не удалось запросить доступ к микрофону. Проверьте разрешение в настройках приложения."); permissionProblem = true
        }
    }
    fun startSystem() {
        if (privateOnly) return
        stop(); choose = false; error = ""; allowFallback = false
        // Delegate to Android's normal dictation activity, which handles its own microphone permission.
        // Offline preference is a hint, not a promise. The user is warned before launching it.
        try { external.launch(speechIntent(true)) } catch (e: Exception) {
            diagnostic(e); fail("Системное окно диктовки недоступно. Попробовать распознавание внутри приложения?", true)
        }
    }
    fun finishListening() {
        try { recognizer?.stopListening() } catch(e: Exception) {
            diagnostic(e); fail("Не удалось завершить диктовку. Попробуйте снова.")
        }
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) stop() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); stop() }
    }
    LaunchedEffect(listening) {
        if (listening) {
            delay(30000)
            if (listening) fail("Служба распознавания не ответила. Попробуйте снова.")
        }
    }

    IconButton(onClick = {
        if (listening) finishListening()
        else if (privateOnly) requestInline(true)
        else { error = ""; allowFallback = false; choose = true }
    }, modifier = Modifier.testTag("voice-input")) {
        Icon(painterResource(R.drawable.ic_microphone), contentDescription = if (listening) "Завершить диктовку" else "Голосовой ввод",
            tint = if (listening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
    }
    if (choose && !privateOnly) AlertDialog(onDismissRequest = { choose = false }, title = { Text("Голосовой ввод") },
        text = { Text("Системная диктовка на русском языке может использовать интернет. Планировщик не хранит аудио. Для строго офлайн-распознавания выберите «Только офлайн».") },
        confirmButton = { TextButton(onClick = { startSystem() }, modifier=Modifier.testTag("voice-start-system")) { Text("Начать диктовку") } },
        dismissButton = { TextButton(onClick = { requestInline(true) }, modifier=Modifier.testTag("voice-start-offline")) { Text("Только офлайн") } })
    if (listening) AlertDialog(onDismissRequest = { stop() }, title = { Text("Слушаю…") },
        text = { Text(if (privateOnly || localRequest) "Локальный голосовой ввод" else "Произнесите текст на русском языке") },
        confirmButton = { TextButton(onClick = { finishListening() }) { Text("Готово") } },
        dismissButton = { TextButton(onClick = { stop() }) { Text("Отмена") } })
    if (error.isNotBlank()) AlertDialog(onDismissRequest = { error = "" }, title = { Text("Голосовой ввод") },
        text = { Text(error) },
        confirmButton = { TextButton(onClick = {
            if (permissionProblem) {
                try { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:"+context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); error="" }
                catch(e:Exception){diagnostic(e); error="Откройте Настройки → Приложения → Планировщик → Разрешения → Микрофон."}
            } else if (allowFallback && !privateOnly) requestInline(false) else error = ""
        }) { Text(if (permissionProblem) "Настройки микрофона" else if (allowFallback) "Попробовать" else "Закрыть") } },
        dismissButton = { if (allowFallback || permissionProblem) TextButton(onClick = { error = "" }) { Text(if(permissionProblem) "Закрыть" else "Отмена") } })
}
