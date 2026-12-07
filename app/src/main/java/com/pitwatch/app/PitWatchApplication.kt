package com.pitwatch.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.pitwatch.app.data.AlarmSettings
import com.pitwatch.app.data.CookRepository
import com.pitwatch.app.data.PitWatchDatabase
import com.pitwatch.app.data.PreferencesStore
import com.pitwatch.app.service.AlarmAudioPlayer
import com.pitwatch.app.service.AlarmEngine
import com.pitwatch.app.service.CookMonitorService
import com.pitwatch.app.service.RampModeController
import com.pitwatch.app.transport.ConnectionStage
import com.pitwatch.app.transport.DualTransportManager
import com.pitwatch.app.transport.TransportPreference
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class PitWatchApplication : Application() {
    private val exceptionHandler = CoroutineExceptionHandler { _, _ -> }
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + exceptionHandler)

    val database by lazy { PitWatchDatabase.getInstance(this) }
    val preferencesStore by lazy { PreferencesStore(this) }
    val cookRepository by lazy { CookRepository(this, database.dao()) }
    val transportManager by lazy { DualTransportManager(this) }
    val alarmEngine by lazy { AlarmEngine { SystemClock.elapsedRealtime() } }
    val rampModeController by lazy { RampModeController() }
    val alarmAudioPlayer by lazy { AlarmAudioPlayer(this) }

    internal val _isDozeProtectionActive = MutableStateFlow(false)
    val isDozeProtectionActive: StateFlow<Boolean> = _isDozeProtectionActive.asStateFlow()

    private val _latestAlarmSettings = MutableStateFlow(AlarmSettings())
    val latestAlarmSettings: StateFlow<AlarmSettings> = _latestAlarmSettings.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()

        appScope.launch {
            preferencesStore.migrateLegacyProbeDefaultsIfNeeded()
            val saved = preferencesStore.savedDeviceConfig.first()
            transportManager.restoreSavedTarget(
                bleAddress = saved.bleAddress,
                lanHost = saved.lanHost,
                pin = saved.pin,
                deviceId = saved.deviceId
            )
            transportManager.setDisplayScale(saved.scale)
            // Don't silently launch Demo Mode on cold startup
            val bootPref = if (saved.preference == TransportPreference.SIMULATOR) {
                TransportPreference.AUTO
            } else {
                saved.preference
            }
            transportManager.setPreference(bootPref)
        }

        appScope.launch {
            preferencesStore.alarmSettings.collect { cfg ->
                _latestAlarmSettings.value = cfg
            }
        }

        // Automatically arm Overnight Guard when connected, cooking, resting, or alerting
        appScope.launch {
            combine(
                transportManager.snapshot,
                cookRepository.activeSession,
                alarmEngine.activeAlarms,
                preferencesStore.restTimer
            ) { snap, activeSess, activeAlarms, restTimer ->
                val hasRest = restTimer.endEpochMs > System.currentTimeMillis()
                MonitorServiceDemand(
                    stage = snap.connectionStage,
                    shouldRun = snap.connectionStage == ConnectionStage.CONNECTED ||
                        activeSess != null ||
                        activeAlarms.isNotEmpty() ||
                        hasRest
                )
            }
                .distinctUntilChanged()
                .collect { demand ->
                    if (demand.shouldRun) {
                        ensureMonitorServiceRunning()
                    } else if (demand.stage == ConnectionStage.DISCONNECTED &&
                        transportManager.isIntentionalDisconnect
                    ) {
                        stopMonitorService()
                    }
                }
        }
    }

    private data class MonitorServiceDemand(
        val stage: ConnectionStage,
        val shouldRun: Boolean
    )

    fun ensureMonitorServiceRunning() {
        runCatching {
            ContextCompat.startForegroundService(this, Intent(this, CookMonitorService::class.java))
        }
    }

    fun stopMonitorService() {
        if (!_isDozeProtectionActive.value) return
        _isDozeProtectionActive.value = false
        runCatching {
            stopService(Intent(this, CookMonitorService::class.java))
        }
    }

    private fun createNotificationChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val liveChannel = NotificationChannel(
            CHANNEL_LIVE_MONITOR,
            "Live Cook Status",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows your live dome temperature, meat probes, and connection status."
            setShowBadge(false)
        }

        nm.deleteNotificationChannel("pitwatch_critical_alarm")

        val criticalChannel = NotificationChannel(
            CHANNEL_CRITICAL_ALARM,
            "Critical Overnight Alarms",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Loud alarms if your fire gets too hot or cold, food is ready, or your EGG Genius loses signal."
            enableVibration(true)
            setBypassDnd(true)
            // AlarmAudioPlayer manages looping USAGE_ALARM audio directly so Silence stops sound immediately
            setSound(null, null)
        }

        val approachSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val approachChannel = NotificationChannel(
            CHANNEL_APPROACH_ALERT,
            "Early Heads-Up Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Audible heads-up notifications when food is approaching target temperature."
            enableVibration(true)
            setSound(
                approachSound,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
        }

        nm.createNotificationChannel(liveChannel)
        nm.createNotificationChannel(criticalChannel)
        nm.createNotificationChannel(approachChannel)
    }

    companion object {
        const val CHANNEL_LIVE_MONITOR = "pitwatch_live_monitor"
        const val CHANNEL_CRITICAL_ALARM = "pitwatch_critical_alarm_v2"
        const val CHANNEL_APPROACH_ALERT = "pitwatch_approach_alert"
    }
}
