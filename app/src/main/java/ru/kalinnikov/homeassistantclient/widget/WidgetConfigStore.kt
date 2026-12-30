package ru.kalinnikov.homeassistantclient.widget

import android.content.Context

/** Один выключатель в виджете: сущность Home Assistant и подпись под ним. */
data class SwitchKey(
    val entityId: String,
    val caption: String,
)

/** Настройки одного экземпляра виджета. */
data class SwitchWidgetConfig(
    val widgetId: Int,
    val keyCount: Int,
    val keys: List<SwitchKey>,
    val intervalMinutes: Int,
)

/**
 * Хранение настроек виджетов и последних известных состояний.
 *
 * Всё в SharedPreferences `switch_widgets`. Это не секреты: только идентификаторы сущностей,
 * подписи и интервалы. Ключи вида `w{id}.{поле}` и `state.{entity_id}`.
 */
class WidgetConfigStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun save(config: SwitchWidgetConfig) {
        val id = config.widgetId
        val ids = allIds().map { it.toString() }.toMutableSet()
        ids.add(id.toString())

        val editor = prefs.edit()
            .putStringSet(KEY_IDS, ids)
            .putInt(slot(id, "count"), config.keyCount)
            .putInt(slot(id, "interval"), config.intervalMinutes)
        config.keys.forEachIndexed { index, switchKey ->
            editor.putString(slot(id, "e$index"), switchKey.entityId)
            editor.putString(slot(id, "c$index"), switchKey.caption)
        }
        editor.apply()
    }

    /** Возвращает настройки или null, если виджет не настроен. */
    fun load(widgetId: Int): SwitchWidgetConfig? {
        if (widgetId !in allIds()) return null
        val count = prefs.getInt(slot(widgetId, "count"), 1)
        val keys = (0 until count).map { index ->
            val entityId = prefs.getString(slot(widgetId, "e$index"), null) ?: return null
            val caption = prefs.getString(slot(widgetId, "c$index"), null).orEmpty()
            SwitchKey(entityId, caption)
        }
        val interval = prefs.getInt(slot(widgetId, "interval"), WidgetLogic.MIN_INTERVAL_MINUTES)
        return SwitchWidgetConfig(widgetId, count, keys, interval)
    }

    fun remove(widgetId: Int) {
        val ids = allIds().filter { it != widgetId }.map { it.toString() }.toSet()
        val editor = prefs.edit().putStringSet(KEY_IDS, ids)
        listOf("count", "interval", "last", "e0", "e1", "c0", "c1").forEach {
            editor.remove(slot(widgetId, it))
        }
        editor.apply()
    }

    fun allIds(): Set<Int> =
        (prefs.getStringSet(KEY_IDS, null) ?: emptySet()).mapNotNull { it.toIntOrNull() }.toSet()

    fun allConfigs(): List<SwitchWidgetConfig> = allIds().sorted().mapNotNull { load(it) }

    /** Время последней проверки состояния виджета в миллисекундах, 0 — ещё не было. */
    fun lastCheck(widgetId: Int): Long = prefs.getLong(slot(widgetId, "last"), 0L)

    fun setLastCheck(widgetId: Int, timeMs: Long) {
        prefs.edit().putLong(slot(widgetId, "last"), timeMs).apply()
    }

    /** Последнее известное состояние сущности: "on", "off", "unavailable" и т. п. */
    fun cachedState(entityId: String): String? = prefs.getString("state.$entityId", null)

    fun setCachedState(entityId: String, state: String) {
        prefs.edit().putString("state.$entityId", state).apply()
    }

    private fun slot(widgetId: Int, name: String) = "w$widgetId.$name"

    private companion object {
        const val PREFS = "switch_widgets"
        const val KEY_IDS = "widget_ids"
    }
}
