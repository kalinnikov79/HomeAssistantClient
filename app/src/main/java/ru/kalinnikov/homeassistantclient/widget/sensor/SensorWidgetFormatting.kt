package ru.kalinnikov.homeassistantclient.widget.sensor

import ru.kalinnikov.homeassistantclient.data.source.homeassistant.EntityState
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/** Датчики, которые можно добавить в виджет: sensor.* и binary_sensor.*. */
/** Высота нижней панели виджета датчиков в dp; отступов сверху и снизу нет. */
internal const val FOOTER_HEIGHT_DP = 24

/** Высота строки текста относительно размера шрифта (с запасом под межстрочный интервал). */
private const val LINE_HEIGHT_FACTOR = 1.3

/**
 * Высота одной строки датчика в dp: высота виджета за вычетом нижней панели, поровну между строками.
 * Эта высота и есть зона нажатия строки, поэтому она должна быть как можно больше.
 */
internal fun sensorRowHeightDp(widgetHeightDp: Int, rows: Int): Int =
    ((widgetHeightDp - FOOTER_HEIGHT_DP) / rows.coerceAtLeast(1)).coerceAtLeast(0)

/**
 * Размер шрифта, который помещается в строку. Настроенный размер — верхняя граница;
 * [minSp] — нижняя граница, ниже которой текст уже не читается.
 */
internal fun fittedTextSizeSp(configuredSp: Int, rowHeightDp: Int, minSp: Int): Int {
    val fitted = (rowHeightDp / LINE_HEIGHT_FACTOR).toInt()
    return minOf(configuredSp, fitted).coerceAtLeast(minSp)
}

internal fun EntityState.isSensorEntity(): Boolean =
    entityId.startsWith("sensor.", ignoreCase = true) ||
        entityId.startsWith("binary_sensor.", ignoreCase = true)

/** Состояние и единица для списка выбора. */
internal fun EntityState.widgetDisplayValue(): String = buildString {
    append(state.replace('\n', ' ').replace('\r', ' ').take(48))
    unit?.takeIf { it.isNotBlank() }?.let { append(" ").append(it) }
}

internal fun EntityState.isTemperatureMeasurement(): Boolean {
    if (deviceClass.equals("temperature", ignoreCase = true)) return true
    val normalizedUnit = unit?.filterNot { it.isWhitespace() }.orEmpty()
    return listOf("°C", "°F", "K", "℃", "℉").any { normalizedUnit.equals(it, ignoreCase = true) }
}

/** Имя строки: подпись пользователя, иначе название из Home Assistant, иначе entity_id. */
internal fun SensorItem.shownName(entity: EntityState?): String =
    displayName?.trim()?.takeIf { it.isNotEmpty() } ?: entity?.title ?: entityId

/** Значение строки с учётом точности, единицы и знака «+» у положительных температур. */
internal fun SensorItem.formatValue(entity: EntityState?): String {
    val state = entity?.state.orEmpty().replace('\n', ' ').replace('\r', ' ')
    val number = state.toBigDecimalOrNull()
    val displayedState = number
        ?.setScale(decimalPlaces.coerceIn(0..6), RoundingMode.HALF_UP)
        ?.toPlainString()
        ?: state
    val temperaturePositiveSign = if (
        number != null && number > BigDecimal.ZERO && entity?.isTemperatureMeasurement() == true
    ) {
        "+"
    } else {
        ""
    }
    val displayedUnit = if (showUnit) {
        entity?.unit?.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
    } else {
        ""
    }
    return (temperaturePositiveSign + displayedState + displayedUnit).take(MAX_DISPLAY_VALUE_LENGTH)
}

private const val MAX_DISPLAY_VALUE_LENGTH = 20

/** Группы выбора датчика по измеряемой величине и единице. */
internal data class MeasurementCategory(
    val key: String,
    val title: String,
    val entities: List<EntityState>,
)

