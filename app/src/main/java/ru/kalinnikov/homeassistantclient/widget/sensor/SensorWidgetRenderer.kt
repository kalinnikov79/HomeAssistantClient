package ru.kalinnikov.homeassistantclient.widget.sensor

import ru.kalinnikov.homeassistantclient.ui.i18n.localized
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import ru.kalinnikov.homeassistantclient.R
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.EntityState
import java.util.Date

/**
 * Собирает RemoteViews виджета датчиков по настройкам и кешу значений.
 *
 * Нажатие на строку открывает историю датчика. Нажатие на остальной виджет и кнопка
 * обновления запрашивают данные. Шестерёнка открывает окно настройки.
 * Если виджет не настроен, нажатие на него открывает настройку.
 */
object SensorWidgetRenderer {

    fun render(context: Context, manager: AppWidgetManager, widgetId: Int, errorStatus: String? = null) {
        manager.updateAppWidget(widgetId, createViews(context.localized(), widgetId, errorStatus))
    }

    /**
     * Запасной вид, если обычная отрисовка упала: показывает тип ошибки в строке статуса.
     * Не зависит от настроек виджета, поэтому сам почти не падает.
     */
    fun renderFailure(context: Context, manager: AppWidgetManager, widgetId: Int, error: Exception) {
        try {
            val views = RemoteViews(context.packageName, R.layout.widget_sensor_three)
            ROWS.forEach { views.setViewVisibility(it.groupId, View.GONE) }
            val details = error.message?.take(MAX_ERROR_DETAILS_LENGTH)?.takeIf { it.isNotBlank() }
            val text = context.localized().getString(
                R.string.sensor_render_error,
                listOfNotNull(error.javaClass.simpleName, details).joinToString(": "),
            )
            views.setViewVisibility(R.id.widget_status, View.VISIBLE)
            views.setTextViewText(R.id.widget_status, text)
            views.setOnClickPendingIntent(R.id.widget_settings_button, configurePendingIntent(context, widgetId))
            views.setOnClickPendingIntent(R.id.widget_refresh_button, refreshPendingIntent(context, widgetId))
            manager.updateAppWidget(widgetId, views)
        } catch (ignored: Exception) {
            // Если и запасной вид не собрался, оставляем прежнее изображение виджета.
        }
    }

    private fun createViews(context: Context, widgetId: Int, errorStatus: String?): RemoteViews {
        val store = SensorWidgetConfigStore(context)
        val config = store.load(widgetId)
        val views = RemoteViews(context.packageName, R.layout.widget_sensor_three)

        // Фон и цвета элементов: фон рисуется растром, иконки и служебный текст подбираются под фон.
        val background = config?.backgroundColor ?: SensorWidgetConfigStore.DEFAULT_BACKGROUND_COLOR
        val primaryColor = SensorWidgetBitmaps.primaryTextColor(background)
        views.setImageViewBitmap(R.id.widget_background_image, SensorWidgetBitmaps.roundedBackground(background))
        views.setImageViewBitmap(
            R.id.widget_settings_button,
            SensorWidgetBitmaps.icon(context, R.drawable.ic_widget_settings, primaryColor),
        )
        views.setImageViewBitmap(
            R.id.widget_refresh_button,
            SensorWidgetBitmaps.icon(context, R.drawable.ic_widget_refresh, primaryColor),
        )
        views.setTextColor(R.id.widget_status, primaryColor)
        views.setTextColor(R.id.widget_last_updated, SensorWidgetBitmaps.secondaryTextColor(background))

        // Если виджет не настроен, вместо строк показываем подсказку; при ошибке связи — текст ошибки.
        val status = if (config == null) context.getString(R.string.sensor_setup_required) else errorStatus
        val sensors = if (status == null) config?.sensors.orEmpty() else emptyList()
        // Зона нажатия строки равна её высоте: считаем её от реальной высоты виджета.
        val rowHeightDp = sensorRowHeightDp(widgetHeightDp(context, widgetId), sensors.size)

        ROWS.forEachIndexed { index, row ->
            val sensor = sensors.getOrNull(index)
            views.setViewVisibility(row.groupId, if (sensor == null) View.GONE else View.VISIBLE)
            if (sensor != null && config != null) {
                val entity = store.cachedEntity(sensor.entityId)
                views.setTextViewTextSize(
                    row.valueId,
                    TypedValue.COMPLEX_UNIT_SP,
                    fittedTextSizeSp(config.valueTextSizeSp, rowHeightDp, MIN_FITTED_VALUE_SP).toFloat(),
                )
                views.setTextViewTextSize(
                    row.nameId,
                    TypedValue.COMPLEX_UNIT_SP,
                    fittedTextSizeSp(config.labelTextSizeSp, rowHeightDp, MIN_FITTED_LABEL_SP).toFloat(),
                )
                views.setTextColor(row.nameId, sensor.labelTextColor)
                views.setTextColor(row.valueId, sensor.valueTextColor)
                views.setTextViewText(row.nameId, sensor.shownName(entity))
                views.setTextViewText(
                    row.valueId,
                    if (entity == null) {
                        context.getString(R.string.sensor_entity_unavailable)
                    } else {
                        sensor.formatValue(entity)
                    },
                )
                views.setOnClickPendingIntent(
                    row.groupId,
                    historyPendingIntent(context, widgetId, index, sensor, entity),
                )
            }
        }

        views.setViewVisibility(R.id.widget_status, if (status == null) View.GONE else View.VISIBLE)
        if (status != null) views.setTextViewText(R.id.widget_status, status)

        val lastUpdatedText = config?.lastUpdatedMillis?.let { timestamp ->
            DateFormat.getTimeFormat(context).format(Date(timestamp))
        } ?: context.getString(R.string.sensor_last_updated_unknown)
        views.setTextViewText(R.id.widget_last_updated, lastUpdatedText)
        views.setContentDescription(
            R.id.widget_last_updated,
            context.getString(R.string.sensor_last_updated_accessibility, lastUpdatedText),
        )

        val configureIntent = configurePendingIntent(context, widgetId)
        views.setOnClickPendingIntent(R.id.widget_settings_button, configureIntent)
        views.setOnClickPendingIntent(R.id.widget_refresh_button, refreshPendingIntent(context, widgetId))

        if (config == null) {
            views.setOnClickPendingIntent(R.id.widget_root, configureIntent)
            views.setContentDescription(R.id.widget_root, context.getString(R.string.sensor_setup_required))
        } else {
            views.setOnClickPendingIntent(R.id.widget_root, refreshPendingIntent(context, widgetId))
            views.setContentDescription(R.id.widget_root, context.getString(R.string.sensor_refresh_description))
        }
        return views
    }

