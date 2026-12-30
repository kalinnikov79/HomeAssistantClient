package ru.kalinnikov.homeassistantclient.widget

import android.appwidget.AppWidgetManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import ru.kalinnikov.homeassistantclient.R

/**
 * Собирает RemoteViews для виджета по сохранённым настройкам и кешу состояний.
 * Клик по выключателю отправляет broadcast в [SwitchToggleReceiver].
 */
object SwitchWidgetRenderer {

    fun renderAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        WidgetConfigStore(context).allIds().forEach { render(context, manager, it) }
    }

    fun render(context: Context, manager: AppWidgetManager, widgetId: Int) {
        val store = WidgetConfigStore(context)
        val config = store.load(widgetId)
        val layout = if (config?.keyCount == 2) R.layout.widget_switch_two else R.layout.widget_switch_one
        val views = RemoteViews(context.packageName, layout)

        if (config == null) {
            views.setImageViewResource(R.id.key0_switch, R.drawable.switch_off)
            views.setTextViewText(R.id.key0_caption, context.getString(R.string.widget_not_configured))
        } else {
            config.keys.forEachIndexed { index, key ->
                val on = store.cachedState(key.entityId) == "on"
                views.setImageViewResource(
                    switchViewId(index),
                    if (on) R.drawable.switch_on else R.drawable.switch_off,
                )
                views.setTextViewText(captionViewId(index), key.caption)
                views.setOnClickPendingIntent(switchViewId(index), togglePendingIntent(context, widgetId, index))
            }
        }
        manager.updateAppWidget(widgetId, views)
    }

    private fun switchViewId(index: Int): Int = if (index == 0) R.id.key0_switch else R.id.key1_switch

    private fun captionViewId(index: Int): Int = if (index == 0) R.id.key0_caption else R.id.key1_caption

    private fun togglePendingIntent(context: Context, widgetId: Int, keyIndex: Int): PendingIntent {
        val intent = Intent(context, SwitchToggleReceiver::class.java).apply {
            action = SwitchToggleReceiver.ACTION_TOGGLE
            // Уникальный data делает каждый PendingIntent отличным от остальных.
            data = Uri.parse("haswitch://toggle/$widgetId/$keyIndex")
            putExtra(SwitchToggleReceiver.EXTRA_WIDGET_ID, widgetId)
            putExtra(SwitchToggleReceiver.EXTRA_KEY_INDEX, keyIndex)
        }
        return PendingIntent.getBroadcast(
            context,
            widgetId * 10 + keyIndex,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
