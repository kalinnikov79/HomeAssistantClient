package ru.kalinnikov.homeassistantclient.widget.sensor

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.kalinnikov.homeassistantclient.data.settings.ConnectionAccess
import ru.kalinnikov.homeassistantclient.data.settings.ConnectionSettingsRepository
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.EntityState
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HomeAssistantApiClient
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HttpUrlConnectionTransport
import ru.kalinnikov.homeassistantclient.ui.theme.HomeAssistantClientTheme
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Окно настройки виджета датчиков: открывается при добавлении виджета и по шестерёнке.
 *
 * Два экрана в одной Activity: список датчиков (порядок, предпросмотр, фон и размеры) и
 * отдельный экран одного датчика (выбор, название, точность, единица, цвета).
 * RESULT_OK только после сохранения виджета.
 */
class SensorWidgetConfigActivity : ComponentActivity() {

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

        val existing = SensorWidgetConfigStore(applicationContext).load(widgetId)
        val repository = ConnectionSettingsRepository(applicationContext)

        setContent {
            HomeAssistantClientTheme {
                SensorConfigScreen(
                    widgetId = widgetId,
                    existing = existing,
                    repository = repository,
                    onSave = ::save,
                    onCancel = { finish() },
                )
            }
        }
    }

    private fun save(config: SensorWidgetConfig) {
        SensorWidgetConfigStore(applicationContext).save(config)
        SensorWorkScheduler.ensurePeriodic(applicationContext)
        SensorWidgetRenderer.render(applicationContext, AppWidgetManager.getInstance(applicationContext), widgetId)
        // Принудительный запрос состояний сразу после создания или изменения виджета.
        SensorWidgetUpdater.refreshAsync(applicationContext, listOf(widgetId))
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        finish()
    }
}

/** Загружает из Home Assistant датчики sensor.* и binary_sensor.*, отсортированные по названию. */
private fun loadSensorEntities(repository: ConnectionSettingsRepository): Result<List<EntityState>> = runCatching {
    val access = ConnectionAccess(repository).resolve()
    HomeAssistantApiClient(HttpUrlConnectionTransport())
        .listStates(access.url, access.accessToken, access.tls)
        .filter { it.isSensorEntity() }
        .sortedBy { it.title.lowercase(Locale.ROOT) }
}

