package ru.kalinnikov.homeassistantclient.widget

import ru.kalinnikov.homeassistantclient.ui.i18n.userText
import ru.kalinnikov.homeassistantclient.R
import androidx.compose.ui.platform.LocalContext
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import ru.kalinnikov.homeassistantclient.ui.i18n.LocalizedActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.kalinnikov.homeassistantclient.data.settings.ConnectionAccess
import ru.kalinnikov.homeassistantclient.data.settings.ConnectionSettingsRepository
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.EntityState
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HomeAssistantApiClient
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HttpUrlConnectionTransport
import ru.kalinnikov.homeassistantclient.ui.theme.HomeAssistantClientTheme

/**
 * Окно настройки, которое Android открывает при добавлении виджета.
 * Выбираются сущности switch / input_boolean, подписи, интервал проверки.
 * RESULT_OK возвращается только после сохранения; при отмене виджет не создаётся.
 */
class SwitchWidgetConfigActivity : LocalizedActivity() {

    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)

        widgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val className = AppWidgetManager.getInstance(this).getAppWidgetInfo(widgetId)?.provider?.className
        val keyCount = WidgetLogic.keyCountFor(className)
        // Два выключателя в 1x1: одна подпись на оба, поэтому поле подписи одно.
        val singleCaption = keyCount == 2 && WidgetLogic.isSquare(className)
        val existing = WidgetConfigStore(applicationContext).load(widgetId)
        val repository = ConnectionSettingsRepository(applicationContext)

        setContent {
            HomeAssistantClientTheme {
                SwitchConfigScreen(
                    widgetId = widgetId,
                    keyCount = keyCount,
                    singleCaption = singleCaption,
                    existing = existing,
                    repository = repository,
                    onSave = ::save,
                    onCancel = { finish() },
                )
            }
        }
    }

    private fun save(config: SwitchWidgetConfig) {
        WidgetConfigStore(applicationContext).save(config)
        SwitchWorkScheduler.ensurePeriodic(applicationContext)
        SwitchWidgetRenderer.render(
            applicationContext,
            AppWidgetManager.getInstance(applicationContext),
            widgetId,
        )
        // Принудительный запрос состояния сразу после создания или изменения виджета.
        WidgetStateUpdater.refreshAsync(applicationContext, listOf(config))
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        finish()
    }
}

