package com.pitwatch.app

import com.pitwatch.app.data.AlarmSettings
import com.pitwatch.app.data.ProbeAlarmConfig
import com.pitwatch.app.data.TelemetryPointEntity
import com.pitwatch.app.protocol.TempScale
import com.pitwatch.app.protocol.TemperatureUnits
import com.pitwatch.app.ui.computeProbeStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProbeStatsAndEtaTest {
    @Test
    fun `cold ambient noise suppresses false ETA while active heat computes realistic ETA`() {
        val settings = AlarmSettings(
            probes = listOf(
                ProbeAlarmConfig(1, "Probe 1", enabled = true, targetWire = TemperatureUnits.fahrenheitToWire(203)),
                ProbeAlarmConfig(2, "Probe 2", enabled = false),
                ProbeAlarmConfig(3, "Probe 3", enabled = false)
            )
        )
        val coldPts = (0..12).map { i ->
            TelemetryPointEntity(
                id = i.toLong(),
                sessionId = 1L,
                epochSec = 1_700_000_000 + i * 30,
                setTempWire = TemperatureUnits.fahrenheitToWire(225),
                pitWire = 220, // ~71.6F (cold pit < 122F = 500)
                meat1Wire = 200 + i * 2,
                meat2Wire = TemperatureUnits.TEMP_UNPLUGGED,
                meat3Wire = TemperatureUnits.TEMP_UNPLUGGED,
                blowerRaw = 0,
                isLidOpen = false
            )
        }
        val coldStats = computeProbeStats(coldPts, settings, TempScale.FAHRENHEIT)
        assertNull(coldStats[1]?.etaMinutes)

        // Hot smoking pit (235F = 1128) with probe 1 climbing ~10C (~18F/hr) across 10 min toward 203F (950)
        val hotPts = (0..20).map { i ->
            TelemetryPointEntity(
                id = i.toLong(),
                sessionId = 1L,
                epochSec = 1_700_000_000 + i * 30, // 10 minutes total
                setTempWire = TemperatureUnits.fahrenheitToWire(235),
                pitWire = TemperatureUnits.fahrenheitToWire(235),
                meat1Wire = 650 + i * 5, // 65.0C -> 75.0C (+10.0C in 10 min)
                meat2Wire = TemperatureUnits.TEMP_UNPLUGGED,
                meat3Wire = TemperatureUnits.TEMP_UNPLUGGED,
                blowerRaw = 3500,
                isLidOpen = false
            )
        }
        val hotStats = computeProbeStats(hotPts, settings, TempScale.FAHRENHEIT)
        assertEquals(650, hotStats[1]?.minWire)
        assertEquals(750, hotStats[1]?.maxWire)
        val eta = hotStats[1]?.etaMinutes
        assertNotNull(eta)
        assertTrue("Expected positive finite ETA, got $eta", eta!! in 10..60)
    }

    @Test
    fun `5-second sample spacing over 10 minutes computes ETA without 60-point truncation`() {
        val settings = AlarmSettings(
            probes = listOf(
                ProbeAlarmConfig(1, "Probe 1", enabled = true, targetWire = TemperatureUnits.fahrenheitToWire(203)),
                ProbeAlarmConfig(2, "Probe 2", enabled = false),
                ProbeAlarmConfig(3, "Probe 3", enabled = false)
            )
        )
        // 121 points at 5-second cadence = 10 minutes total, climbing 150F -> 165F (~90F/hr)
        val startWire = TemperatureUnits.fahrenheitToWire(150)
        val pts5s = (0..120).map { i ->
            TelemetryPointEntity(
                id = i.toLong(),
                sessionId = 1L,
                epochSec = 1_700_000_000 + i * 5,
                setTempWire = TemperatureUnits.fahrenheitToWire(225),
                pitWire = TemperatureUnits.fahrenheitToWire(225),
                meat1Wire = startWire + ((i * 5) / 7), // steady smooth climb
                meat2Wire = TemperatureUnits.TEMP_UNPLUGGED,
                meat3Wire = TemperatureUnits.TEMP_UNPLUGGED,
                blowerRaw = 2500,
                isLidOpen = false
            )
        }
        val stats = computeProbeStats(pts5s, settings, TempScale.FAHRENHEIT)
        val eta = stats[1]?.etaMinutes
        assertNotNull("ETA should compute at 5s interval", eta)
        assertTrue("Expected positive ETA, got $eta", eta!! in 5..120)
    }
}
