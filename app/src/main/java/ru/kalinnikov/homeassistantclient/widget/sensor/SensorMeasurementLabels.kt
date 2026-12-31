package ru.kalinnikov.homeassistantclient.widget.sensor

import android.content.Context
import ru.kalinnikov.homeassistantclient.R

/** Подписи категорий датчиков из строковых ресурсов текущего языка. */
internal fun androidMeasurementLabels(context: Context): MeasurementLabels = object : MeasurementLabels {
    override fun deviceClassName(deviceClass: String): String? =
        DEVICE_CLASS_NAMES[deviceClass]?.let { context.getString(it) }

    override fun withUnit(name: String, unit: String): String =
        context.getString(R.string.measure_with_unit, name, unit)

    override fun sensorsWithUnit(unit: String): String =
        context.getString(R.string.measure_sensors_unit, unit)

    override val binaryStateName: String
        get() = context.getString(R.string.measure_class_enum)

    override val withoutUnitName: String
        get() = context.getString(R.string.measure_no_unit)
}

/** Название величины для каждого device_class, который приложение знает. */
private val DEVICE_CLASS_NAMES: Map<String, Int> = mapOf(
    "temperature" to R.string.measure_class_temperature,
    "humidity" to R.string.measure_class_humidity,
    "pressure" to R.string.measure_class_pressure,
    "wind_speed" to R.string.measure_class_wind_speed,
    "precipitation" to R.string.measure_class_precipitation,
    "precipitation_intensity" to R.string.measure_class_precipitation_intensity,
    "illuminance" to R.string.measure_class_illuminance,
    "power" to R.string.measure_class_power,
    "energy" to R.string.measure_class_energy,
    "voltage" to R.string.measure_class_voltage,
    "current" to R.string.measure_class_current,
    "frequency" to R.string.measure_class_frequency,
    "battery" to R.string.measure_class_battery,
    "distance" to R.string.measure_class_distance,
    "duration" to R.string.measure_class_duration,
    "monetary" to R.string.measure_class_monetary,
    "volume" to R.string.measure_class_volume,
    "volume_flow_rate" to R.string.measure_class_volume_flow_rate,
    "mass" to R.string.measure_class_mass,
    "carbon_dioxide" to R.string.measure_class_carbon_dioxide,
    "carbon_monoxide" to R.string.measure_class_carbon_monoxide,
    "aqi" to R.string.measure_class_aqi,
    "apparent_power" to R.string.measure_class_apparent_power,
    "reactive_power" to R.string.measure_class_reactive_power,
    "enum" to R.string.measure_class_enum,
    "date" to R.string.measure_class_date,
    "timestamp" to R.string.measure_class_timestamp,
    "door" to R.string.measure_class_door,
    "window" to R.string.measure_class_window,
    "opening" to R.string.measure_class_opening,
    "motion" to R.string.measure_class_motion,
    "occupancy" to R.string.measure_class_occupancy,
    "presence" to R.string.measure_class_presence,
    "moisture" to R.string.measure_class_moisture,
    "smoke" to R.string.measure_class_smoke,
    "safety" to R.string.measure_class_safety,
    "problem" to R.string.measure_class_problem,
    "connectivity" to R.string.measure_class_connectivity,
    "plug" to R.string.measure_class_plug,
    "running" to R.string.measure_class_running,
    "lock" to R.string.measure_class_lock,
    "gas" to R.string.measure_class_gas,
    "heat" to R.string.measure_class_heat,
    "light" to R.string.measure_class_light,
    "moving" to R.string.measure_class_moving,
    "tamper" to R.string.measure_class_tamper,
    "update" to R.string.measure_class_update,
    "cold" to R.string.measure_class_cold,
    "sound" to R.string.measure_class_sound,
    "vibration" to R.string.measure_class_vibration,
    "battery_charging" to R.string.measure_class_battery_charging,
    "power_factor" to R.string.measure_class_power_factor,
    "speed" to R.string.measure_class_speed,
    "temperature_delta" to R.string.measure_class_temperature_delta,
    "unknown" to R.string.measure_class_unknown,
)
