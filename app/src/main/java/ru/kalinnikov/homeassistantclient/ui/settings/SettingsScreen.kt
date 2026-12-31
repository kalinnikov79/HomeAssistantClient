package ru.kalinnikov.homeassistantclient.ui.settings

import ru.kalinnikov.homeassistantclient.widget.sensor.SensorWidgetUpdater
import ru.kalinnikov.homeassistantclient.widget.sensor.SensorWidgetConfigStore
import ru.kalinnikov.homeassistantclient.widget.WidgetStateUpdater
import ru.kalinnikov.homeassistantclient.widget.WidgetConfigStore
import ru.kalinnikov.homeassistantclient.ui.i18n.userText
import ru.kalinnikov.homeassistantclient.ui.i18n.text
import ru.kalinnikov.homeassistantclient.ui.i18n.AppLanguageSettings
import ru.kalinnikov.homeassistantclient.ui.i18n.AppLanguage
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import ru.kalinnikov.homeassistantclient.R
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
fun SettingsScreen(
    repository: ConnectionSettingsRepository,
    onLanguageChanged: () -> Unit = {},
) {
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
    // Язык применяется по «Сохранить» вместе с остальными настройками.
    var language by rememberSaveable { mutableStateOf(AppLanguageSettings.load(context)) }

    val authMode = AuthMode.valueOf(authModeName)
    val certCount = remember(trustedPem) {
        runCatching { TlsSupport.parseCertificates(trustedPem).size }.getOrDefault(0)
    }
    val isPlainHttp = baseUrl.trim().startsWith("http://", ignoreCase = true)

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        status = runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error(context.getString(R.string.settings_error_open_file))
            val pem = TlsSupport.importToPem(bytes)
            trustedPem = listOf(trustedPem, pem).filter { it.isNotBlank() }.joinToString("\n")
            UiStatus(context.getString(R.string.settings_cert_added), isError = false)
        }.getOrElse { UiStatus(context.getString(R.string.settings_cert_import_failed, it.userText(context)), isError = true) }
    }

    fun currentSettings() = ConnectionSettings(
        baseUrl = baseUrl,
        authMode = authMode,
        username = username,
        tls = TlsConfig(ignoreCertificateErrors = ignoreTls, trustedCertificatesPem = trustedPem),
    )

    fun applyLanguage() {
        if (language == AppLanguageSettings.load(context)) return
        AppLanguageSettings.save(context, language)
        // Виджеты перерисуются на новом языке; приложение перезапускает главный экран.
        val appContext = context.applicationContext
        SensorWidgetUpdater.refreshAsync(appContext, SensorWidgetConfigStore(appContext).allIds())
        WidgetStateUpdater.refreshAsync(appContext, WidgetConfigStore(appContext).allConfigs())
        onLanguageChanged()
    }

    fun onSave() {
        status = runCatching { repository.save(currentSettings(), token) }
            .fold(
                onSuccess = {
                    if (token.isNotBlank()) {
                        hasToken = true
                        token = ""
                    }
                    UiStatus(context.getString(R.string.settings_saved), isError = false)
                },
                onFailure = { UiStatus(it.userText(context, R.string.settings_save_failed), isError = true) },
            )
        if (status?.isError == false) applyLanguage()
    }

    fun onCheck() {
        if (busy) return
        busy = true
        status = UiStatus(context.getString(R.string.settings_checking), isError = false)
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
                            context.getString(R.string.settings_check_ok, outcome.entityCount),
                            isError = false,
                        )
                    }
                    is ConnectionCheckResult.Failure -> UiStatus(outcome.message.text(context), isError = true)
                }
            } finally {
                busy = false
            }
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text(context.getString(R.string.open_settings)) }) },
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
            SectionTitle(context.getString(R.string.settings_section_language))
            LanguageOptions(
                selected = language,
                systemLabel = context.getString(R.string.language_system),
                onSelected = { language = it },
            )
            Text(
                context.getString(R.string.settings_language_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SectionTitle(context.getString(R.string.settings_section_server))
            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                label = { Text(context.getString(R.string.settings_address_label)) },
                placeholder = { Text(context.getString(R.string.settings_address_hint)) },
                supportingText = {
                    Text(context.getString(R.string.settings_address_support))
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            if (isPlainHttp) {
                WarningCard(
                    context.getString(R.string.settings_http_warning),
                )
            }

            // --- Авторизация ---
            SectionTitle(context.getString(R.string.settings_section_auth))
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = authMode == AuthMode.TOKEN,
                    onClick = { authModeName = AuthMode.TOKEN.name },
                )
                Text(context.getString(R.string.settings_auth_token))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = authMode == AuthMode.USERNAME_PASSWORD,
                    onClick = { authModeName = AuthMode.USERNAME_PASSWORD.name },
                )
                Text(context.getString(R.string.settings_auth_password))
            }

            if (authMode == AuthMode.TOKEN) {
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text(context.getString(R.string.settings_token_label)) },
                    supportingText = {
                        Text(
                            if (hasToken) {
                                context.getString(R.string.settings_token_saved)
                            } else {
                                context.getString(R.string.settings_token_hint)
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
                    label = { Text(context.getString(R.string.settings_login_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(context.getString(R.string.settings_password_label)) },
                    supportingText = {
                        Text(
                            context.getString(R.string.settings_password_hint),
                        )
                    },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // --- TLS ---
            SectionTitle(context.getString(R.string.settings_section_certs))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.padding(end = 12.dp)) {
                    Text(context.getString(R.string.settings_ignore_cert))
                    Text(
                        context.getString(R.string.settings_ignore_cert_hint),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = ignoreTls, onCheckedChange = { ignoreTls = it })
            }
            if (ignoreTls) {
                WarningCard(
                    context.getString(R.string.settings_ignore_cert_warning),
                )
            }
            Text(
                context.getString(R.string.settings_cert_hint) + " " + context.getString(R.string.settings_cert_count, certCount),
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) {
                    Text(context.getString(R.string.settings_import_cert))
                }
                OutlinedButton(
                    onClick = { trustedPem = "" },
                    enabled = certCount > 0,
                ) {
                    Text(context.getString(R.string.settings_remove_certs))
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
                    Text(context.getString(R.string.action_save))
                }
                Button(onClick = { onCheck() }, enabled = !busy) {
                    Text(context.getString(R.string.settings_check))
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
                    status = UiStatus(context.getString(R.string.settings_forgot_done), isError = false)
                },
                enabled = !busy,
            ) {
                Text(context.getString(R.string.settings_forget))
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    val context = LocalContext.current
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun WarningCard(text: String) {
    val context = LocalContext.current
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

/** Переключатели языков: названия на самом языке, «Как в системе» — переведённая подпись. */
@Composable
private fun LanguageOptions(selected: AppLanguage, systemLabel: String, onSelected: (AppLanguage) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        AppLanguage.entries.forEach { option ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(
                        selected = option == selected,
                        role = Role.RadioButton,
                        onClick = { onSelected(option) },
                    )
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = option == selected, onClick = null)
                Spacer(Modifier.width(8.dp))
                Text(if (option == AppLanguage.SYSTEM) systemLabel else option.endonym)
            }
        }
    }
}
