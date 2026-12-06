package com.pitwatch.app.protocol

enum class LocalAccessMode(val wireValue: String) {
    NONE("none"),
    AUTHENTICATED("authenticated"),
    OPEN("open");

    companion object {
        fun fromWire(value: String?): LocalAccessMode =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: NONE
    }
}

enum class MeatAlarmAction(val wireValue: String) {
    OFF("off"),
    ON("on"),
    KEEP_WARM("keep_warm");

    companion object {
        fun fromWire(value: String?): MeatAlarmAction =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: OFF
    }
}

enum class TransportKind(val label: String) {
    NONE("Offline"),
    BLE("Bluetooth"),
    LAN("Wi-Fi"),
    SOFTAP("Direct Wi-Fi"),
    SIMULATOR("Demo")
}

sealed interface ControllerEvent {
    data class TempsFrame(
        val sec: Int,
        val cookId: Int,
        val setTempWire: Int,
        val blowerRaw: Int,
        val pitWire: Int,
        val meat1Wire: Int,
        val meat2Wire: Int,
        val meat3Wire: Int
    ) : ControllerEvent

    data class SetTempUpdated(val valueWire: Int) : ControllerEvent

    data class SetTempLimits(val minWire: Int, val maxWire: Int) : ControllerEvent

    data class OpenPitConfig(
        val enabled: Boolean,
        val maxPauseSec: Int?,
        val dropWire: Int?,
        val windowSec: Int?,
        val open: Boolean?
    ) : ControllerEvent

    data class LidStateChanged(val open: Boolean) : ControllerEvent

    data class PitAlarmStatus(
        val enabled: Boolean,
        val rangeWire: Int,
        val status: String?
    ) : ControllerEvent

    data object PitAlarmTriggered : ControllerEvent

    data class MeatAlarmConfig(
        val sensor: Int,
        val action: MeatAlarmAction,
        val doneTempWire: Int?,
        val warmTempWire: Int?,
        val minWire: Int?,
        val maxWire: Int?
    ) : ControllerEvent

    data class MeatAlarmTriggered(val sensor: Int) : ControllerEvent

    data class DeviceIdentity(
        val deviceId: Int?,
        val hwId: Int?,
        val uid: String?,
        val deviceName: String?,
        val pin: Int?,
        val disabled: Boolean?
    ) : ControllerEvent

    data class AuthStatus(val pin: Int) : ControllerEvent

    data class FirmwareVersions(
        val wifi: String?,
        val app: String?,
        val boot: String?,
        val host: String?
    ) : ControllerEvent

    data class LocalAccessChanged(val mode: LocalAccessMode) : ControllerEvent

    data class TempScaleChanged(val scale: TempScale) : ControllerEvent

    data object TimeRequest : ControllerEvent

    data object Synced : ControllerEvent

    data object Ping : ControllerEvent

    data object Pong : ControllerEvent

    data class StepStatus(
        val index: Int,
        val active: Boolean,
        val setTempWire: Int,
        val endBy: String?,
        val timeSec: Int?,
        val tempWire: Int?,
        val startedAt: Int?
    ) : ControllerEvent

    data class WifiScanEntry(
        val ssid: String,
        val rssi: Int,
        val index: Int,
        val count: Int
    ) : ControllerEvent

    data class WifiConnectionStatus(
        val index: Int?,
        val connected: Boolean,
        val code: Int?,
        val rssi: Int?
    ) : ControllerEvent

    data class SoundStatus(val config: String?, val status: String?) : ControllerEvent

    data class NetworkIpStatus(
        val ip: String?,
        val mask: String?,
        val gateway: String?
    ) : ControllerEvent

    data class MqttStatus(
        val connected: Boolean?,
        val host: String?,
        val port: Int?
    ) : ControllerEvent

    data class UnknownMessage(val name: String, val rawJson: String) : ControllerEvent
}
