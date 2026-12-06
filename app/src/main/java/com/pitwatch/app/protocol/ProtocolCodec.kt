package com.pitwatch.app.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

object ProtocolCodec {
    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parse(rawJson: String): ControllerEvent? {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return null
        val element = runCatching { jsonParser.parseToJsonElement(trimmed) }.getOrNull() ?: return null
        val obj = element as? JsonObject ?: return null
        val name = obj.str("name") ?: return null

        return when (name) {
            "temps" -> parseTemps(obj)
            "set_temp" -> obj.int("value")?.let { ControllerEvent.SetTempUpdated(it) }
            "set_temp_limits" -> {
                val min = obj.int("min")
                val max = obj.int("max")
                if (min != null && max != null) ControllerEvent.SetTempLimits(min, max) else null
            }

            "open_pit" -> {
                val maxPause = obj.int("max_pause")
                val enabled = obj.bool("enabled") ?: (maxPause != null && maxPause != 0)
                ControllerEvent.OpenPitConfig(
                    enabled = enabled,
                    maxPauseSec = maxPause,
                    dropWire = obj.int("drop"),
                    windowSec = obj.int("window"),
                    open = obj.bool("open")
                )
            }

            "opened" -> ControllerEvent.LidStateChanged(open = true)
            "closed" -> ControllerEvent.LidStateChanged(open = false)

            "pit_alarm" -> ControllerEvent.PitAlarmStatus(
                enabled = obj.bool("enabled") ?: false,
                rangeWire = obj.int("range") ?: 0,
                status = obj.str("status")
            )

            "pit_alarm_triggered" -> ControllerEvent.PitAlarmTriggered

            "meat_alarm" -> {
                val sensor = obj.int("sensor") ?: return null
                val action = MeatAlarmAction.fromWire(obj.str("action"))
                ControllerEvent.MeatAlarmConfig(
                    sensor = sensor,
                    action = action,
                    doneTempWire = obj.int("done_temp"),
                    warmTempWire = obj.int("warm_temp"),
                    minWire = obj.int("min"),
                    maxWire = obj.int("max")
                )
            }

            "meat_alarm_triggered" -> {
                val sensor = obj.int("sensor") ?: return null
                ControllerEvent.MeatAlarmTriggered(sensor)
            }

            "id" -> ControllerEvent.DeviceIdentity(
                deviceId = obj.int("device_id"),
                hwId = obj.int("hw_id"),
                uid = obj.str("uid"),
                deviceName = obj.str("device_name"),
                pin = obj.int("pin"),
                disabled = obj.bool("disabled")
            )

            "auth" -> obj.int("pin")?.let { ControllerEvent.AuthStatus(it) }

            "versions" -> ControllerEvent.FirmwareVersions(
                wifi = obj.str("wifi"),
                app = obj.str("app"),
                boot = obj.str("boot"),
                host = obj.str("host")
            )

            "local_access" -> ControllerEvent.LocalAccessChanged(
                LocalAccessMode.fromWire(obj.str("value"))
            )

            "temp_scale" -> ControllerEvent.TempScaleChanged(
                TempScale.fromWire(obj.str("value"))
            )

            "time" -> if (obj["epoch"] == null) ControllerEvent.TimeRequest else null
            "synced" -> ControllerEvent.Synced
            "ping" -> ControllerEvent.Ping
            "pong" -> ControllerEvent.Pong

            "step" -> {
                val index = obj.int("index") ?: return null
                val active = obj.bool("active") ?: false
                val setTemp = obj.int("set_temp") ?: return null
                ControllerEvent.StepStatus(
                    index = index,
                    active = active,
                    setTempWire = setTemp,
                    endBy = obj.str("end_by"),
                    timeSec = obj.int("time"),
                    tempWire = obj.int("temp"),
                    startedAt = obj.int("started_at")
                )
            }

            "wifi_scan" -> {
                val ssid = obj.str("ssid") ?: return null
                ControllerEvent.WifiScanEntry(
                    ssid = ssid,
                    rssi = obj.int("rssi") ?: 0,
                    index = obj.int("index") ?: 0,
                    count = obj.int("count") ?: 0
                )
            }

            "wifi_cx" -> ControllerEvent.WifiConnectionStatus(
                index = obj.int("index"),
                connected = obj.bool("connected") ?: false,
                code = obj.int("code"),
                rssi = obj.int("rssi")
            )

            "sound" -> ControllerEvent.SoundStatus(
                config = obj.str("config"),
                status = obj.str("status")
            )

            "ip" -> ControllerEvent.NetworkIpStatus(
                ip = obj.str("ip") ?: obj.str("address"),
                mask = obj.str("mask"),
                gateway = obj.str("gateway")
            )

            "mqtt" -> ControllerEvent.MqttStatus(
                connected = obj.bool("connected"),
                host = obj.str("host"),
                port = obj.int("port")
            )

            else -> ControllerEvent.UnknownMessage(name, trimmed)
        }
    }

