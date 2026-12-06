package com.pitwatch.app

import com.pitwatch.app.protocol.ControllerEvent
import com.pitwatch.app.protocol.LocalAccessMode
import com.pitwatch.app.protocol.MeatAlarmAction
import com.pitwatch.app.protocol.ProtocolCodec
import com.pitwatch.app.protocol.ProtocolCommands
import com.pitwatch.app.protocol.TempScale
import com.pitwatch.app.protocol.TemperatureUnits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolCodecTest {
    @Test
    fun `parse temps telemetry frame`() {
        val raw = """{"name":"temps","sec":1700000123,"cook_id":42,"set_temp":1072,"blower":6540,"temps":[1068,650,-32767,-32767]}"""
        val ev = ProtocolCodec.parse(raw) as ControllerEvent.TempsFrame
        assertEquals(1700000123, ev.sec)
        assertEquals(42, ev.cookId)
        assertEquals(1072, ev.setTempWire)
        assertEquals(6540, ev.blowerRaw)
        assertEquals(1068, ev.pitWire)
        assertEquals(650, ev.meat1Wire)
        assertEquals(TemperatureUnits.TEMP_UNPLUGGED, ev.meat2Wire)
        assertEquals(TemperatureUnits.TEMP_UNPLUGGED, ev.meat3Wire)
    }

    @Test
    fun `parse lid events, alarms, identity, and steps`() {
        val openPit = ProtocolCodec.parse("""{"name":"open_pit","max_pause":240,"drop":60,"window":60,"open":false}""")
            as ControllerEvent.OpenPitConfig
        assertTrue(openPit.enabled)
        assertEquals(false, openPit.open)

        val opened = ProtocolCodec.parse("""{"name":"opened"}""") as ControllerEvent.LidStateChanged
        assertTrue(opened.open)

        val closed = ProtocolCodec.parse("""{"name":"closed"}""") as ControllerEvent.LidStateChanged
        assertFalse(closed.open)

        val meatAlarm = ProtocolCodec.parse("""{"name":"meat_alarm","sensor":1,"action":"keep_warm","done_temp":950,"warm_temp":740}""")
            as ControllerEvent.MeatAlarmConfig
        assertEquals(1, meatAlarm.sensor)
        assertEquals(MeatAlarmAction.KEEP_WARM, meatAlarm.action)
        assertEquals(950, meatAlarm.doneTempWire)
        assertEquals(740, meatAlarm.warmTempWire)

        val id = ProtocolCodec.parse("""{"name":"id","device_id":376356,"hw_id":14,"uid":"abc","device_name":"Egg","pin":4321}""")
            as ControllerEvent.DeviceIdentity
        assertEquals(376356, id.deviceId)
        assertEquals(14, id.hwId)
        assertEquals(4321, id.pin)
    }

    @Test
    fun `command builders generate round-trippable JSON`() {
        val setCmd = ProtocolCodec.parse(ProtocolCommands.setTemp(1072)) as ControllerEvent.SetTempUpdated
        assertEquals(1072, setCmd.valueWire)

        val scaleCmd = ProtocolCodec.parse(ProtocolCommands.setTempScale(TempScale.CELSIUS)) as ControllerEvent.TempScaleChanged
        assertEquals(TempScale.CELSIUS, scaleCmd.scale)

        val accessCmd = ProtocolCodec.parse(ProtocolCommands.setLocalAccess(LocalAccessMode.OPEN)) as ControllerEvent.LocalAccessChanged
        assertEquals(LocalAccessMode.OPEN, accessCmd.mode)

        val ack = ProtocolCodec.parse(ProtocolCommands.alarmAck()) as ControllerEvent.UnknownMessage
        assertEquals("alarm_ack", ack.name)

        val authPin = ProtocolCommands.authWithPin(1234)
        assertTrue(authPin.contains(""""pin":1234"""))

        val unpaired = ProtocolCodec.parse("""{"name":"auth","pin":0}""") as ControllerEvent.AuthStatus
        assertEquals(0, unpaired.pin)

        val needPin = ProtocolCodec.parse("""{"name":"auth","pin":1}""") as ControllerEvent.AuthStatus
        assertEquals(1, needPin.pin)

        val authed = ProtocolCodec.parse("""{"name":"auth","pin":4321}""") as ControllerEvent.AuthStatus
        assertEquals(4321, authed.pin)

        val timeReq = ProtocolCodec.parse("""{"name":"time"}""")
        assertTrue(timeReq is ControllerEvent.TimeRequest)

        val timeEcho = ProtocolCodec.parse(ProtocolCommands.time(1700000000_000L))
        assertEquals(null, timeEcho)
    }
}