/** Значение [editing]: датчик добавляется новым. */
private const val NEW_SENSOR = -1

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SensorConfigScreen(
    widgetId: Int,
    existing: SensorWidgetConfig?,
    repository: ConnectionSettingsRepository,
    onSave: (SensorWidgetConfig) -> Unit,
    onCancel: () -> Unit,
) {
    var entities by remember { mutableStateOf<List<EntityState>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloadCount by remember { mutableStateOf(0) }
    var sensors by remember { mutableStateOf(existing?.sensors.orEmpty().take(MAX_SENSORS)) }
    var valueTextSizeSp by remember {
        mutableStateOf(existing?.valueTextSizeSp ?: SensorWidgetConfigStore.DEFAULT_VALUE_TEXT_SIZE_SP)
    }
    var labelTextSizeSp by remember {
        mutableStateOf(existing?.labelTextSizeSp ?: SensorWidgetConfigStore.DEFAULT_LABEL_TEXT_SIZE_SP)
    }
    var backgroundColor by remember {
        mutableStateOf(existing?.backgroundColor ?: SensorWidgetConfigStore.DEFAULT_BACKGROUND_COLOR)
    }

    // null — список датчиков; NEW_SENSOR — новый датчик; иначе индекс редактируемого датчика.
    var editing by remember { mutableStateOf<Int?>(null) }
    // Редактируемая копия датчика: в список попадает только после «Сохранить датчик».
    var draft by remember { mutableStateOf(SensorItem(entityId = "")) }
    var pickerOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(reloadCount) {
        loading = true
        loadError = null
        val result = withContext(Dispatchers.IO) { loadSensorEntities(repository) }
        result.onSuccess { loaded ->
            entities = loaded
            // Датчик, которого больше нет в Home Assistant, из настроек убираем.
            val available = loaded.mapTo(mutableSetOf()) { it.entityId }
            sensors = sensors.filter { it.entityId in available }
        }.onFailure { error ->
            entities = emptyList()
            loadError = error.message ?: "Не удалось загрузить датчики Home Assistant."
        }
        loading = false
    }

    val current = editing
    // Системная «назад» на экране датчика возвращает к списку, а не закрывает окно.
    BackHandler(enabled = current != null) { editing = null }

    val openNew: () -> Unit = {
        if (sensors.size < MAX_SENSORS) {
            draft = SensorItem(entityId = "")
            editing = NEW_SENSOR
        }
    }
    val openEdit: (Int) -> Unit = { index ->
        draft = sensors[index]
        editing = index
    }
    val saveDraft: () -> Unit = {
        val index = editing
        if (index == NEW_SENSOR) {
            sensors = sensors + draft
        } else if (index != null) {
            sensors = sensors.mapIndexed { i, item -> if (i == index) draft else item }
        }
        editing = null
    }
    val moveSensor: (Int, Int) -> Unit = { index, delta ->
        val target = index + delta
        if (target in sensors.indices) {
            sensors = sensors.toMutableList().apply {
                val item = removeAt(index)
                add(target, item)
            }
        }
    }
    val buildConfig: () -> SensorWidgetConfig = {
        SensorWidgetConfig(
            widgetId = widgetId,
            sensors = sensors,
            valueTextSizeSp = valueTextSizeSp,
            labelTextSizeSp = labelTextSizeSp,
            backgroundColor = backgroundColor,
        )
    }

    val title = when (current) {
        null -> "Датчики Home Assistant"
        NEW_SENSOR -> "Новый датчик"
        else -> "Датчик ${current + 1}"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    if (current != null) {
                        TextButton(onClick = { editing = null }) { Text("Назад") }
                    }
                },
            )
        },
        bottomBar = {
            if (current == null) {
                BottomActions(
                    canSave = sensors.isNotEmpty() && !loading,
                    saveText = "Сохранить виджет",
                    cancelText = "Отмена",
                    onCancel = onCancel,
                    onSave = { onSave(buildConfig()) },
                )
            } else {
                BottomActions(
                    canSave = draft.entityId.isNotBlank(),
                    saveText = "Сохранить датчик",
                    cancelText = "Отменить",
                    onCancel = { editing = null },
                    onSave = saveDraft,
                )
            }
        },
    ) { innerPadding ->
        if (current == null) {
            SensorListContent(
                padding = innerPadding,
                sensors = sensors,
                entities = entities,
                loading = loading,
                errorText = loadError,
                backgroundColor = backgroundColor,
                valueTextSizeSp = valueTextSizeSp,
                labelTextSizeSp = labelTextSizeSp,
                onRetry = { reloadCount++ },
                onAdd = openNew,
                onMoveUp = { moveSensor(it, -1) },
                onMoveDown = { moveSensor(it, 1) },
                onEdit = openEdit,
                onBackgroundChange = { backgroundColor = it },
                onValueSizeChange = { valueTextSizeSp = it },
                onLabelSizeChange = { labelTextSizeSp = it },
            )
        } else {
            val entity = entities.firstOrNull { it.entityId == draft.entityId }
            SensorEditContent(
                padding = innerPadding,
                draft = draft,
                entity = entity,
                backgroundColor = backgroundColor,
                valueTextSizeSp = valueTextSizeSp,
                labelTextSizeSp = labelTextSizeSp,
                onDraftChange = { draft = it },
                onChooseSensor = { pickerOpen = true },
                onDelete = if (current >= 0) ({ confirmDelete = true }) else null,
            )
        }
    }

    if (pickerOpen) {
        // Датчики, уже стоящие в виджете, не предлагаем, кроме того, что редактируется сейчас.
        val used = sensors.filterIndexed { i, _ -> i != editing }.map { it.entityId }.toSet()
        SensorPickerDialog(
            entities = entities.filter { it.entityId !in used },
            onPick = { entity ->
                draft = if (entity.entityId == draft.entityId) {
                    draft
                } else {
                    // У другого датчика старая подпись не нужна.
                    draft.copy(entityId = entity.entityId, displayName = null)
                }
                pickerOpen = false
            },
            onDismiss = { pickerOpen = false },
        )
    }

    if (confirmDelete && current != null && current >= 0) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить датчик?") },
            text = { Text("«${draft.shownName(entities.firstOrNull { it.entityId == draft.entityId })}» будет убран из виджета.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        sensors = sensors.filterIndexed { i, _ -> i != current }
                        editing = null
                        confirmDelete = false
                    },
                ) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Отмена") }
            },
        )
    }
}