    private fun parseTemps(obj: JsonObject): ControllerEvent.TempsFrame? {
        val rawSec = obj.int("sec") ?: return null
        val sec = normalizeEpochSec(rawSec)
        val cookId = obj.int("cook_id") ?: 0
        val setTemp = obj.int("set_temp") ?: return null
        val blower = obj.int("blower") ?: return null
        val arr = obj["temps"] as? JsonArray ?: return null

        fun probeAt(index: Int): Int =
            (arr.getOrNull(index) as? JsonPrimitive)?.intOrNull ?: TemperatureUnits.TEMP_UNPLUGGED

        return ControllerEvent.TempsFrame(
            sec = sec,
            cookId = cookId,
            setTempWire = setTemp,
            blowerRaw = blower,
            pitWire = probeAt(0),
            meat1Wire = probeAt(1),
            meat2Wire = probeAt(2),
            meat3Wire = probeAt(3)
        )
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    private val sensitiveKeyRegex = Regex("\"(?:key|password)\"\\s*:\\s*\"(?:[^\"\\\\]|\\\\.)*\"")
    private val sensitivePinRegex = Regex("\"pin\"\\s*:\\s*\\d+")

    private const val MIN_VALID_EPOCH_SEC = 63_072_000 // ~1972-01-01; catches pre-NTP controller uptime
    private const val MAX_FUTURE_DRIFT_SEC = 86_400

    /**
     * Normalizes pre-NTP controller uptime counters (< 1972) or implausibly skewed future
     * timestamps to the local phone epoch so cook charts and CSV timelines never collapse.
     */
    fun normalizeEpochSec(
        rawSec: Int,
        nowEpochSec: Int = (System.currentTimeMillis() / 1000L).toInt()
    ): Int {
        return if (rawSec < MIN_VALID_EPOCH_SEC || rawSec > nowEpochSec + MAX_FUTURE_DRIFT_SEC) {
            nowEpochSec
        } else {
            rawSec
        }
    }

    /**
     * Redacts Wi-Fi passwords/keys and numeric 4-digit PINs before writing debug logs.
     */
    fun redactSensitiveJson(raw: String): String = raw
        .replace(sensitiveKeyRegex, "\"key\":\"***\"")
        .replace(sensitivePinRegex, "\"pin\":***")
}

object ProtocolCommands {
    fun versions(): String = buildJsonObject { put("name", "versions") }.toString()

    fun id(): String = buildJsonObject { put("name", "id") }.toString()

    fun renameDevice(name: String): String = buildJsonObject {
        put("name", "id")
        put("device_name", name)
    }.toString()

    fun authCheck(): String = buildJsonObject { put("name", "auth") }.toString()

    fun authWithPin(pin: Int): String = buildJsonObject {
        put("name", "auth")
        put("pin", pin)
    }.toString()

    fun unpair(): String = authWithPin(0)

    fun time(epochMillis: Long = System.currentTimeMillis()): String = buildJsonObject {
        put("name", "time")
        put("epoch", (epochMillis / 1000L).toInt())
        put("ms", (epochMillis % 1000L).toInt())
    }.toString()

    fun sync(clientTag: String = ProtocolConstants.CLIENT_SYNC_TAG): String = buildJsonObject {
        put("name", "sync")
        put("from", clientTag)
    }.toString()

    fun ping(): String = buildJsonObject { put("name", "ping") }.toString()

    fun pong(): String = buildJsonObject { put("name", "pong") }.toString()

    fun setTemp(valueWire: Int): String = buildJsonObject {
        put("name", "set_temp")
        put("value", valueWire)
    }.toString()

    fun setOpenPit(enabled: Boolean): String = buildJsonObject {
        put("name", "open_pit")
        put("enabled", enabled)
    }.toString()

    fun setPitAlarm(enabled: Boolean, rangeWire: Int): String = buildJsonObject {
        put("name", "pit_alarm")
        put("enabled", enabled)
        put("range", rangeWire)
    }.toString()

    fun alarmAck(): String = buildJsonObject { put("name", "alarm_ack") }.toString()

    fun setMeatAlarm(
        sensor: Int,
        action: MeatAlarmAction,
        doneTempWire: Int,
        warmTempWire: Int
    ): String = buildJsonObject {
        put("name", "meat_alarm")
        put("sensor", sensor)
        put("action", action.wireValue)
        put("done_temp", doneTempWire)
        put("warm_temp", warmTempWire)
    }.toString()

    fun setLocalAccess(mode: LocalAccessMode): String = buildJsonObject {
        put("name", "local_access")
        put("value", mode.wireValue)
    }.toString()

    fun setTempScale(scale: TempScale): String = buildJsonObject {
        put("name", "temp_scale")
        put("value", scale.wireValue)
    }.toString()

    fun setSmokeStep(setTempWire: Int, durationSec: Int): String = buildJsonObject {
        put("name", "step")
        put("index", 0)
        put("set_temp", setTempWire)
        put("end_by", "time")
        put("time", durationSec)
    }.toString()

    fun setCookStep(
        setTempWire: Int,
        endByTemp: Boolean,
        durationSec: Int,
        targetTempWire: Int
    ): String = buildJsonObject {
        put("name", "step")
        put("index", 1)
        put("set_temp", setTempWire)
        put("end_by", if (endByTemp) "temp" else "time")
        put("time", durationSec)
        put("temp", targetTempWire)
    }.toString()

    fun setHoldStep(setTempWire: Int): String = buildJsonObject {
        put("name", "step")
        put("index", 2)
        put("set_temp", setTempWire)
    }.toString()

    fun wifiScan(): String = buildJsonObject { put("name", "wifi_scan") }.toString()

    fun setWifiStation(ssid: String, password: String): String = buildJsonObject {
        put("name", "wifi")
        put("mode", "station")
        put("ssid", ssid)
        put("key", password)
    }.toString()
}
