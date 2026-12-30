package ru.kalinnikov.homeassistantclient.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.kalinnikov.homeassistantclient.data.settings.ConnectionSettings
import ru.kalinnikov.homeassistantclient.data.settings.ConnectionSettingsRepository
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.AuthMode
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.ConnectionCheckRequest
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.ConnectionCheckResult
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.ConnectionTester
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HttpUrlConnectionTransport
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.TlsConfig
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.TlsSupport

/** Строка статуса под кнопками: результат сохранения или проверки. */
private data class UiStatus(val text: String, val isError: Boolean)

/**
 * Форма настроек подключения.
 *
 * Поток данных:
 * - при открытии значения читаются из [ConnectionSettingsRepository];
 * - «Сохранить» пишет настройки и токен (пустой токен не затирает сохранённый);
 * - «Проверить подключение» собирает [ConnectionCheckRequest] из формы и вызывает
 *   [ConnectionTester] в фоновом потоке. Сохранение при проверке не происходит, кроме refresh token
 *   после успешного входа по паролю.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(repository: ConnectionSettingsRepository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val initial = remember { repository.loadSettings() }
    val tester = remember { ConnectionTester(HttpUrlConnectionTransport()) }

    // Несекретные поля переживают поворот экрана.
    var baseUrl by rememberSaveable { mutableStateOf(initial.baseUrl) }
    var authModeName by rememberSaveable { mutableStateOf(initial.authMode.name) }
    var username by rememberSaveable { mutableStateOf(initial.username) }
    var ignoreTls by rememberSaveable { mutableStateOf(initial.tls.ignoreCertificateErrors) }
    var trustedPem by rememberSaveable { mutableStateOf(initial.tls.trustedCertificatesPem) }

    // Секреты в savedInstanceState не кладём: пусть они живут только в памяти экрана.
    var token by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var hasToken by remember { mutableStateOf(repository.hasLongLivedToken()) }

    var status by remember { mutableStateOf<UiStatus?>(null) }
    var busy by remember { mutableStateOf(false) }

    val authMode = AuthMode.valueOf(authModeName)
    val certCount = remember(trustedPem) {
        runCatching { TlsSupport.parseCertificates(trustedPem).size }.getOrDefault(0)
    }
    val isPlainHttp = baseUrl.trim().startsWith("http://", ignoreCase = true)

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        status = runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("не удалось открыть файл")
            val pem = TlsSupport.importToPem(bytes)
            trustedPem = listOf(trustedPem, pem).filter { it.isNotBlank() }.joinToString("\n")
            UiStatus("Сертификат добавлен. Нажмите «Сохранить», чтобы применить.", isError = false)
        }.getOrElse { UiStatus("Не удалось импортировать сертификат: ${it.message}", isError = true) }
    }

    fun currentSettings() = ConnectionSettings(
        baseUrl = baseUrl,
        authMode = authMode,
        username = username,
        tls = TlsConfig(ignoreCertificateErrors = ignoreTls, trustedCertificatesPem = trustedPem),
    )

    fun onSave() {
        status = runCatching { repository.save(currentSettings(), token) }
            .fold(
                onSuccess = {
                    if (token.isNotBlank()) {
                        hasToken = true
                        token = ""
                    }
                    UiStatus("Настройки сохранены.", isError = false)
                },
                onFailure = { UiStatus(it.message ?: "Не удалось сохранить настройки.", isError = true) },
            )
    }

    fun onCheck() {
        if (busy) return
        busy = true
        status = UiStatus("Проверяем подключение…", isError = false)
        // Значения из состояния Compose читаем здесь, в основном потоке, а в фон передаём копии.
        val settings = currentSettings()
        val typedToken = token.trim()
        val typedPassword = password
        scope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    val request = ConnectionCheckRequest(
                        baseUrl = settings.baseUrl,
                        authMode = settings.authMode,
                        username = settings.username.trim(),
                        password = typedPassword,
                        longLivedToken = typedToken,
                        storedLongLivedToken = repository.storedLongLivedToken(),
                        storedRefreshToken = repository.storedRefreshToken(settings.baseUrl),
                        tls = settings.tls,
                    )
                    val result = tester.check(request)
                    if (result is ConnectionCheckResult.Success && result.newRefreshToken != null) {
                        // Вход по паролю выдал сессию: сохраняем refresh token, но не пароль.
                        repository.saveRefreshToken(settings.baseUrl, result.newRefreshToken)
                    }
                    result
                }
                status = when (outcome) {
                    is ConnectionCheckResult.Success -> {
                        password = ""
                        UiStatus(
                            "Подключение успешно. Сущностей в Home Assistant: ${outcome.entityCount}. " +
                                "Нажмите «Сохранить», если настройки верны.",
                            isError = false,
                        )
                    }
                    is ConnectionCheckResult.Failure -> UiStatus(outcome.message, isError = true)
                }
            } finally {
                busy = false
            }
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Настройки подключения") }) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // --- Адрес ---
            SectionTitle("Сервер")
            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                label = { Text("Адрес Home Assistant") },
                placeholder = { Text("http://192.168.1.10:8123 или https://ha.example.com") },
                supportingText = {
                    Text("Схема http:// или https:// обязательна. Порт указывайте при необходимости.")
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            if (isPlainHttp) {
                WarningCard(
                    "Соединение по HTTP не шифруется: токен и пароль проходят по сети открыто. " +
                        "Используйте HTTP только в доверенной домашней сети, а снаружи — HTTPS.",
                )
            }

            // --- Авторизация ---
            SectionTitle("Авторизация")
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = authMode == AuthMode.TOKEN,
                    onClick = { authModeName = AuthMode.TOKEN.name },
                )
                Text("Долгосрочный токен")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = authMode == AuthMode.USERNAME_PASSWORD,
                    onClick = { authModeName = AuthMode.USERNAME_PASSWORD.name },
                )
                Text("Логин и пароль")
            }

            if (authMode == AuthMode.TOKEN) {
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("Долгосрочный токен доступа") },
                    supportingText = {
                        Text(
                            if (hasToken) {
                                "Токен сохранён. Оставьте поле пустым, чтобы его не менять."
                            } else {
                                "Создаётся в профиле Home Assistant: «Безопасность» → «Долгосрочные токены доступа»."
                            },
                        )
                    },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Логин") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Пароль") },
                    supportingText = {
                        Text(
                            "Пароль не сохраняется. При успешной проверке сохраняется только сессия " +
                                "(refresh token). Без пароля проверка использует сохранённую сессию.",
                        )
                    },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // --- TLS ---
            SectionTitle("Сертификаты (HTTPS)")
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.padding(end = 12.dp)) {
                    Text("Игнорировать ошибки сертификата")
                    Text(
                        "Отключает проверку сертификата и имени хоста. Только для отладки.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = ignoreTls, onCheckedChange = { ignoreTls = it })
            }
            if (ignoreTls) {
                WarningCard(
                    "Проверка сертификатов отключена: соединение можно подменить. " +
                        "Лучше импортировать сертификат сервера.",
                )
            }
            Text(
                "Самоподписанный сертификат или собственный CA: импортируйте файл .pem, .crt или .cer. " +
                    "Импортированных сертификатов: $certCount.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) {
                    Text("Импортировать")
                }
                OutlinedButton(
                    onClick = { trustedPem = "" },
                    enabled = certCount > 0,
                ) {
                    Text("Удалить импортированные")
                }
            }

            // --- Статус ---
            status?.let { current ->
                Text(
                    text = current.text,
                    color = if (current.isError) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    fontWeight = FontWeight.Medium,
                )
            }

            // --- Действия ---
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = { onSave() }, enabled = !busy) {
                    Text("Сохранить")
                }
                Button(onClick = { onCheck() }, enabled = !busy) {
                    Text("Проверить подключение")
                }
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.padding(start = 4.dp))
                }
            }
            OutlinedButton(
                onClick = {
                    repository.clearSecrets()
                    hasToken = false
                    token = ""
                    password = ""
                    status = UiStatus("Сохранённые токен и сессия удалены.", isError = false)
                },
                enabled = !busy,
            ) {
                Text("Забыть токен и сессию")
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun WarningCard(text: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(12.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
