package com.pitwatch.app

import com.pitwatch.app.protocol.ControllerEvent
import com.pitwatch.app.protocol.ProtocolCodec
import com.pitwatch.app.protocol.ProtocolCommands
import com.pitwatch.app.protocol.TemperatureUnits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolCodecExtendedTest {
    @Test
    fun `parse network ip, mqtt status, and pre-NTP temps epoch normalization`() {
        val ipEv = ProtocolCodec.parse("""{"name":"ip","ip":"192.168.1.189","mask":"255.255.255.0","gateway":"192.168.1.1"}""")
            as ControllerEvent.NetworkIpStatus
        assertEquals("192.168.1.189", ipEv.ip)

        val mqttEv = ProtocolCodec.parse("""{"name":"mqtt","connected":true,"host":"192.168.1.189","port":1883}""")
            as ControllerEvent.MqttStatus
        assertEquals(true, mqttEv.connected)
        assertEquals(1883, mqttEv.port)

        // Pre-NTP uptime sec=120 (< 63072000) normalizes to realistic current epoch instead of 1970
        val temps = ProtocolCodec.parse("""{"name":"temps","sec":120,"cook_id":1,"set_temp":1072,"blower":5000,"temps":[1060,-32767,-32767,-32767]}""")
            as ControllerEvent.TempsFrame
        assertTrue("Expected normalized epoch >= 1700000000, got ${temps.sec}", temps.sec >= 1_700_000_000)
    }

    @Test
    fun `step commands round-trip cleanly through ProtocolCodec`() {
        val smoke = ProtocolCodec.parse(
            ProtocolCommands.setSmokeStep(TemperatureUnits.fahrenheitToWire(185), 3600)
        ) as ControllerEvent.StepStatus
        assertEquals(0, smoke.index)
        assertEquals(3600, smoke.timeSec)

        val cook = ProtocolCodec.parse(
            ProtocolCommands.setCookStep(TemperatureUnits.fahrenheitToWire(225), true, 0, TemperatureUnits.fahrenheitToWire(203))
        ) as ControllerEvent.StepStatus
        assertEquals(1, cook.index)
        assertEquals("temp", cook.endBy)

        val hold = ProtocolCodec.parse(
            ProtocolCommands.setHoldStep(TemperatureUnits.fahrenheitToWire(165))
        ) as ControllerEvent.StepStatus
        assertEquals(2, hold.index)
    }

    @Test
    fun `redactSensitiveJson masks wifi keys, passwords, and pins`() {
        val rawWifi = """{"name":"wifi","mode":"station","ssid":"HomeNet","key":"SuperSecret!123"}"""
        val cleanWifi = ProtocolCodec.redactSensitiveJson(rawWifi)
        assertFalse(cleanWifi.contains("SuperSecret"))
        assertTrue(cleanWifi.contains("\"HomeNet\""))

        val rawPin = """{"name":"id","device_id":376356,"pin":7831}"""
        val cleanPin = ProtocolCodec.redactSensitiveJson(rawPin)
        assertFalse(cleanPin.contains("7831"))
        assertTrue(cleanPin.contains("\"pin\":***"))
    }
}
