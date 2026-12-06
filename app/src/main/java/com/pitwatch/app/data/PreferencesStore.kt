package com.pitwatch.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pitwatch.app.protocol.MeatAlarmAction
import com.pitwatch.app.protocol.TempScale
import com.pitwatch.app.protocol.TemperatureUnits
import com.pitwatch.app.transport.TransportPreference
import com.pitwatch.app.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.pitWatchDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "pitwatch_prefs",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

class PreferencesStore(private val context: Context) {

    val savedDeviceConfig: Flow<SavedDeviceConfig> = context.pitWatchDataStore.data.map { p ->
        SavedDeviceConfig(
            deviceId = p[KEY_DEVICE_ID] ?: 0,
            bleAddress = p[KEY_BLE_ADDRESS].orEmpty(),
            lanHost = p[KEY_LAN_HOST].orEmpty(),
            pin = p[KEY_PIN]?.takeIf { it > 0 },
            preference = p[KEY_TRANSPORT_PREF]?.let { name ->
                TransportPreference.entries.firstOrNull { it.name == name }
            } ?: TransportPreference.AUTO,
            scale = TempScale.fromWire(p[KEY_SCALE])
        )
    }

    val alarmSettings: Flow<AlarmSettings> = context.pitWatchDataStore.data.map { p -> readAlarmSettings(p) }

    private fun readAlarmSettings(p: Preferences): AlarmSettings {
        fun readProbe(idx: Int, defaultName: String, defaultEnabled: Boolean): ProbeAlarmConfig {
            val suffix = "_$idx"
            val rawAction = p[stringPreferencesKey("probe_action$suffix")]
            val action = if (rawAction != null) {
                MeatAlarmAction.fromWire(rawAction)
            } else if (defaultEnabled) {
                MeatAlarmAction.ON
            } else {
                MeatAlarmAction.OFF
            }
            return ProbeAlarmConfig(
                probeIndex = idx,
                label = p[stringPreferencesKey("probe_label$suffix")] ?: defaultName,
                enabled = p[booleanPreferencesKey("probe_enabled$suffix")] ?: defaultEnabled,
                targetWire = p[intPreferencesKey("probe_target$suffix")]
                    ?: TemperatureUnits.fahrenheitToWire(203),
                approachDeltaWire = p[intPreferencesKey("probe_approach$suffix")]
                    ?: TemperatureUnits.deltaFahrenheitToWire(5),
                warmHoldWire = p[intPreferencesKey("probe_warm$suffix")]
                    ?: TemperatureUnits.fahrenheitToWire(165),
                action = action
            )
        }

        return AlarmSettings(
            monitoringEnabled = p[KEY_ALARM_MONITORING] ?: true,
            pitAlarmEnabled = p[KEY_PIT_ALARM_ENABLED] ?: true,
            pitLowWire = p[KEY_PIT_LOW_WIRE] ?: TemperatureUnits.fahrenheitToWire(205),
            pitHighWire = p[KEY_PIT_HIGH_WIRE] ?: TemperatureUnits.fahrenheitToWire(260),
            suppressPitDuringLidOpen = p[KEY_SUPPRESS_LID] ?: true,
            lidOpenGraceSec = p[KEY_LID_GRACE_SEC] ?: 240,
            lidOpenMaxAlertSec = p[KEY_LID_MAX_ALERT_SEC] ?: 360,
            watchdogEnabled = p[KEY_WATCHDOG_ENABLED] ?: true,
            watchdogTimeoutSec = p[KEY_WATCHDOG_TIMEOUT_SEC] ?: 60,
            overrideSilentMode = p[KEY_OVERRIDE_SILENT] ?: true,
            alarmSoundUri = p[KEY_ALARM_URI],
            alarmSoundTitle = p[KEY_ALARM_TITLE] ?: "System Default Alarm",
            probes = listOf(
                readProbe(1, ProbeAlarmConfig.defaultLabel(1), true),
                readProbe(2, ProbeAlarmConfig.defaultLabel(2), false),
                readProbe(3, ProbeAlarmConfig.defaultLabel(3), false)
            )
        )
    }

