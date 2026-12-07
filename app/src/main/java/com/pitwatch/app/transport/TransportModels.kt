package com.pitwatch.app.transport

import com.pitwatch.app.protocol.ControllerEvent
import com.pitwatch.app.protocol.LocalAccessMode
import com.pitwatch.app.protocol.TempScale
import com.pitwatch.app.protocol.TemperatureUnits
import com.pitwatch.app.protocol.TransportKind

enum class TransportPreference(val label: String) {
    AUTO("Auto"),
    BLE_ONLY("Bluetooth Only"),
    LAN_ONLY("Wi-Fi Only"),
    SIMULATOR("Demo Mode")
}

enum class ConnectionStage(val label: String) {
    DISCONNECTED("Disconnected"),
    SCANNING("Scanning"),
    CONNECTING("Connecting"),
    AUTHENTICATING("Pairing..."),
    CONNECTED("Live")
}

data class DiscoveredDevice(
    val id: String,
    val displayName: String,
    val transport: TransportKind,
    val bleAddress: String? = null,
    val lanHost: String? = null,
    val lanPort: Int = 1883,
    val deviceId: Int? = null,
    val rssi: Int? = null
)

data class WifiNetworkCandidate(
    val ssid: String,
    val rssi: Int
)

data class ControllerSnapshot(
    val activeTransport: TransportKind = TransportKind.NONE,
    val connectionStage: ConnectionStage = ConnectionStage.DISCONNECTED,
    val controllerId: Int = 0,
    val controllerName: String = "My EGG Genius",
    val uid: String = "",
    val hwId: Int = 0,
    val firmwareApp: String = "",
    val firmwareWifi: String = "",
    val pin: Int? = null,
    val setTempWire: Int = TemperatureUnits.fahrenheitToWire(225),
    val minSetTempWire: Int = TemperatureUnits.fahrenheitToWire(100),
    val maxSetTempWire: Int = TemperatureUnits.fahrenheitToWire(475),
    val pitWire: Int = TemperatureUnits.TEMP_UNPLUGGED,
    val meat1Wire: Int = TemperatureUnits.TEMP_UNPLUGGED,
    val meat2Wire: Int = TemperatureUnits.TEMP_UNPLUGGED,
    val meat3Wire: Int = TemperatureUnits.TEMP_UNPLUGGED,
    val blowerRaw: Int = 0,
    val lidOpen: Boolean = false,
    val openPitEnabled: Boolean = true,
    val localAccessMode: LocalAccessMode? = null,
    val controllerIp: String? = null,
    val wifiErrorCode: Int? = null,
    val scale: TempScale = TempScale.FAHRENHEIT,
    val activeCookId: Int = 0,
    val lastPacketSec: Int = 0,
    val lastPacketReceivedMs: Long = 0L,
    val lastPacketElapsedMs: Long = 0L,
    val activeSteps: Map<Int, ControllerEvent.StepStatus> = emptyMap(),
    val rssi: Int? = null,
    val bleConnected: Boolean = false,
    val lanConnected: Boolean = false,
    val softApDetected: Boolean = false,
    val isScanningWifi: Boolean = false,
    val isDiscovering: Boolean = false,
    val pinRequired: Boolean = false,
    val wifiConnected: Boolean = false,
    val wifiRssi: Int? = null,
    val wifiScanResults: List<WifiNetworkCandidate> = emptyList(),
    val statusNote: String = "Not connected"
) {
    fun meatWire(index: Int): Int = when (index) {
        1 -> meat1Wire
        2 -> meat2Wire
        3 -> meat3Wire
        else -> TemperatureUnits.TEMP_UNPLUGGED
    }

    val blowerPercent: Int
        get() = TemperatureUnits.blowerToPercent(blowerRaw)
}
