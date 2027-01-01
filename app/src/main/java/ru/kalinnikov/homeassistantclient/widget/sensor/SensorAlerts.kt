package ru.kalinnikov.homeassistantclient.widget.sensor

import ru.kalinnikov.homeassistantclient.data.source.homeassistant.EntityState
import java.math.BigDecimal
import java.util.Locale

/** Порог одного варианта: уведомление включено, если [enabled], и задано число [limit]. */
data class ThresholdAlert(
    val enabled: Boolean = false,
    val limit: Double? = null,
) {
    /** Включённое уведомление без числа сохранить нельзя. */
    val isValid: Boolean get() = !enabled || limit != null

    /** Порог, если уведомление включено и число задано. */
    val activeLimit: Double? get() = if (enabled) limit else null
}

/**
 * Уведомления одного датчика. По умолчанию все выключены.
 * «При любом изменении» не сочетается с порогами: экран настройки снимает одно при выборе другого.
 */
data class SensorAlerts(
    val onAnyChange: Boolean = false,
    val below: ThresholdAlert = ThresholdAlert(),
    val above: ThresholdAlert = ThresholdAlert(),
) {
    val isValid: Boolean get() = below.isValid && above.isValid

    val hasAny: Boolean get() = onAnyChange || below.enabled || above.enabled
}

internal enum class AlertKind { ANY_CHANGE, BELOW, ABOVE }

/** Событие, о котором нужно сообщить. [limit] заполнен для порогов. */
internal data class AlertEvent(val kind: AlertKind, val limit: Double? = null)

/**
 * Что запомнено о датчике между обновлениями.
 * Флаги — находится ли значение за порогом. null — ещё не наблюдали, тогда первое значение
 * запоминается молча, без уведомления (иначе при настройке пришло бы лишнее сообщение).
 */
internal data class AlertMemory(
    val lastState: String? = null,
    val belowActive: Boolean? = null,
    val aboveActive: Boolean? = null,
)

/** Состояния, которые не считаются значением: смена на них и обратно не даёт уведомления. */
private val NOT_A_VALUE = setOf("unavailable", "unknown", "")

/**
 * Решает, какие уведомления нужно отправить при новом состоянии датчика.
 * Чистая функция: без Android, поэтому её проверяют JVM-тесты.
 */
internal fun evaluateAlerts(
    alerts: SensorAlerts,
    memory: AlertMemory?,
    state: String,
): Pair<List<AlertEvent>, AlertMemory> {
    val previous = memory ?: AlertMemory()
    val value = state.trim()
    if (value.lowercase(Locale.ROOT) in NOT_A_VALUE) {
        // Недоступное состояние ничего не меняет, кроме выключенных флагов.
        return emptyList<AlertEvent>() to previous.copy(
            belowActive = previous.belowActive.takeIf { alerts.below.enabled },
            aboveActive = previous.aboveActive.takeIf { alerts.above.enabled },
        )
    }

    val events = mutableListOf<AlertEvent>()
    if (alerts.onAnyChange && previous.lastState != null && previous.lastState != value) {
        events += AlertEvent(AlertKind.ANY_CHANGE)
    }

    val number = value.toDoubleOrNull()?.takeIf { it.isFinite() }

    val belowLimit = alerts.below.activeLimit
    val belowNow = if (belowLimit != null && number != null) number < belowLimit else null
    val belowActive = when {
        belowLimit == null -> null
        belowNow == null -> previous.belowActive
        else -> belowNow
    }
    if (belowNow == true && previous.belowActive == false) {
        events += AlertEvent(AlertKind.BELOW, belowLimit)
    }

    val aboveLimit = alerts.above.activeLimit
    val aboveNow = if (aboveLimit != null && number != null) number > aboveLimit else null
    val aboveActive = when {
        aboveLimit == null -> null
        aboveNow == null -> previous.aboveActive
        else -> aboveNow
    }
    if (aboveNow == true && previous.aboveActive == false) {
        events += AlertEvent(AlertKind.ABOVE, aboveLimit)
    }

    return events to AlertMemory(lastState = value, belowActive = belowActive, aboveActive = aboveActive)
}

/** Разбор числа из поля ввода: запятая допустима, пустое и нечисловое — null. */
internal fun parseThreshold(input: String): Double? =
    input.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

/** Число без лишних нулей: 25.0 → «25», 21.50 → «21.5». */
internal fun Double.toPlainText(): String =
    BigDecimal.valueOf(this).stripTrailingZeros().toPlainString()

/**
 * Можно ли для датчика предлагать пороги: у binary_sensor порога нет; у остальных — если значение
 * число или у датчика есть единица измерения (тогда он измеряет величину).
 */
internal fun EntityState.supportsThresholds(): Boolean {
    if (entityId.startsWith("binary_sensor.", ignoreCase = true)) return false
    val numeric = state.trim().toDoubleOrNull()?.isFinite() == true
    return numeric || !unit.isNullOrBlank()
}
