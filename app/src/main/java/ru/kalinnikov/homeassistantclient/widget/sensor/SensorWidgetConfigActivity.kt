package ru.kalinnikov.homeassistantclient.widget.sensor

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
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
 * Выбираются до трёх датчиков, подписи, точность, единицы, цвета и размеры текста.
 * RESULT_OK только после сохранения.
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

private data class PickerState(
    val editIndex: Int?,
    val categoryKey: String? = null,
)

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
    var picker by remember { mutableStateOf<PickerState?>(null) }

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

    val pickerEntities = remember(entities, sensors, picker) {
        val editingEntityId = picker?.editIndex?.let { sensors.getOrNull(it)?.entityId }
        entities.filter { candidate ->
            candidate.entityId == editingEntityId || sensors.none { it.entityId == candidate.entityId }
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Датчики Home Assistant") }) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(
                "Выберите до $MAX_SENSORS датчиков. Порядок в списке задаёт порядок строк виджета. " +
                    "Нажатие на строку в виджете открывает историю.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))

            if (loading) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("Загружаю датчики…")
                }
            }
            loadError?.let { message ->
                Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = { reloadCount++ }, enabled = !loading) {
                    Text("Повторить загрузку")
                }
            }
            if (!loading && loadError == null && entities.isEmpty()) {
                Text(
                    "В Home Assistant не найдено sensor.* или binary_sensor.*.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Датчики: ${sensors.size} / $MAX_SENSORS",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                )
                Button(
                    onClick = { picker = PickerState(editIndex = null) },
                    enabled = sensors.size < MAX_SENSORS && !loading && entities.isNotEmpty(),
                ) {
                    Text("Добавить")
                }
            }
            Spacer(Modifier.height(8.dp))

            if (sensors.isEmpty()) {
                Text(
                    "Датчики ещё не добавлены. Нажмите «Добавить», чтобы выбрать величину и датчик.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }

            sensors.forEachIndexed { index, item ->
                SensorEditor(
                    index = index,
                    lastIndex = sensors.lastIndex,
                    item = item,
                    entity = entities.firstOrNull { it.entityId == item.entityId },
                    onChange = { updated ->
                        sensors = sensors.mapIndexed { i, s -> if (i == index) updated else s }
                    },
                    onMoveUp = {
                        sensors = sensors.toMutableList().apply { add(index - 1, removeAt(index)) }
                    },
                    onMoveDown = {
                        sensors = sensors.toMutableList().apply { add(index + 1, removeAt(index)) }
                    },
                    onEdit = { picker = PickerState(editIndex = index, categoryKey = null) },
                    onRemove = { sensors = sensors.filterIndexed { i, _ -> i != index } },
                )
            }

            Spacer(Modifier.height(8.dp))
            ColorRow(
                title = "Цвет фона виджета",
                selected = backgroundColor,
                options = BACKGROUND_COLOR_OPTIONS,
                onSelected = { backgroundColor = it },
            )
            Spacer(Modifier.height(8.dp))
            SizeSlider(
                title = "Размер показаний",
                value = valueTextSizeSp,
                range = SensorWidgetConfigStore.MIN_VALUE_TEXT_SIZE_SP..SensorWidgetConfigStore.MAX_VALUE_TEXT_SIZE_SP,
                onChange = { valueTextSizeSp = it },
            )
            SizeSlider(
                title = "Размер подписей",
                value = labelTextSizeSp,
                range = SensorWidgetConfigStore.MIN_LABEL_TEXT_SIZE_SP..SensorWidgetConfigStore.MAX_LABEL_TEXT_SIZE_SP,
                onChange = { labelTextSizeSp = it },
            )

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onCancel) { Text("Отмена") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        onSave(
                            SensorWidgetConfig(
                                widgetId = widgetId,
                                sensors = sensors,
                                valueTextSizeSp = valueTextSizeSp,
                                labelTextSizeSp = labelTextSizeSp,
                                backgroundColor = backgroundColor,
                            ),
                        )
                    },
                    enabled = sensors.isNotEmpty() && !loading,
                ) {
                    Text("Сохранить")
                }
            }
        }
    }

    picker?.let { state ->
        SensorPickerDialog(
            state = state,
            entities = pickerEntities,
            onStateChange = { picker = it },
            onPick = { entity ->
                val editIndex = state.editIndex
                sensors = if (editIndex == null) {
                    sensors + SensorItem(entityId = entity.entityId)
                } else {
                    sensors.mapIndexed { i, current ->
                        when {
                            i != editIndex -> current
                            current.entityId == entity.entityId -> current
                            // Другой датчик на месте прежнего: подпись старого не переносим.
                            else -> current.copy(entityId = entity.entityId, displayName = null)
                        }
                    }
                }
                picker = null
            },
            onDismiss = { picker = null },
        )
    }
}

