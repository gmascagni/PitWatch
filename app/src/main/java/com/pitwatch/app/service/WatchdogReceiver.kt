package com.pitwatch.app.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.pitwatch.app.MainActivity
import com.pitwatch.app.PitWatchApplication
import com.pitwatch.app.R
import com.pitwatch.app.data.AlarmSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

object WatchdogHandoffLock {
    private var lock: PowerManager.WakeLock? = null

    @Synchronized
    fun acquire(context: Context) {
        val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        if (lock == null) {
            lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PitWatch:WatchdogHandoff").apply {
                setReferenceCounted(false)
            }
        }
        runCatching { lock?.acquire(10_000L) }
    }

    @Synchronized
    fun release() {
        runCatching {
            if (lock?.isHeld == true) lock?.release()
        }
    }
}

/**
 * AlarmManager wake receiver ensuring Doze cannot silence connection-loss watchdog checks
 * or ongoing alarm evaluations, with explicit WakeLock handoff release and background alert fallback.
 */
class WatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        WatchdogHandoffLock.acquire(context)

        val svcIntent = Intent(context, CookMonitorService::class.java).apply {
            action = CookMonitorService.ACTION_WATCHDOG_TICK
        }
        runCatching {
            ContextCompat.startForegroundService(context, svcIntent)
        }.onFailure {
            // If Android 12+ blocks background FGS start, still evaluate actual cook state,
            // play audible alert directly, fire full-screen wakeup, and keep the watchdog chain alive.
            runCatching {
                val app = context.applicationContext as? PitWatchApplication ?: return@runCatching
                val settings = runCatching {
                    runBlocking { app.preferencesStore.alarmSettings.first() }
                }.getOrDefault(AlarmSettings())
                val rampCfg = runCatching {
                    runBlocking { app.preferencesStore.rampConfig.first() }
                }.getOrDefault(com.pitwatch.app.data.RampModeConfig())
                val hasActiveCook = runBlocking { app.cookRepository.activeSession.first() != null }
                val snap = app.transportManager.snapshot.value
                app.alarmEngine.evaluateFiltered(
                    snap,
                    settings,
                    snap.scale,
                    hasActiveCook = hasActiveCook,
                    isRamping = rampCfg.enabled,
                    effectivePitTargetWire = snap.setTempWire
                )
                val critical = app.alarmEngine.activeAlarms.value.firstOrNull {
                    it.severity == AlarmSeverity.CRITICAL
                }
                if (critical != null) {
                    app.alarmAudioPlayer.start(settings.alarmSoundUri, settings.overrideSilentMode)
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    val alarmPi = PendingIntent.getActivity(
                        context,
                        105,
                        Intent(context, AlarmAlertActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        },
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    val notif = NotificationCompat.Builder(context, PitWatchApplication.CHANNEL_CRITICAL_ALARM)
                        .setSmallIcon(R.drawable.ic_stat_pitwatch)
                        .setContentTitle(critical.title)
                        .setContentText(critical.message)
                        .setPriority(NotificationCompat.PRIORITY_MAX)
                        .setCategory(NotificationCompat.CATEGORY_ALARM)
                        .setFullScreenIntent(alarmPi, true)
                        .setContentIntent(alarmPi)
                        .setAutoCancel(false)
                        .setOngoing(true)
                        .build()
                    nm.notify(CookMonitorService.NOTIFICATION_ID_ALARM, notif)
                }
                if (hasActiveCook || snap.connectionStage == com.pitwatch.app.transport.ConnectionStage.CONNECTED) {
                    CookMonitorService.scheduleNextWatchdog(context)
                }
            }
            WatchdogHandoffLock.release()
        }
    }
}
