package ru.kalinnikov.homeassistantclient.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLogicTest {

    @Test
    fun keyCountComesFromProviderName() {
        assertEquals(2, WidgetLogic.keyCountFor("ru.kalinnikov.homeassistantclient.widget.TwoKeyWidget1x1"))
        assertEquals(2, WidgetLogic.keyCountFor("ru.kalinnikov.homeassistantclient.widget.TwoKeyWidget2x1"))
        assertEquals(1, WidgetLogic.keyCountFor("ru.kalinnikov.homeassistantclient.widget.OneKeyWidget1x1"))
        assertEquals(1, WidgetLogic.keyCountFor(null))
    }

    @Test
    fun squareIsOnlyOneByOne() {
        assertTrue(WidgetLogic.isSquare("ru.kalinnikov.homeassistantclient.widget.TwoKeyWidget1x1"))
        assertTrue(WidgetLogic.isSquare("ru.kalinnikov.homeassistantclient.widget.OneKeyWidget1x1"))
        assertFalse(WidgetLogic.isSquare("ru.kalinnikov.homeassistantclient.widget.OneKeyWidget2x1"))
        assertFalse(WidgetLogic.isSquare(null))
    }

    @Test
    fun onlySwitchAndInputBooleanAreToggleable() {
        assertTrue(WidgetLogic.isToggleable("switch.kitchen"))
        assertTrue(WidgetLogic.isToggleable("input_boolean.guest_mode"))
        assertFalse(WidgetLogic.isToggleable("light.kitchen"))
        assertFalse(WidgetLogic.isToggleable("sensor.temperature"))
        assertFalse(WidgetLogic.isToggleable("switch.Bad Id"))
        assertFalse(WidgetLogic.isToggleable("switch/../../api"))
    }

    @Test
    fun intervalMustBeAtLeastFifteenMinutes() {
        assertNull(WidgetLogic.parseInterval("14"))
        assertNull(WidgetLogic.parseInterval("0"))
        assertNull(WidgetLogic.parseInterval(""))
        assertNull(WidgetLogic.parseInterval("abc"))
        assertEquals(15, WidgetLogic.parseInterval("15"))
        assertEquals(60, WidgetLogic.parseInterval("  60 "))
    }

    @Test
    fun firstCheckIsAlwaysDue() {
        assertTrue(WidgetLogic.isDue(nowMs = 1_000_000L, lastCheckMs = 0L, intervalMinutes = 30))
    }

    @Test
    fun checkIsDueOnlyAfterInterval() {
        val minute = 60_000L
        val now = 100 * minute
        // Прошло 5 минут из 15: ещё рано.
        assertFalse(WidgetLogic.isDue(now, lastCheckMs = now - 5 * minute, intervalMinutes = 15))
        // Прошло 15 минут: пора.
        assertTrue(WidgetLogic.isDue(now, lastCheckMs = now - 15 * minute, intervalMinutes = 15))
        // Допуск в одну минуту: задача, пришедшая чуть раньше срока, не пропускает цикл.
        assertTrue(WidgetLogic.isDue(now, lastCheckMs = now - 14 * minute, intervalMinutes = 15))
    }
}
