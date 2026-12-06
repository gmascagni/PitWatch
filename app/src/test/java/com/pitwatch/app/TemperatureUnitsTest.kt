package com.pitwatch.app

import com.pitwatch.app.protocol.TempScale
import com.pitwatch.app.protocol.TemperatureUnits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TemperatureUnitsTest {
    @Test
    fun `test wire tenths Celsius conversions and round trips`() {
        // 100.0 C = 1000 wire -> 100 C / 212 F
        assertEquals(100, TemperatureUnits.wireToCelsiusRounded(1000))
        assertEquals(212, TemperatureUnits.wireToFahrenheitRounded(1000))

        // 225 F -> ~107.2 C (1072 wire) -> back to 225 F
        val wire225F = TemperatureUnits.fahrenheitToWire(225)
        assertEquals(1072, wire225F)
        assertEquals(225, TemperatureUnits.wireToFahrenheitRounded(wire225F))

        // Celsius encode
        assertEquals(1100, TemperatureUnits.celsiusToWire(110))
        assertEquals(110, TemperatureUnits.wireToCelsiusRounded(1100))

        // Negative temperature rounding (-20.0 C = -4 F; -25.0 C = -13 F)
        assertEquals(-4, TemperatureUnits.wireToFahrenheitRounded(-200))
        assertEquals(-13, TemperatureUnits.wireToFahrenheitRounded(-250))
        assertEquals(-20, TemperatureUnits.wireToCelsiusRounded(-200))
    }

    @Test
    fun `test sentinel values`() {
        assertEquals("---", TemperatureUnits.formatWireTemp(TemperatureUnits.TEMP_UNPLUGGED, TempScale.FAHRENHEIT))
        assertEquals("LOW", TemperatureUnits.formatWireTemp(TemperatureUnits.TEMP_LOW, TempScale.FAHRENHEIT))
        assertEquals("HI", TemperatureUnits.formatWireTemp(TemperatureUnits.TEMP_HIGH, TempScale.FAHRENHEIT))
        assertEquals("HI", TemperatureUnits.formatWireTemp(TemperatureUnits.TEMP_HIGH + 50, TempScale.FAHRENHEIT))
        assertNull(TemperatureUnits.wireToDisplayFloat(TemperatureUnits.TEMP_UNPLUGGED, TempScale.FAHRENHEIT))
        assertFalse(TemperatureUnits.isValidReading(TemperatureUnits.TEMP_UNPLUGGED))
        assertTrue(TemperatureUnits.isValidReading(1072))
    }

    @Test
    fun `test blower raw scaling`() {
        assertEquals(0, TemperatureUnits.blowerToPercent(0))
        assertEquals(45, TemperatureUnits.blowerToPercent(4500))
        assertEquals(33, TemperatureUnits.blowerToPercent(3349))
        assertEquals(34, TemperatureUnits.blowerToPercent(3350))
        assertEquals(100, TemperatureUnits.blowerToPercent(10_000))
        assertEquals(100, TemperatureUnits.blowerToPercent(12_000))
    }
}
