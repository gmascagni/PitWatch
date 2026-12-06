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
            // If Android 12+ blocks background FGS start (e.g., exact alarm permission denied),
            // still evaluate alarms and post critical notification directly.
            runCatching {
                val app = context.applicationContext as? PitWatchApplication ?: return@runCatching
                val settings = runCatching {
                    runBlocking { app.preferencesStore.alarmSettings.first() }
                }.getOrDefault(AlarmSettings())
                val snap = app.transportManager.snapshot.value
                app.alarmEngine.evaluateFiltered(snap, settings, snap.scale, hasActiveCook = true)
                val critical = app.alarmEngine.activeAlarms.value.firstOrNull {
                    it.severity == AlarmSeverity.CRITICAL
                }
                if (critical != null) {
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    val launchPi = PendingIntent.getActivity(
                        context,
                        105,
                        Intent(context, MainActivity::class.java),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    val notif = NotificationCompat.Builder(context, PitWatchApplication.CHANNEL_CRITICAL_ALARM)
                        .setSmallIcon(R.drawable.ic_stat_pitwatch)
                        .setContentTitle(critical.title)
                        .setContentText(critical.message)
                        .setPriority(NotificationCompat.PRIORITY_MAX)
                        .setCategory(NotificationCompat.CATEGORY_ALARM)
                        .setContentIntent(launchPi)
                        .setAutoCancel(true)
                        .build()
                    nm.notify(CookMonitorService.NOTIFICATION_ID_ALARM, notif)
                }
            }
            WatchdogHandoffLock.release()
        }
    }
}
