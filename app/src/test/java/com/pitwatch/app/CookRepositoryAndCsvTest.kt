package com.pitwatch.app

import com.pitwatch.app.data.CookNoteEntity
import com.pitwatch.app.data.CookSessionEntity
import com.pitwatch.app.data.TelemetryPointEntity
import com.pitwatch.app.data.attachNotesToNearestPoints
import com.pitwatch.app.data.buildSessionCsv
import com.pitwatch.app.data.csvEscape
import com.pitwatch.app.protocol.TempScale
import com.pitwatch.app.protocol.TemperatureUnits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CookRepositoryAndCsvTest {
    @Test
    fun `all cook notes attach to nearest 5-second telemetry point in CSV`() {
        val session = CookSessionEntity(
            id = 1L,
            title = "Sunday Brisket",
            cutName = "Whole Packer Brisket",
            weightLbs = 12.0f,
            pitTargetWire = TemperatureUnits.fahrenheitToWire(225),
            meat1TargetWire = TemperatureUnits.fahrenheitToWire(203),
            meat2TargetWire = TemperatureUnits.fahrenheitToWire(203),
            meat3TargetWire = TemperatureUnits.fahrenheitToWire(203)
        )
        val points = listOf(
            TelemetryPointEntity(1, 1L, 1_700_000_000, 1072, 1068, 650, -32767, -32767, 5000, false),
            TelemetryPointEntity(2, 1L, 1_700_000_005, 1072, 1070, 652, -32767, -32767, 5000, false),
            TelemetryPointEntity(3, 1L, 1_700_000_010, 1072, 1073, 655, -32767, -32767, 4500, false)
        )
        val notes = listOf(
            CookNoteEntity(1, 1L, 1_700_000_002, "Spritz", "Apple cider spritz"), // closest to index 0 (delta 2 vs 3)
            CookNoteEntity(2, 1L, 1_700_000_007, "Wrap", "Peach paper"),         // closest to index 1 (delta 2 vs 3)
            CookNoteEntity(3, 1L, 1_700_000_019, "Pull", "Probe tender")         // clamps to last point (index 2)
        )

        val mapped = attachNotesToNearestPoints(points, notes)
        assertEquals(3, mapped.values.sumOf { it.size })
        assertEquals("Spritz", mapped[0]!!.single().tag)
        assertEquals("Wrap", mapped[1]!!.single().tag)
        assertEquals("Pull", mapped[2]!!.single().tag)

        val csv = buildSessionCsv(session, points, notes, TempScale.FAHRENHEIT)
        assertTrue(csv.contains("[Spritz] Apple cider spritz"))
        assertTrue(csv.contains("[Wrap] Peach paper"))
        assertTrue(csv.contains("[Pull] Probe tender"))
    }

    @Test
    fun `csvEscape neutralizes spreadsheet formula injection`() {
        assertEquals("\"'=CMD('calc')\"", csvEscape("=CMD('calc')"))
        assertEquals("\"'+1+1\"", csvEscape("+1+1"))
        assertEquals("\"'-12\"", csvEscape("-12"))
        assertEquals("\"'@SUM(A1)\"", csvEscape("@SUM(A1)"))
        assertEquals("\"Oak, Hickory\"", csvEscape("Oak, Hickory"))
    }
}
