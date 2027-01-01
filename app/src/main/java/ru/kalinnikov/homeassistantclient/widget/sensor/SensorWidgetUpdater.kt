package ru.kalinnikov.homeassistantclient.widget.sensor

import ru.kalinnikov.homeassistantclient.ui.i18n.localized
import android.appwidget.AppWidgetManager
import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ru.kalinnikov.homeassistantclient.R
import ru.kalinnikov.homeassistantclient.data.settings.ConnectionAccess
import ru.kalinnikov.homeassistantclient.data.settings.ConnectionSettingsRepository
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HomeAssistantApiClient
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.EntityState
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HttpUrlConnectionTransport

/**
 * Единая точка запроса состояний для виджетов датчиков.
 * Один `GET /api/states` обслуживает все виджеты: при создании, по кнопке, по расписанию
 * и когда данные устарели. Значения сохраняются в кеш, чтобы виджет мог показать их без сети.
 */
object SensorWidgetUpdater {

    private const val TAG = "SensorWidgetUpdater"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Запрос в фоне без блокировки вызывающего потока. [onDone] вызывается после завершения. */
    fun refreshAsync(context: Context, widgetIds: Collection<Int>, onDone: () -> Unit = {}) {
        val appContext = context.applicationContext
        val ids = widgetIds.toList()
        scope.launch {
            try {
                refresh(appContext, ids)
            } finally {
                onDone()
            }
        }
    }

    /**
     * Сравнивает новые состояния с прошлыми и шлёт уведомления о переходах.
     * Ошибка одного датчика не должна мешать остальным и отрисовке виджетов.
     */
    private fun checkAlerts(
        context: Context,
        store: SensorWidgetConfigStore,
        configs: List<SensorWidgetConfig>,
        byId: Map<String, EntityState>,
    ) {
        for (config in configs) {
            for (sensor in config.sensors) {
                try {
                    checkSensorAlerts(context, store, config.widgetId, sensor, byId[sensor.entityId] ?: continue)
                } catch (e: Exception) {
                    Log.e(TAG, "Не удалось проверить уведомления датчика ${sensor.entityId}", e)
                }
            }
        }
    }

    private fun checkSensorAlerts(
        context: Context,
        store: SensorWidgetConfigStore,
        widgetId: Int,
        sensor: SensorItem,
        entity: EntityState,
    ) {
        val memory = store.alertMemory(widgetId, sensor.entityId)
        if (!sensor.alerts.hasAny) {
            // Без уведомлений память не нужна. Очищаем, чтобы после включения первое значение снова было молчаливым.
            if (memory != null) store.setAlertMemory(widgetId, sensor.entityId, AlertMemory())
            return
        }
        val (events, next) = evaluateAlerts(sensor.alerts, memory, entity.state)
        store.setAlertMemory(widgetId, sensor.entityId, next)
        if (events.isEmpty()) return
        val title = sensor.shownName(entity)
        val value = sensor.formatValue(entity)
        events.forEach { event ->
            SensorAlertNotifier.send(context, widgetId, sensor.entityId, title, event, value)
        }
    }

    /**
     * Синхронный запрос. Вызывать не из главного потока.
     * При ошибке связи виджеты показывают текст ошибки, время последнего успеха не меняется.
     */
    fun refresh(context: Context, widgetIds: Collection<Int>) {
        val store = SensorWidgetConfigStore(context)
        val configs = widgetIds.distinct().mapNotNull { store.load(it) }
        if (configs.isEmpty()) return

        val states = try {
            val access = ConnectionAccess(ConnectionSettingsRepository(context)).resolve()
            HomeAssistantApiClient(HttpUrlConnectionTransport())
                .listStates(access.url, access.accessToken, access.tls)
        } catch (e: Exception) {
            null
        }

        val now = System.currentTimeMillis()
        val errorStatus = if (states == null) context.localized().getString(R.string.sensor_connection_error) else null
        if (states != null) {
            val byId = states.associateBy { it.entityId }
            configs.flatMap { config -> config.sensors.map { it.entityId } }
                .distinct()
                .forEach { entityId -> store.setCachedEntity(entityId, byId[entityId]) }
            configs.forEach { store.setLastUpdated(it.widgetId, now) }
            checkAlerts(context, store, configs, byId)
        }

        // Каждый виджет отрисовывается отдельно: сбой одного не должен блокировать остальные.
        // Сбой виджет показывает текстом ошибки, а не молча остаётся со старыми значениями.
        val manager = AppWidgetManager.getInstance(context)
        configs.forEach { config ->
            try {
                SensorWidgetRenderer.render(context, manager, config.widgetId, errorStatus)
            } catch (e: Exception) {
                Log.e(TAG, "Не удалось отрисовать виджет ${config.widgetId}", e)
                SensorWidgetRenderer.renderFailure(context, manager, config.widgetId, e)
            }
        }
    }
}
