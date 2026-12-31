package ru.kalinnikov.homeassistantclient.widget

import ru.kalinnikov.homeassistantclient.ui.i18n.localized
import ru.kalinnikov.homeassistantclient.ui.i18n.userText
import ru.kalinnikov.homeassistantclient.R
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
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
 * После отправки команды клавиша блокируется на [TapLock.LOCK_MS]. Повторное нажатие
 * в это время не отправляет команду, а коротко вибрирует.
 *
 * Работа идёт в фоне через goAsync(), чтобы не блокировать поток broadcast.
 */
class SwitchToggleReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TOGGLE) return
        val widgetId = intent.getIntExtra(EXTRA_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val keyIndex = intent.getIntExtra(EXTRA_KEY_INDEX, -1)

        // Проверка и занятие блокировки — до goAsync, чтобы второе нажатие сразу видело первое.
        if (!TapLock.tryAcquire(widgetId, keyIndex)) {
            vibrate(context)
            return
        }

        val appContext = context.applicationContext.localized()
        val pending = goAsync()

        scope.launch {
            var sent = false
            try {
                sent = sendToggle(appContext, widgetId, keyIndex)
                if (sent) {
                    SwitchWorkScheduler.refreshWidgetAfter(appContext, widgetId, AFTER_TAP_DELAY_MS)
                }
            } catch (e: ConnectionException) {
                showToast(appContext, e.userText(appContext, R.string.switch_toggle_failed))
            } catch (e: Exception) {
                showToast(appContext, appContext.getString(R.string.switch_no_connection))
            } finally {
                // Если команда не ушла, блокировку снимаем: пользователь может повторить сразу.
                if (!sent) TapLock.release(widgetId, keyIndex)
                pending.finish()
            }
        }
    }

    /** Отправляет команду переключения. Возвращает false, если команда не отправлялась (нет настроек). */
    private fun sendToggle(context: Context, widgetId: Int, keyIndex: Int): Boolean {
        val config = WidgetConfigStore(context).load(widgetId) ?: return false
        val key = config.keys.getOrNull(keyIndex) ?: return false

        val resolved = ConnectionAccess(ConnectionSettingsRepository(context)).resolve()
        HomeAssistantApiClient(HttpUrlConnectionTransport())
            .toggle(resolved.url, resolved.accessToken, resolved.tls, key.entityId)
        return true
    }

    /**
     * Короткая вибрация: сигнал, что клавиша ещё заблокирована.
     *
     * Нажатие приходит в broadcast, когда приложение в фоне. Android 13+ проигрывает вибрацию
     * из фонового процесса, только если у неё назначение «уведомление», «будильник»,
     * «рингтон» или «звонок». Без назначения вибрация молча отбрасывается, поэтому указываем
     * «уведомление». Оно подчиняется настройке вибрации уведомлений и беззвучному режиму.
     */
    private fun vibrate(context: Context) {
        val effect = VibrationEffect.createOneShot(VIBRATE_MS, VibrationEffect.DEFAULT_AMPLITUDE)
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator == null) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(
                effect,
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_NOTIFICATION),
            )
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(
                effect,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .build(),
            )
        }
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

        /** Длительность вибрации при нажатии во время блокировки. */
        const val VIBRATE_MS = 80L

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