internal fun buildMeasurementCategories(entities: List<EntityState>): List<MeasurementCategory> =
    entities.groupBy(EntityState::measurementCategoryKey)
        .map { (key, groupedEntities) ->
            MeasurementCategory(
                key = key,
                title = groupedEntities.first().measurementCategoryTitle(),
                entities = groupedEntities,
            )
        }
        .sortedBy { it.title.lowercase(Locale.ROOT) }

private fun EntityState.measurementCategoryKey(): String {
    val deviceClass = deviceClass?.trim()?.lowercase(Locale.ROOT).orEmpty()
    val normalizedUnit = unit?.trim()?.replace(Regex("\\s+"), " ").orEmpty()
    return when {
        deviceClass.isNotEmpty() -> "class:$deviceClass|unit:$normalizedUnit"
        normalizedUnit.isNotEmpty() -> "unit:$normalizedUnit"
        entityId.startsWith("binary_sensor.", ignoreCase = true) -> "domain:binary_sensor"
        else -> "domain:sensor"
    }
}

private fun EntityState.measurementCategoryTitle(): String {
    val deviceClass = deviceClass?.trim()?.lowercase(Locale.ROOT).orEmpty()
    val normalizedUnit = unit?.trim().orEmpty()
    val classTitle = when (deviceClass) {
        "temperature" -> "Температура"
        "humidity" -> "Влажность"
        "pressure" -> "Давление"
        "wind_speed" -> "Скорость ветра"
        "precipitation" -> "Осадки"
        "precipitation_intensity" -> "Интенсивность осадков"
        "illuminance" -> "Освещённость"
        "power" -> "Мощность"
        "energy" -> "Энергия"
        "voltage" -> "Напряжение"
        "current" -> "Ток"
        "frequency" -> "Частота"
        "battery" -> "Заряд батареи"
        "distance" -> "Расстояние"
        "duration" -> "Длительность"
        "monetary" -> "Стоимость"
        "volume" -> "Объём"
        "volume_flow_rate" -> "Расход объёма"
        "mass" -> "Масса"
        "carbon_dioxide" -> "Углекислый газ"
        "carbon_monoxide" -> "Угарный газ"
        "aqi" -> "Качество воздуха"
        "apparent_power" -> "Полная мощность"
        "reactive_power" -> "Реактивная мощность"
        "enum" -> "Состояние"
        "date" -> "Дата"
        "timestamp" -> "Время"
        "door" -> "Дверь"
        "window" -> "Окно"
        "opening" -> "Открытие"
        "motion" -> "Движение"
        "occupancy" -> "Присутствие"
        "presence" -> "Присутствие"
        "moisture" -> "Влажность"
        "smoke" -> "Дым"
        "safety" -> "Безопасность"
        "problem" -> "Неисправность"
        "connectivity" -> "Связь"
        "plug" -> "Подключение"
        "running" -> "Работа"
        "lock" -> "Замок"
        "gas" -> "Газ"
        "heat" -> "Нагрев"
        "light" -> "Освещение"
        "moving" -> "Движение"
        "tamper" -> "Вскрытие"
        "update" -> "Обновление"
        "cold" -> "Холод"
        "sound" -> "Звук"
        "vibration" -> "Вибрация"
        "battery_charging" -> "Зарядка батареи"
        "power_factor" -> "Коэффициент мощности"
        "speed" -> "Скорость"
        "temperature_delta" -> "Разница температур"
        "unknown" -> "Другое"
        else -> deviceClass.replace('_', ' ').replaceFirstChar { it.titlecase(Locale.ROOT) }
    }
    return when {
        deviceClass.isNotEmpty() && normalizedUnit.isNotEmpty() -> "$classTitle · $normalizedUnit"
        deviceClass.isNotEmpty() -> classTitle
        normalizedUnit.isNotEmpty() -> "Датчики · $normalizedUnit"
        entityId.startsWith("binary_sensor.", ignoreCase = true) -> "Состояние"
        else -> "Без единицы измерения"
    }
}

