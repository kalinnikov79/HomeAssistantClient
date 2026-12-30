package ru.kalinnikov.homeassistantclient.widget.sensor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.kalinnikov.homeassistantclient.data.history.WeatherChartPeriod
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HomeAssistantHistoryState
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.util.Locale

class HomeAssistantHistoryChartDataTest {
    @Test
    fun `numeric series are filtered by period and sorted by time`() {
        val now = Instant.parse("2026-12-26T12:00:00Z").toEpochMilli()
        val history = listOf(
            state("2026-12-26T11:00:00Z", "21.5"),
            state("2026-12-24T11:00:00Z", "19.0"),
            state("2026-12-26T10:00:00Z", "20.0"),
        )

        val data = buildHomeAssistantChartData(history, WeatherChartPeriod.DAY, now)

        assertTrue(data.isNumeric)
        assertEquals(listOf(20.0, 21.5), data.points.map { it.value })
        assertEquals(20.0, data.statistics?.minimum?.value)
        assertEquals(21.5, data.statistics?.maximum?.value)
        assertEquals(20.75, data.statistics?.average ?: Double.NaN, 0.0001)
        assertEquals(
            Instant.parse("2026-12-26T10:00:00Z").toEpochMilli(),
            data.statistics?.minimum?.timestamp ?: -1L,
        )
    }

    @Test
    fun `chart formatting adds plus only for positive temperatures`() {
        val decimalSeparator = DecimalFormatSymbols.getInstance(Locale.getDefault()).decimalSeparator
        assertEquals("+3${decimalSeparator}3", formatChartStatistic(3.25, decimalPlaces = 1, isTemperature = true))
        assertEquals("-2${decimalSeparator}3", formatChartStatistic(-2.25, decimalPlaces = 1, isTemperature = true))
        assertEquals("3${decimalSeparator}3", formatChartStatistic(3.25, decimalPlaces = 1, isTemperature = false))
        assertEquals("0${decimalSeparator}0", formatChartStatistic(0.0, decimalPlaces = 1, isTemperature = true))
    }

    @Test
    fun `textual series become labeled state levels`() {
        val now = Instant.parse("2026-12-26T12:00:00Z").toEpochMilli()
        val data = buildHomeAssistantChartData(
            listOf(
                state("2026-12-26T10:00:00Z", "off"),
                state("2026-12-26T11:00:00Z", "on"),
                state("2026-12-26T11:30:00Z", "off"),
            ),
            WeatherChartPeriod.DAY,
            now,
        )

        assertEquals(listOf("off", "on"), data.categories)
        assertEquals(listOf(0.0, 1.0, 0.0), data.points.map { it.value })
    }

    private fun state(timestamp: String, value: String) = HomeAssistantHistoryState(
        entityId = "sensor.example",
        state = value,
        lastChanged = timestamp,
    )
}
