package ru.kalinnikov.homeassistantclient.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ru.kalinnikov.homeassistantclient.data.settings.ConnectionAccess
import ru.kalinnikov.homeassistantclient.data.settings.ConnectionSettingsRepository
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.ConnectionException
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HomeAssistantApiClient
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HttpUrlConnectionTransport

/**
 * Обрабатывает нажатие на выключатель: переключает сущность в Home Assistant.
 * Состояние виджета обновляется через [AFTER_TAP_DELAY_MS] после нажатия, а не сразу:
 * за это время устройство успевает переключиться.
 *
 * Работа идёт в фоне через goAsync(), чтобы не блокировать поток broadcast.
 */
class SwitchToggleReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TOGGLE) return
        val widgetId = intent.getIntExtra(EXTRA_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val keyIndex = intent.getIntExtra(EXTRA_KEY_INDEX, -1)
        val appContext = context.applicationContext
        val pending = goAsync()

        scope.launch {
            try {
                toggle(appContext, widgetId, keyIndex)
            } catch (e: ConnectionException) {
                showToast(appContext, e.message ?: "Не удалось переключить выключатель.")
            } catch (e: Exception) {
                showToast(appContext, "Нет связи с Home Assistant.")
            } finally {
                pending.finish()
            }
        }
    }

    private fun toggle(context: Context, widgetId: Int, keyIndex: Int) {
        val config = WidgetConfigStore(context).load(widgetId) ?: return
        val key = config.keys.getOrNull(keyIndex) ?: return

        val resolved = ConnectionAccess(ConnectionSettingsRepository(context)).resolve()
        HomeAssistantApiClient(HttpUrlConnectionTransport())
            .toggle(resolved.url, resolved.accessToken, resolved.tls, key.entityId)

        SwitchWorkScheduler.refreshWidgetAfter(context, widgetId, AFTER_TAP_DELAY_MS)
    }

    private fun showToast(context: Context, text: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        const val ACTION_TOGGLE = "ru.kalinnikov.homeassistantclient.action.TOGGLE"
        const val EXTRA_WIDGET_ID = "widget_id"
        const val EXTRA_KEY_INDEX = "key_index"

        /** Задержка перед запросом состояния после тапа. */
        const val AFTER_TAP_DELAY_MS = 3_000L

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