    /**
     * Высота виджета в dp. Берём меньшую из минимальной и максимальной высоты от лаунчера,
     * чтобы строки не оказались больше, чем реально есть.
     */
    private fun widgetHeightDp(context: Context, widgetId: Int): Int {
        val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(widgetId)
        val heights = listOf(
            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0),
            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0),
        ).filter { it > 0 }
        return heights.minOrNull() ?: DEFAULT_WIDGET_HEIGHT_DP
    }

    private fun historyPendingIntent(
        context: Context,
        widgetId: Int,
        index: Int,
        sensor: SensorItem,
        entity: EntityState?,
    ): PendingIntent {
        val intent = Intent(context, SensorHistoryActivity::class.java).apply {
            putExtra(SensorHistoryActivity.EXTRA_ENTITY_ID, sensor.entityId)
            putExtra(SensorHistoryActivity.EXTRA_TITLE, sensor.shownName(entity))
            putExtra(SensorHistoryActivity.EXTRA_DECIMAL_PLACES, sensor.decimalPlaces)
            putExtra(SensorHistoryActivity.EXTRA_IS_TEMPERATURE, entity?.isTemperatureMeasurement() == true)
            // Уникальный data отличает PendingIntent каждой строки.
            data = Uri.parse("hasensorwidget://history/$widgetId/$index")
        }
        return PendingIntent.getActivity(
            context,
            widgetId * 10 + index + 1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun configurePendingIntent(context: Context, widgetId: Int): PendingIntent {
        val intent = Intent(context, SensorWidgetConfigActivity::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return PendingIntent.getActivity(
            context,
            widgetId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun refreshPendingIntent(context: Context, widgetId: Int): PendingIntent {
        val intent = Intent(context, SensorWidgetProvider::class.java).apply {
            action = SensorWidgetProvider.ACTION_REFRESH
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        }
        return PendingIntent.getBroadcast(
            context,
            widgetId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private const val MAX_ERROR_DETAILS_LENGTH = 80
    private const val DEFAULT_WIDGET_HEIGHT_DP = 60
    private const val MIN_FITTED_VALUE_SP = 9
    private const val MIN_FITTED_LABEL_SP = 8

    private class RowIds(val groupId: Int, val nameId: Int, val valueId: Int)

    private val ROWS = listOf(
        RowIds(R.id.widget_sensor_group_1, R.id.widget_sensor_name_1, R.id.widget_sensor_value_1),
        RowIds(R.id.widget_sensor_group_2, R.id.widget_sensor_name_2, R.id.widget_sensor_value_2),
        RowIds(R.id.widget_sensor_group_3, R.id.widget_sensor_name_3, R.id.widget_sensor_value_3),
    )
}