    val rampConfig: Flow<RampModeConfig> = context.pitWatchDataStore.data.map { p ->
        RampModeConfig(
            enabled = p[KEY_RAMP_ENABLED] ?: false,
            controlProbeIndex = p[KEY_RAMP_PROBE] ?: 1,
            startDeltaWire = p[KEY_RAMP_DELTA] ?: TemperatureUnits.deltaFahrenheitToWire(20),
            holdPitWire = p[KEY_RAMP_HOLD_WIRE] ?: TemperatureUnits.fahrenheitToWire(175),
            stepQuantumWire = p[KEY_RAMP_QUANTUM] ?: TemperatureUnits.deltaFahrenheitToWire(5)
        )
    }

    val themeMode: Flow<AppThemeMode> = context.pitWatchDataStore.data.map { p ->
        AppThemeMode.fromWire(p[KEY_THEME_MODE])
    }

    val restTimer: Flow<RestTimerState> = context.pitWatchDataStore.data.map { p ->
        RestTimerState(
            endEpochMs = p[KEY_REST_END_MS] ?: 0L,
            label = p[KEY_REST_LABEL].orEmpty()
        )
    }

    suspend fun updateDeviceConfig(transform: (SavedDeviceConfig) -> SavedDeviceConfig) {
        context.pitWatchDataStore.edit { p ->
            val current = SavedDeviceConfig(
                deviceId = p[KEY_DEVICE_ID] ?: 0,
                bleAddress = p[KEY_BLE_ADDRESS].orEmpty(),
                lanHost = p[KEY_LAN_HOST].orEmpty(),
                pin = p[KEY_PIN]?.takeIf { it > 0 },
                preference = p[KEY_TRANSPORT_PREF]?.let { name ->
                    TransportPreference.entries.firstOrNull { it.name == name }
                } ?: TransportPreference.AUTO,
                scale = TempScale.fromWire(p[KEY_SCALE])
            )
            val next = transform(current)
            p[KEY_DEVICE_ID] = next.deviceId
            p[KEY_BLE_ADDRESS] = next.bleAddress
            p[KEY_LAN_HOST] = next.lanHost
            if (next.pin != null && next.pin > 0) p[KEY_PIN] = next.pin else p.remove(KEY_PIN)
            p[KEY_TRANSPORT_PREF] = next.preference.name
            p[KEY_SCALE] = next.scale.wireValue
        }
    }

    suspend fun updateAlarmSettings(transform: (AlarmSettings) -> AlarmSettings): AlarmSettings {
        var result = AlarmSettings()
        context.pitWatchDataStore.edit { p ->
            val current = readAlarmSettings(p)
            val next = transform(current)
            result = next
            writeAlarmSettings(p, next)
        }
        return result
    }

    suspend fun saveAlarmSettings(settings: AlarmSettings) {
        context.pitWatchDataStore.edit { p ->
            writeAlarmSettings(p, settings)
        }
    }

    private fun writeAlarmSettings(p: androidx.datastore.preferences.core.MutablePreferences, settings: AlarmSettings) {
        p[KEY_ALARM_MONITORING] = settings.monitoringEnabled
        p[KEY_PIT_ALARM_ENABLED] = settings.pitAlarmEnabled
        p[KEY_PIT_LOW_WIRE] = settings.pitLowWire
        p[KEY_PIT_HIGH_WIRE] = settings.pitHighWire
        p[KEY_SUPPRESS_LID] = settings.suppressPitDuringLidOpen
        p[KEY_LID_GRACE_SEC] = settings.lidOpenGraceSec
        p[KEY_LID_MAX_ALERT_SEC] = settings.lidOpenMaxAlertSec
        p[KEY_WATCHDOG_ENABLED] = settings.watchdogEnabled
        p[KEY_WATCHDOG_TIMEOUT_SEC] = settings.watchdogTimeoutSec
        p[KEY_OVERRIDE_SILENT] = settings.overrideSilentMode
        if (settings.alarmSoundUri != null) {
            p[KEY_ALARM_URI] = settings.alarmSoundUri
        } else {
            p.remove(KEY_ALARM_URI)
        }
        p[KEY_ALARM_TITLE] = settings.alarmSoundTitle

        settings.probes.forEach { probe ->
            val suffix = "_${probe.probeIndex}"
            p[stringPreferencesKey("probe_label$suffix")] = probe.label
            p[booleanPreferencesKey("probe_enabled$suffix")] = probe.enabled
            p[intPreferencesKey("probe_target$suffix")] = probe.targetWire
            p[intPreferencesKey("probe_approach$suffix")] = probe.approachDeltaWire
            p[intPreferencesKey("probe_warm$suffix")] = probe.warmHoldWire
            p[stringPreferencesKey("probe_action$suffix")] = probe.action.wireValue
        }
    }

