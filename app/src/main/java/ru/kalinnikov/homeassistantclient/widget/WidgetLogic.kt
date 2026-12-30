package ru.kalinnikov.homeassistantclient.widget

import ru.kalinnikov.homeassistantclient.data.source.homeassistant.EntityIds

/**
 * Чистая логика виджетов без Android-классов, поэтому её можно тестировать на JVM.
 */
object WidgetLogic {

    /** Минимальный интервал проверки. Ограничение WorkManager для периодических задач. */
    const val MIN_INTERVAL_MINUTES = 15

    const val MAX_CAPTION_LENGTH = 40

    /** Допуск, чтобы задача, пришедшая чуть раньше срока, не пропускала цикл. */
    private const val TOLERANCE_MS = 60_000L

    /** Домены, которые можно переключать командой toggle. */
    val TOGGLEABLE_DOMAINS: Set<String> = setOf("switch", "input_boolean")

    /** Количество клавиш по имени класса провайдера виджета. */
    fun keyCountFor(providerClassName: String?): Int =
        if (providerClassName?.contains("TwoKey") == true) 2 else 1

    /** Квадратная ячейка 1x1 (фон без скругления, одна общая подпись для двух клавиш). */
    fun isSquare(providerClassName: String?): Boolean = providerClassName?.contains("1x1") == true

    fun isToggleable(entityId: String): Boolean =
        EntityIds.isValid(entityId) && entityId.substringBefore('.') in TOGGLEABLE_DOMAINS

    /** Разбирает минуты из поля ввода. Возвращает null, если значение некорректно или меньше минимума. */
    fun parseInterval(text: String): Int? =
        text.trim().toIntOrNull()?.takeIf { it >= MIN_INTERVAL_MINUTES }

    /** Пора ли проверять состояние виджета. Первая проверка (lastCheck = 0) всегда нужна. */
    fun isDue(nowMs: Long, lastCheckMs: Long, intervalMinutes: Int): Boolean {
        if (lastCheckMs <= 0L) return true
        return nowMs - lastCheckMs >= intervalMinutes * 60_000L - TOLERANCE_MS
    }
}
