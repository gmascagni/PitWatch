package com.pitwatch.app.protocol

import java.util.UUID

object ProtocolConstants {
    // BLE Service UUIDs (verified from local controller specification)
    val UUID_SERVICE_FB_SERIAL: UUID = UUID.fromString("838F0001-5250-4C31-BEBF-4020B71E8574")
    val UUID_SERVICE_NORDIC_UART: UUID = UUID.fromString("6E400001-B5A3-F393-E0A9-E50E24DCCA9E")
    val UUID_SERVICE_GURU_SERIAL: UUID = UUID.fromString("EA2B0001-C5CE-41A0-A76F-715FB5F63288")
    val UUID_SERVICE_SECURE_DFU: UUID = UUID.fromString("0000FE59-0000-1000-8000-00805F9B34FB")

    // BLE Write / Notify Characteristics (Priority: GURU_RX -> FB_RX -> FB_RX_SHORT)
    val UUID_CHAR_FB_RX: UUID = UUID.fromString("6E400002-B5A3-F393-E0A9-E50E24DCCA9E")
    val UUID_CHAR_FB_TX: UUID = UUID.fromString("6E400003-B5A3-F393-E0A9-E50E24DCCA9E")
    val UUID_CHAR_FB_RX_SHORT: UUID = UUID.fromString("0000abf1-0000-1000-8000-00805f9b34fb")
    val UUID_CHAR_FB_TX_SHORT: UUID = UUID.fromString("0000abf2-0000-1000-8000-00805f9b34fb")
    val UUID_CHAR_GURU_RX: UUID = UUID.fromString("EA2B0002-C5CE-41A0-A76F-715FB5F63288")
    val UUID_CHAR_GURU_TX: UUID = UUID.fromString("EA2B0003-C5CE-41A0-A76F-715FB5F63288")
    val UUID_DESCRIPTOR_CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    // BLE framing parameters
    const val BLE_REQUEST_MTU = 247
    const val BLE_DEFAULT_MTU = 23
    const val BLE_CHUNK_DELAY_MS = 10L
    const val BLE_KEEPALIVE_INTERVAL_MS = 15_000L
    const val CLIENT_SYNC_TAG = "pw-and-1.0.0"

    // Local LAN mDNS & SoftAP MQTT parameters
    const val MDNS_SERVICE_TYPE = "_flameboss._tcp."
    const val SOFTAP_GATEWAY_IP = "192.168.4.1"
    const val SOFTAP_SSID_PREFIX = "FB-"
    const val MQTT_PORT = 1883
    const val MQTT_USERNAME = "fb"
    const val MQTT_KEEPALIVE_SEC = 15
    const val MQTT_SUBSCRIBE_ALL = "#"

    fun mqttCommandTopic(deviceId: Int): String = "flameboss/$deviceId/recv"
}
