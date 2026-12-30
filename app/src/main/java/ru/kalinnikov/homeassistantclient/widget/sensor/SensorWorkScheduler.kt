package ru.kalinnikov.homeassistantclient.widget.sensor

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** Периодический запрос состояний для всех виджетов датчиков. */
class SensorStateWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        SensorWidgetUpdater.refresh(applicationContext, SensorWidgetConfigStore(applicationContext).allIds())
        Result.success()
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

    /** Остановить, когда не осталось ни одного виджета датчиков. */
    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_NAME)
    }
}