/** Загружает из Home Assistant только сущности, которые можно переключать. */
private fun loadToggleable(repository: ConnectionSettingsRepository): Result<List<EntityState>> = runCatching {
    val resolved = ConnectionAccess(repository).resolve()
    HomeAssistantApiClient(HttpUrlConnectionTransport())
        .listStates(resolved.url, resolved.accessToken, resolved.tls)
        .filter { WidgetLogic.isToggleable(it.entityId) }
        .sortedBy { it.entityId }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwitchConfigScreen(
    widgetId: Int,
    keyCount: Int,
    singleCaption: Boolean,
    existing: SwitchWidgetConfig?,
    repository: ConnectionSettingsRepository,
    onSave: (SwitchWidgetConfig) -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var entities by remember { mutableStateOf<List<EntityState>>(emptyList()) }

    LaunchedEffect(Unit) {
        val result = withContext(Dispatchers.IO) { loadToggleable(repository) }
        result.onSuccess { entities = it }
            .onFailure { loadError = it.userText(context) }
        loading = false
    }

    // Поля сохраняются при повороте экрана. Для двух клавиш заведены два слота.
    var entity0 by rememberSaveable { mutableStateOf(existing?.keys?.getOrNull(0)?.entityId.orEmpty()) }
    var entity1 by rememberSaveable { mutableStateOf(existing?.keys?.getOrNull(1)?.entityId.orEmpty()) }
    var caption0 by rememberSaveable { mutableStateOf(existing?.keys?.getOrNull(0)?.caption.orEmpty()) }
    var caption1 by rememberSaveable { mutableStateOf(existing?.keys?.getOrNull(1)?.caption.orEmpty()) }
    var intervalText by rememberSaveable {
        mutableStateOf((existing?.intervalMinutes ?: WidgetLogic.MIN_INTERVAL_MINUTES).toString())
    }
    var pickerSlot by remember { mutableStateOf<Int?>(null) }

    fun pick(slot: Int, entity: EntityState) {
        val name = entity.friendlyName ?: entity.entityId
        if (slot == 0) {
            entity0 = entity.entityId
            if (caption0.isBlank()) caption0 = name
        } else {
            entity1 = entity.entityId
            if (caption1.isBlank()) caption1 = name
        }
    }

    val selectedIds = listOf(entity0, entity1)
    val captions = listOf(caption0, caption1)
    val interval = WidgetLogic.parseInterval(intervalText)
    val captionsFilled = if (singleCaption) {
        caption0.isNotBlank()
    } else {
        (0 until keyCount).all { captions[it].isNotBlank() }
    }
    val slotsFilled = (0 until keyCount).all { selectedIds[it].isNotEmpty() } && captionsFilled
    val distinct = keyCount == 1 || entity0 != entity1
    val canSave = !loading && loadError == null && interval != null && slotsFilled && distinct

    Scaffold(
        topBar = { TopAppBar(title = { Text(context.getString(R.string.switch_config_title)) }) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (loading) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator()
                    Text(context.getString(R.string.switch_loading))
                }
            }
            loadError?.let {
                Text(
                    text = context.getString(R.string.switch_load_failed, it),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (!loading && loadError == null && entities.isEmpty()) {
                Text(context.getString(R.string.switch_none_found))
            }

            for (slot in 0 until keyCount) {
                Text(
                    text = if (keyCount == 1) context.getString(R.string.widget_switch_description) else context.getString(R.string.switch_slot_numbered, slot + 1),
                    style = MaterialTheme.typography.titleMedium,
                )
                OutlinedButton(
                    onClick = { pickerSlot = slot },
                    enabled = !loading && entities.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val chosen = entities.firstOrNull { it.entityId == selectedIds[slot] }
                    Text(chosen?.let { it.friendlyName ?: it.entityId } ?: context.getString(R.string.switch_choose))
                }
            }

            if (singleCaption) {
                OutlinedTextField(
                    value = caption0,
                    onValueChange = { caption0 = it.take(WidgetLogic.MAX_CAPTION_LENGTH) },
                    label = { Text(context.getString(R.string.switch_caption_shared)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                for (slot in 0 until keyCount) {
                    OutlinedTextField(
                        value = captions[slot],
                        onValueChange = {
                            val limited = it.take(WidgetLogic.MAX_CAPTION_LENGTH)
                            if (slot == 0) {
                                caption0 = limited
                            } else {
                                caption1 = limited
                            }
                        },
                        label = {
                            Text(
                                if (keyCount == 1) {
                                    context.getString(R.string.switch_caption_one)
                                } else {
                                    context.getString(R.string.switch_caption_numbered, slot + 1)
                                },
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            OutlinedTextField(
                value = intervalText,
                onValueChange = { intervalText = it.filter { ch -> ch.isDigit() }.take(5) },
                label = { Text(context.getString(R.string.switch_check_interval)) },
                supportingText = {
                    Text(context.getString(R.string.switch_min_interval, WidgetLogic.MIN_INTERVAL_MINUTES))
                },
                isError = interval == null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )

            if (!distinct) {
                Text(context.getString(R.string.switch_pick_different), color = MaterialTheme.colorScheme.error)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onCancel) { Text(context.getString(R.string.action_cancel)) }
                Button(
                    onClick = {
                        if (canSave && interval != null) {
                            onSave(
                                SwitchWidgetConfig(
                                    widgetId = widgetId,
                                    keyCount = keyCount,
                                    keys = (0 until keyCount).map { slot ->
                                        SwitchKey(
                                            entityId = selectedIds[slot],
                                            // Для общей подписи вторая клавиша хранит пустую строку.
                                            caption = if (singleCaption && slot == 1) {
                                                ""
                                            } else {
                                                captions[slot].trim()
                                            },
                                        )
                                    },
                                    intervalMinutes = interval,
                                ),
                            )
                        }
                    },
                    enabled = canSave,
                ) {
                    Text(context.getString(R.string.action_save))
                }
            }
        }
    }

    pickerSlot?.let { slot ->
        AlertDialog(
            onDismissRequest = { pickerSlot = null },
            title = { Text(context.getString(R.string.switch_choose)) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 400.dp)) {
                    items(entities) { entity ->
                        Text(
                            text = entity.friendlyName?.let { "$it (${entity.entityId})" } ?: entity.entityId,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    pick(slot, entity)
                                    pickerSlot = null
                                }
                                .padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickerSlot = null }) { Text(context.getString(R.string.action_cancel)) }
            },
        )
    }
}
