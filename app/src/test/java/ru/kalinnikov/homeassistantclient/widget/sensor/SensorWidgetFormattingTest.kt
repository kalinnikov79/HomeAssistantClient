package ru.kalinnikov.homeassistantclient.widget.sensor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.EntityState

class SensorWidgetFormattingTest {

    @Test
    fun `accepts numeric text and binary sensor entities`() {
        assertTrue(EntityState("sensor.temperature", "21.7", null).isSensorEntity())
        assertTrue(EntityState("sensor.status", "heating", null).isSensorEntity())
        assertTrue(EntityState("binary_sensor.window", "on", null).isSensorEntity())
        assertFalse(EntityState("switch.heater", "on", null).isSensorEntity())
    }

    @Test
    fun `formats numeric readings to configured precision and optionally includes unit`() {
        val sensor = EntityState(
            entityId = "sensor.temperature",
            state = "21.785",
            friendlyName = "Room temperature",
            unit = "°C",
        )
        val item = SensorItem(entityId = sensor.entityId, displayName = "Room", decimalPlaces = 2)

        assertEquals("+21.79 °C", item.formatValue(sensor))
        assertEquals("Room", item.shownName(sensor))
        assertEquals("+21.79", item.copy(showUnit = false).formatValue(sensor))
    }

    @Test
    fun `adds plus sign only to positive temperature readings`() {
        val item = SensorItem(entityId = "sensor.temperature", decimalPlaces = 1)
        val temperature = EntityState("sensor.temperature", "3.25", null, deviceClass = "temperature")
        val negativeTemperature = temperature.copy(state = "-2.25")
        val ordinaryNumber = EntityState("sensor.power", "3.25", null, unit = "W")

        assertEquals("+3.3", item.formatValue(temperature))
        assertEquals("-2.3", item.formatValue(negativeTemperature))
        assertEquals("3.3 W", SensorItem("sensor.power", decimalPlaces = 1).formatValue(ordinaryNumber))
    }

    @Test
    fun `groups entities by measured quantity and unit`() {
        val entities = listOf(
            EntityState("sensor.living_room_temperature", "21.5", null, "°C", "temperature"),
            EntityState("sensor.outdoor_temperature", "8.0", null, "°C", "temperature"),
            EntityState("sensor.humidity", "45", null, "%", "humidity"),
        )

        val categories = buildMeasurementCategories(entities)

        assertEquals(2, categories.size)
        assertEquals(2, categories.first { it.title == "Температура · °C" }.entities.size)
        assertEquals(1, categories.first { it.title == "Влажность · %" }.entities.size)
    }

    @Test
    fun `leaves nonnumeric states unchanged and falls back to entity id for the name`() {
        val sensor = EntityState("sensor.mode", "eco", null)
        val item = SensorItem(sensor.entityId, decimalPlaces = 4)

        assertEquals("eco", item.formatValue(sensor))
        assertEquals("sensor.mode", item.shownName(null))
    }
}
