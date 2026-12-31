package ru.kalinnikov.homeassistantclient.widget.sensor

import android.content.Context
import ru.kalinnikov.homeassistantclient.ui.i18n.userText
import android.os.Bundle
import android.view.WindowManager
import ru.kalinnikov.homeassistantclient.ui.i18n.LocalizedActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import ru.kalinnikov.homeassistantclient.R
import ru.kalinnikov.homeassistantclient.data.history.WeatherChartPeriod
import ru.kalinnikov.homeassistantclient.data.history.WeatherChartPoint
import ru.kalinnikov.homeassistantclient.data.history.buildWeatherTrendSegments
import ru.kalinnikov.homeassistantclient.data.settings.ConnectionAccess
import ru.kalinnikov.homeassistantclient.data.settings.ConnectionSettingsRepository
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HomeAssistantApiClient
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HomeAssistantHistoryState
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HttpUrlConnectionTransport
import ru.kalinnikov.homeassistantclient.ui.theme.HomeAssistantClientTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Окно истории одного датчика. Открывается нажатием на строку виджета.
 * Данные берутся из Home Assistant по текущему подключению (см. [ConnectionAccess]).
 */
class SensorHistoryActivity : LocalizedActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_HomeAssistantClient_WidgetDialog)
        super.onCreate(savedInstanceState)
        setFinishOnTouchOutside(true)

        val entityId = intent.getStringExtra(EXTRA_ENTITY_ID).orEmpty()
        if (entityId.isEmpty()) {
            finish()
            return
        }
        val title = intent.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() } ?: entityId
        val decimalPlaces = intent.getIntExtra(EXTRA_DECIMAL_PLACES, 1).coerceIn(0, 6)
        val isTemperature = intent.getBooleanExtra(EXTRA_IS_TEMPERATURE, false)

        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.attributes = window.attributes.apply { dimAmount = 0.55f }
        window.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).toInt(),
            (resources.displayMetrics.heightPixels * 0.76f).toInt(),
        )

        setContent {
            HomeAssistantClientTheme {
                SensorHistoryDialog(
                    title = title,
                    entityId = entityId,
                    decimalPlaces = decimalPlaces,
                    isTemperature = isTemperature,
                    onClose = { returnToLauncher() },
                )
            }
        }
    }

    companion object {
        const val EXTRA_ENTITY_ID = "sensor_history_entity_id"
        const val EXTRA_TITLE = "sensor_history_title"
        const val EXTRA_DECIMAL_PLACES = "sensor_history_decimal_places"
        const val EXTRA_IS_TEMPERATURE = "sensor_history_is_temperature"
    }
}

