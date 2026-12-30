package ru.kalinnikov.homeassistantclient.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context

/**
 * Базовый провайдер выключателей. Конкретные варианты (1 или 2 клавиши, размер 1x1 или 2x1)
 * — отдельные подклассы: Android показывает в списке виджетов по одной записи на провайдер.
 * Количество клавиш берётся из сохранённой настройки виджета.
 */
abstract class SwitchWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { SwitchWidgetRenderer.render(context, appWidgetManager, it) }
    }

    override fun onEnabled(context: Context) {
        SwitchWorkScheduler.ensurePeriodic(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val store = WidgetConfigStore(context)
        appWidgetIds.forEach { store.remove(it) }
        if (store.allIds().isEmpty()) SwitchWorkScheduler.cancel(context)
    }
}

/** Одна клавиша, ячейка 1x1. */
class OneKeyWidget1x1 : SwitchWidgetProvider()

/** Одна клавиша, ячейка 2x1. */
class OneKeyWidget2x1 : SwitchWidgetProvider()

/** Две клавиши, ячейка 1x1. */
class TwoKeyWidget1x1 : SwitchWidgetProvider()

/** Две клавиши, ячейка 2x1. */
class TwoKeyWidget2x1 : SwitchWidgetProvider()
