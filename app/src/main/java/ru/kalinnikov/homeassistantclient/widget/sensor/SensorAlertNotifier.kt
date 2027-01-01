package ru.kalinnikov.homeassistantclient.widget.sensor

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import ru.kalinnikov.homeassistantclient.R
import ru.kalinnikov.homeassistantclient.ui.i18n.localized

/** Отправка уведомлений о датчиках. Без разрешения на Android 13+ молча ничего не делает. */
object SensorAlertNotifier {

    private const val CHANNEL_ID = "sensor_alerts"

    /** Есть ли разрешение и не выключены ли уведомления приложения в настройках телефона. */
    fun canNotify(context: Context): Boolean {
        val permitted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        return permitted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** Отправляет одно уведомление о событии датчика. [value] — уже отформатированное значение. */
    @SuppressLint("MissingPermission") // Разрешение проверяется в canNotify().
    internal fun send(context: Context, widgetId: Int, entityId: String, title: String, event: AlertEvent, value: String) {
        if (!canNotify(context)) return
        val localized = context.localized()
        val manager = localized.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    localized.getString(R.string.sensor_alert_channel),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }
        val text = when (event.kind) {
            AlertKind.ANY_CHANGE -> localized.getString(R.string.sensor_alert_text_any, value)
            AlertKind.BELOW -> localized.getString(
                R.string.sensor_alert_text_below,
                event.limit?.toPlainText().orEmpty(),
                value,
            )
            AlertKind.ABOVE -> localized.getString(
                R.string.sensor_alert_text_above,
                event.limit?.toPlainText().orEmpty(),
                value,
            )
        }
        val notification = NotificationCompat.Builder(localized, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(localized).notify(notificationId(widgetId, entityId), notification)
    }

    /** Один датчик в одном виджете — одно уведомление: новое заменяет старое, а не копится. */
    private fun notificationId(widgetId: Int, entityId: String): Int = "$widgetId/$entityId".hashCode()
}
