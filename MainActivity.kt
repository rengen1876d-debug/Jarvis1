package com.example.jarvis

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

private data class ChatMessage(val fromJarvis: Boolean, val text: String)
private data class PendingAction(
    val title: String,
    val description: String,
    val execute: () -> Unit
)

class MainActivity : ComponentActivity() {
    private val chat = mutableStateListOf<ChatMessage>()
    private var inputText by mutableStateOf("")
    private var listening by mutableStateOf(false)
    private var pendingAction by mutableStateOf<PendingAction?>(null)
    private var ttsReady = false
    private lateinit var textToSpeech: TextToSpeech
    private var speechRecognizer: SpeechRecognizer? = null

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startVoiceRecognition()
        else answer("Для голосового управления нужно разрешить доступ к микрофону в настройках Android.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        textToSpeech = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = textToSpeech.setLanguage(Locale("ru", "RU"))
                ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
                textToSpeech.setSpeechRate(0.94f)
                textToSpeech.setPitch(0.92f)
            }
        }

        chat.add(ChatMessage(true, "Добрый вечер. JARVIS готов к работе. Чем могу помочь?"))

        setContent {
            JarvisTheme {
                JarvisScreen(
                    messages = chat,
                    input = inputText,
                    listening = listening,
                    pending = pendingAction,
                    onInputChange = { inputText = it },
                    onSend = {
                        val command = inputText.trim()
                        inputText = ""
                        if (command.isNotEmpty()) handleCommand(command)
                    },
                    onMic = { requestVoiceControl() },
                    onConfirm = { confirmPendingAction() },
                    onCancel = { cancelPendingAction() }
                )
            }
        }
    }

    private fun requestVoiceControl() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            startVoiceRecognition()
        }
    }

    private fun startVoiceRecognition() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            answer("На этом устройстве не найден сервис распознавания речи. Проверьте голосовой ввод Google или системные службы речи.")
            return
        }

        val recognizer = speechRecognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also {
            speechRecognizer = it
        }

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { listening = true }
            override fun onBeginningOfSpeech() { listening = true }
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() { listening = false }
            override fun onError(error: Int) {
                listening = false
                if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    answer("Не удалось распознать речь. Попробуйте ещё раз.")
                }
            }
            override fun onResults(results: Bundle?) {
                listening = false
                val recognized = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                if (!recognized.isNullOrBlank()) handleCommand(recognized)
                else answer("Я не расслышал команду. Повторите, пожалуйста.")
            }
            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Слушаю команду")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

        try {
            listening = true
            recognizer.startListening(speechIntent)
        } catch (_: Exception) {
            listening = false
            answer("Не получилось запустить распознавание речи.")
        }
    }

    private fun handleCommand(rawCommand: String) {
        val command = rawCommand.trim()
        if (command.isBlank()) return

        chat.add(ChatMessage(false, command))
        val normalized = command.lowercase(Locale("ru", "RU")).trim().trimEnd('.', '!', '?')

        if (normalized in listOf("да", "подтверждаю", "выполняй", "разрешаю", "давай")) {
            if (pendingAction != null) confirmPendingAction()
            else answer("Сейчас нет действия, ожидающего подтверждения.")
            return
        }
        if (normalized in listOf("нет", "отмена", "отмени", "не надо", "отказываюсь")) {
            if (pendingAction != null) cancelPendingAction()
            else answer("Хорошо. Никаких действий не выполнено.")
            return
        }
        if (pendingAction != null) {
            answer("Сначала подтвердите или отмените предыдущее действие.")
            return
        }

        when {
            normalized.startsWith("найди ") || normalized.startsWith("поищи ") || normalized.startsWith("поиск ") || normalized.startsWith("загугли ") -> {
                val query = command.substringAfter(' ').trim()
                if (query.isBlank()) answer("Что именно нужно найти?")
                else proposeSearch(query)
            }
            normalized.startsWith("позвони ") || normalized.startsWith("набери номер ") -> {
                val rawNumber = command.substringAfter(' ').trim()
                val number = rawNumber.filter { it.isDigit() || it == '+' }
                if (number.length < 4) answer("Для звонка назовите номер телефона. Я открою номеронабиратель, а вызов вы подтвердите сами.")
                else proposeDial(number)
            }
            normalized.startsWith("смс ") || normalized.startsWith("сообщение ") -> {
                proposeSms(command)
            }
            normalized.startsWith("открой настройки wi-fi") || normalized.startsWith("открой вайфай") -> {
                proposeSettings("Настройки Wi-Fi", Settings.ACTION_WIFI_SETTINGS)
            }
            normalized.startsWith("открой настройки bluetooth") || normalized.startsWith("открой блютуз") -> {
                proposeSettings("Настройки Bluetooth", Settings.ACTION_BLUETOOTH_SETTINGS)
            }
            normalized in listOf("открой настройки", "настройки", "системные настройки") -> {
                proposeSettings("Системные настройки", Settings.ACTION_SETTINGS)
            }
            normalized in listOf("привет", "здравствуй", "добрый день", "добрый вечер") -> {
                answer("Здравствуйте. Рад быть полезным. Ожидаю ваших указаний.")
            }
            normalized.contains("кто ты") || normalized.contains("представься") -> {
                answer("Я JARVIS — ваш голосовой помощник. Сейчас я умею выполнять основные команды, искать информацию в интернете и открывать поддерживаемые приложения.")
            }
            normalized.contains("что ты умеешь") || normalized.contains("список команд") -> {
                answer("Скажите: «найди расписание автобусов», «открой YouTube», «открой настройки Wi-Fi» или «позвони» и номер. Перед запуском внешнего действия я попрошу подтверждение.")
            }
            normalized.contains("который час") || normalized == "время" -> {
                val now = java.time.LocalTime.now().toString().take(5)
                answer("Сейчас $now.")
            }
            normalized.startsWith("открой ") -> handleOpenCommand(command.substringAfter(' ').trim())
            else -> answer("Команда пока не распознана. Попробуйте сказать «найди …» или «открой …».")
        }
    }

    private fun handleOpenCommand(targetRaw: String) {
        val target = targetRaw.trim().removePrefix("сайт ").trim()
        val key = target.lowercase(Locale("ru", "RU"))

        val app = when (key) {
            "youtube", "ютуб", "ютюб" -> "YouTube" to "com.google.android.youtube"
            "telegram", "телеграм", "телеграмм" -> "Telegram" to "org.telegram.messenger"
            "whatsapp", "ватсап", "вотсап" -> "WhatsApp" to "com.whatsapp"
            "карты", "google maps", "гугл карты" -> "Google Карты" to "com.google.android.apps.maps"
            "chrome", "хром", "браузер" -> "Chrome" to "com.android.chrome"
            "почта", "gmail", "джимейл" -> "Gmail" to "com.google.android.gm"
            "калькулятор" -> "Калькулятор" to "com.google.android.calculator"
            else -> null
        }

        if (app != null) {
            val (label, packageName) = app
            proposeAction("Открыть $label", "JARVIS запустит приложение $label на этом устройстве.") {
                val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
                    ?: throw IllegalStateException("Приложение $label не установлено или недоступно.")
                startActivity(launchIntent)
            }
            return
        }

        val url = normalizeUrl(target)
        if (url != null) proposeOpenUrl(url)
        else answer("Я не нашёл приложение «$target» среди поддерживаемых. Назовите сайт, например «открой wikipedia.org», или используйте команду «найди …».")
    }

    private fun normalizeUrl(raw: String): String? {
        val cleaned = raw.trim().removePrefix("www.")
        val candidate = if (cleaned.startsWith("http://") || cleaned.startsWith("https://")) cleaned else "https://$cleaned"
        val uri = runCatching { Uri.parse(candidate) }.getOrNull() ?: return null
        val host = uri.host ?: return null
        if (!host.contains('.') || host.contains(' ')) return null
        if (uri.scheme != "http" && uri.scheme != "https") return null
        return candidate
    }

    private fun proposeSearch(query: String) {
        val url = "https://www.google.com/search?q=${Uri.encode(query)}"
        proposeAction("Искать в интернете", "Открыть браузер с поисковым запросом: «$query»?") {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    private fun proposeOpenUrl(url: String) {
        proposeAction("Открыть сайт", "Открыть в браузере адрес $url?") {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    private fun proposeDial(number: String) {
        proposeAction("Открыть номеронабиратель", "Подготовить номер $number. Сам вызов не начнётся автоматически.") {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")))
        }
    }

    private fun proposeSms(command: String) {
        val match = Regex("^(?:смс|сообщение)\\s+([+0-9][+0-9 ()-]{3,})\\s+(.+)$", RegexOption.IGNORE_CASE).find(command)
        if (match == null) {
            answer("Формат команды: «смс номер текст сообщения». Я открою приложение сообщений с черновиком, отправку вы выполните сами.")
            return
        }
        val number = match.groupValues[1].filter { it.isDigit() || it == '+' }
        val body = match.groupValues[2]
        proposeAction("Подготовить SMS", "Открыть сообщение для номера $number с указанным текстом. Сообщение не будет отправлено автоматически.") {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number")).apply {
                putExtra("sms_body", body)
            }
            startActivity(intent)
        }
    }

    private fun proposeSettings(title: String, action: String) {
        proposeAction("Открыть $title", "Перейти в системный раздел «$title».") {
            startActivity(Intent(action))
        }
    }

    private fun proposeAction(title: String, description: String, action: () -> Unit) {
        pendingAction = PendingAction(title, description, action)
        answer("Разрешите выполнить действие? Подтвердите его на экране или скажите «да».", speak = true)
    }

    private fun confirmPendingAction() {
        val action = pendingAction ?: return
        pendingAction = null
        try {
            action.execute()
            answer("Выполняю. Ожидаю следующую команду.")
        } catch (error: Exception) {
            answer("Не удалось выполнить действие: ${error.message ?: "ошибка запуска"}.")
        }
    }

    private fun cancelPendingAction() {
        pendingAction = null
        answer("Действие отменено. Ничего не открывал.")
    }

    private fun answer(message: String, speak: Boolean = true) {
        chat.add(ChatMessage(true, message))
        if (speak && ttsReady) {
            textToSpeech.speak(message, TextToSpeech.QUEUE_FLUSH, null, "jarvis_${System.currentTimeMillis()}")
        }
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        speechRecognizer = null
        if (::textToSpeech.isInitialized) {
            textToSpeech.stop()
            textToSpeech.shutdown()
        }
        super.onDestroy()
    }
}

@Composable
private fun JarvisTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = Color(0xFF53D7F2),
        secondary = Color(0xFF8DA8BC),
        background = Color(0xFF07111D),
        surface = Color(0xFF102234),
        onPrimary = Color(0xFF06111B),
        onBackground = Color(0xFFE9F5FB),
        onSurface = Color(0xFFE9F5FB)
    )
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
private fun JarvisScreen(
    messages: List<ChatMessage>,
    input: String,
    listening: Boolean,
    pending: PendingAction?,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit,
    onMic: () -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF07111D)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = CircleShape, color = Color(0xFF10364A), modifier = Modifier.size(48.dp)) {
                    androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                        Text("J", color = Color(0xFF53D7F2), fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Column(modifier = Modifier.padding(start = 12.dp)) {
                    Text("J.A.R.V.I.S.", color = Color(0xFFE9F5FB), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (listening) "Слушаю вас…" else "Голосовой помощник • готов к работе",
                        color = if (listening) Color(0xFF53D7F2) else Color(0xFF8DA8BC),
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0D2030)),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text("СИСТЕМА АКТИВНА", color = Color(0xFF53D7F2), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text("Нажмите на микрофон и произнесите команду. JARVIS не слушает постоянно — микрофон включается только по вашему нажатию.", color = Color(0xFFB8C9D5), fontSize = 12.sp)
                }
            }

            Spacer(Modifier.height(12.dp))
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(messages) { _, message ->
                    MessageBubble(message)
                }
            }

            Spacer(Modifier.height(10.dp))
            Text("Примеры: «найди погоду в Муроме», «открой YouTube», «открой настройки Wi-Fi»", color = Color(0xFF7893A7), fontSize = 11.sp)
            Spacer(Modifier.height(7.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input,
                    onValueChange = onInputChange,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Введите команду…", color = Color(0xFF7893A7)) },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp)
                )
                IconButton(onClick = onMic, modifier = Modifier.padding(start = 4.dp).size(48.dp)) {
                    Surface(shape = CircleShape, color = if (listening) Color(0xFFB94747) else Color(0xFF12394D), modifier = Modifier.size(46.dp)) {
                        androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Mic, contentDescription = "Голосовая команда", tint = Color(0xFF63DDF4))
                        }
                    }
                }
                IconButton(onClick = onSend, enabled = input.isNotBlank(), modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Filled.Send, contentDescription = "Отправить", tint = if (input.isNotBlank()) Color(0xFF53D7F2) else Color(0xFF496274))
                }
            }
        }
    }

    if (pending != null) {
        AlertDialog(
            onDismissRequest = onCancel,
            containerColor = Color(0xFF102234),
            title = { Text(pending.title, color = Color(0xFFE9F5FB)) },
            text = { Text(pending.description, color = Color(0xFFB8C9D5)) },
            confirmButton = {
                Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF53D7F2))) {
                    Text("Разрешить", color = Color(0xFF06111B))
                }
            },
            dismissButton = {
                TextButton(onClick = onCancel) { Text("Отмена", color = Color(0xFFB8C9D5)) }
            }
        )
    }
}

@Composable
private fun MessageBubble(message: ChatMessage) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.fromJarvis) Arrangement.Start else Arrangement.End
    ) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (message.fromJarvis) Color(0xFF10283A) else Color(0xFF17394C)
            ),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(0.88f)
        ) {
            Column(Modifier.padding(horizontal = 13.dp, vertical = 10.dp)) {
                Text(
                    if (message.fromJarvis) "JARVIS" else "ВЫ",
                    color = if (message.fromJarvis) Color(0xFF53D7F2) else Color(0xFF9AB4C5),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(3.dp))
                Text(message.text, color = Color(0xFFE9F5FB), fontSize = 14.sp)
            }
        }
    }
}
