package ru.kalinnikov.homeassistantclient.widget.sensor

import ru.kalinnikov.homeassistantclient.R
import androidx.compose.ui.platform.LocalContext
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import ru.kalinnikov.homeassistantclient.ui.i18n.LocalizedActivity
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.IntOffset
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
class SensorWidgetConfigActivity : LocalizedActivity() {

    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    // Запрос разрешения на уведомления. Окно закрывается после ответа, в любом случае.
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        finish()
    }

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
        if (needsNotificationPermission(config)) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            finish()
        }
    }

    private fun needsNotificationPermission(config: SensorWidgetConfig): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            config.sensors.any { it.alerts.hasAny } &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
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
    val context = LocalContext.current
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
            loadError = error.message ?: context.getString(R.string.sensor_load_failed)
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
    val moveSensor: (Int, Int) -> Unit = { from, to ->
        if (from in sensors.indices && to in sensors.indices && from != to) {
            sensors = sensors.toMutableList().apply {
                val item = removeAt(from)
                add(to, item)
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
        null -> context.getString(R.string.sensor_widget_label)
        NEW_SENSOR -> context.getString(R.string.sensor_new_title)
        else -> context.getString(R.string.sensor_numbered_title, current + 1)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    if (current != null) {
                        TextButton(onClick = { editing = null }) { Text(context.getString(R.string.action_back)) }
                    }
                },
            )
        },
        bottomBar = {
            if (current == null) {
                BottomActions(
                    canSave = sensors.isNotEmpty() && !loading,
                    saveText = context.getString(R.string.sensor_save_widget),
                    cancelText = context.getString(R.string.action_cancel),
                    onCancel = onCancel,
                    onSave = { onSave(buildConfig()) },
                )
            } else {
                BottomActions(
                    canSave = draft.entityId.isNotBlank() && draft.alerts.isValid,
                    saveText = context.getString(R.string.sensor_save_sensor),
                    cancelText = context.getString(R.string.sensor_cancel_edit),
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
                onMove = moveSensor,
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
                    // Пороги старого датчика тоже: у нового они могут быть недоступны.
                    val alerts = if (entity.supportsThresholds()) {
                        draft.alerts
                    } else {
                        SensorAlerts(onAnyChange = draft.alerts.onAnyChange)
                    }
                    draft.copy(entityId = entity.entityId, displayName = null, alerts = alerts)
                }
                pickerOpen = false
            },
            onDismiss = { pickerOpen = false },
        )
    }

    if (confirmDelete && current != null && current >= 0) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(context.getString(R.string.sensor_delete_title)) },
            text = { Text(context.getString(R.string.sensor_delete_message, draft.shownName(entities.firstOrNull { it.entityId == draft.entityId }))) },
            confirmButton = {
                TextButton(
                    onClick = {
                        sensors = sensors.filterIndexed { i, _ -> i != current }
                        editing = null
                        confirmDelete = false
                    },
                ) { Text(context.getString(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(context.getString(R.string.action_cancel)) }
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
    onMove: (Int, Int) -> Unit,
    onEdit: (Int) -> Unit,
    onBackgroundChange: (Int) -> Unit,
    onValueSizeChange: (Int) -> Unit,
    onLabelSizeChange: (Int) -> Unit,
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            context.getString(R.string.sensor_list_intro, MAX_SENSORS),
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
                Text(context.getString(R.string.sensor_loading))
            }
            errorText != null -> Column(modifier = Modifier.padding(top = 12.dp)) {
                Text(errorText, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = onRetry) { Text(context.getString(R.string.action_retry)) }
            }
            entities.isEmpty() -> Text(
                context.getString(R.string.sensor_none_found),
                modifier = Modifier.padding(top = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionTitle(context.getString(R.string.section_preview))
        WidgetPreviewBox(backgroundColor) {
            if (sensors.isEmpty()) {
                Text(context.getString(R.string.sensor_preview_empty), color = Color(0xFFAFBBC7), fontSize = 12.sp)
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

        SectionTitle(context.getString(R.string.sensor_count_header, sensors.size, MAX_SENSORS))
        if (sensors.isEmpty()) {
            Text(
                context.getString(R.string.sensor_none_added),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        ReorderableSensorCards(
            sensors = sensors,
            entities = entities,
            onMove = onMove,
            onEdit = onEdit,
        )
        Button(
            onClick = onAdd,
            enabled = sensors.size < MAX_SENSORS && !loading && errorText == null && entities.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
        ) {
            Text(context.getString(R.string.sensor_add))
        }
        if (sensors.size >= MAX_SENSORS) {
            Text(
                context.getString(R.string.sensor_limit_reached),
                modifier = Modifier.padding(top = 6.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        SectionTitle(context.getString(R.string.section_background_size))
        ColorRow(
            title = context.getString(R.string.sensor_background_color),
            selected = backgroundColor,
            options = BACKGROUND_COLOR_OPTIONS,
            onSelected = onBackgroundChange,
        )
        SizeSlider(
            title = context.getString(R.string.sensor_value_size),
            description = context.getString(R.string.sensor_value_size_hint),
            value = valueTextSizeSp,
            range = SensorWidgetConfigStore.MIN_VALUE_TEXT_SIZE_SP..SensorWidgetConfigStore.MAX_VALUE_TEXT_SIZE_SP,
            onChange = onValueSizeChange,
        )
        SizeSlider(
            title = context.getString(R.string.sensor_label_size),
            description = context.getString(R.string.sensor_label_size_hint),
            value = labelTextSizeSp,
            range = SensorWidgetConfigStore.MIN_LABEL_TEXT_SIZE_SP..SensorWidgetConfigStore.MAX_LABEL_TEXT_SIZE_SP,
            onChange = onLabelSizeChange,
        )
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ReorderableSensorCards(
    sensors: List<SensorItem>,
    entities: List<EntityState>,
    onMove: (Int, Int) -> Unit,
    onEdit: (Int) -> Unit,
) {
    val context = LocalContext.current
    val count = sensors.size
    val currentCount by rememberUpdatedState(count)
    val currentOnMove by rememberUpdatedState(onMove)
    // Высота каждого слота (с отступами), измеряется после раскладки.
    val heights = remember { mutableStateMapOf<Int, Int>() }
    // Во время жеста порядок не меняется: карточка только смещается, остальные отъезжают.
    var dragIndex by remember { mutableIntStateOf(-1) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val dropTarget = if (dragIndex >= 0) dropIndex(dragIndex, dragOffset, heights, count) else -1
    val draggedHeight = if (dragIndex >= 0) heights[dragIndex] ?: 0 else 0

    Column(modifier = Modifier.fillMaxWidth()) {
        sensors.forEachIndexed { index, item ->
            val isDragged = index == dragIndex
            val shift = when {
                dragIndex < 0 || isDragged -> 0
                dropTarget > dragIndex && index in (dragIndex + 1)..dropTarget -> -draggedHeight
                dropTarget < dragIndex && index in dropTarget until dragIndex -> draggedHeight
                else -> 0
            }
            val actions = buildList {
                if (index > 0) {
                    add(CustomAccessibilityAction(context.getString(R.string.sensor_move_up)) { onMove(index, index - 1); true })
                }
                if (index < count - 1) {
                    add(CustomAccessibilityAction(context.getString(R.string.sensor_move_down)) { onMove(index, index + 1); true })
                }
            }
            val dragModifier = Modifier.pointerInput(index) {
                detectDragGestures(
                    onDragStart = { dragIndex = index; dragOffset = 0f },
                    onDragEnd = {
                        val to = dropIndex(index, dragOffset, heights, currentCount)
                        if (to != index) currentOnMove(index, to)
                        dragIndex = -1
                        dragOffset = 0f
                    },
                    onDragCancel = { dragIndex = -1; dragOffset = 0f },
                    onDrag = { change, amount ->
                        change.consume()
                        dragOffset += amount.y
                    },
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .zIndex(if (isDragged) 1f else 0f)
                    .offset { IntOffset(0, if (isDragged) dragOffset.roundToInt() else shift) }
                    .onSizeChanged { heights[index] = it.height }
                    .padding(vertical = 4.dp)
                    .semantics { customActions = actions },
            ) {
                SensorCard(
                    index = index,
                    item = item,
                    entity = entities.firstOrNull { it.entityId == item.entityId },
                    dragModifier = dragModifier,
                    onEdit = { onEdit(index) },
                )
            }
        }
    }
}

/** Куда попадёт карточка из позиции [from], если её отпустить со смещением [offset] (px). */
private fun dropIndex(from: Int, offset: Float, heights: Map<Int, Int>, count: Int): Int {
    var fromTop = 0f
    for (i in 0 until from) fromTop += heights[i] ?: 0
    val dragCenter = fromTop + offset + (heights[from] ?: 0) / 2f
    var target = 0
    var slotTop = 0f
    for (i in 0 until count) {
        val h = (heights[i] ?: 0).toFloat()
        if (i != from && slotTop + h / 2f < dragCenter) target++
        slotTop += h
    }
    return target.coerceIn(0, (count - 1).coerceAtLeast(0))
}

@Composable
private fun SensorCard(
    index: Int,
    item: SensorItem,
    entity: EntityState?,
    dragModifier: Modifier,
    onEdit: () -> Unit,
) {
    val context = LocalContext.current
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DragHandle(index = index, modifier = dragModifier)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onEdit)
                    .padding(horizontal = 4.dp),
            ) {
                Text(
                    context.getString(R.string.sensor_numbered_title, index + 1),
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
            }
            Spacer(Modifier.width(8.dp))
            Button(onClick = onEdit) { Text(context.getString(R.string.sensor_configure)) }
        }
    }
}

@Composable
private fun DragHandle(index: Int, modifier: Modifier) {
    val context = LocalContext.current
    Box(
        modifier = modifier
            .width(40.dp)
            .heightIn(min = 56.dp)
            .semantics { contentDescription = context.getString(R.string.sensor_drag_description, index + 1) },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            repeat(3) {
                Box(
                    Modifier
                        .size(width = 20.dp, height = 2.dp)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant, RoundedCornerShape(1.dp)),
                )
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
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        SectionTitle(context.getString(R.string.sensor_preview_section))
        WidgetPreviewBox(backgroundColor) {
            PreviewRow(item = draft, entity = entity, labelSp = labelTextSizeSp, valueSp = valueTextSizeSp)
        }

        SectionTitle(context.getString(R.string.sensor_pick_section))
        if (draft.entityId.isBlank()) {
            Text(
                context.getString(R.string.sensor_not_picked),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onChooseSensor, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text(context.getString(R.string.sensor_pick))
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
                Text(context.getString(R.string.sensor_pick_other))
            }
        }

        SectionTitle(context.getString(R.string.sensor_name_section))
        NameField(
            value = draft.displayName.orEmpty(),
            fallbackName = entity?.title ?: draft.entityId,
            onValueChange = { onDraftChange(draft.copy(displayName = it.take(MAX_NAME_LENGTH))) },
        )

        SectionTitle(context.getString(R.string.sensor_decimals_section))
        Text(
            context.getString(R.string.sensor_decimals_hint),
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

        SectionTitle(context.getString(R.string.sensor_unit_section))
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(context.getString(R.string.sensor_show_unit), style = MaterialTheme.typography.bodyMedium)
                Text(
                    context.getString(R.string.sensor_show_unit_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = draft.showUnit,
                onCheckedChange = { onDraftChange(draft.copy(showUnit = it)) },
            )
        }

        SectionTitle(context.getString(R.string.sensor_colors_section))
        ColorRow(
            title = context.getString(R.string.sensor_label_color),
            selected = draft.labelTextColor,
            options = COLOR_OPTIONS,
            onSelected = { onDraftChange(draft.copy(labelTextColor = it)) },
        )
        ColorRow(
            title = context.getString(R.string.sensor_value_color),
            selected = draft.valueTextColor,
            options = COLOR_OPTIONS,
            onSelected = { onDraftChange(draft.copy(valueTextColor = it)) },
        )

        SectionTitle(context.getString(R.string.sensor_alerts_section))
        AlertsSection(
            alerts = draft.alerts,
            supportsThresholds = entity?.supportsThresholds() == true,
            unit = entity?.unit,
            onChange = { onDraftChange(draft.copy(alerts = it)) },
        )

        if (onDelete != null) {
            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))
            TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) {
                Text(context.getString(R.string.sensor_remove), color = MaterialTheme.colorScheme.error)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/**
 * Уведомления датчика. «При любом изменении» и пороги взаимоисключающие: выбор одного снимает другое.
 * Пороги скрыты для датчиков без числового значения (binary_sensor и текстовые).
 */
@Composable
private fun AlertsSection(
    alerts: SensorAlerts,
    supportsThresholds: Boolean,
    unit: String?,
    onChange: (SensorAlerts) -> Unit,
) {
    val context = LocalContext.current
    val notificationsOff = alerts.hasAny && !SensorAlertNotifier.canNotify(context)
    Text(
        context.getString(R.string.sensor_alerts_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (!supportsThresholds) {
        Text(
            context.getString(R.string.sensor_alert_threshold_unavailable),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    AlertCheckRow(
        text = context.getString(R.string.sensor_alert_any_change),
        checked = alerts.onAnyChange,
        onCheckedChange = { checked ->
            onChange(
                if (checked) {
                    SensorAlerts(onAnyChange = true)
                } else {
                    alerts.copy(onAnyChange = false)
                },
            )
        },
    )
    if (supportsThresholds) {
        AlertCheckRow(
            text = context.getString(R.string.sensor_alert_below),
            checked = alerts.below.enabled,
            onCheckedChange = { checked ->
                onChange(alerts.copy(onAnyChange = false, below = alerts.below.copy(enabled = checked)))
            },
        )
        if (alerts.below.enabled) {
            ThresholdField(limit = alerts.below.limit, unit = unit) { limit ->
                onChange(alerts.copy(onAnyChange = false, below = alerts.below.copy(limit = limit)))
            }
        }
        AlertCheckRow(
            text = context.getString(R.string.sensor_alert_above),
            checked = alerts.above.enabled,
            onCheckedChange = { checked ->
                onChange(alerts.copy(onAnyChange = false, above = alerts.above.copy(enabled = checked)))
            },
        )
        if (alerts.above.enabled) {
            ThresholdField(limit = alerts.above.limit, unit = unit) { limit ->
                onChange(alerts.copy(onAnyChange = false, above = alerts.above.copy(limit = limit)))
            }
        }
    }
    if (alerts.hasAny && !alerts.isValid) {
        Text(
            context.getString(R.string.sensor_alert_threshold_error),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    if (notificationsOff) {
        Text(
            context.getString(R.string.sensor_alerts_denied),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun AlertCheckRow(text: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

/** Поле порога. Текст хранится отдельно, чтобы «21,5» и «21.» не сбрасывались при наборе. */
@Composable
private fun ThresholdField(limit: Double?, unit: String?, onLimitChange: (Double?) -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(limit?.toPlainText().orEmpty()) }
    val suffixText = unit?.takeIf { it.isNotBlank() }
    OutlinedTextField(
        value = text,
        onValueChange = { input ->
            text = input
            onLimitChange(parseThreshold(input))
        },
        modifier = Modifier.fillMaxWidth().padding(start = 40.dp, top = 4.dp),
        singleLine = true,
        isError = parseThreshold(text) == null,
        label = { Text(context.getString(R.string.sensor_alert_threshold)) },
        suffix = if (suffixText == null) null else ({ Text(suffixText) }),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NameField(value: String, fallbackName: String, onValueChange: (String) -> Unit) {
    val context = LocalContext.current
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
        label = { Text(context.getString(R.string.sensor_name_label)) },
        supportingText = { Text(context.getString(R.string.sensor_name_hint, fallbackName)) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
    )
}

/** Макет того, как строка выглядит в виджете: фон, название и значение. */
@Composable
private fun WidgetPreviewBox(backgroundColor: Int, content: @Composable ColumnScope.() -> Unit) {
    val context = LocalContext.current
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
    val context = LocalContext.current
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
    val context = LocalContext.current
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
    val context = LocalContext.current
    Row(
        // Окно выводится от края до края: кнопки поднимаем над системной навигационной панелью.
        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp),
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
    val context = LocalContext.current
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
    val context = LocalContext.current
    var categoryKey by remember { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf("") }
    val categories = remember(entities) { buildMeasurementCategories(entities, androidMeasurementLabels(context)) }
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
            Text(if (category == null) context.getString(R.string.sensor_picker_quantity_title) else category.title)
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (category == null) {
                    Text(
                        context.getString(R.string.sensor_picker_pick_quantity),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (categories.isEmpty()) {
                        Text(context.getString(R.string.sensor_picker_none), modifier = Modifier.padding(top = 8.dp))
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
                    ) { Text(context.getString(R.string.sensor_picker_back)) }
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(context.getString(R.string.sensor_picker_search)) },
                    )
                    if (filtered.isEmpty()) {
                        Text(
                            context.getString(R.string.sensor_picker_no_match),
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
            TextButton(onClick = onDismiss) { Text(context.getString(R.string.action_cancel)) }
        },
    )
}

private data class ColorOption(val nameRes: Int, val color: Int)

private val COLOR_OPTIONS = listOf(
    ColorOption(R.string.color_blue_grey, SensorWidgetConfigStore.DEFAULT_LABEL_TEXT_COLOR),
    ColorOption(R.string.color_light, -1),
    ColorOption(R.string.color_blue, -10177034),
    ColorOption(R.string.color_turquoise, -8336444),
    ColorOption(R.string.color_green, -5908825),
    ColorOption(R.string.color_yellow, -10929),
    ColorOption(R.string.color_coral, -21615),
    ColorOption(R.string.color_purple, -3238952),
    ColorOption(R.string.color_grey, -5194043),
)

/** Палитра фона: тёмные варианты для светлого текста и белый для светлой темы. */
private val BACKGROUND_COLOR_OPTIONS = listOf(
    ColorOption(R.string.color_black, 0xFF000000.toInt()),
    ColorOption(R.string.color_dark_grey, 0xFF1E1E1E.toInt()),
    ColorOption(R.string.color_dark_blue, 0xFF0B1F33.toInt()),
    ColorOption(R.string.color_dark_green, 0xFF12301F.toInt()),
    ColorOption(R.string.color_burgundy, 0xFF3A1116.toInt()),
    ColorOption(R.string.color_white, 0xFFFFFFFF.toInt()),
)

/** Ряд цветов: название выбранного показано текстом, а образцы подписаны для доступности. */
@Composable
private fun ColorRow(
    title: String,
    selected: Int,
    options: List<ColorOption>,
    onSelected: (Int) -> Unit,
) {
    val context = LocalContext.current
    val selectedName = options.firstOrNull { it.color == selected }?.let { context.getString(it.nameRes) }
        ?: context.getString(R.string.color_custom)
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
                                context.getString(R.string.color_selected, title, context.getString(option.nameRes))
                            } else {
                                context.getString(R.string.color_option_description, title, context.getString(option.nameRes))
                            }
                        },
                )
            }
        }
    }
}

private const val MAX_SENSORS = SensorWidgetConfigStore.MAX_SENSORS
private const val MAX_NAME_LENGTH = 40
