package com.pitwatch.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import android.widget.RemoteViews
import com.pitwatch.app.MainActivity
import com.pitwatch.app.PitWatchApplication
import com.pitwatch.app.R
import com.pitwatch.app.data.AlarmSettings
import com.pitwatch.app.protocol.TemperatureUnits
import com.pitwatch.app.protocol.TransportKind
import com.pitwatch.app.transport.ControllerSnapshot
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PitWatchWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val app = context.applicationContext as? PitWatchApplication
        val snap = app?.transportManager?.snapshot?.value ?: ControllerSnapshot()
        val settings = app?.latestAlarmSettings?.value ?: AlarmSettings()
        val hasAlarm = app?.alarmEngine?.activeAlarms?.value?.isNotEmpty() == true
        updateWidgets(context, appWidgetManager, appWidgetIds, snap, settings, hasAlarm)
    }

    companion object {
        fun updateAll(
            context: Context,
            snapshot: ControllerSnapshot,
            alarmSettings: AlarmSettings,
            hasActiveAlarm: Boolean
        ) {
            runCatching {
                val manager = AppWidgetManager.getInstance(context)
                val component = ComponentName(context, PitWatchWidgetProvider::class.java)
                val ids = manager.getAppWidgetIds(component)
                if (ids.isNotEmpty()) {
                    updateWidgets(context, manager, ids, snapshot, alarmSettings, hasActiveAlarm)
                }
            }
        }

        private fun updateWidgets(
            context: Context,
            manager: AppWidgetManager,
            appWidgetIds: IntArray,
            snapshot: ControllerSnapshot,
            alarmSettings: AlarmSettings,
            hasActiveAlarm: Boolean
        ) {
            val is24h = DateFormat.is24HourFormat(context)
            val timeFmt = SimpleDateFormat(if (is24h) "HH:mm" else "h:mm a", Locale.US)
            val pitStr = TemperatureUnits.formatWireTemp(snapshot.pitWire, snapshot.scale, true)
            val setStr = TemperatureUnits.formatWireTemp(snapshot.setTempWire, snapshot.scale, true)
            val p1Label = alarmSettings.probeConfig(1)?.label ?: "Probe 1"
            val p1Str = TemperatureUnits.formatWireTemp(snapshot.meat1Wire, snapshot.scale, true)
            val statusStr = when {
                hasActiveAlarm -> "ALARM"
                snapshot.lidOpen -> "LID OPEN"
                snapshot.activeTransport == TransportKind.NONE -> "OFFLINE"
                else -> snapshot.activeTransport.label.uppercase(Locale.US)
            }
            val updatedStr = if (snapshot.lastPacketReceivedMs > 0L) {
                "Updated ${timeFmt.format(Date(snapshot.lastPacketReceivedMs))}"
            } else {
                "Tap to open PitWatch"
            }

            val launchIntent = PendingIntent.getActivity(
                context,
                301,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            for (appWidgetId in appWidgetIds) {
                val views = RemoteViews(context.packageName, R.layout.widget_pitwatch).apply {
                    setTextViewText(R.id.widget_title, snapshot.controllerName)
                    setTextViewText(R.id.widget_status, statusStr)
                    setTextViewText(R.id.widget_pit_temp, pitStr)
                    setTextViewText(R.id.widget_set_temp, "Target $setStr")
                    setTextViewText(R.id.widget_probe1_temp, "$p1Label: $p1Str")
                    setTextViewText(R.id.widget_fan_pct, "Fan ${snapshot.blowerPercent}%")
                    setTextViewText(R.id.widget_updated, updatedStr)
                    setOnClickPendingIntent(R.id.widget_root, launchIntent)
                }
                manager.updateAppWidget(appWidgetId, views)
            }
        }
    }
}