    suspend fun migrateLegacyProbeDefaultsIfNeeded() {
        context.pitWatchDataStore.edit { p ->
            if (p[KEY_MIGRATED_PROBE_DEFAULTS] == true) return@edit
            listOf(
                1 to setOf("Brisket Point", "Meat Probe 1"),
                2 to setOf("Brisket Flat", "Meat Probe 2"),
                3 to setOf("Spare Probe", "Meat Probe 3")
            ).forEach { (idx, legacySet) ->
                val key = stringPreferencesKey("probe_label_$idx")
                val existing = p[key]
                if (existing != null && legacySet.any { it.equals(existing, ignoreCase = true) }) {
                    p[key] = ProbeAlarmConfig.defaultLabel(idx)
                }
            }
            p[KEY_MIGRATED_PROBE_DEFAULTS] = true
        }
    }

    suspend fun saveRampConfig(config: RampModeConfig) {
        context.pitWatchDataStore.edit { p ->
            p[KEY_RAMP_ENABLED] = config.enabled
            p[KEY_RAMP_PROBE] = config.controlProbeIndex
            p[KEY_RAMP_DELTA] = config.startDeltaWire
            p[KEY_RAMP_HOLD_WIRE] = config.holdPitWire
            p[KEY_RAMP_QUANTUM] = config.stepQuantumWire
        }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.pitWatchDataStore.edit { p ->
            p[KEY_THEME_MODE] = mode.wire
        }
    }

    suspend fun setRestTimer(endEpochMs: Long, label: String) {
        context.pitWatchDataStore.edit { p ->
            p[KEY_REST_END_MS] = endEpochMs
            p[KEY_REST_LABEL] = label
        }
    }

    suspend fun clearRestTimer() {
        context.pitWatchDataStore.edit { p ->
            p.remove(KEY_REST_END_MS)
            p.remove(KEY_REST_LABEL)
        }
    }

    companion object {
        private val KEY_DEVICE_ID = intPreferencesKey("device_id")
        private val KEY_BLE_ADDRESS = stringPreferencesKey("ble_address")
        private val KEY_LAN_HOST = stringPreferencesKey("lan_host")
        private val KEY_PIN = intPreferencesKey("device_pin")
        private val KEY_TRANSPORT_PREF = stringPreferencesKey("transport_pref")
        private val KEY_SCALE = stringPreferencesKey("temp_scale")

        private val KEY_ALARM_MONITORING = booleanPreferencesKey("alarm_monitoring")
        private val KEY_PIT_ALARM_ENABLED = booleanPreferencesKey("pit_alarm_enabled")
        private val KEY_PIT_LOW_WIRE = intPreferencesKey("pit_low_wire")
        private val KEY_PIT_HIGH_WIRE = intPreferencesKey("pit_high_wire")
        private val KEY_SUPPRESS_LID = booleanPreferencesKey("suppress_lid")
        private val KEY_LID_GRACE_SEC = intPreferencesKey("lid_grace_sec")
        private val KEY_LID_MAX_ALERT_SEC = intPreferencesKey("lid_max_alert_sec")
        private val KEY_WATCHDOG_ENABLED = booleanPreferencesKey("watchdog_enabled")
        private val KEY_WATCHDOG_TIMEOUT_SEC = intPreferencesKey("watchdog_timeout_sec")
        private val KEY_OVERRIDE_SILENT = booleanPreferencesKey("override_silent")
        private val KEY_ALARM_URI = stringPreferencesKey("alarm_uri")
        private val KEY_ALARM_TITLE = stringPreferencesKey("alarm_title")

        private val KEY_RAMP_ENABLED = booleanPreferencesKey("ramp_enabled")
        private val KEY_RAMP_PROBE = intPreferencesKey("ramp_probe")
        private val KEY_RAMP_DELTA = intPreferencesKey("ramp_delta")
        private val KEY_RAMP_HOLD_WIRE = intPreferencesKey("ramp_hold_wire")
        private val KEY_RAMP_QUANTUM = intPreferencesKey("ramp_quantum")
        private val KEY_MIGRATED_PROBE_DEFAULTS = booleanPreferencesKey("migrated_probe_defaults_v2")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_REST_END_MS = longPreferencesKey("rest_timer_end_ms")
        private val KEY_REST_LABEL = stringPreferencesKey("rest_timer_label")
    }
}
