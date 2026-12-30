package ru.kalinnikov.homeassistantclient.widget.sensor

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.util.Log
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
 * Запрос состояний для виджетов датчиков: периодический (все виджеты) и одноразовый
 * (по кнопке обновления или по устаревшим данным, только указанные виджеты).
 */
class SensorStateWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val requested = inputData.getIntArray(KEY_WIDGET_IDS)?.toList()
        // Периодически обновляем все виджеты: список от системы плюс сохранённый набор.
        val ids = requested ?: (SensorWidgetConfigStore(applicationContext).allIds() + systemWidgetIds()).toList()
        try {
            SensorWidgetUpdater.refresh(applicationContext, ids)
            Result.success()
        } catch (e: Exception) {
            // WorkManager не показывает ошибки пользователю, поэтому пишем в журнал.
            Log.e("SensorStateWorker", "Обновление датчиков не удалось", e)
            Result.failure()
        }
    }

    private fun systemWidgetIds(): List<Int> =
        AppWidgetManager.getInstance(applicationContext)
            .getAppWidgetIds(ComponentName(applicationContext, SensorWidgetProvider::class.java))
            .toList()

    companion object {
        const val KEY_WIDGET_IDS = "widget_ids"
    }
}

/** Запуск и остановка периодических запросов датчиков. */
object SensorWorkScheduler {

    private const val PERIODIC_NAME = "sensor_widget_periodic"

    /** Минимальный период для периодических задач WorkManager. */
    private const val PERIOD_MINUTES = 15L

    /** Запланировать периодический запрос. Уже запланированный не перезаписывает. */
    fun ensurePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<SensorStateWorker>(PERIOD_MINUTES, TimeUnit.MINUTES).build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /**
     * Одноразовый запрос для указанных виджетов. Выполняется через WorkManager, а не в приёмнике
     * broadcast: задача не зависит от времени жизни приёмника и повторяется при сбое.
     * Повторное нажатие заменяет незавершённый запрос для тех же виджетов.
     */
    fun refreshNow(context: Context, widgetIds: Collection<Int>) {
        val ids = widgetIds.distinct().filter { it != AppWidgetManager.INVALID_APPWIDGET_ID }.sorted()
        if (ids.isEmpty()) return
        val request = OneTimeWorkRequestBuilder<SensorStateWorker>()
            .setInputData(workDataOf(SensorStateWorker.KEY_WIDGET_IDS to ids.toIntArray()))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "sensor_widget_refresh_${ids.joinToString("_")}",
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    /** Остановить, когда не осталось ни одного виджета датчиков. */
    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_NAME)
    }
}
