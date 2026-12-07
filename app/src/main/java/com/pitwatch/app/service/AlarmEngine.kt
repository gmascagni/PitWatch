package com.pitwatch.app.service

import com.pitwatch.app.data.AlarmSettings
import com.pitwatch.app.protocol.TempScale
import com.pitwatch.app.protocol.TemperatureUnits
import com.pitwatch.app.transport.ConnectionStage
import com.pitwatch.app.transport.ControllerSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AlarmSeverity {
    APPROACH,
    CRITICAL
}

enum class AlarmCategory {
    PIT_LOW,
    PIT_HIGH,
    MEAT_APPROACH,
    MEAT_DONE,
    CONNECTION_LOST,
    LID_OPEN_EXTENDED,
    HARDWARE_ALERT,
    REST_COMPLETE,
    TEST_ALARM
}

data class ActiveAlarm(
    val key: String,
    val category: AlarmCategory,
    val severity: AlarmSeverity,
    val title: String,
    val message: String,
    val triggeredAtMs: Long,
    val probeIndex: Int? = null
)

class AlarmEngine(
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() }
) {
    private val lock = Any()
    private val _activeAlarms = MutableStateFlow<List<ActiveAlarm>>(emptyList())
    val activeAlarms: StateFlow<List<ActiveAlarm>> = _activeAlarms.asStateFlow()

    private val snoozedUntilMs = mutableMapOf<String, Long>()
    private val acknowledgedKeys = mutableSetOf<String>()
    private val activeKeyTimestamps = mutableMapOf<String, Long>()
    private val manualAlerts = mutableMapOf<String, ActiveAlarm>()

    private var lidOpenedSinceMs: Long? = null
    private var everReceivedTelemetryInSession: Boolean = false
    private var monitoringArmedAtMs: Long = 0L

    fun armSession(nowMs: Long = nowMsProvider()) {
        synchronized(lock) {
            monitoringArmedAtMs = nowMs
            everReceivedTelemetryInSession = false
        }
    }

    fun disarmSession() {
        synchronized(lock) {
            monitoringArmedAtMs = 0L
            everReceivedTelemetryInSession = false
            lidOpenedSinceMs = null
            manualAlerts.clear()
            snoozedUntilMs.clear()
            acknowledgedKeys.clear()
            activeKeyTimestamps.clear()
            _activeAlarms.value = emptyList()
        }
    }

    fun evaluate(
        snapshot: ControllerSnapshot,
        settings: AlarmSettings,
        scale: TempScale = snapshot.scale,
        hasActiveCook: Boolean = false,
        isRamping: Boolean = false,
        effectivePitTargetWire: Int? = null
    ) {
        synchronized(lock) {
            val now = nowMsProvider()
            if (!settings.monitoringEnabled) {
                lidOpenedSinceMs = null
                snoozedUntilMs.entries.removeAll { it.value <= now }
                manualAlerts.keys.removeAll { acknowledgedKeys.contains(it) }
                _activeAlarms.value = manualAlerts.values
                    .filter { it.category == AlarmCategory.TEST_ALARM || it.category == AlarmCategory.REST_COMPLETE }
                    .filterNot { isSuppressed(it.key, now) }
                    .sortedBy { if (it.severity == AlarmSeverity.CRITICAL) 0 else 1 }
                return
            }

            val lastPacketTs = if (snapshot.lastPacketElapsedMs > 0L) {
                snapshot.lastPacketElapsedMs
            } else {
                snapshot.lastPacketReceivedMs
            }
            if (lastPacketTs > 0L) {
                everReceivedTelemetryInSession = true
            }

            if (snapshot.lidOpen) {
                if (lidOpenedSinceMs == null) lidOpenedSinceMs = now
            } else {
                lidOpenedSinceMs = null
            }

            val candidates = mutableListOf<ActiveAlarm>()
            val hysteresisWire = TemperatureUnits.deltaFahrenheitToWire(4)

            // 1. Lid-open suppression & extended lid-open alert
            val lidOpenElapsedSec = lidOpenedSinceMs?.let { ((now - it) / 1000L).toInt() } ?: 0
            val suppressPit = settings.suppressPitDuringLidOpen &&
                snapshot.lidOpen &&
                lidOpenElapsedSec < settings.lidOpenGraceSec

            if (snapshot.lidOpen && lidOpenElapsedSec >= settings.lidOpenMaxAlertSec) {
                candidates += makeCandidate(
                    key = "lid_open_extended",
                    category = AlarmCategory.LID_OPEN_EXTENDED,
                    severity = AlarmSeverity.CRITICAL,
                    title = "Lid Left Open",
                    message = "Smoker lid has been open for ${lidOpenElapsedSec / 60}m ${lidOpenElapsedSec % 60}s.",
                    now = now
                )
            } else {
                clearAcked("lid_open_extended")
            }

            // 2. Pit High / Low excursion checks (adapting low limit when Auto Slow-Down is cooling toward Keep Warm)
            val pit = snapshot.pitWire
            val effectivePitLowWire = if (isRamping && effectivePitTargetWire != null) {
                minOf(
                    settings.pitLowWire,
                    effectivePitTargetWire - TemperatureUnits.deltaFahrenheitToWire(20)
                )
            } else {
                settings.pitLowWire
            }

            if (!settings.pitAlarmEnabled) {
                clearAcked("pit_low")
                clearAcked("pit_high")
            } else if (TemperatureUnits.isValidReading(pit) && !suppressPit) {
                if (pit < effectivePitLowWire) {
                    candidates += makeCandidate(
                        key = "pit_low",
                        category = AlarmCategory.PIT_LOW,
                        severity = AlarmSeverity.CRITICAL,
                        title = "Pit Temp Too Low",
                        message = "Pit dropped to ${TemperatureUnits.formatWireTemp(pit, scale, true)} " +
                            "(min ${TemperatureUnits.formatWireTemp(effectivePitLowWire, scale, true)}).",
                        now = now
                    )
                } else if (pit > effectivePitLowWire + hysteresisWire) {
                    clearAcked("pit_low")
                }

                if (pit > settings.pitHighWire) {
                    candidates += makeCandidate(
                        key = "pit_high",
                        category = AlarmCategory.PIT_HIGH,
                        severity = AlarmSeverity.CRITICAL,
                        title = "Pit Temp Too High",
                        message = "Pit spiked to ${TemperatureUnits.formatWireTemp(pit, scale, true)} " +
                            "(max ${TemperatureUnits.formatWireTemp(settings.pitHighWire, scale, true)}).",
                        now = now
                    )
                } else if (pit < settings.pitHighWire - hysteresisWire) {
                    clearAcked("pit_high")
                }
            }

            // 3. Meat Probe Approach & Completion Alarms (Probes 1..3)
            for (probeCfg in settings.probes) {
                val idx = probeCfg.probeIndex
                val doneKey = "meat_done_$idx"
                val approachKey = "meat_approach_$idx"
                val reading = snapshot.meatWire(idx)

                if (!probeCfg.enabled || !TemperatureUnits.isValidReading(reading)) {
                    clearAcked(doneKey)
                    clearAcked(approachKey)
                    continue
                }

                if (reading >= probeCfg.targetWire) {
                    clearAcked(approachKey)
                    candidates += makeCandidate(
                        key = doneKey,
                        category = AlarmCategory.MEAT_DONE,
                        severity = AlarmSeverity.CRITICAL,
                        title = "${probeCfg.label} Hit Target!",
                        message = "${probeCfg.label} reached ${TemperatureUnits.formatWireTemp(reading, scale, true)} " +
                            "(target ${TemperatureUnits.formatWireTemp(probeCfg.targetWire, scale, true)}).",
                        now = now,
                        probeIndex = idx
                    )
                } else {
                    if (reading < probeCfg.targetWire - hysteresisWire) {
                        clearAcked(doneKey)
                    }
                    val approachThreshold = probeCfg.targetWire - probeCfg.approachDeltaWire
                    if (probeCfg.approachDeltaWire > 0 && reading >= approachThreshold) {
                        candidates += makeCandidate(
                            key = approachKey,
                            category = AlarmCategory.MEAT_APPROACH,
                            severity = AlarmSeverity.APPROACH,
                            title = "${probeCfg.label} Approaching Target",
                            message = "${probeCfg.label} at ${TemperatureUnits.formatWireTemp(reading, scale, true)} — " +
                                "close to ${TemperatureUnits.formatWireTemp(probeCfg.targetWire, scale, true)} target.",
                            now = now,
                            probeIndex = idx
                        )
                    } else if (reading < approachThreshold - hysteresisWire) {
                        clearAcked(approachKey)
                    }
                }
            }

            // 4. Connection-Loss Watchdog (> N seconds without updates after connected / receiving live data)
            val shouldCheckWatchdog = settings.watchdogEnabled &&
                (everReceivedTelemetryInSession || snapshot.connectionStage == ConnectionStage.CONNECTED ||
                    (hasActiveCook && lastPacketTs > 0L))
            val lastPacketAgeSec = if (lastPacketTs > 0L) {
                ((now - lastPacketTs) / 1000L).toInt().coerceAtLeast(0)
            } else if (monitoringArmedAtMs > 0L) {
                ((now - monitoringArmedAtMs) / 1000L).toInt().coerceAtLeast(0)
            } else {
                0
            }

            if (shouldCheckWatchdog && lastPacketAgeSec > settings.watchdogTimeoutSec) {
                val mins = lastPacketAgeSec / 60
                val secs = lastPacketAgeSec % 60
                val ageText = if (mins > 0 && secs == 0) "${mins}m" else if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
                candidates += makeCandidate(
                    key = "watchdog_disconnect",
                    category = AlarmCategory.CONNECTION_LOST,
                    severity = AlarmSeverity.CRITICAL,
                    title = "EGG Genius Signal Lost",
                    message = "No update received from your EGG Genius for $ageText.",
                    now = now
                )
            } else {
                clearAcked("watchdog_disconnect")
            }

            // Expire elapsed snoozes
            snoozedUntilMs.entries.removeAll { it.value <= now }

            // Purge acknowledged manual alerts while preserving snoozed manual alerts so they resurface
            manualAlerts.keys.removeAll { acknowledgedKeys.contains(it) }

            val combinedAll = (candidates + manualAlerts.values).distinctBy { it.key }
            activeKeyTimestamps.keys.retainAll(combinedAll.map { it.key }.toSet())

            // Filter suppressed alarms atomically before publishing so _activeAlarms never flickers
            _activeAlarms.value = combinedAll
                .filterNot { isSuppressed(it.key, now) }
                .sortedBy { if (it.severity == AlarmSeverity.CRITICAL) 0 else 1 }
        }
    }

    fun pushHardwareAlert(key: String, title: String, message: String, probeIndex: Int? = null) {
        synchronized(lock) {
            val now = nowMsProvider()
            acknowledgedKeys.remove(key)
            snoozedUntilMs.remove(key)
            val alarm = makeCandidate(
                key = key,
                category = AlarmCategory.HARDWARE_ALERT,
                severity = AlarmSeverity.CRITICAL,
                title = title,
                message = message,
                now = now,
                probeIndex = probeIndex
            )
            manualAlerts[key] = alarm
            _activeAlarms.value = (_activeAlarms.value.filterNot { it.key == key } + alarm)
                .sortedBy { if (it.severity == AlarmSeverity.CRITICAL) 0 else 1 }
        }
    }

    fun triggerTestAlarm() {
        synchronized(lock) {
            val now = nowMsProvider()
            val key = "test_alarm"
            acknowledgedKeys.remove(key)
            snoozedUntilMs.remove(key)
            val alarm = ActiveAlarm(
                key = key,
                category = AlarmCategory.TEST_ALARM,
                severity = AlarmSeverity.CRITICAL,
                title = "PitWatch Test Alarm",
                message = "Your alarm sound and screen alert are working.",
                triggeredAtMs = now
            )
            manualAlerts[key] = alarm
            _activeAlarms.value = (_activeAlarms.value.filterNot { it.key == key } + alarm)
                .sortedBy { if (it.severity == AlarmSeverity.CRITICAL) 0 else 1 }
        }
    }

    fun pushRestCompleteAlert(label: String) {
        synchronized(lock) {
            val now = nowMsProvider()
            val key = "rest_complete"
            acknowledgedKeys.remove(key)
            snoozedUntilMs.remove(key)
            val alarm = ActiveAlarm(
                key = key,
                category = AlarmCategory.REST_COMPLETE,
                severity = AlarmSeverity.CRITICAL,
                title = "Rest Complete — Time to Slice!",
                message = "${label.ifBlank { "Cook" }} rest timer has finished.",
                triggeredAtMs = now
            )
            manualAlerts[key] = alarm
            _activeAlarms.value = (_activeAlarms.value.filterNot { it.key == key } + alarm)
                .sortedBy { if (it.severity == AlarmSeverity.CRITICAL) 0 else 1 }
        }
    }

    fun acknowledgeAll() {
        synchronized(lock) {
            val current = _activeAlarms.value
            current.forEach {
                acknowledgedKeys.add(it.key)
                snoozedUntilMs.remove(it.key)
                manualAlerts.remove(it.key)
            }
            _activeAlarms.value = emptyList()
        }
    }

    fun snoozeAll(minutes: Int) {
        synchronized(lock) {
            val until = nowMsProvider() + minutes * 60_000L
            _activeAlarms.value.forEach { snoozedUntilMs[it.key] = until }
            _activeAlarms.value = emptyList()
        }
    }

    private fun makeCandidate(
        key: String,
        category: AlarmCategory,
        severity: AlarmSeverity,
        title: String,
        message: String,
        now: Long,
        probeIndex: Int? = null
    ): ActiveAlarm {
        val firstSeen = activeKeyTimestamps.getOrPut(key) { now }
        return ActiveAlarm(
            key = key,
            category = category,
            severity = severity,
            title = title,
            message = message,
            triggeredAtMs = firstSeen,
            probeIndex = probeIndex
        )
    }

    private fun isSuppressed(key: String, now: Long): Boolean {
        val snoozed = (snoozedUntilMs[key] ?: 0L) > now
        return snoozed || acknowledgedKeys.contains(key)
    }

    private fun clearAcked(key: String) {
        acknowledgedKeys.remove(key)
        activeKeyTimestamps.remove(key)
    }

    /**
     * Kept for caller compatibility; [evaluate] already filters atomically under [lock].
     */
    fun evaluateFiltered(
        snapshot: ControllerSnapshot,
        settings: AlarmSettings,
        scale: TempScale = snapshot.scale,
        hasActiveCook: Boolean = false,
        isRamping: Boolean = false,
        effectivePitTargetWire: Int? = null
    ) {
        evaluate(snapshot, settings, scale, hasActiveCook, isRamping, effectivePitTargetWire)
    }
}
