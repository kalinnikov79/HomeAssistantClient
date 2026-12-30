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
import java.util.concurrent.TimeUnit

/**
 * Фоновая задача WorkManager.
 * - Без входных данных — периодическая проверка: обновляются только виджеты, у которых прошёл их интервал.
 * - С [KEY_WIDGET_ID] — обновление одного виджета независимо от интервала (запрос после тапа).
 */
class SwitchStateWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val store = WidgetConfigStore(applicationContext)
        val widgetId = inputData.getInt(KEY_WIDGET_ID, -1)
        val configs = if (widgetId >= 0) {
            listOfNotNull(store.load(widgetId))
        } else {
            val now = System.currentTimeMillis()
            store.allConfigs().filter {
                WidgetLogic.isDue(now, store.lastCheck(it.widgetId), it.intervalMinutes)
            }
        }
        WidgetStateUpdater.refresh(applicationContext, configs)
        Result.success()
    }

    companion object {
        const val KEY_WIDGET_ID = "widget_id"
    }
}

/** Запуск и остановка фоновых задач. */
object SwitchWorkScheduler {

    private const val PERIODIC_NAME = "switch_widget_periodic"

    /** Периодическая проверка каждые 15 минут. Уже запланированную не перезаписывает. */
    fun ensurePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<SwitchStateWorker>(
            WidgetLogic.MIN_INTERVAL_MINUTES.toLong(),
            TimeUnit.MINUTES,
        ).build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /**
     * Обновляет один виджет через [delayMs] миллисекунд, например через 3 секунды после тапа.
     * Повторный тап перезапускает отсчёт, поэтому запрос идёт один раз, после последнего действия.
     */
    fun refreshWidgetAfter(context: Context, widgetId: Int, delayMs: Long) {
        val request = OneTimeWorkRequestBuilder<SwitchStateWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(SwitchStateWorker.KEY_WIDGET_ID to widgetId))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "switch_widget_after_tap_$widgetId",
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    /** Останавливает периодические проверки, когда не осталось ни одного виджета. */
    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_NAME)
    }
}
