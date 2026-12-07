package com.pitwatch.app

import com.pitwatch.app.data.AlarmSettings
import com.pitwatch.app.data.CookPresetsCatalog
import com.pitwatch.app.data.ProbeAlarmConfig
import com.pitwatch.app.data.RampModeConfig
import com.pitwatch.app.protocol.TemperatureUnits
import com.pitwatch.app.service.AlarmCategory
import com.pitwatch.app.service.AlarmEngine
import com.pitwatch.app.service.RampModeController
import com.pitwatch.app.transport.ConnectionStage
import com.pitwatch.app.transport.ControllerSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmEngineAndRampTest {
    @Test
    fun `pit excursion high low and lid-open suppression`() {
        var now = 1_000_000L
        val engine = AlarmEngine { now }
        engine.armSession(now)

        val settings = AlarmSettings(
            pitAlarmEnabled = true,
            pitLowWire = TemperatureUnits.fahrenheitToWire(215),
            pitHighWire = TemperatureUnits.fahrenheitToWire(250),
            suppressPitDuringLidOpen = true,
            lidOpenGraceSec = 240,
            watchdogEnabled = false
        )

        val spike = ControllerSnapshot(
            pitWire = TemperatureUnits.fahrenheitToWire(262),
            lastPacketReceivedMs = now
        )
        engine.evaluateFiltered(spike, settings)
        assertTrue(engine.activeAlarms.value.any { it.category == AlarmCategory.PIT_HIGH })

        // Acknowledge silences while still elevated
        engine.acknowledgeAll()
        assertTrue(engine.activeAlarms.value.isEmpty())

        // Dropping low with lid open is suppressed within grace window
        val dropLidOpen = ControllerSnapshot(
            pitWire = TemperatureUnits.fahrenheitToWire(185),
            lidOpen = true,
            lastPacketReceivedMs = now
        )
        engine.evaluateFiltered(dropLidOpen, settings)
        assertFalse(engine.activeAlarms.value.any { it.category == AlarmCategory.PIT_LOW })

        // Closing lid immediately triggers PIT_LOW
        val dropLidClosed = dropLidOpen.copy(lidOpen = false)
        engine.evaluateFiltered(dropLidClosed, settings)
        assertTrue(engine.activeAlarms.value.any { it.category == AlarmCategory.PIT_LOW })
    }

    @Test
    fun `meat approach target and 60s connection loss watchdog`() {
        var now = 5_000_000L
        val engine = AlarmEngine { now }
        engine.armSession(now)

        val settings = AlarmSettings(
            pitAlarmEnabled = false,
            watchdogEnabled = true,
            watchdogTimeoutSec = 60,
            probes = listOf(
                ProbeAlarmConfig(
                    probeIndex = 1,
                    label = "Brisket",
                    enabled = true,
                    targetWire = TemperatureUnits.fahrenheitToWire(203),
                    approachDeltaWire = TemperatureUnits.deltaFahrenheitToWire(5)
                )
            )
        )

        val approachSnap = ControllerSnapshot(
            connectionStage = ConnectionStage.CONNECTED,
            meat1Wire = TemperatureUnits.fahrenheitToWire(199),
            lastPacketReceivedMs = now
        )
        engine.evaluateFiltered(approachSnap, settings)
        assertEquals(AlarmCategory.MEAT_APPROACH, engine.activeAlarms.value.single().category)

        val doneSnap = approachSnap.copy(meat1Wire = TemperatureUnits.fahrenheitToWire(203))
        engine.evaluateFiltered(doneSnap, settings)
        assertEquals(AlarmCategory.MEAT_DONE, engine.activeAlarms.value.single().category)

        // Advance time by 65 seconds without new packet -> watchdog fires
        engine.acknowledgeAll()
        now += 65_000L
        engine.evaluateFiltered(doneSnap.copy(meat1Wire = TemperatureUnits.fahrenheitToWire(150)), settings)
        assertTrue(engine.activeAlarms.value.any { it.category == AlarmCategory.CONNECTION_LOST })
    }

    @Test
    fun `ramp mode progressively steps down pit target`() {
        var now = 100_000L
        val ramp = RampModeController { now }
        val baseSet = TemperatureUnits.fahrenheitToWire(235)
        ramp.setBasePitTarget(baseSet)

        val cfg = RampModeConfig(
            enabled = true,
            controlProbeIndex = 1,
            startDeltaWire = TemperatureUnits.deltaFahrenheitToWire(20),
            holdPitWire = TemperatureUnits.fahrenheitToWire(175),
            stepQuantumWire = TemperatureUnits.deltaFahrenheitToWire(5)
        )
        val meatTarget = TemperatureUnits.fahrenheitToWire(203)

        // Far below ramp window -> no ramping
        val early = ramp.evaluate(cfg, baseSet, TemperatureUnits.fahrenheitToWire(170), meatTarget)
        assertFalse(early.isRamping)
        assertFalse(early.shouldSendCommand)

        // Halfway through 20F window (193F -> ~50% progress -> pit drops from 235 to ~205)
        now += 20_000L
        val mid = ramp.evaluate(cfg, baseSet, TemperatureUnits.fahrenheitToWire(193), meatTarget)
        assertTrue(mid.isRamping)
        assertTrue(mid.shouldSendCommand)
        val steppedF = TemperatureUnits.wireToFahrenheitRounded(mid.computedPitTargetWire!!)
        assertTrue("Expected pit setpoint between 195 and 215 F, got $steppedF", steppedF in 195..215)

        // Calling evaluate() repeatedly from UI does NOT consume shouldSendCommand until markCommandSent() is called
        val midSecondRead = ramp.evaluate(cfg, baseSet, TemperatureUnits.fahrenheitToWire(193), meatTarget)
        assertTrue(midSecondRead.shouldSendCommand)

        ramp.markCommandSent(mid.computedPitTargetWire!!)
        val immediatelyAfter = ramp.evaluate(cfg, baseSet, TemperatureUnits.fahrenheitToWire(193), meatTarget)
        assertFalse(immediatelyAfter.shouldSendCommand)
    }

    @Test
    fun `snoozed hardware alert resurfaces when snooze expires and disarm clears watchdog`() {
        var now = 1_000_000L
        val engine = AlarmEngine { now }
        engine.armSession(now)

        engine.pushHardwareAlert("hw_pit", "Hardware Pit", "Spike")
        assertEquals(1, engine.activeAlarms.value.size)

        engine.snoozeAll(5)
        assertTrue(engine.activeAlarms.value.isEmpty())

        val okSnap = ControllerSnapshot(
            connectionStage = ConnectionStage.CONNECTED,
            lastPacketReceivedMs = now
        )
        val quietSettings = AlarmSettings(pitAlarmEnabled = false, watchdogEnabled = false)

        // Still snoozed after 2 minutes
        now += 120_000L
        engine.evaluateFiltered(okSnap, quietSettings)
        assertTrue(engine.activeAlarms.value.isEmpty())

        // Resurfaces after 5 minutes
        now += 200_000L
        engine.evaluateFiltered(okSnap, quietSettings)
        assertEquals("hw_pit", engine.activeAlarms.value.single().key)

        // disarmSession clears state cleanly
        engine.disarmSession()
        assertTrue(engine.activeAlarms.value.isEmpty())
    }

    @Test
    fun `auto slow-down prevents false pit-low alert and offline idle suppresses watchdog`() {
        var now = 2_000_000L
        val engine = AlarmEngine { now }
        engine.armSession(now)

        val settings = AlarmSettings(
            pitAlarmEnabled = true,
            pitLowWire = TemperatureUnits.fahrenheitToWire(205),
            pitHighWire = TemperatureUnits.fahrenheitToWire(250),
            watchdogEnabled = true,
            watchdogTimeoutSec = 60
        )

        // When Auto Slow-Down lowers pit setpoint toward 175F, 185F is safely inside target band
        val rampingSnap = ControllerSnapshot(
            connectionStage = ConnectionStage.CONNECTED,
            pitWire = TemperatureUnits.fahrenheitToWire(185),
            lastPacketReceivedMs = now
        )
        engine.evaluateFiltered(
            snapshot = rampingSnap,
            settings = settings,
            isRamping = true,
            effectivePitTargetWire = TemperatureUnits.fahrenheitToWire(175)
        )
        assertFalse(engine.activeAlarms.value.any { it.category == AlarmCategory.PIT_LOW })

        // Disconnected before first packet -> no phantom disconnect alert
        engine.disarmSession()
        now += 120_000L
        engine.armSession(now - 90_000L)
        val idleSnap = ControllerSnapshot(
            connectionStage = ConnectionStage.DISCONNECTED,
            lastPacketReceivedMs = 0L
        )
        engine.evaluateFiltered(idleSnap, settings)
        assertFalse(engine.activeAlarms.value.any { it.category == AlarmCategory.CONNECTION_LOST })
    }

    @Test
    fun `cook guides include all 12 Big Green Egg cuts and zero Kamado branding`() {
        val ids = CookPresetsCatalog.all.map { it.id }.toSet()
        assertEquals(12, ids.size)
        assertTrue(ids.contains("pork_belly"))
        assertTrue(ids.contains("spatchcock_turkey"))
        assertTrue(ids.contains("chuck_roast"))
        assertTrue(ids.contains("reverse_sear_ribeye"))
        CookPresetsCatalog.all.forEach { preset ->
            val combined = listOf(preset.name, preset.shortName, preset.wrapAdvice, preset.fuelSetup).joinToString(" ")
            assertFalse("Found 'kamado' in ${preset.id}", combined.contains("kamado", ignoreCase = true))
        }
    }
}
