package ru.kalinnikov.homeassistantclient.data.history

import ru.kalinnikov.homeassistantclient.R
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/** Time windows used by the Home Assistant history screen. */
enum class WeatherChartPeriod(val titleRes: Int, val durationMillis: Long) {
    DAY(R.string.chart_period_day, 24L * 60 * 60 * 1000),
    WEEK(R.string.chart_period_week, 7L * 24 * 60 * 60 * 1000),
    MONTH(R.string.chart_period_month, 30L * 24 * 60 * 60 * 1000),
    YEAR(R.string.chart_period_year, 365L * 24 * 60 * 60 * 1000),
}

data class WeatherChartPoint(val timestamp: Long, val value: Double)

/** Smooth contiguous history segments, leaving large data gaps visible as breaks. */
internal fun buildWeatherTrendSegments(
    points: List<WeatherChartPoint>,
    period: WeatherChartPeriod,
): List<List<WeatherChartPoint>> {
    if (points.size < 3) return emptyList()
    val maxGapMillis = when (period) {
        WeatherChartPeriod.DAY -> 3L * 60 * 60 * 1000
        WeatherChartPeriod.WEEK -> 18L * 60 * 60 * 1000
        WeatherChartPeriod.MONTH -> 3L * 24 * 60 * 60 * 1000
        WeatherChartPeriod.YEAR -> 14L * 24 * 60 * 60 * 1000
    }
    val runs = mutableListOf<MutableList<WeatherChartPoint>>()
    points.sortedBy { it.timestamp }.forEach { point ->
        val run = runs.lastOrNull()
        if (run == null || point.timestamp - run.last().timestamp > maxGapMillis) {
            runs += mutableListOf(point)
        } else {
            run += point
        }
    }
    return runs.asSequence().filter { it.size >= 3 }.map { smoothRun(it, period) }.toList()
}

private const val MAX_TREND_POINTS = 240

private fun smoothRun(points: List<WeatherChartPoint>, period: WeatherChartPeriod): List<WeatherChartPoint> {
    val duration = (points.last().timestamp - points.first().timestamp).toDouble()
    val bandwidthMillis = max(1.0, min(period.durationMillis / 24.0, duration / 3.0))
    val outputCount = min(points.size, MAX_TREND_POINTS)
    val indices = if (outputCount == points.size) points.indices.toList() else {
        (0 until outputCount).map { index ->
            (index.toDouble() * points.lastIndex / (outputCount - 1)).toInt()
        }.distinct()
    }
    return indices.map { index ->
        val timestamp = points[index].timestamp
        WeatherChartPoint(timestamp, localLinearEstimate(points, timestamp, bandwidthMillis))
    }
}

private fun localLinearEstimate(points: List<WeatherChartPoint>, timestamp: Long, bandwidthMillis: Double): Double {
    var sumWeight = 0.0
    var sumX = 0.0
    var sumY = 0.0
    var sumXX = 0.0
    var sumXY = 0.0
    points.forEach { point ->
        val x = (point.timestamp - timestamp) / bandwidthMillis
        if (kotlin.math.abs(x) <= 3.0) {
            val weight = exp(-0.5 * x * x)
            sumWeight += weight
            sumX += weight * x
            sumY += weight * point.value
            sumXX += weight * x * x
            sumXY += weight * x * point.value
        }
    }
    val determinant = sumWeight * sumXX - sumX * sumX
    return if (kotlin.math.abs(determinant) < 1e-12) {
        if (sumWeight > 0.0) sumY / sumWeight
        else points.minBy { kotlin.math.abs(it.timestamp - timestamp) }.value
    } else {
        (sumY * sumXX - sumX * sumXY) / determinant
    }
}
