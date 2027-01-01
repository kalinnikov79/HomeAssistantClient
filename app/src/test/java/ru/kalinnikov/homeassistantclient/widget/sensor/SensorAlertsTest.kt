package ru.kalinnikov.homeassistantclient.widget.sensor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.EntityState

class SensorAlertsTest {

    private val anyChange = SensorAlerts(onAnyChange = true)
    private val below25 = SensorAlerts(below = ThresholdAlert(enabled = true, limit = 25.0))
    private val above25 = SensorAlerts(above = ThresholdAlert(enabled = true, limit = 25.0))

    /** Прогоняет последовательность состояний и возвращает события по каждому шагу. */
    private fun run(alerts: SensorAlerts, vararg states: String): List<List<AlertKind>> {
        var memory: AlertMemory? = null
        return states.map { state ->
            val (events, next) = evaluateAlerts(alerts, memory, state)
            memory = next
            events.map { it.kind }
        }
    }

    @Test
    fun nothingIsEnabledByDefault() {
        assertFalse(SensorAlerts().hasAny)
        assertEquals(listOf(emptyList<AlertKind>(), emptyList()), run(SensorAlerts(), "1", "2"))
    }

    @Test
    fun firstValueIsRememberedSilently() {
        assertEquals(listOf(emptyList<AlertKind>()), run(anyChange, "21.5"))
        assertEquals(listOf(emptyList<AlertKind>()), run(below25, "10"))
    }

    @Test
    fun anyChangeFiresOnlyWhenValueChanges() {
        val steps = run(anyChange, "on", "on", "off", "off", "on")
        assertEquals(listOf(listOf(), listOf(), listOf(AlertKind.ANY_CHANGE), listOf(), listOf(AlertKind.ANY_CHANGE)), steps)
    }

    @Test
    fun unavailableStateDoesNotCountAsChange() {
        val steps = run(anyChange, "21", "unavailable", "21", "22")
        assertEquals(listOf(listOf(), listOf(), listOf(), listOf(AlertKind.ANY_CHANGE)), steps)
    }

    @Test
    fun belowFiresOnceWhenCrossingAndAgainAfterReturning() {
        // 30 → 20 (пересечение) → 18 (ещё ниже, без повтора) → 26 (норма) → 24 (снова пересечение)
        val steps = run(below25, "30", "20", "18", "26", "24")
        assertEquals(
            listOf(listOf(), listOf(AlertKind.BELOW), listOf(), listOf(), listOf(AlertKind.BELOW)),
            steps,
        )
    }

    @Test
    fun aboveFiresOnceWhenCrossingAndAgainAfterReturning() {
        val steps = run(above25, "10", "30", "40", "20", "31")
        assertEquals(
            listOf(listOf(), listOf(AlertKind.ABOVE), listOf(), listOf(), listOf(AlertKind.ABOVE)),
            steps,
        )
    }

    @Test
    fun eventCarriesThreshold() {
        val (first, memory) = evaluateAlerts(below25, null, "30")
        assertTrue(first.isEmpty())
        val (events, _) = evaluateAlerts(below25, memory, "20")
        assertEquals(listOf(AlertEvent(AlertKind.BELOW, 25.0)), events)
    }

    @Test
    fun thresholdsIgnoreNonNumericStates() {
        assertEquals(listOf(listOf(), listOf(), listOf()), run(below25, "eco", "heating", "eco"))
    }

    @Test
    fun disabledThresholdForgetsItsFlag() {
        val (_, memory) = evaluateAlerts(below25, null, "20")
        val (events, next) = evaluateAlerts(SensorAlerts(), memory, "10")
        assertTrue(events.isEmpty())
        assertNull(next.belowActive)
    }

    @Test
    fun parsesThresholdInput() {
        assertEquals(21.5, parseThreshold("21,5")!!, 0.0001)
        assertEquals(-3.0, parseThreshold(" -3 ")!!, 0.0001)
        assertNull(parseThreshold(""))
        assertNull(parseThreshold("abc"))
        assertNull(parseThreshold("NaN"))
    }

    @Test
    fun formatsThresholdWithoutTrailingZeros() {
        assertEquals("25", 25.0.toPlainText())
        assertEquals("21.5", 21.50.toPlainText())
    }

    @Test
    fun validityNeedsNumberWhenEnabled() {
        assertTrue(ThresholdAlert(enabled = false, limit = null).isValid)
        assertFalse(ThresholdAlert(enabled = true, limit = null).isValid)
        assertFalse(SensorAlerts(below = ThresholdAlert(enabled = true)).isValid)
    }

    @Test
    fun thresholdsNotOfferedForBinarySensors() {
        assertFalse(EntityState("binary_sensor.door", "on", null).supportsThresholds())
        assertTrue(EntityState("sensor.temperature", "21.5", null, "°C").supportsThresholds())
        assertTrue(EntityState("sensor.power", "unavailable", null, "W").supportsThresholds())
        assertFalse(EntityState("sensor.mode", "eco", null).supportsThresholds())
    }
}
