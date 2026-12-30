package ru.kalinnikov.homeassistantclient.widget.sensor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensorWidgetBitmapsTest {

    @Test
    fun `default background is black and counts as dark`() {
        assertEquals(0xFF000000.toInt(), SensorWidgetConfigStore.DEFAULT_BACKGROUND_COLOR)
        assertTrue(SensorWidgetBitmaps.isDark(SensorWidgetConfigStore.DEFAULT_BACKGROUND_COLOR))
    }

    @Test
    fun `dark and light backgrounds are classified by brightness`() {
        assertTrue(SensorWidgetBitmaps.isDark(0xFF0B1F33.toInt()))
        assertFalse(SensorWidgetBitmaps.isDark(0xFFFFFFFF.toInt()))
        assertFalse(SensorWidgetBitmaps.isDark(0xFFEEEEEE.toInt()))
    }

    @Test
    fun `text colors contrast with the background`() {
        assertEquals(0xFFEAF2FA.toInt(), SensorWidgetBitmaps.primaryTextColor(0xFF000000.toInt()))
        assertEquals(0xFF1B2430.toInt(), SensorWidgetBitmaps.primaryTextColor(0xFFFFFFFF.toInt()))
        assertEquals(0xFFAFBBC7.toInt(), SensorWidgetBitmaps.secondaryTextColor(0xFF000000.toInt()))
        assertEquals(0xFF5A6675.toInt(), SensorWidgetBitmaps.secondaryTextColor(0xFFFFFFFF.toInt()))
    }
}