/** Загрузка истории: текущий период и соседние, чтобы знать, есть ли куда листать. */
@Composable
private fun SensorHistoryDialog(
    title: String,
    entityId: String,
    decimalPlaces: Int,
    isTemperature: Boolean,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val repository = remember(context) { ConnectionSettingsRepository(context) }
    val apiClient = remember { HomeAssistantApiClient(HttpUrlConnectionTransport()) }
    var selectedPeriod by remember(entityId) { mutableStateOf(WeatherChartPeriod.DAY) }
    var history by remember(entityId) { mutableStateOf<List<HomeAssistantHistoryState>>(emptyList()) }
    var endTimeMillis by remember(entityId) { mutableStateOf(System.currentTimeMillis()) }
    var latestWindowEndMillis by remember(entityId) { mutableStateOf(endTimeMillis) }
    var hasPreviousData by remember(entityId) { mutableStateOf(false) }
    var hasNextData by remember(entityId) { mutableStateOf(false) }
    var isAtLatestWindow by remember(entityId) { mutableStateOf(true) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(entityId, selectedPeriod, endTimeMillis, isAtLatestWindow) {
        isLoading = true
        errorMessage = null
        hasPreviousData = false
        hasNextData = false
        try {
            val access = withContext(Dispatchers.IO) { ConnectionAccess(repository).resolve() }
            val rangeEnd = Instant.ofEpochMilli(endTimeMillis)
            val rangeStart = rangeEnd.minusMillis(selectedPeriod.durationMillis)
            val previousStart = rangeStart.minusMillis(selectedPeriod.durationMillis)
            val nextEnd = rangeEnd.plusMillis(selectedPeriod.durationMillis)
            val (loadedHistory, loadedPreviousHistory, loadedNextHistory) = withContext(Dispatchers.IO) {
                coroutineScope {
                    val currentTask = async {
                        apiClient.loadHistory(
                            access.url,
                            access.accessToken,
                            access.tls,
                            entityId,
                            rangeStart,
                            rangeEnd,
                        )
                    }
                    val previousTask = async {
                        apiClient.loadHistoryIfAvailable(access, entityId, previousStart, rangeStart)
                    }
                    val nextTask = if (isAtLatestWindow) null else async {
                        apiClient.loadHistoryIfAvailable(access, entityId, rangeEnd, nextEnd)
                    }
                    Triple(currentTask.await(), previousTask.await(), nextTask?.await().orEmpty())
                }
            }
            history = loadedHistory
            hasPreviousData = buildHomeAssistantChartData(
                loadedPreviousHistory,
                selectedPeriod,
                rangeStart.toEpochMilli(),
            ).points.isNotEmpty()
            hasNextData = !isAtLatestWindow && buildHomeAssistantChartData(
                loadedNextHistory,
                selectedPeriod,
                nextEnd.toEpochMilli(),
            ).points.isNotEmpty()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            history = emptyList()
            errorMessage = error.userText(context, R.string.history_load_failed)
        } finally {
            isLoading = false
        }
    }

    val chartData = remember(history, selectedPeriod, endTimeMillis) {
        buildHomeAssistantChartData(history, selectedPeriod, endTimeMillis)
    }
    var chartSelection by remember(history, selectedPeriod) {
        mutableStateOf<HomeAssistantChartSelection?>(null)
    }

    BackHandler(onBack = onClose)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xFF07111B))
            .border(1.dp, Color(0xFF28445A), RoundedCornerShape(22.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = Color(0xFFEAF2FA), fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(entityId, color = Color(0xFF9AA8B5), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = onClose) { Text(context.getString(R.string.action_close)) }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            WeatherChartPeriod.entries.forEach { period ->
                FilterChip(
                    selected = selectedPeriod == period,
                    onClick = {
                        selectedPeriod = period
                        latestWindowEndMillis = System.currentTimeMillis()
                        endTimeMillis = latestWindowEndMillis
                        hasPreviousData = false
                        hasNextData = false
                        isAtLatestWindow = true
                    },
                    label = { Text(context.getString(period.titleRes), fontSize = 11.sp, maxLines = 1) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        val rangeStartMillis = endTimeMillis - selectedPeriod.durationMillis
        val rangeFormatter = remember { DateTimeFormatter.ofPattern("dd.MM.yy", appLocale(context)) }
        val zone = ZoneId.systemDefault()
        val rangeLabel = "${Instant.ofEpochMilli(rangeStartMillis).atZone(zone).format(rangeFormatter)} – " +
            Instant.ofEpochMilli(endTimeMillis).atZone(zone).format(rangeFormatter)
        val periodStatus = when {
            isLoading -> context.getString(R.string.history_loading)
            errorMessage != null -> errorMessage.orEmpty()
            chartData.points.isNotEmpty() -> when {
                chartData.isNumeric && selectedPeriod == WeatherChartPeriod.YEAR ->
                    context.getString(R.string.history_points_trend, chartData.points.size)
                chartData.isNumeric -> context.getString(R.string.history_records_period, chartData.points.size, context.getString(selectedPeriod.titleRes).lowercase(Locale.ROOT))
                else -> context.getString(R.string.history_title_period, context.getString(selectedPeriod.titleRes).lowercase(Locale.ROOT))
            }
            else -> context.getString(R.string.history_empty)
        }
        val canPageForward = !isAtLatestWindow && hasNextData && !isLoading
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    endTimeMillis -= selectedPeriod.durationMillis
                    hasPreviousData = false
                    hasNextData = false
                    isAtLatestWindow = false
                },
                enabled = hasPreviousData && !isLoading,
                modifier = Modifier.size(40.dp),
            ) {
                Text(
                    "←",
                    color = if (hasPreviousData && !isLoading) Color(0xFFEAF2FA) else Color(0xFF596774),
                    fontSize = 22.sp,
                )
            }
            Text(
                "$periodStatus ($rangeLabel)",
                modifier = Modifier.weight(1f),
                color = if (errorMessage == null) Color(0xFF9AA8B5) else Color(0xFFFF8A80),
                textAlign = TextAlign.Center,
                fontSize = 10.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(
                onClick = {
                    val nextEnd = endTimeMillis + selectedPeriod.durationMillis
                    hasPreviousData = false
                    hasNextData = false
                    if (nextEnd >= latestWindowEndMillis) {
                        endTimeMillis = latestWindowEndMillis
                        isAtLatestWindow = true
                    } else {
                        endTimeMillis = nextEnd
                        isAtLatestWindow = false
                    }
                },
                enabled = canPageForward,
                modifier = Modifier.size(40.dp),
            ) {
                Text(
                    "→",
                    color = if (canPageForward) Color(0xFFEAF2FA) else Color(0xFF596774),
                    fontSize = 22.sp,
                )
            }
        }
        Box(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (!isLoading && errorMessage == null && chartData.points.isNotEmpty()) {
                HomeAssistantHistoryGraph(
                    data = chartData,
                    decimalPlaces = decimalPlaces,
                    isTemperature = isTemperature,
                    period = selectedPeriod,
                    endTimeMillis = endTimeMillis,
                    selection = chartSelection,
                    onSelectionChange = { chartSelection = it },
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (!isLoading && errorMessage == null) {
                Text(context.getString(R.string.history_no_data_entity), color = Color(0xFF9AA8B5))
            }
        }
    }
}

@Composable
private fun HomeAssistantHistoryGraph(
    data: HomeAssistantChartData,
    decimalPlaces: Int,
    isTemperature: Boolean,
    period: WeatherChartPeriod,
    endTimeMillis: Long,
    selection: HomeAssistantChartSelection?,
    onSelectionChange: (HomeAssistantChartSelection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    // Reserve only enough room for the y-axis labels; let the plot use the remaining width.
    val leftInsetPx = with(density) { 38.dp.toPx() }
    val rightInsetPx = with(density) { 4.dp.toPx() }
    val selectionHandler by rememberUpdatedState(onSelectionChange)
    val trendSegments = remember(data, period) {
        if (period == WeatherChartPeriod.YEAR && data.isNumeric) {
            buildWeatherTrendSegments(
                data.points.map { WeatherChartPoint(it.timestamp, it.value) },
                period,
            )
        } else {
            emptyList()
        }
    }

    Box(
        modifier = modifier.pointerInput(data, period, endTimeMillis, leftInsetPx, rightInsetPx) {
            val canvasWidth = size.width.toFloat()
            val plotWidth = (canvasWidth - leftInsetPx - rightInsetPx).coerceAtLeast(1f)
            val rangeStart = endTimeMillis - period.durationMillis

            fun selectAt(touchX: Float) {
                val fraction = ((touchX - leftInsetPx) / plotWidth).coerceIn(0f, 1f)
                val targetTime = rangeStart + (period.durationMillis * fraction).toLong()
                data.points.minByOrNull { abs(it.timestamp - targetTime) }?.let { nearest ->
                    selectionHandler(HomeAssistantChartSelection(fraction, nearest))
                }
            }

            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                selectAt(down.position.x)
                down.consume()
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull() ?: break
                    if (!change.pressed) break
                    selectAt(change.position.x)
                    change.consume()
                }
            }
        },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val left = leftInsetPx
            val right = size.width - rightInsetPx
            val top = 14.dp.toPx()
            val bottom = size.height - 30.dp.toPx()
            val chartWidth = max(0f, right - left)
            val chartHeight = max(0f, bottom - top)
            if (chartWidth <= 0f || chartHeight <= 0f) return@Canvas

            val minValue: Double
            val maxValue: Double
            if (data.isNumeric) {
                val rawMin = data.points.minOf { it.value }
                val rawMax = data.points.maxOf { it.value }
                val padding = if (rawMax == rawMin) max(0.5, kotlin.math.abs(rawMax) * 0.05) else (rawMax - rawMin) * 0.12
                minValue = rawMin - padding
                maxValue = rawMax + padding
            } else {
                minValue = -0.5
                maxValue = max(0.5, data.categories.lastIndex + 0.5)
            }
            val valueRange = max(0.0001, maxValue - minValue)
            val rangeStart = endTimeMillis - period.durationMillis
            val axisPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.rgb(154, 168, 181)
                textSize = 10.sp.toPx()
                typeface = android.graphics.Typeface.MONOSPACE
                textAlign = android.graphics.Paint.Align.RIGHT
            }
            val timePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.rgb(154, 168, 181)
                textSize = 10.sp.toPx()
                typeface = android.graphics.Typeface.MONOSPACE
                textAlign = android.graphics.Paint.Align.CENTER
            }

            repeat(if (data.isNumeric) 5 else data.categories.size.coerceAtLeast(1)) { index ->
                val tickCount = if (data.isNumeric) 5 else data.categories.size.coerceAtLeast(1)
                val fraction = if (tickCount == 1) 0.5f else index.toFloat() / (tickCount - 1)
                val y = top + chartHeight * fraction
                drawLine(
                    color = Color(0xFF23394C),
                    start = Offset(left, y),
                    end = Offset(right, y),
                    strokeWidth = 1.dp.toPx(),
                )
                if (data.isNumeric) {
                    val value = maxValue - valueRange * fraction
                    drawContext.canvas.nativeCanvas.drawText(
                        formatChartStatistic(value, decimalPlaces = 2, isTemperature = isTemperature),
                        left - 6.dp.toPx(),
                        y + axisPaint.textSize * 0.35f,
                        axisPaint,
                    )
                } else {
                    val categoryIndex = data.categories.lastIndex - index
                    val category = context.chartCategoryLabel(data.categories.getOrNull(categoryIndex).orEmpty()).take(12)
                    drawContext.canvas.nativeCanvas.drawText(
                        category,
                        left - 6.dp.toPx(),
                        y + axisPaint.textSize * 0.35f,
                        axisPaint,
                    )
                }
            }

            val zone = ZoneId.systemDefault()
            val xFormatter = when (period) {
                WeatherChartPeriod.DAY -> DateTimeFormatter.ofPattern("HH:mm", appLocale(context))
                WeatherChartPeriod.WEEK, WeatherChartPeriod.MONTH -> DateTimeFormatter.ofPattern("d.MM", appLocale(context))
                WeatherChartPeriod.YEAR -> DateTimeFormatter.ofPattern("MMM", appLocale(context))
            }
            repeat(5) { index ->
                val fraction = index / 4.0
                val x = left + chartWidth * fraction.toFloat()
                timePaint.textAlign = when (index) {
                    0 -> android.graphics.Paint.Align.LEFT
                    4 -> android.graphics.Paint.Align.RIGHT
                    else -> android.graphics.Paint.Align.CENTER
                }
                val time = Instant.ofEpochMilli(rangeStart + (period.durationMillis * fraction).toLong())
                    .atZone(zone)
                    .format(xFormatter)
                drawContext.canvas.nativeCanvas.drawText(time, x, size.height - 4.dp.toPx(), timePaint)
            }

            val chartOffset: (Long, Double) -> Offset = { timestamp, value ->
                val x = left + chartWidth * ((timestamp - rangeStart).toDouble() / period.durationMillis)
                    .toFloat().coerceIn(0f, 1f)
                val normalizedValue = ((value - minValue) / valueRange).toFloat().coerceIn(0f, 1f)
                val y = bottom - chartHeight * normalizedValue
                Offset(x, y)
            }

            if (period == WeatherChartPeriod.YEAR && data.isNumeric) {
                val lines = if (trendSegments.isNotEmpty()) {
                    trendSegments.map { segment -> segment.map { chartOffset(it.timestamp, it.value) } }
                } else if (data.points.size > 1) {
                    listOf(data.points.map { chartOffset(it.timestamp, it.value) })
                } else {
                    emptyList()
                }
                lines.forEach { offsets ->
                    drawPath(
                        smoothLinePath(offsets),
                        Color(0xFF64B5F6),
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
            } else {
                val line = Path()
                data.points.forEachIndexed { index, point ->
                    val offset = chartOffset(point.timestamp, point.value)
                    if (index == 0) line.moveTo(offset.x, offset.y) else line.lineTo(offset.x, offset.y)
                }
                drawPath(line, Color(0xFF64B5F6), style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
            }

            selection?.let { selected ->
                val pointOffset = chartOffset(selected.point.timestamp, selected.point.value)
                val touchX = left + chartWidth * selected.touchXFraction
                val crosshairColor = Color(0xAAEAF2FA)
                drawLine(crosshairColor, Offset(touchX, top), Offset(touchX, bottom), 1.dp.toPx())
                drawLine(crosshairColor, Offset(left, pointOffset.y), Offset(right, pointOffset.y), 1.dp.toPx())
            }

            data.points.forEach { point ->
                val offset = chartOffset(point.timestamp, point.value)
                val radius = if (period == WeatherChartPeriod.YEAR && data.isNumeric) 1.8.dp.toPx() else 2.dp.toPx()
                drawCircle(Color(0xFFEAF2FA), radius = radius, center = offset)
            }
            selection?.let { selected ->
                val pointOffset = chartOffset(selected.point.timestamp, selected.point.value)
                drawCircle(Color(0xFFFFD54F), radius = 5.dp.toPx(), center = pointOffset)
                drawCircle(Color(0xFF07111B), radius = 2.dp.toPx(), center = pointOffset)
            }
        }

        data.statistics?.let { statistics ->
            val extremaDateTimeFormatter = remember(period) {
                DateTimeFormatter.ofPattern(
                    if (period == WeatherChartPeriod.DAY) "HH:mm" else "dd.MM",
                    appLocale(context),
                )
            }
            val minimumDateTime = Instant.ofEpochMilli(statistics.minimum.timestamp)
                .atZone(ZoneId.systemDefault())
                .format(extremaDateTimeFormatter)
            val maximumDateTime = Instant.ofEpochMilli(statistics.maximum.timestamp)
                .atZone(ZoneId.systemDefault())
                .format(extremaDateTimeFormatter)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 8.dp, bottom = 34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xAA07111B))
                    .border(1.dp, Color(0xFF49667C), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
            ) {
                Text(
                    "Min: ${formatChartStatistic(statistics.minimum.value, decimalPlaces, isTemperature)} ($minimumDateTime)",
                    color = Color(0xFFAFBBC7),
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "Max: ${formatChartStatistic(statistics.maximum.value, decimalPlaces, isTemperature)} ($maximumDateTime)",
                    color = Color(0xFFAFBBC7),
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "Avg: ${formatChartStatistic(statistics.average, decimalPlaces, isTemperature)}",
                    color = Color(0xFFEAF2FA),
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        selection?.let { selected ->
            val timestamp = Instant.ofEpochMilli(selected.point.timestamp)
                .atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", appLocale(context)))
            val value = if (data.isNumeric) {
                formatChartStatistic(selected.point.value, decimalPlaces, isTemperature)
            } else {
                context.chartCategoryLabel(data.categories.getOrNull(selected.point.value.roundToInt()).orEmpty())
            }
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xAA07111B))
                    .border(1.dp, Color(0xFF49667C), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
            ) {
                Text(timestamp, color = Color(0xFFAFBBC7), fontSize = 11.sp)
                Text(value, color = Color(0xFFEAF2FA), fontSize = 15.sp)
            }
        }
    }
}

private data class HomeAssistantChartSelection(
    val touchXFraction: Float,
    val point: HomeAssistantChartPoint,
)

internal fun formatChartStatistic(
    value: Double,
    decimalPlaces: Int,
    isTemperature: Boolean,
): String {
    val formattedValue = String.format(
        Locale.getDefault(),
        "%.${decimalPlaces.coerceIn(0, 6)}f",
        value,
    )
    return if (isTemperature && value > 0.0) "+$formattedValue" else formattedValue
}

private fun HomeAssistantApiClient.loadHistoryIfAvailable(
    access: ConnectionAccess.Resolved,
    entityId: String,
    start: Instant,
    end: Instant,
): List<HomeAssistantHistoryState> = try {
    loadHistory(access.url, access.accessToken, access.tls, entityId, start, end)
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    emptyList()
}

private fun smoothLinePath(points: List<Offset>): Path = Path().apply {
    if (points.isEmpty()) return@apply
    moveTo(points.first().x, points.first().y)
    if (points.size == 2) {
        lineTo(points.last().x, points.last().y)
        return@apply
    }
    for (index in 0 until points.lastIndex) {
        val previous = points[(index - 1).coerceAtLeast(0)]
        val start = points[index]
        val end = points[index + 1]
        val next = points[(index + 2).coerceAtMost(points.lastIndex)]
        val control1 = Offset(
            start.x + (end.x - previous.x) / 6f,
            start.y + (end.y - previous.y) / 6f,
        )
        val control2 = Offset(
            end.x - (next.x - start.x) / 6f,
            end.y - (next.y - start.y) / 6f,
        )
        cubicTo(control1.x, control1.y, control2.x, control2.y, end.x, end.y)
    }
}

/** Подпись категории графика: служебное имя «прочие состояния» переводится. */
private fun Context.chartCategoryLabel(name: String): String =
    if (name == OTHER_STATE) getString(R.string.chart_other_states) else name

/** Локаль выбранного в приложении языка (даты и подписи осей), а не системная. */
private fun appLocale(context: Context): Locale = context.resources.configuration.locales[0]
