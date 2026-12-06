package com.pitwatch.app.protocol

import kotlin.math.roundToInt

enum class TempScale(val wireValue: String, val symbol: String) {
    FAHRENHEIT("f", "°F"),
    CELSIUS("c", "°C");

    companion object {
        fun fromWire(value: String?): TempScale =
            if (value.equals("c", ignoreCase = true)) CELSIUS else FAHRENHEIT
    }
}

object TemperatureUnits {
    const val TEMP_UNPLUGGED = -32767
    const val TEMP_LOW = -32766
    const val TEMP_HIGH = 32767

    fun isSentinel(wireTemp: Int): Boolean =
        wireTemp <= TEMP_LOW || wireTemp == TEMP_HIGH

    fun isValidReading(wireTemp: Int): Boolean =
        wireTemp > TEMP_LOW && wireTemp < TEMP_HIGH

    fun wireToCelsiusRounded(wireTemp: Int): Int {
        if (isSentinel(wireTemp)) return wireTemp
        return if (wireTemp >= 0) (wireTemp + 5) / 10 else (wireTemp - 5) / 10
    }

    fun wireToFahrenheitRounded(wireTemp: Int): Int {
        if (isSentinel(wireTemp)) return wireTemp
        return (wireTemp * 0.18 + 32.0).roundToInt()
    }

    fun wireToDisplayRounded(wireTemp: Int, scale: TempScale): Int =
        when (scale) {
            TempScale.CELSIUS -> wireToCelsiusRounded(wireTemp)
            TempScale.FAHRENHEIT -> wireToFahrenheitRounded(wireTemp)
        }

    fun wireToDisplayFloat(wireTemp: Int, scale: TempScale): Float? {
        if (!isValidReading(wireTemp)) return null
        val c = wireTemp / 10.0f
        return when (scale) {
            TempScale.CELSIUS -> c
            TempScale.FAHRENHEIT -> (c * 1.8f) + 32.0f
        }
    }

    fun celsiusToWire(celsius: Int): Int {
        if (isSentinel(celsius)) return celsius
        return celsius * 10
    }

    fun fahrenheitToWire(fahrenheit: Int): Int {
        if (isSentinel(fahrenheit)) return fahrenheit
        val scaled = ((fahrenheit - 32) * 500) / 9
        return if (scaled >= 0) (scaled + 5) / 10 else (scaled - 5) / 10
    }

    fun displayToWire(value: Int, scale: TempScale): Int =
        when (scale) {
            TempScale.CELSIUS -> celsiusToWire(value)
            TempScale.FAHRENHEIT -> fahrenheitToWire(value)
        }

    fun deltaFahrenheitToWire(deltaF: Int): Int =
        (deltaF * 50.0 / 9.0).roundToInt()

    fun deltaDisplayToWire(delta: Int, scale: TempScale): Int =
        when (scale) {
            TempScale.CELSIUS -> delta * 10
            TempScale.FAHRENHEIT -> deltaFahrenheitToWire(delta)
        }

    fun wireDeltaToDisplay(wireDelta: Int, scale: TempScale): Int =
        when (scale) {
            TempScale.CELSIUS -> (wireDelta + 5) / 10
            TempScale.FAHRENHEIT -> (((wireDelta * 90) / 5) + 50) / 100
        }

    fun formatWireTemp(wireTemp: Int, scale: TempScale, withUnit: Boolean = false): String =
        when {
            wireTemp == TEMP_UNPLUGGED -> "---"
            wireTemp <= TEMP_LOW -> "LOW"
            wireTemp >= TEMP_HIGH -> "HI"
            else -> {
                val deg = wireToDisplayRounded(wireTemp, scale)
                if (withUnit) "$deg${scale.symbol}" else "$deg°"
            }
        }

    fun blowerToPercent(blowerRaw: Int): Int =
        (blowerRaw / 100.0f).roundToInt().coerceIn(0, 100)
}
