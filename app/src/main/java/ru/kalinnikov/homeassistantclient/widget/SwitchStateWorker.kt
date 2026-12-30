package ru.kalinnikov.homeassistantclient.widget

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.kalinnikov.homeassistantclient.data.settings.ConnectionAccess
import ru.kalinnikov.homeassistantclient.data.settings.ConnectionSettingsRepository
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.ConnectionException
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HomeAssistantApiClient
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.HttpUrlConnectionTransport
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Фоновое обновление состояний виджетов.
 *
 * WorkManager запускает задачу раз в 15 минут (минимум для периодических задач Android).
 * Каждый виджет проверяется, только когда прошёл его собственный интервал, поэтому
 * интервал виджета задаёт частоту, но с точностью до 15 минут.
 */
class SwitchStateWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        refresh(force = inputData.getBoolean(KEY_FORCE, false))
    }

    private fun refresh(force: Boolean): Result {
        val store = WidgetConfigStore(applicationContext)
        val now = System.currentTimeMillis()
        val due = store.allConfigs().filter {
            force || WidgetLogic.isDue(now, store.lastCheck(it.widgetId), it.intervalMinutes)
        }
        if (due.isEmpty()) return Result.success()

        // Сетевые ошибки не считаем провалом задачи: состояние просто не обновится до следующего цикла.
        val states = try {
            val resolved = ConnectionAccess(ConnectionSettingsRepository(applicationContext)).resolve()
            HomeAssistantApiClient(HttpUrlConnectionTransport())
                .listStates(resolved.url, resolved.accessToken, resolved.tls)
        } catch (e: ConnectionException) {
            return Result.success()
        } catch (e: IOException) {
            return Result.success()
        }

        val byId = states.associateBy { it.entityId }
        due.forEach { config ->
            config.keys.forEach { key ->
                store.setCachedState(key.entityId, byId[key.entityId]?.state ?: "unavailable")
            }
            store.setLastCheck(config.widgetId, now)
        }
        SwitchWidgetRenderer.renderAll(applicationContext)
        return Result.success()
    }

    companion object {
        const val KEY_FORCE = "force"
    }
}

/** Запуск и остановка фоновых проверок. */
object SwitchWorkScheduler {

    private const val PERIODIC_NAME = "switch_widget_periodic"
    private const val NOW_NAME = "switch_widget_now"

    /** Периодическая проверка каждые 15 минут. Уже запланированную не перезаписывает. */
    fun ensurePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<SwitchStateWorker>(
            WidgetLogic.MIN_INTERVAL_MINUTES.toLong(),
            TimeUnit.MINUTES,
        ).build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Немедленное обновление всех виджетов, например сразу после сохранения настроек. */
    fun refreshNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<SwitchStateWorker>()
            .setInputData(workDataOf(SwitchStateWorker.KEY_FORCE to true))
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork(NOW_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    /** Останавливает периодические проверки, когда не осталось ни одного виджета. */
    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_NAME)
    }
}
