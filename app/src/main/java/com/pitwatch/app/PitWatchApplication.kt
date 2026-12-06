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
import com.pitwatch.app.data.CookRepository
import com.pitwatch.app.data.PitWatchDatabase
import com.pitwatch.app.data.PreferencesStore
import com.pitwatch.app.service.AlarmAudioPlayer
import com.pitwatch.app.service.AlarmEngine
import com.pitwatch.app.service.CookMonitorService
import com.pitwatch.app.service.RampModeController
import com.pitwatch.app.transport.ConnectionStage
import com.pitwatch.app.transport.DualTransportManager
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
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database by lazy { PitWatchDatabase.getInstance(this) }
    val preferencesStore by lazy { PreferencesStore(this) }
    val cookRepository by lazy { CookRepository(this, database.dao()) }
    val transportManager by lazy { DualTransportManager(this) }
    val alarmEngine by lazy { AlarmEngine { SystemClock.elapsedRealtime() } }
    val rampModeController by lazy { RampModeController() }
    val alarmAudioPlayer by lazy { AlarmAudioPlayer(this) }

    internal val _isDozeProtectionActive = MutableStateFlow(false)
    val isDozeProtectionActive: StateFlow<Boolean> = _isDozeProtectionActive.asStateFlow()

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
            transportManager.setPreference(saved.preference)
        }

        // Automatically arm Doze protection when connected/cooking, and stop on intentional disconnect
        appScope.launch {
            combine(
                transportManager.snapshot,
                cookRepository.activeSession,
                alarmEngine.activeAlarms
            ) { snap, activeSess, activeAlarms ->
                Triple(snap.connectionStage, activeSess != null, activeAlarms.isNotEmpty())
            }
                .distinctUntilChanged()
                .collect { (stage, hasActiveCook, hasActiveAlarm) ->
                    if (stage == ConnectionStage.CONNECTED || hasActiveCook || hasActiveAlarm) {
                        ensureMonitorServiceRunning()
                    } else if (stage == ConnectionStage.DISCONNECTED &&
                        transportManager.isIntentionalDisconnect
                    ) {
                        stopMonitorService()
                    }
                }
        }
    }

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
            "Live Smoker Telemetry",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Persistent pit temperature, probe readouts, and connection status."
            setShowBadge(false)
        }

        nm.deleteNotificationChannel("pitwatch_critical_alarm")

        val criticalChannel = NotificationChannel(
            CHANNEL_CRITICAL_ALARM,
            "Critical Pit & Meat Alarms",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "High-priority Doze-bypass audible alarms for pit excursions, targets, and disconnects."
            enableVibration(true)
            setBypassDnd(true)
            // AlarmAudioPlayer manages looping USAGE_ALARM audio directly so Ack stops sound immediately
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
