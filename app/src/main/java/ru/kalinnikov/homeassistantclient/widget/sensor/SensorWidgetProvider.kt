package ru.kalinnikov.homeassistantclient.widget.sensor

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle

/**
 * Виджет «Датчики Home Assistant» 2x1: до трёх показаний.
 *
 * Запрос состояний делается при показе виджета, если данные старше [STALE_AFTER_MILLIS],
 * по кнопке обновления и по расписанию. Все запросы идут через WorkManager (см. [SensorWorkScheduler]).
 */
class SensorWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val store = SensorWidgetConfigStore(context)
        val now = System.currentTimeMillis()
        val stale = mutableListOf<Int>()
        appWidgetIds.forEach { widgetId ->
            SensorWidgetRenderer.render(context, appWidgetManager, widgetId)
            val config = store.load(widgetId) ?: return@forEach
            val last = config.lastUpdatedMillis
            if (last == null || now - last >= STALE_AFTER_MILLIS) stale += widgetId
        }
        if (stale.isNotEmpty()) SensorWorkScheduler.refreshNow(context, stale)
    }

    /** При изменении размера виджета пересчитываем высоту строк и размер текста. */
    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        SensorWidgetRenderer.render(context, appWidgetManager, appWidgetId)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != ACTION_REFRESH) return
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        // Запрос ставится в WorkManager и не держит приёмник broadcast открытым.
        SensorWorkScheduler.refreshNow(context, listOf(widgetId))
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val store = SensorWidgetConfigStore(context)
        appWidgetIds.forEach { store.delete(it) }
        if (store.allIds().isEmpty()) SensorWorkScheduler.cancel(context)
        super.onDeleted(context, appWidgetIds)
    }

    companion object {
        const val ACTION_REFRESH = "ru.kalinnikov.homeassistantclient.widget.sensor.REFRESH"

        /** Если данные старше этого срока, при показе виджета запрашиваются заново. */
        const val STALE_AFTER_MILLIS = 15 * 60 * 1000L
    }
}
