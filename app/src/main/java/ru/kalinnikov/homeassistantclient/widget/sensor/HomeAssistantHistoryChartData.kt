package ru.kalinnikov.homeassistantclient.widget.sensor

import ru.kalinnikov.homeassistantclient.data.history.WeatherChartPeriod
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HomeAssistantHistoryState
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

internal data class HomeAssistantChartPoint(
    val timestamp: Long,
    val value: Double,
)

internal data class HomeAssistantChartStatistics(
    val minimum: HomeAssistantChartPoint,
    val maximum: HomeAssistantChartPoint,
    val average: Double,
)

internal data class HomeAssistantChartData(
    val points: List<HomeAssistantChartPoint>,
    val categories: List<String> = emptyList(),
    val statistics: HomeAssistantChartStatistics? = null,
) {
    val isNumeric: Boolean get() = categories.isEmpty()
}

internal fun buildHomeAssistantChartData(
    history: List<HomeAssistantHistoryState>,
    period: WeatherChartPeriod,
    nowMillis: Long,
): HomeAssistantChartData {
    val fromMillis = nowMillis - period.durationMillis
    val inRange = history.mapNotNull { state ->
        val timestamp = state.timestampMillis() ?: return@mapNotNull null
        if (timestamp !in fromMillis..nowMillis) return@mapNotNull null
        state to timestamp
    }.sortedBy { it.second }

    val numericPoints = inRange.mapNotNull { (state, timestamp) ->
        state.state.toDoubleOrNull()
            ?.takeIf(Double::isFinite)
            ?.let { HomeAssistantChartPoint(timestamp, it) }
    }
    if (numericPoints.isNotEmpty()) {
        val statistics = HomeAssistantChartStatistics(
            minimum = numericPoints.minBy(HomeAssistantChartPoint::value),
            maximum = numericPoints.maxBy(HomeAssistantChartPoint::value),
            average = numericPoints.map(HomeAssistantChartPoint::value).average(),
        )
        return HomeAssistantChartData(
            points = numericPoints.downsample(),
            statistics = statistics,
        )
    }
    if (inRange.isEmpty()) return HomeAssistantChartData(emptyList())

    val states = inRange.map { it.first.state }
    val distinctStates = states.distinct()
    val categories = distinctStates.take(MAX_CATEGORIES).toMutableList()
    if (distinctStates.size > MAX_CATEGORIES) categories += OTHER_STATE
    val categoryIndex = categories.withIndex().associate { it.value to it.index.toDouble() }
    val categoryPoints = inRange.map { (state, timestamp) ->
        val category = categoryIndex[state.state] ?: categoryIndex.getValue(OTHER_STATE)
        HomeAssistantChartPoint(timestamp, category)
    }
    return HomeAssistantChartData(categoryPoints.downsample(), categories)
}

private fun HomeAssistantHistoryState.timestampMillis(): Long? {
    val value = lastChanged ?: lastUpdated ?: return null
    return try {
        Instant.parse(value).toEpochMilli()
    } catch (_: DateTimeParseException) {
        runCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }.getOrNull()
    }
}

private fun List<HomeAssistantChartPoint>.downsample(): List<HomeAssistantChartPoint> {
    if (size <= MAX_CHART_POINTS) return this
    val lastIndex = lastIndex
    return (0 until MAX_CHART_POINTS).map { index ->
        this[(index.toLong() * lastIndex / (MAX_CHART_POINTS - 1)).toInt()]
    }.distinctBy(HomeAssistantChartPoint::timestamp)
}

private const val MAX_CHART_POINTS = 800
private const val MAX_CATEGORIES = 7
/** Служебное имя категории «прочие состояния»: UI подставляет переведённую подпись. */
internal const val OTHER_STATE = "\u0000other"
