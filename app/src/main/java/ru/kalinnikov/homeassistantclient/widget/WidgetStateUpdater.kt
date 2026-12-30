package ru.kalinnikov.homeassistantclient.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ru.kalinnikov.homeassistantclient.data.settings.ConnectionAccess
import ru.kalinnikov.homeassistantclient.data.settings.ConnectionSettingsRepository
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.ConnectionException
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HomeAssistantApiClient
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HttpUrlConnectionTransport
import java.io.IOException

/**
 * Единственное место, где виджеты запрашивают состояния из Home Assistant.
 * Используется тремя путями: периодической задачей, запросом через 3 секунды после тапа
 * и принудительным запросом при создании виджета.
 */
object WidgetStateUpdater {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Запускает обновление в фоне, не дожидаясь результата. */
    fun refreshAsync(context: Context, configs: List<SwitchWidgetConfig>) {
        val appContext = context.applicationContext
        scope.launch { refresh(appContext, configs) }
    }

    /**
     * Блокирующий запрос `GET /api/states`: вызывать только из фонового потока.
     * Сетевые ошибки не выбрасываются: виджет остаётся с последним известным состоянием.
     */
    fun refresh(context: Context, configs: List<SwitchWidgetConfig>) {
        if (configs.isEmpty()) return
        val states = try {
            val resolved = ConnectionAccess(ConnectionSettingsRepository(context)).resolve()
            HomeAssistantApiClient(HttpUrlConnectionTransport())
                .listStates(resolved.url, resolved.accessToken, resolved.tls)
        } catch (e: ConnectionException) {
            return
        } catch (e: IOException) {
            return
        }

        val store = WidgetConfigStore(context)
        val byId = states.associateBy { it.entityId }
        val now = System.currentTimeMillis()
        val manager = AppWidgetManager.getInstance(context)
        configs.forEach { config ->
            config.keys.forEach { key ->
                store.setCachedState(key.entityId, byId[key.entityId]?.state ?: "unavailable")
            }
            store.setLastCheck(config.widgetId, now)
            SwitchWidgetRenderer.render(context, manager, config.widgetId)
        }
    }
}
