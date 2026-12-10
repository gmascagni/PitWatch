package com.pitwatch.app.service

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.pitwatch.app.MainActivity
import com.pitwatch.app.PitWatchApplication
import com.pitwatch.app.R
import com.pitwatch.app.data.AlarmSettings
import com.pitwatch.app.data.RampModeConfig
import com.pitwatch.app.data.RestTimerState
import com.pitwatch.app.protocol.ControllerEvent
import com.pitwatch.app.protocol.TemperatureUnits
import com.pitwatch.app.transport.ConnectionStage
import com.pitwatch.app.transport.ControllerSnapshot
import com.pitwatch.app.widget.PitWatchWidgetProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service keeping BLE GATT / Local MQTT sessions alive, recording cook telemetry,
 * running Ramp Mode step-downs, and enforcing Doze-resilient critical alarms across 12-18h cooks.
 */
class CookMonitorService : LifecycleService() {
    private val app by lazy { application as PitWatchApplication }
    private val notificationManager by lazy {
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }
    private val alarmManager by lazy {
        getSystemService(Context.ALARM_SERVICE) as AlarmManager
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var lastAlertSignatureDispatched: String? = null
    private var latestSettings = AlarmSettings()
    private var latestRamp = RampModeConfig()

    @Volatile
    private var latestRestTimer = RestTimerState()

    @Volatile
    private var hasActiveCook: Boolean = false

    @Volatile
    private var lastIsRamping: Boolean = false

    @Volatile
    private var lastRampedTargetWire: Int? = null

    private var lastLiveNotifKey: String = ""
    private var lastLiveUrgentKey: String = ""
    private var lastLiveNotifElapsedMs: Long = 0L
    private var lastWidgetUpdateElapsedMs: Long = 0L
    private var lastWidgetStateKey: String = ""

    override fun onCreate() {
        super.onCreate()
        startForegroundSafe(app.transportManager.snapshot.value)
        app.alarmEngine.armSession()

        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PitWatch:MonitorLock")?.apply {
            setReferenceCounted(false)
        }
        renewWakeLockIfNeeded(app.transportManager.snapshot.value)

        lifecycleScope.launch {
            app.cookRepository.activeSession.collect { sess ->
                hasActiveCook = (sess != null)
            }
        }

        lifecycleScope.launch {
            app.preferencesStore.restTimer.collect { rt ->
                latestRestTimer = rt
            }
        }

        lifecycleScope.launch {
            combine(
                app.transportManager.snapshot,
                app.preferencesStore.alarmSettings,
                app.preferencesStore.rampConfig
            ) { snap, alarmCfg, rampCfg ->
                Triple(snap, alarmCfg, rampCfg)
            }.collectLatest { (snap, alarmCfg, rampCfg) ->
                latestSettings = alarmCfg
                latestRamp = rampCfg
                evaluateState(snap, alarmCfg, rampCfg)
                updateLiveNotificationIfNeeded(snap)
            }
        }

        // Listen for controller-pushed hardware events & alarms
        lifecycleScope.launch {
            app.transportManager.events.collect { event ->
                when (event) {
                    is ControllerEvent.TempsFrame -> {
                        val snap = app.transportManager.snapshot.value
                        app.cookRepository.recordTelemetryIfNeeded(event, snap.lidOpen)
                    }
                    is ControllerEvent.AuthStatus -> {
                        if (event.pin > 1) {
                            app.preferencesStore.updateDeviceConfig { cfg ->
                                cfg.copy(pin = event.pin)
                            }
                        }
                    }
                    is ControllerEvent.DeviceIdentity -> {
                        val newPin = event.pin?.takeIf { it > 1 }
                        val newId = event.deviceId?.takeIf { it > 0 }
                        if (newPin != null || newId != null) {
                            app.preferencesStore.updateDeviceConfig { cfg ->
                                cfg.copy(
                                    pin = newPin ?: cfg.pin,
                                    deviceId = newId ?: cfg.deviceId
                                )
                            }
                        }
                    }
                    is ControllerEvent.NetworkIpStatus -> {
                        val ip = event.ip?.trim()?.takeIf { it.isNotBlank() && it != "0.0.0.0" }
                        if (ip != null) {
                            app.preferencesStore.updateDeviceConfig { cfg ->
                                if (cfg.lanHost == ip) cfg else cfg.copy(lanHost = ip)
                            }
                        }
                    }
                    ControllerEvent.PitAlarmTriggered -> {
                        app.alarmEngine.pushHardwareAlert(
                            key = "hw_pit_alarm",
                            title = "EGG Genius Pit Alert",
                            message = "Your EGG Genius pit temperature alarm went off."
                        )
                        syncAlarmPresentation()
                    }
                    is ControllerEvent.MeatAlarmTriggered -> {
                        val probeLabel = latestSettings.probeConfig(event.sensor)?.label
                            ?: "Probe ${event.sensor}"
                        app.alarmEngine.pushHardwareAlert(
                            key = "hw_meat_alarm_${event.sensor}",
                            title = "$probeLabel Target Reached",
                            message = "Your EGG Genius signaled that $probeLabel is ready.",
                            probeIndex = event.sensor
                        )
                        syncAlarmPresentation()
                    }
                    else -> Unit
                }
            }
        }

        // 1-second evaluation ticker (load initial saved settings before first evaluation)
        lifecycleScope.launch {
            latestSettings = runCatching { app.preferencesStore.alarmSettings.first() }.getOrDefault(latestSettings)
            latestRamp = runCatching { app.preferencesStore.rampConfig.first() }.getOrDefault(latestRamp)
            while (isActive) {
                delay(1_000L)
                val snap = app.transportManager.snapshot.value
                val rest = latestRestTimer
                if (rest.endEpochMs in 1..System.currentTimeMillis()) {
                    latestRestTimer = RestTimerState()
                    app.alarmEngine.pushRestCompleteAlert(rest.label)
                    launch { app.preferencesStore.clearRestTimer() }
                }
                app.alarmEngine.evaluateFiltered(
                    snap,
                    latestSettings,
                    snap.scale,
                    hasActiveCook,
                    isRamping = lastIsRamping,
                    effectivePitTargetWire = lastRampedTargetWire
                )
                syncAlarmPresentation()
            }
        }

        scheduleNextDozeWatchdog()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        WatchdogHandoffLock.release()
        startForegroundSafe(app.transportManager.snapshot.value)
        renewWakeLockIfNeeded(app.transportManager.snapshot.value)

        when (intent?.action) {
            ACTION_ACK_ALARM -> {
                app.alarmEngine.acknowledgeAll()
                app.alarmAudioPlayer.stop()
                notificationManager.cancel(NOTIFICATION_ID_ALARM)
                lastAlertSignatureDispatched = null
                app.transportManager.sendAlarmAck()
            }
            ACTION_SNOOZE_ALARM -> {
                app.alarmEngine.snoozeAll(5)
                app.alarmAudioPlayer.stop()
                notificationManager.cancel(NOTIFICATION_ID_ALARM)
                lastAlertSignatureDispatched = null
            }
            ACTION_TRIGGER_TEST_ALARM -> {
                app.alarmEngine.triggerTestAlarm()
                syncAlarmPresentation()
            }
            ACTION_WATCHDOG_TICK -> {
                val snap = app.transportManager.snapshot.value
                app.alarmEngine.evaluateFiltered(
                    snap,
                    latestSettings,
                    snap.scale,
                    hasActiveCook,
                    isRamping = lastIsRamping,
                    effectivePitTargetWire = lastRampedTargetWire
                )
                syncAlarmPresentation()
                scheduleNextDozeWatchdog()
            }
            ACTION_STOP_SERVICE -> {
                shutdownServiceAndDisconnect()
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        shutdownServiceAndDisconnect()
        super.onTaskRemoved(rootIntent)
    }

    private fun shutdownServiceAndDisconnect() {
        app.transportManager.disconnectAll()
        app.alarmEngine.disarmSession()
        app.alarmAudioPlayer.stop()
        notificationManager.cancel(NOTIFICATION_ID_ALARM)
        notificationManager.cancel(NOTIFICATION_ID_LIVE)
        lastAlertSignatureDispatched = null
        cancelDozeWatchdog()
        releaseWakeLock()
        app._isDozeProtectionActive.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onTimeout(startId: Int) {
        handleServiceTimeout()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        handleServiceTimeout()
    }

    private fun handleServiceTimeout() {
        app.alarmAudioPlayer.stop()
        cancelDozeWatchdog()
        releaseWakeLock()
        app._isDozeProtectionActive.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        app.alarmAudioPlayer.stop()
        cancelDozeWatchdog()
        releaseWakeLock()
        app._isDozeProtectionActive.value = false
        PitWatchWidgetProvider.updateAll(
            this,
            app.transportManager.snapshot.value,
            latestSettings,
            app.alarmEngine.activeAlarms.value.isNotEmpty()
        )
        super.onDestroy()
    }

    private fun renewWakeLockIfNeeded(snap: ControllerSnapshot) {
        val hasActiveRest = latestRestTimer.endEpochMs > System.currentTimeMillis()
        val needed = snap.connectionStage == ConnectionStage.CONNECTED ||
            hasActiveCook ||
            hasActiveRest ||
            app.alarmEngine.activeAlarms.value.isNotEmpty()
        if (needed) {
            runCatching {
                wakeLock?.acquire(3 * 60 * 1000L)
            }
        } else {
            releaseWakeLock()
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
    }

    private fun evaluateState(
        snap: ControllerSnapshot,
        alarmCfg: AlarmSettings,
        rampCfg: RampModeConfig
    ) {
        if (rampCfg.enabled) {
            app.rampModeController.ensureBasePitTarget(snap.setTempWire)
            val probeCfg = alarmCfg.probeConfig(rampCfg.controlProbeIndex)
            val targetWire = probeCfg?.targetWire ?: TemperatureUnits.fahrenheitToWire(203)
            val result = app.rampModeController.evaluate(
                config = rampCfg,
                currentSetTempWire = snap.setTempWire,
                meatWire = snap.meatWire(rampCfg.controlProbeIndex),
                meatTargetWire = targetWire,
                minSetpointWire = snap.minSetTempWire
            )
            lastIsRamping = result.isRamping
            lastRampedTargetWire = result.computedPitTargetWire ?: snap.setTempWire
            if (result.shouldSendCommand && result.computedPitTargetWire != null) {
                app.transportManager.sendSetTemp(result.computedPitTargetWire)
                app.rampModeController.markCommandSent(result.computedPitTargetWire)
            }
        } else {
            lastIsRamping = false
            lastRampedTargetWire = null
            app.rampModeController.reset()
        }

        app.alarmEngine.evaluateFiltered(
            snap,
            alarmCfg,
            snap.scale,
            hasActiveCook,
            isRamping = lastIsRamping,
            effectivePitTargetWire = lastRampedTargetWire
        )
        syncAlarmPresentation()
    }

    private fun syncAlarmPresentation() {
        val active = app.alarmEngine.activeAlarms.value
        val primary = active.firstOrNull()
        if (primary == null) {
            if (app.alarmAudioPlayer.isPlaying) {
                app.alarmAudioPlayer.stop()
            }
            if (lastAlertSignatureDispatched != null) {
                notificationManager.cancel(NOTIFICATION_ID_ALARM)
                lastAlertSignatureDispatched = null
            }
            return
        }

        val hasCritical = active.any { it.severity == AlarmSeverity.CRITICAL }
        val signature = active.joinToString("|") { it.key }

        if (hasCritical && (!app.alarmAudioPlayer.isPlaying || lastAlertSignatureDispatched != signature)) {
            app.alarmAudioPlayer.start(latestSettings.alarmSoundUri, latestSettings.overrideSilentMode)
        }
        // Approach alerts play their sound once through CHANNEL_APPROACH_ALERT

        if (lastAlertSignatureDispatched != signature) {
            lastAlertSignatureDispatched = signature
            showAlarmNotification(active, hasCritical)
        }
    }

    private fun showAlarmNotification(active: List<ActiveAlarm>, isCritical: Boolean) {
        val primary = active.firstOrNull { it.severity == AlarmSeverity.CRITICAL } ?: active.first()
        val combinedTitle = if (active.size > 1) {
            "${primary.title} (+${active.size - 1} more)"
        } else {
            primary.title
        }
        val combinedMessage = if (active.size > 1) {
            active.joinToString("\n") { "${it.title}: ${it.message}" }
        } else {
            primary.message
        }

        val fullScreenIntent = Intent(this, AlarmAlertActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val fullScreenPending = PendingIntent.getActivity(
            this,
            101,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val ackPending = PendingIntent.getForegroundService(
            this,
            102,
            Intent(this, CookMonitorService::class.java).apply { action = ACTION_ACK_ALARM },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val snoozePending = PendingIntent.getForegroundService(
            this,
            103,
            Intent(this, CookMonitorService::class.java).apply { action = ACTION_SNOOZE_ALARM },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val channelId = if (isCritical) {
            PitWatchApplication.CHANNEL_CRITICAL_ALARM
        } else {
            PitWatchApplication.CHANNEL_APPROACH_ALERT
        }
        val builder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_stat_pitwatch)
            .setContentTitle(combinedTitle)
            .setContentText(primary.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(combinedMessage))
            .setPriority(if (isCritical) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(isCritical)
            .setAutoCancel(!isCritical)
            .addAction(0, "Silence", ackPending)
            .addAction(0, "Snooze 5m", snoozePending)

        if (isCritical) {
            builder.setFullScreenIntent(fullScreenPending, true)
            builder.setContentIntent(fullScreenPending)
        } else {
            builder.setContentIntent(
                PendingIntent.getActivity(
                    this,
                    104,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
        }

        runCatching { notificationManager.notify(NOTIFICATION_ID_ALARM, builder.build()) }
    }

    private fun startForegroundSafe(snap: ControllerSnapshot) {
        val notif = buildLiveNotification(snap)
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID_LIVE, notif, serviceType)
        }.onSuccess {
            app._isDozeProtectionActive.value = true
        }.onFailure {
            app._isDozeProtectionActive.value = false
        }
    }

    private fun updateLiveNotificationIfNeeded(snap: ControllerSnapshot) {
        val pitStr = TemperatureUnits.formatWireTemp(snap.pitWire, snap.scale, true)
        val setStr = TemperatureUnits.formatWireTemp(snap.setTempWire, snap.scale, true)
        val m1Str = TemperatureUnits.formatWireTemp(snap.meat1Wire, snap.scale, true)
        val fanStr = "${snap.blowerPercent}%"
        val urgentKey = "${snap.activeTransport}|${snap.connectionStage}|${snap.lidOpen}"
        val fullKey = "$urgentKey|$pitStr|$setStr|$m1Str|$fanStr"
        val nowElapsed = SystemClock.elapsedRealtime()
        val urgentChanged = urgentKey != lastLiveUrgentKey
        val elapsedEnough = (nowElapsed - lastLiveNotifElapsedMs) >= LIVE_NOTIF_MIN_INTERVAL_MS

        if (urgentChanged || (fullKey != lastLiveNotifKey && elapsedEnough)) {
            lastLiveUrgentKey = urgentKey
            lastLiveNotifKey = fullKey
            lastLiveNotifElapsedMs = nowElapsed
            runCatching {
                notificationManager.notify(NOTIFICATION_ID_LIVE, buildLiveNotification(snap))
            }
        }

        val hasAlarm = app.alarmEngine.activeAlarms.value.isNotEmpty()
        val widgetStateKey = "$urgentKey|$hasAlarm"
        if (widgetStateKey != lastWidgetStateKey || (nowElapsed - lastWidgetUpdateElapsedMs) >= 10_000L) {
            lastWidgetStateKey = widgetStateKey
            lastWidgetUpdateElapsedMs = nowElapsed
            PitWatchWidgetProvider.updateAll(this, snap, latestSettings, hasAlarm)
        }
    }

    private fun buildLiveNotification(snap: ControllerSnapshot): Notification {
        val launchIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPending = PendingIntent.getService(
            this,
            2,
            Intent(this, CookMonitorService::class.java).setAction(ACTION_STOP_SERVICE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pitStr = TemperatureUnits.formatWireTemp(snap.pitWire, snap.scale, true)
        val setStr = TemperatureUnits.formatWireTemp(snap.setTempWire, snap.scale, true)
        val m1Str = TemperatureUnits.formatWireTemp(snap.meat1Wire, snap.scale, true)
        val p1Label = latestSettings.probeConfig(1)?.label ?: "Probe 1"
        val fanStr = "${snap.blowerPercent}%"

        return NotificationCompat.Builder(this, PitWatchApplication.CHANNEL_LIVE_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_pitwatch)
            .setContentTitle("Pit $pitStr (Target $setStr) • Fan $fanStr")
            .setContentText("$p1Label: $m1Str • ${snap.activeTransport.label} • ${if (snap.lidOpen) "Lid Open" else snap.connectionStage.label}")
            .setContentIntent(launchIntent)
            .addAction(0, "Stop & Exit", stopPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
    }

    private fun scheduleNextDozeWatchdog() {
        scheduleNextWatchdog(this, alarmManager)
    }

    private fun cancelDozeWatchdog() {
        val pi = PendingIntent.getBroadcast(
            this,
            201,
            Intent(this, WatchdogReceiver::class.java),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        runCatching { alarmManager.cancel(pi) }
    }

    companion object {
        const val NOTIFICATION_ID_LIVE = 4001
        const val NOTIFICATION_ID_ALARM = 4002
        private const val LIVE_NOTIF_MIN_INTERVAL_MS = 4_000L

        const val ACTION_ACK_ALARM = "com.pitwatch.app.ACTION_ACK_ALARM"
        const val ACTION_SNOOZE_ALARM = "com.pitwatch.app.ACTION_SNOOZE_ALARM"
        const val ACTION_TRIGGER_TEST_ALARM = "com.pitwatch.app.ACTION_TRIGGER_TEST_ALARM"
        const val ACTION_WATCHDOG_TICK = "com.pitwatch.app.ACTION_WATCHDOG_TICK"
        const val ACTION_STOP_SERVICE = "com.pitwatch.app.ACTION_STOP_SERVICE"

        fun scheduleNextWatchdog(
            context: Context,
            alarmManager: AlarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        ) {
            val pi = PendingIntent.getBroadcast(
                context,
                201,
                Intent(context, WatchdogReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val triggerAt = System.currentTimeMillis() + 120_000L
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                } else {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                }
            }
        }
    }
}
