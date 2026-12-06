package com.pitwatch.app.data

import com.pitwatch.app.protocol.MeatAlarmAction
import com.pitwatch.app.protocol.TempScale
import com.pitwatch.app.protocol.TemperatureUnits
import com.pitwatch.app.transport.TransportPreference

data class ProbeAlarmConfig(
    val probeIndex: Int, // 1..3
    val label: String,
    val enabled: Boolean = probeIndex == 1,
    val targetWire: Int = TemperatureUnits.fahrenheitToWire(203),
    val approachDeltaWire: Int = TemperatureUnits.deltaFahrenheitToWire(5),
    val warmHoldWire: Int = TemperatureUnits.fahrenheitToWire(165),
    val action: MeatAlarmAction = MeatAlarmAction.ON
) {
    companion object {
        fun defaultLabel(index: Int): String = "Probe $index"

        fun isDefaultLabel(index: Int, label: String): Boolean {
            val trimmed = label.trim()
            if (trimmed.isEmpty()) return true
            val legacy = when (index) {
                1 -> setOf("Meat Probe 1", "Brisket Point", "Food 1")
                2 -> setOf("Meat Probe 2", "Brisket Flat", "Food 2")
                else -> setOf("Meat Probe 3", "Spare Probe", "Food 3")
            }
            return trimmed.equals(defaultLabel(index), ignoreCase = true) ||
                legacy.any { it.equals(trimmed, ignoreCase = true) }
        }
    }
}

data class AlarmSettings(
    val monitoringEnabled: Boolean = true,
    val pitAlarmEnabled: Boolean = true,
    val pitLowWire: Int = TemperatureUnits.fahrenheitToWire(205),
    val pitHighWire: Int = TemperatureUnits.fahrenheitToWire(260),
    val suppressPitDuringLidOpen: Boolean = true,
    val lidOpenGraceSec: Int = 240,
    val lidOpenMaxAlertSec: Int = 360,
    val watchdogEnabled: Boolean = true,
    val watchdogTimeoutSec: Int = 60,
    val overrideSilentMode: Boolean = true,
    val alarmSoundUri: String? = null,
    val alarmSoundTitle: String = "System Default Alarm",
    val probes: List<ProbeAlarmConfig> = listOf(
        ProbeAlarmConfig(1, ProbeAlarmConfig.defaultLabel(1), enabled = true),
        ProbeAlarmConfig(2, ProbeAlarmConfig.defaultLabel(2), enabled = false),
        ProbeAlarmConfig(3, ProbeAlarmConfig.defaultLabel(3), enabled = false)
    )
) {
    fun probeConfig(index: Int): ProbeAlarmConfig? =
        probes.firstOrNull { it.probeIndex == index }
}

data class RampModeConfig(
    val enabled: Boolean = false,
    val controlProbeIndex: Int = 1,
    val startDeltaWire: Int = TemperatureUnits.deltaFahrenheitToWire(20),
    val holdPitWire: Int = TemperatureUnits.fahrenheitToWire(175),
    val stepQuantumWire: Int = TemperatureUnits.deltaFahrenheitToWire(5)
)

data class SavedDeviceConfig(
    val deviceId: Int = 0,
    val bleAddress: String = "",
    val lanHost: String = "",
    val pin: Int? = null,
    val preference: TransportPreference = TransportPreference.AUTO,
    val scale: TempScale = TempScale.FAHRENHEIT
)

data class RestTimerState(
    val endEpochMs: Long = 0L,
    val label: String = ""
)
