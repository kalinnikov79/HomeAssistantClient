package ru.kalinnikov.homeassistantclient.widget.sensor

import android.content.Context
import android.content.SharedPreferences
import ru.kalinnikov.homeassistantclient.data.source.homeassistant.EntityState

/** Один датчик в виджете: сущность и настройки показа. */
data class SensorItem(
    val entityId: String,
    val displayName: String? = null,
    val decimalPlaces: Int = SensorWidgetConfigStore.DEFAULT_DECIMAL_PLACES,
    val showUnit: Boolean = true,
    val labelTextColor: Int = SensorWidgetConfigStore.DEFAULT_LABEL_TEXT_COLOR,
    val valueTextColor: Int = SensorWidgetConfigStore.DEFAULT_VALUE_TEXT_COLOR,
    val alerts: SensorAlerts = SensorAlerts(),
)

/** Настройки одного экземпляра виджета датчиков. */
data class SensorWidgetConfig(
    val widgetId: Int,
    val sensors: List<SensorItem>,
    val valueTextSizeSp: Int = SensorWidgetConfigStore.DEFAULT_VALUE_TEXT_SIZE_SP,
    val labelTextSizeSp: Int = SensorWidgetConfigStore.DEFAULT_LABEL_TEXT_SIZE_SP,
    val backgroundColor: Int = SensorWidgetConfigStore.DEFAULT_BACKGROUND_COLOR,
    val lastUpdatedMillis: Long? = null,
)

/**
 * Настройки виджетов датчиков и последние известные значения сущностей.
 *
 * Всё в SharedPreferences `sensor_widgets`. Секретов здесь нет: только entity_id, подписи,
 * числа и состояния. Токен хранится отдельно (см. ConnectionSettingsRepository).
 */
class SensorWidgetConfigStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Настройки виджета или null, если виджет не настроен. */
    fun load(widgetId: Int): SensorWidgetConfig? {
        // Признак «виджет настроен» — собственный ключ виджета. Набор widget_ids лишь перечисляет виджеты,
        // и если он рассинхронизировался, настроенный виджет не должен пропадать из обновления.
        if (!prefs.contains(slot(widgetId, "count"))) return null
        val count = prefs.getInt(slot(widgetId, "count"), 0).coerceIn(0, MAX_SENSORS)
        val sensors = (0 until count).mapNotNull { index ->
            val entityId = prefs.getString(slot(widgetId, "e$index"), null)?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            SensorItem(
                entityId = entityId,
                displayName = prefs.getString(slot(widgetId, "n$index"), null),
                decimalPlaces = prefs.getInt(slot(widgetId, "d$index"), DEFAULT_DECIMAL_PLACES)
                    .coerceIn(MIN_DECIMAL_PLACES, MAX_DECIMAL_PLACES),
                showUnit = prefs.getBoolean(slot(widgetId, "u$index"), true),
                labelTextColor = prefs.getInt(slot(widgetId, "lc$index"), DEFAULT_LABEL_TEXT_COLOR),
                valueTextColor = prefs.getInt(slot(widgetId, "vc$index"), DEFAULT_VALUE_TEXT_COLOR),
                alerts = SensorAlerts(
                    onAnyChange = prefs.getBoolean(slot(widgetId, "an$index"), false),
                    below = ThresholdAlert(
                        enabled = prefs.getBoolean(slot(widgetId, "bo$index"), false),
                        limit = prefs.getString(slot(widgetId, "bl$index"), null)?.toDoubleOrNull(),
                    ),
                    above = ThresholdAlert(
                        enabled = prefs.getBoolean(slot(widgetId, "ao$index"), false),
                        limit = prefs.getString(slot(widgetId, "al$index"), null)?.toDoubleOrNull(),
                    ),
                ),
            )
        }
        return SensorWidgetConfig(
            widgetId = widgetId,
            sensors = sensors,
            valueTextSizeSp = prefs.getInt(slot(widgetId, "vs"), DEFAULT_VALUE_TEXT_SIZE_SP)
                .coerceIn(MIN_VALUE_TEXT_SIZE_SP, MAX_VALUE_TEXT_SIZE_SP),
            labelTextSizeSp = prefs.getInt(slot(widgetId, "ls"), DEFAULT_LABEL_TEXT_SIZE_SP)
                .coerceIn(MIN_LABEL_TEXT_SIZE_SP, MAX_LABEL_TEXT_SIZE_SP),
            backgroundColor = prefs.getInt(slot(widgetId, "bg"), DEFAULT_BACKGROUND_COLOR),
            lastUpdatedMillis = prefs.getLong(slot(widgetId, "last"), 0L).takeIf { it > 0L },
        )
    }

    /** Сохраняет настройки. Число датчиков от 1 до [MAX_SENSORS], без повторов. */
    fun save(config: SensorWidgetConfig) = synchronized(LOCK) {
        require(config.sensors.size in 1..MAX_SENSORS) { "Датчиков должно быть от 1 до $MAX_SENSORS" }
        require(config.sensors.map(SensorItem::entityId).distinct().size == config.sensors.size) {
            "Датчики не должны повторяться"
        }
        val id = config.widgetId
        val ids = allIds().map { it.toString() }.toMutableSet()
        ids.add(id.toString())

        val editor = prefs.edit()
            .putStringSet(KEY_IDS, ids)
            .putInt(slot(id, "count"), config.sensors.size)
            .putInt(slot(id, "vs"), config.valueTextSizeSp.coerceIn(MIN_VALUE_TEXT_SIZE_SP, MAX_VALUE_TEXT_SIZE_SP))
            .putInt(slot(id, "ls"), config.labelTextSizeSp.coerceIn(MIN_LABEL_TEXT_SIZE_SP, MAX_LABEL_TEXT_SIZE_SP))
            .putInt(slot(id, "bg"), config.backgroundColor)
        for (index in 0 until MAX_SENSORS) {
            val sensor = config.sensors.getOrNull(index)
            if (sensor == null) {
                removeSensorSlots(editor, id, index)
            } else {
                editor.putString(slot(id, "e$index"), sensor.entityId)
                    .putOrRemove(slot(id, "n$index"), sensor.displayName?.trim()?.takeIf { it.isNotEmpty() })
                    .putInt(slot(id, "d$index"), sensor.decimalPlaces.coerceIn(MIN_DECIMAL_PLACES, MAX_DECIMAL_PLACES))
                    .putBoolean(slot(id, "u$index"), sensor.showUnit)
                    .putInt(slot(id, "lc$index"), sensor.labelTextColor)
                    .putInt(slot(id, "vc$index"), sensor.valueTextColor)
                    .putBoolean(slot(id, "an$index"), sensor.alerts.onAnyChange)
                    .putBoolean(slot(id, "bo$index"), sensor.alerts.below.enabled)
                    .putOrRemove(slot(id, "bl$index"), sensor.alerts.below.limit?.toString())
                    .putBoolean(slot(id, "ao$index"), sensor.alerts.above.enabled)
                    .putOrRemove(slot(id, "al$index"), sensor.alerts.above.limit?.toString())
            }
        }
        // Память уведомлений только для датчиков, которые остались в виджете.
        val kept = config.sensors.map { it.entityId }
        for (key in prefs.all.keys) {
            if (key.startsWith("w$id.al.") && kept.none { key.startsWith("w$id.al.$it.") }) editor.remove(key)
        }
        editor.apply()
    }

    /** Что запомнено о датчике в этом виджете: последнее состояние и флаги порогов. */
    internal fun alertMemory(widgetId: Int, entityId: String): AlertMemory? {
        val lastState = prefs.getString(alertKey(widgetId, entityId, "s"), null)
        val below = alertKey(widgetId, entityId, "b")
        val above = alertKey(widgetId, entityId, "a")
        if (lastState == null && !prefs.contains(below) && !prefs.contains(above)) return null
        return AlertMemory(
            lastState = lastState,
            belowActive = if (prefs.contains(below)) prefs.getBoolean(below, false) else null,
            aboveActive = if (prefs.contains(above)) prefs.getBoolean(above, false) else null,
        )
    }

    internal fun setAlertMemory(widgetId: Int, entityId: String, memory: AlertMemory) {
        val editor = prefs.edit()
            .putOrRemove(alertKey(widgetId, entityId, "s"), memory.lastState)
        if (memory.belowActive == null) {
            editor.remove(alertKey(widgetId, entityId, "b"))
        } else {
            editor.putBoolean(alertKey(widgetId, entityId, "b"), memory.belowActive)
        }
        if (memory.aboveActive == null) {
            editor.remove(alertKey(widgetId, entityId, "a"))
        } else {
            editor.putBoolean(alertKey(widgetId, entityId, "a"), memory.aboveActive)
        }
        editor.apply()
    }

    fun setLastUpdated(widgetId: Int, timeMs: Long = System.currentTimeMillis()) {
        prefs.edit().putLong(slot(widgetId, "last"), timeMs).apply()
    }

    fun delete(widgetId: Int) = synchronized(LOCK) {
        val ids = allIds().filter { it != widgetId }.map { it.toString() }.toSet()
        val editor = prefs.edit().putStringSet(KEY_IDS, ids)
        for (field in listOf("count", "vs", "ls", "bg", "last")) editor.remove(slot(widgetId, field))
        for (index in 0 until MAX_SENSORS) removeSensorSlots(editor, widgetId, index)
        for (key in prefs.all.keys) if (key.startsWith("w$widgetId.al.")) editor.remove(key)
        editor.apply()
    }

    fun allIds(): Set<Int> =
        (prefs.getStringSet(KEY_IDS, null) ?: emptySet()).mapNotNull { it.toIntOrNull() }.toSet()

    /** Последнее известное состояние сущности или null, если его ещё не загружали. */
    fun cachedEntity(entityId: String): EntityState? {
        val state = prefs.getString(cacheKey(entityId, "state"), null) ?: return null
        return EntityState(
            entityId = entityId,
            state = state,
            friendlyName = prefs.getString(cacheKey(entityId, "name"), null),
            unit = prefs.getString(cacheKey(entityId, "unit"), null),
            deviceClass = prefs.getString(cacheKey(entityId, "class"), null),
        )
    }

    /** Сохраняет состояние сущности; null — сущность пропала из Home Assistant, кеш очищается. */
    fun setCachedEntity(entityId: String, entity: EntityState?) {
        val editor = prefs.edit()
        if (entity == null) {
            for (field in listOf("state", "name", "unit", "class")) editor.remove(cacheKey(entityId, field))
        } else {
            editor.putString(cacheKey(entityId, "state"), entity.state)
                .putOrRemove(cacheKey(entityId, "name"), entity.friendlyName)
                .putOrRemove(cacheKey(entityId, "unit"), entity.unit)
                .putOrRemove(cacheKey(entityId, "class"), entity.deviceClass)
        }
        editor.apply()
    }

    private fun removeSensorSlots(editor: SharedPreferences.Editor, widgetId: Int, index: Int) {
        for (field in listOf("e", "n", "d", "u", "lc", "vc", "an", "bo", "bl", "ao", "al")) {
            editor.remove(slot(widgetId, "$field$index"))
        }
    }

    private fun SharedPreferences.Editor.putOrRemove(key: String, value: String?): SharedPreferences.Editor =
        if (value == null) remove(key) else putString(key, value)

    private fun slot(widgetId: Int, name: String) = "w$widgetId.$name"

    private fun cacheKey(entityId: String, field: String) = "cache.$entityId.$field"

    private fun alertKey(widgetId: Int, entityId: String, field: String) = "w$widgetId.al.$entityId.$field"

    companion object {
        const val MAX_SENSORS = 3
        const val MIN_DECIMAL_PLACES = 0
        const val MAX_DECIMAL_PLACES = 6
        const val DEFAULT_DECIMAL_PLACES = 1
        const val MIN_VALUE_TEXT_SIZE_SP = 14
        const val MAX_VALUE_TEXT_SIZE_SP = 28
        const val DEFAULT_VALUE_TEXT_SIZE_SP = 22
        const val MIN_LABEL_TEXT_SIZE_SP = 8
        const val MAX_LABEL_TEXT_SIZE_SP = 18
        const val DEFAULT_LABEL_TEXT_SIZE_SP = 12
        const val DEFAULT_LABEL_TEXT_COLOR = -5260345 // #FFAFBBC7
        const val DEFAULT_BACKGROUND_COLOR = -16777216 // #FF000000, чёрный
        const val DEFAULT_VALUE_TEXT_COLOR = -1379590 // #FFEAF2FA
        private const val PREFS = "sensor_widgets"
        private const val KEY_IDS = "widget_ids"

        /** Защищает чтение и запись набора widget_ids от параллельных save и delete. */
        private val LOCK = Any()
    }
}