@Composable
private fun SensorListContent(
    padding: PaddingValues,
    sensors: List<SensorItem>,
    entities: List<EntityState>,
    loading: Boolean,
    errorText: String?,
    backgroundColor: Int,
    valueTextSizeSp: Int,
    labelTextSizeSp: Int,
    onRetry: () -> Unit,
    onAdd: () -> Unit,
    onMoveUp: (Int) -> Unit,
    onMoveDown: (Int) -> Unit,
    onEdit: (Int) -> Unit,
    onBackgroundChange: (Int) -> Unit,
    onValueSizeChange: (Int) -> Unit,
    onLabelSizeChange: (Int) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            "Выберите до $MAX_SENSORS датчиков. Строки виджета идут в том же порядке, что и здесь. " +
                "Нажатие на строку в виджете открывает график.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        when {
            loading -> Row(
                modifier = Modifier.padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(12.dp))
                Text("Загружаю датчики из Home Assistant…")
            }
            errorText != null -> Column(modifier = Modifier.padding(top = 12.dp)) {
                Text(errorText, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = onRetry) { Text("Повторить загрузку") }
            }
            entities.isEmpty() -> Text(
                "В Home Assistant не найдено датчиков sensor.* или binary_sensor.*.",
                modifier = Modifier.padding(top = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionTitle("Предпросмотр виджета")
        WidgetPreviewBox(backgroundColor) {
            if (sensors.isEmpty()) {
                Text("Здесь появятся выбранные датчики", color = Color(0xFFAFBBC7), fontSize = 12.sp)
            } else {
                sensors.forEach { item ->
                    PreviewRow(
                        item = item,
                        entity = entities.firstOrNull { it.entityId == item.entityId },
                        labelSp = labelTextSizeSp,
                        valueSp = valueTextSizeSp,
                    )
                }
            }
        }

        SectionTitle("Датчики: ${sensors.size} из $MAX_SENSORS")
        if (sensors.isEmpty()) {
            Text(
                "Датчики ещё не добавлены. Нажмите «Добавить датчик».",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        sensors.forEachIndexed { index, item ->
            SensorCard(
                index = index,
                lastIndex = sensors.lastIndex,
                item = item,
                entity = entities.firstOrNull { it.entityId == item.entityId },
                onMoveUp = { onMoveUp(index) },
                onMoveDown = { onMoveDown(index) },
                onEdit = { onEdit(index) },
            )
        }
        Button(
            onClick = onAdd,
            enabled = sensors.size < MAX_SENSORS && !loading && errorText == null && entities.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
        ) {
            Text("Добавить датчик")
        }
        if (sensors.size >= MAX_SENSORS) {
            Text(
                "Можно добавить не больше трёх датчиков. Чтобы добавить другой, сначала удалите один из них.",
                modifier = Modifier.padding(top = 6.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        SectionTitle("Фон и размер текста")
        ColorRow(
            title = "Цвет фона виджета",
            selected = backgroundColor,
            options = BACKGROUND_COLOR_OPTIONS,
            onSelected = onBackgroundChange,
        )
        SizeSlider(
            title = "Размер значений",
            description = "Насколько крупно показываются цифры. Не больше, чем помещается в строку.",
            value = valueTextSizeSp,
            range = SensorWidgetConfigStore.MIN_VALUE_TEXT_SIZE_SP..SensorWidgetConfigStore.MAX_VALUE_TEXT_SIZE_SP,
            onChange = onValueSizeChange,
        )
        SizeSlider(
            title = "Размер названий",
            description = "Размер подписи над значением.",
            value = labelTextSizeSp,
            range = SensorWidgetConfigStore.MIN_LABEL_TEXT_SIZE_SP..SensorWidgetConfigStore.MAX_LABEL_TEXT_SIZE_SP,
            onChange = onLabelSizeChange,
        )
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SensorCard(
    index: Int,
    lastIndex: Int,
    item: SensorItem,
    entity: EntityState?,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEdit: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Text(
                "Датчик ${index + 1}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                item.shownName(entity),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                buildString {
                    append(item.entityId)
                    entity?.let { append(" · ").append(it.widgetDisplayValue()) }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onMoveUp, enabled = index > 0) { Text("Выше") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = onMoveDown, enabled = index < lastIndex) { Text("Ниже") }
                Spacer(Modifier.weight(1f))
                Button(onClick = onEdit) { Text("Настроить") }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SensorEditContent(
    padding: PaddingValues,
    draft: SensorItem,
    entity: EntityState?,
    backgroundColor: Int,
    valueTextSizeSp: Int,
    labelTextSizeSp: Int,
    onDraftChange: (SensorItem) -> Unit,
    onChooseSensor: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        SectionTitle("Как это будет выглядеть")
        WidgetPreviewBox(backgroundColor) {
            PreviewRow(item = draft, entity = entity, labelSp = labelTextSizeSp, valueSp = valueTextSizeSp)
        }

        SectionTitle("Какой датчик показываем")
        if (draft.entityId.isBlank()) {
            Text(
                "Датчик ещё не выбран. Нажмите кнопку и выберите величину, затем сам датчик.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onChooseSensor, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text("Выбрать датчик")
            }
        } else {
            Text(
                entity?.title ?: draft.entityId,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                draft.entityId,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onChooseSensor, modifier = Modifier.padding(top = 4.dp)) {
                Text("Выбрать другой датчик")
            }
        }

        SectionTitle("Название в виджете")
        NameField(
            value = draft.displayName.orEmpty(),
            fallbackName = entity?.title ?: draft.entityId,
            onValueChange = { onDraftChange(draft.copy(displayName = it.take(MAX_NAME_LENGTH))) },
        )

        SectionTitle("Знаков после запятой")
        Text(
            "Сколько цифр показывать после точки. Пример: 21.5 при одном знаке, 21.53 при двух.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (places in 0..SensorWidgetConfigStore.MAX_DECIMAL_PLACES) {
                FilterChip(
                    selected = draft.decimalPlaces == places,
                    onClick = { onDraftChange(draft.copy(decimalPlaces = places)) },
                    label = { Text(places.toString()) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        SectionTitle("Единица измерения")
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Показывать единицу", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Например: 21.5 °C. Если выключить, будет только 21.5.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = draft.showUnit,
                onCheckedChange = { onDraftChange(draft.copy(showUnit = it)) },
            )
        }

        SectionTitle("Цвета")
        ColorRow(
            title = "Цвет названия",
            selected = draft.labelTextColor,
            options = COLOR_OPTIONS,
            onSelected = { onDraftChange(draft.copy(labelTextColor = it)) },
        )
        ColorRow(
            title = "Цвет значения",
            selected = draft.valueTextColor,
            options = COLOR_OPTIONS,
            onSelected = { onDraftChange(draft.copy(valueTextColor = it)) },
        )

        if (onDelete != null) {
            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))
            TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) {
                Text("Удалить датчик из виджета", color = MaterialTheme.colorScheme.error)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NameField(value: String, fallbackName: String, onValueChange: (String) -> Unit) {
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val requester = remember { BringIntoViewRequester() }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(requester)
            .onFocusChanged { state ->
                // Поле над клавиатурой: прокручиваем экран к нему при фокусе.
                if (state.isFocused) scope.launch { requester.bringIntoView() }
            },
        singleLine = true,
        label = { Text("Название") },
        supportingText = { Text("Необязательно. Если пусто, в виджете будет «$fallbackName».") },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
    )
}

/** Макет того, как строка выглядит в виджете: фон, название и значение. */
@Composable
private fun WidgetPreviewBox(backgroundColor: Int, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(backgroundColor))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        content = content,
    )
}

@Composable
private fun PreviewRow(item: SensorItem, entity: EntityState?, labelSp: Int, valueSp: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = item.shownName(entity),
            modifier = Modifier.weight(1f),
            color = Color(item.labelTextColor),
            fontSize = labelSp.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = entity?.let { item.formatValue(it) } ?: "—",
            color = Color(item.valueTextColor),
            fontSize = valueSp.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(top = 16.dp, bottom = 6.dp),
    )
}

@Composable
private fun BottomActions(
    canSave: Boolean,
    saveText: String,
    cancelText: String,
    onCancel: () -> Unit,
    onSave: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text(cancelText) }
        Button(onClick = onSave, enabled = canSave, modifier = Modifier.weight(1f)) { Text(saveText) }
    }
}

@Composable
private fun SizeSlider(
    title: String,
    description: String,
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(value.toString(), style = MaterialTheme.typography.bodyMedium)
        }
        Text(
            description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = range.last - range.first - 1,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SensorPickerDialog(
    entities: List<EntityState>,
    onPick: (EntityState) -> Unit,
    onDismiss: () -> Unit,
) {
    var categoryKey by remember { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf("") }
    val categories = remember(entities) { buildMeasurementCategories(entities) }
    val category = categoryKey?.let { key -> categories.firstOrNull { it.key == key } }
    val query = search.trim().lowercase(Locale.ROOT)
    val filtered = category?.entities.orEmpty().filter { entity ->
        query.isBlank() ||
            entity.title.lowercase(Locale.ROOT).contains(query) ||
            entity.entityId.lowercase(Locale.ROOT).contains(query)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (category == null) "Что измеряем?" else category.title)
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (category == null) {
                    Text(
                        "Сначала выберите величину, затем датчик.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (categories.isEmpty()) {
                        Text("Доступных датчиков нет.", modifier = Modifier.padding(top = 8.dp))
                    }
                    LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                        items(categories, key = { it.key }) { group ->
                            TextButton(
                                onClick = {
                                    search = ""
                                    categoryKey = group.key
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        group.title,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        group.entities.size.toString(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    TextButton(
                        onClick = {
                            search = ""
                            categoryKey = null
                        },
                    ) { Text("← Все величины") }
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Поиск по названию") },
                    )
                    if (filtered.isEmpty()) {
                        Text(
                            "Ничего не найдено. Измените запрос.",
                            modifier = Modifier.padding(vertical = 12.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                            items(filtered, key = { it.entityId }) { entity ->
                                TextButton(onClick = { onPick(entity) }, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Text(entity.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${entity.entityId} · ${entity.widgetDisplayValue()}",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

private data class ColorOption(val name: String, val color: Int)

private val COLOR_OPTIONS = listOf(
    ColorOption("Серо-голубой", SensorWidgetConfigStore.DEFAULT_LABEL_TEXT_COLOR),
    ColorOption("Светлый", -1),
    ColorOption("Голубой", -10177034),
    ColorOption("Бирюзовый", -8336444),
    ColorOption("Зелёный", -5908825),
    ColorOption("Жёлтый", -10929),
    ColorOption("Коралловый", -21615),
    ColorOption("Фиолетовый", -3238952),
    ColorOption("Серый", -5194043),
)

/** Палитра фона: тёмные варианты для светлого текста и белый для светлой темы. */
private val BACKGROUND_COLOR_OPTIONS = listOf(
    ColorOption("Чёрный", 0xFF000000.toInt()),
    ColorOption("Тёмно-серый", 0xFF1E1E1E.toInt()),
    ColorOption("Тёмно-синий", 0xFF0B1F33.toInt()),
    ColorOption("Тёмно-зелёный", 0xFF12301F.toInt()),
    ColorOption("Бордовый", 0xFF3A1116.toInt()),
    ColorOption("Белый", 0xFFFFFFFF.toInt()),
)

/** Ряд цветов: название выбранного показано текстом, а образцы подписаны для доступности. */
@Composable
private fun ColorRow(
    title: String,
    selected: Int,
    options: List<ColorOption>,
    onSelected: (Int) -> Unit,
) {
    val selectedName = options.firstOrNull { it.color == selected }?.name ?: "Свой цвет"
    Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(
                selectedName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEach { option ->
                val isSelected = selected == option.color
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(option.color))
                        .border(
                            width = if (isSelected) 3.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Gray,
                            shape = CircleShape,
                        )
                        .clickable { onSelected(option.color) }
                        .semantics {
                            contentDescription = if (isSelected) {
                                "$title: ${option.name}, выбрано"
                            } else {
                                "$title: ${option.name}"
                            }
                        },
                )
            }
        }
    }
}

private const val MAX_SENSORS = SensorWidgetConfigStore.MAX_SENSORS
private const val MAX_NAME_LENGTH = 40