@Composable
private fun SensorEditor(
    index: Int,
    lastIndex: Int,
    item: SensorItem,
    entity: EntityState?,
    onChange: (SensorItem) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(
            "${index + 1}. ${item.shownName(entity)}",
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            buildString {
                append(item.entityId)
                entity?.let { append(" · ").append(it.widgetDisplayValue()) }
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall,
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(
                onClick = onMoveUp,
                enabled = index > 0,
                modifier = Modifier.semantics { contentDescription = "Переместить выше" },
            ) { Text("↑") }
            TextButton(
                onClick = onMoveDown,
                enabled = index < lastIndex,
                modifier = Modifier.semantics { contentDescription = "Переместить ниже" },
            ) { Text("↓") }
            TextButton(onClick = onEdit) { Text("Изменить") }
            TextButton(onClick = onRemove) { Text("Удалить") }
        }

        OutlinedTextField(
            value = item.displayName.orEmpty(),
            onValueChange = { onChange(item.copy(displayName = it.take(MAX_NAME_LENGTH))) },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(entity?.title ?: item.entityId) },
            singleLine = true,
            label = { Text("Отображаемое название") },
        )
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Знаков после запятой", modifier = Modifier.weight(1f))
            TextButton(
                onClick = { onChange(item.copy(decimalPlaces = (item.decimalPlaces - 1).coerceAtLeast(0))) },
                enabled = item.decimalPlaces > 0,
            ) { Text("−") }
            Text(item.decimalPlaces.toString())
            TextButton(
                onClick = {
                    onChange(
                        item.copy(
                            decimalPlaces = (item.decimalPlaces + 1).coerceAtMost(SensorWidgetConfigStore.MAX_DECIMAL_PLACES),
                        ),
                    )
                },
                enabled = item.decimalPlaces < SensorWidgetConfigStore.MAX_DECIMAL_PLACES,
            ) { Text("+") }
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Показывать единицу измерения", modifier = Modifier.weight(1f))
            Switch(checked = item.showUnit, onCheckedChange = { onChange(item.copy(showUnit = it)) })
        }
        ColorRow(
            title = "Цвет подписи",
            selected = item.labelTextColor,
            onSelected = { onChange(item.copy(labelTextColor = it)) },
        )
        ColorRow(
            title = "Цвет показания",
            selected = item.valueTextColor,
            onSelected = { onChange(item.copy(valueTextColor = it)) },
        )
    }
}

@Composable
private fun SizeSlider(
    title: String,
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, modifier = Modifier.weight(1f))
        Text("$value sp")
    }
    Slider(
        value = value.toFloat(),
        onValueChange = { onChange(it.roundToInt()) },
        valueRange = range.first.toFloat()..range.last.toFloat(),
        steps = range.last - range.first - 1,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SensorPickerDialog(
    state: PickerState,
    entities: List<EntityState>,
    onStateChange: (PickerState?) -> Unit,
    onPick: (EntityState) -> Unit,
    onDismiss: () -> Unit,
) {
    var search by remember { mutableStateOf("") }
    val categories = remember(entities) { buildMeasurementCategories(entities) }
    val category = state.categoryKey?.let { key -> categories.firstOrNull { it.key == key } }
    val query = search.trim().lowercase(Locale.ROOT)
    val filtered = category?.entities.orEmpty().filter { entity ->
        query.isBlank() ||
            entity.title.lowercase(Locale.ROOT).contains(query) ||
            entity.entityId.lowercase(Locale.ROOT).contains(query)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(category?.let { "Выберите датчик · ${it.title}" } ?: "Выберите измеряемую величину")
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (category == null) {
                    Text(
                        "Величины сгруппированы по классу Home Assistant и единице измерения.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                        items(categories, key = { it.key }) { group ->
                            TextButton(
                                onClick = {
                                    search = ""
                                    onStateChange(state.copy(categoryKey = group.key))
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
                            onStateChange(state.copy(categoryKey = null))
                        },
                    ) { Text("← Все величины") }
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Поиск датчика") },
                    )
                    if (filtered.isEmpty()) {
                        Text(
                            if (category.entities.isEmpty()) {
                                "Для этой величины больше нет доступных датчиков."
                            } else {
                                "Подходящие датчики не найдены. Измените запрос поиска."
                            },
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

/** Палитра фона: тёмные варианты для светлого текста, и белый для светлой темы. */
private val BACKGROUND_COLOR_OPTIONS = listOf(
    ColorOption("Чёрный", 0xFF000000.toInt()),
    ColorOption("Тёмно-серый", 0xFF1E1E1E.toInt()),
    ColorOption("Тёмно-синий", 0xFF0B1F33.toInt()),
    ColorOption("Тёмно-зелёный", 0xFF12301F.toInt()),
    ColorOption("Бордовый", 0xFF3A1116.toInt()),
    ColorOption("Белый", 0xFFFFFFFF.toInt()),
)

@Composable
private fun ColorRow(
    title: String,
    selected: Int,
    options: List<ColorOption> = COLOR_OPTIONS,
    onSelected: (Int) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text(title, style = MaterialTheme.typography.bodySmall)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEach { option ->
                val isSelected = selected == option.color
                Box(
                    modifier = Modifier
                        .size(28.dp)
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
