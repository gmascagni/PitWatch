package com.pitwatch.app.ui.screens

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pitwatch.app.data.ProbeAlarmConfig
import com.pitwatch.app.protocol.MeatAlarmAction
import com.pitwatch.app.protocol.TempScale
import com.pitwatch.app.protocol.TemperatureUnits
import com.pitwatch.app.protocol.TransportKind
import com.pitwatch.app.ui.PitWatchUiState
import com.pitwatch.app.ui.PitWatchViewModel
import com.pitwatch.app.ui.components.PitRangeSlider
import com.pitwatch.app.ui.components.PitSlider
import com.pitwatch.app.ui.theme.PitCard
import com.pitwatch.app.ui.theme.PitColors
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AlarmsScreen(
    state: PitWatchUiState,
    viewModel: PitWatchViewModel,
    onRequestNotifications: () -> Unit,
    onRequestBatteryUnrestricted: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenFullScreenIntentSettings: () -> Unit,
    onPickRingtone: () -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val pm = remember(context) { context.getSystemService(Context.POWER_SERVICE) as? PowerManager }
    val am = remember(context) { context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager }
    val nm = remember(context) { context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager }

    fun checkNotificationsAllowed(): Boolean {
        val osEnabled = nm?.areNotificationsEnabled() ?: true
        val permGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return osEnabled && permGranted
    }

    var canPostNotifications by remember { mutableStateOf(checkNotificationsAllowed()) }
    var isBatteryExempt by remember {
        mutableStateOf(pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false)
    }
    var renamingProbe by remember { mutableStateOf<ProbeAlarmConfig?>(null) }
    var canExact by remember {
        mutableStateOf(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am?.canScheduleExactAlarms() ?: false else true)
    }
    var canFullScreen by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                nm?.canUseFullScreenIntent() ?: true
            } else {
                true
            }
        )
    }

    // Refresh OS permission status immediately when returning from Android Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canPostNotifications = checkNotificationsAllowed()
                isBatteryExempt = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
                canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    am?.canScheduleExactAlarms() ?: false
                } else {
                    true
                }
                canFullScreen = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    nm?.canUseFullScreenIntent() ?: true
                } else {
                    true
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val cfg = state.alarmSettings
    val scale = state.snapshot.scale

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Overnight Guard & Alarm Sound
            item {
                PitCard(radius = 18.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Overnight Protection", style = MaterialTheme.typography.titleMedium, color = PitColors.TextPrimary)

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = when {
                                    !isBatteryExempt -> Icons.Rounded.BatteryAlert
                                    state.isDozeProtectionActive -> Icons.Rounded.CheckCircle
                                    else -> Icons.Rounded.Bedtime
                                },
                                contentDescription = null,
                                tint = when {
                                    !isBatteryExempt -> PitColors.Amber
                                    state.isDozeProtectionActive -> PitColors.PitOk
                                    else -> PitColors.TextSecondary
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = when {
                                        state.isDozeProtectionActive && isBatteryExempt -> "Overnight Guard Active"
                                        state.isDozeProtectionActive -> "Active (Allow Background Power)"
                                        else -> "Overnight Guard Ready"
                                    },
                                    fontWeight = FontWeight.SemiBold,
                                    color = PitColors.TextPrimary
                                )
                                Text(
                                    text = if (state.isDozeProtectionActive) {
                                        "Keeping alerts awake while connected. Turns off when finished."
                                    } else {
                                        "Turns on automatically when your EGG Genius connects or a cook starts."
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = PitColors.TextSecondary
                                )
                            }
                            if (!isBatteryExempt) {
                                FilledTonalButton(onClick = onRequestBatteryUnrestricted) { Text("Allow") }
                            }
                        }

                        if (!canPostNotifications) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Allow alarm notifications",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = PitColors.Amber,
                                    modifier = Modifier.weight(1f)
                                )
                                FilledTonalButton(onClick = onRequestNotifications) { Text("Allow") }
                            }
                        }

                        if (!canExact && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Allow background alarm wakeups",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = PitColors.Amber,
                                    modifier = Modifier.weight(1f)
                                )
                                FilledTonalButton(onClick = onOpenExactAlarmSettings) { Text("Allow") }
                            }
                        }

                        if (!canFullScreen && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Allow lock-screen emergency alerts",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = PitColors.Amber,
                                    modifier = Modifier.weight(1f)
                                )
                                FilledTonalButton(onClick = onOpenFullScreenIntentSettings) { Text("Allow") }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .toggleable(
                                    value = cfg.overrideSilentMode,
                                    role = Role.Switch,
                                    onValueChange = { on ->
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.updateAlarmSettings { it.copy(overrideSilentMode = on) }
                                    }
                                )
                                .padding(vertical = 4.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Ring Even on Silent", color = PitColors.TextPrimary)
                                Text(
                                    text = "Play loud alarm sound even if phone is muted",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = PitColors.TextSecondary
                                )
                            }
                            Switch(checked = cfg.overrideSilentMode, onCheckedChange = null)
                        }

                        val hasActiveAlarm = state.activeAlarms.isNotEmpty()
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Surface(
                                onClick = onPickRingtone,
                                shape = RoundedCornerShape(12.dp),
                                color = PitColors.SurfaceElevated,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.MusicNote,
                                        contentDescription = null,
                                        tint = PitColors.Ember,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Alarm Sound",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = PitColors.TextSecondary
                                        )
                                        Text(
                                            text = cfg.alarmSoundTitle,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = PitColors.TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = "Change",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = PitColors.Ember,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Icon(
                                        Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = PitColors.TextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            if (hasActiveAlarm) {
                                Button(
                                    onClick = { viewModel.acknowledgeAllAlarms() },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = PitColors.CriticalRedFill,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.VolumeOff, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Stop Alarm", fontWeight = FontWeight.Bold)
                                }
                            } else {
                                FilledTonalButton(
                                    onClick = { viewModel.triggerTestAlarm() },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Test Alarm Sound")
                                }
                            }
                        }
                    }
                }
            }

            // Pit Temp Alert with non-crossing RangeSlider committed on release
            item {
                val pitMin = if (scale == TempScale.FAHRENHEIT) 100f else 40f
                val pitMax = if (scale == TempScale.FAHRENHEIT) 475f else 245f
                val minGap = if (scale == TempScale.FAHRENHEIT) 10f else 5f
                val savedLowD = TemperatureUnits.wireToDisplayRounded(cfg.pitLowWire, scale).toFloat()
                val savedHighD = TemperatureUnits.wireToDisplayRounded(cfg.pitHighWire, scale).toFloat()
                var pitRange by remember(cfg.pitLowWire, cfg.pitHighWire, scale) {
                    val lo = savedLowD.coerceIn(pitMin, pitMax - minGap)
                    val hi = savedHighD.coerceIn(lo + minGap, pitMax)
                    mutableStateOf(lo..hi)
                }

                PitCard(radius = 18.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .toggleable(
                                    value = cfg.pitAlarmEnabled,
                                    role = Role.Switch,
                                    onValueChange = { on ->
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.updateAlarmSettings { it.copy(pitAlarmEnabled = on) }
                                    }
                                )
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Pit Temp Alert", style = MaterialTheme.typography.titleMedium, color = PitColors.TextPrimary)
                                Text(
                                    text = "Too cold < ${pitRange.start.roundToInt()}${scale.symbol}  •  Too hot > ${pitRange.endInclusive.roundToInt()}${scale.symbol}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (cfg.pitAlarmEnabled) PitColors.Ember else PitColors.TextSecondary
                                )
                            }
                            Switch(checked = cfg.pitAlarmEnabled, onCheckedChange = null)
                        }

                        AnimatedVisibility(visible = cfg.pitAlarmEnabled) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                PitRangeSlider(
                                    value = pitRange,
                                    onValueChange = { next ->
                                        val start = next.start.coerceAtMost(next.endInclusive - minGap)
                                        val end = next.endInclusive.coerceAtLeast(start + minGap)
                                        pitRange = start..end
                                    },
                                    onValueChangeFinished = {
                                        val lowW = TemperatureUnits.displayToWire(pitRange.start.roundToInt(), scale)
                                        val highW = TemperatureUnits.displayToWire(pitRange.endInclusive.roundToInt(), scale)
                                        viewModel.updateAlarmSettings { it.copy(pitLowWire = lowW, pitHighWire = highW) }
                                    },
                                    valueRange = pitMin..pitMax,
                                    accentColor = PitColors.Ember
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .toggleable(
                                            value = cfg.suppressPitDuringLidOpen,
                                            role = Role.Switch,
                                            onValueChange = { on ->
                                                viewModel.updateAlarmSettings { it.copy(suppressPitDuringLidOpen = on) }
                                            }
                                        )
                                        .padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Pause alert while lid is open",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = PitColors.TextSecondary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Switch(checked = cfg.suppressPitDuringLidOpen, onCheckedChange = null)
                                }
                            }
                        }
                    }
                }
            }

            // Disconnect Alert
            item {
                PitCard(radius = 18.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .toggleable(
                                    value = cfg.watchdogEnabled,
                                    role = Role.Switch,
                                    onValueChange = { on ->
                                        viewModel.updateAlarmSettings { it.copy(watchdogEnabled = on) }
                                    }
                                )
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Disconnect Alert", style = MaterialTheme.typography.titleMedium, color = PitColors.TextPrimary)
                                Text("Alert if EGG Genius loses signal for ${cfg.watchdogTimeoutSec}s", style = MaterialTheme.typography.labelMedium, color = PitColors.TextSecondary)
                            }
                            Switch(checked = cfg.watchdogEnabled, onCheckedChange = null)
                        }

                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(30 to "30s", 60 to "1 min", 90 to "90s", 120 to "2 min").forEach { (sec, label) ->
                                FilterChip(
                                    selected = cfg.watchdogTimeoutSec == sec,
                                    onClick = { viewModel.updateAlarmSettings { it.copy(watchdogTimeoutSec = sec) } },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }
            }

            // Auto Slow-Down (Dedicated Card)
            item {
                val ramp = state.rampConfig
                val holdMin = if (scale == TempScale.FAHRENHEIT) 150f else 65f
                val holdMax = if (scale == TempScale.FAHRENHEIT) 200f else 95f
                val savedHoldD = TemperatureUnits.wireToDisplayRounded(ramp.holdPitWire, scale).toFloat()
                    .coerceIn(holdMin, holdMax)
                var draftHold by remember(ramp.holdPitWire, scale) { mutableFloatStateOf(savedHoldD) }
                val windowSteps = if (scale == TempScale.FAHRENHEIT) listOf(10, 15, 20, 30) else listOf(5, 8, 12, 17)
                val currentDeltaDisp = TemperatureUnits.wireDeltaToDisplay(ramp.startDeltaWire, scale)

                PitCard(radius = 18.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .toggleable(
                                    value = ramp.enabled,
                                    role = Role.Switch,
                                    onValueChange = { on -> viewModel.updateRampConfig { it.copy(enabled = on) } }
                                )
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Auto Slow-Down", style = MaterialTheme.typography.titleMedium, color = PitColors.TextPrimary)
                                Text(
                                    text = "Gradually lowers pit toward ${draftHold.roundToInt()}${scale.symbol} as food finishes",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = PitColors.Amber
                                )
                            }
                            Switch(checked = ramp.enabled, onCheckedChange = null)
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Hold Pit Target: ${draftHold.roundToInt()}${scale.symbol}",
                                style = MaterialTheme.typography.labelMedium,
                                color = PitColors.TextSecondary
                            )
                            PitSlider(
                                value = draftHold,
                                onValueChange = { draftHold = it },
                                onValueChangeFinished = {
                                    val holdW = TemperatureUnits.displayToWire(draftHold.roundToInt(), scale)
                                    viewModel.updateRampConfig { it.copy(holdPitWire = holdW) }
                                },
                                valueRange = holdMin..holdMax,
                                accentColor = PitColors.Amber
                            )
                        }

                        Text("Start Slowing Down Before Target", style = MaterialTheme.typography.labelMedium, color = PitColors.TextSecondary)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            windowSteps.forEach { d ->
                                val w = TemperatureUnits.deltaDisplayToWire(d, scale)
                                FilterChip(
                                    selected = currentDeltaDisp == d,
                                    onClick = { viewModel.updateRampConfig { it.copy(startDeltaWire = w) } },
                                    label = { Text("$d${scale.symbol} before") }
                                )
                            }
                        }

                        Text("Follow Probe", style = MaterialTheme.typography.labelMedium, color = PitColors.TextSecondary)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1, 2, 3).forEach { pIdx ->
                                val pLabel = cfg.probeConfig(pIdx)?.label ?: "Probe $pIdx"
                                FilterChip(
                                    selected = ramp.controlProbeIndex == pIdx,
                                    onClick = { viewModel.updateRampConfig { it.copy(controlProbeIndex = pIdx) } },
                                    label = { Text("Watch $pLabel", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                )
                            }
                        }
                    }
                }
            }

            // Food Temp Alerts
            item {
                val meatMin = if (scale == TempScale.FAHRENHEIT) 115f else 45f
                val meatMax = if (scale == TempScale.FAHRENHEIT) 212f else 100f

                PitCard(radius = 18.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Food Temp Alerts", style = MaterialTheme.typography.titleMedium, color = PitColors.TextPrimary)
                        cfg.probes.forEach { p ->
                            val targetD = TemperatureUnits.wireToDisplayRounded(p.targetWire, scale)
                            val approachD = TemperatureUnits.wireDeltaToDisplay(p.approachDeltaWire, scale)
                            var draftTarget by remember(p.probeIndex, p.targetWire, scale) {
                                mutableFloatStateOf(targetD.toFloat().coerceIn(meatMin, meatMax))
                            }

                            PitCard(
                                radius = 12.dp,
                                containerColor = PitColors.SurfaceElevated,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { renamingProbe = p }
                                                .padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(p.label, fontWeight = FontWeight.SemiBold, color = PitColors.TextPrimary)
                                            Icon(
                                                imageVector = Icons.Rounded.Edit,
                                                contentDescription = "Rename Probe ${p.probeIndex}",
                                                tint = PitColors.TextSecondary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        Switch(
                                            checked = p.enabled,
                                            onCheckedChange = { on ->
                                                viewModel.updateAlarmSettings { cur ->
                                                    cur.copy(probes = cur.probes.map {
                                                        if (it.probeIndex == p.probeIndex) it.copy(enabled = on) else it
                                                    })
                                                }
                                            }
                                        )
                                    }

                                    Text(
                                        text = if (approachD > 0) {
                                            "Done at ${draftTarget.roundToInt()}${scale.symbol} • Heads-up $approachD${scale.symbol} early"
                                        } else {
                                            "Done at ${draftTarget.roundToInt()}${scale.symbol} • Early heads-up off"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = PitColors.TextSecondary
                                    )

                                    val probeAccent = when (p.probeIndex) {
                                        1 -> PitColors.Probe1
                                        2 -> PitColors.Probe2
                                        else -> PitColors.Probe3
                                    }
                                    val warmMin = if (scale == TempScale.FAHRENHEIT) 130f else 55f
                                    val warmMax = if (scale == TempScale.FAHRENHEIT) 180f else 82f
                                    val warmSavedD = TemperatureUnits.wireToDisplayRounded(p.warmHoldWire, scale)
                                        .toFloat()
                                        .coerceIn(warmMin, warmMax)
                                    var draftWarm by remember(p.probeIndex, p.warmHoldWire, scale) {
                                        mutableFloatStateOf(warmSavedD)
                                    }

                                    AnimatedVisibility(visible = p.enabled) {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            PitSlider(
                                                value = draftTarget,
                                                onValueChange = { draftTarget = it },
                                                onValueChangeFinished = {
                                                    val w = TemperatureUnits.displayToWire(draftTarget.roundToInt(), scale)
                                                    viewModel.updateAlarmSettings { cur ->
                                                        cur.copy(probes = cur.probes.map {
                                                            if (it.probeIndex == p.probeIndex) it.copy(targetWire = w) else it
                                                        })
                                                    }
                                                },
                                                valueRange = meatMin..meatMax,
                                                accentColor = probeAccent
                                            )
                                            val earlyOptions = if (scale == TempScale.FAHRENHEIT) listOf(0, 3, 5, 10, 15) else listOf(0, 2, 3, 6, 8)
                                            Text("Early Heads-Up Warning", style = MaterialTheme.typography.labelSmall, color = PitColors.TextSecondary)
                                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                earlyOptions.forEach { d ->
                                                    val w = if (d == 0) 0 else TemperatureUnits.deltaDisplayToWire(d, scale)
                                                    FilterChip(
                                                        selected = approachD == d,
                                                        onClick = {
                                                            viewModel.updateAlarmSettings { cur ->
                                                                cur.copy(probes = cur.probes.map {
                                                                    if (it.probeIndex == p.probeIndex) it.copy(approachDeltaWire = w) else it
                                                                })
                                                            }
                                                        },
                                                        label = { Text(if (d == 0) "Off" else "$d${scale.symbol}") }
                                                    )
                                                }
                                            }
                                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                listOf(
                                                    MeatAlarmAction.ON to "Alert Only",
                                                    MeatAlarmAction.KEEP_WARM to "Hold Warm When Done"
                                                ).forEach { (act, lbl) ->
                                                    FilterChip(
                                                        selected = p.action == act,
                                                        onClick = {
                                                            viewModel.updateAlarmSettings { cur ->
                                                                cur.copy(probes = cur.probes.map {
                                                                    if (it.probeIndex == p.probeIndex) it.copy(action = act) else it
                                                                })
                                                            }
                                                        },
                                                        label = { Text(lbl) }
                                                    )
                                                }
                                            }
                                            AnimatedVisibility(visible = p.action == MeatAlarmAction.KEEP_WARM) {
                                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Text(
                                                        text = "Hold Pit at ${draftWarm.roundToInt()}${scale.symbol} when done",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = PitColors.Amber
                                                    )
                                                    PitSlider(
                                                        value = draftWarm,
                                                        onValueChange = { draftWarm = it },
                                                        onValueChangeFinished = {
                                                            val warmW = TemperatureUnits.displayToWire(draftWarm.roundToInt(), scale)
                                                            viewModel.updateAlarmSettings { cur ->
                                                                cur.copy(probes = cur.probes.map {
                                                                    if (it.probeIndex == p.probeIndex) it.copy(warmHoldWire = warmW) else it
                                                                })
                                                            }
                                                        },
                                                        valueRange = warmMin..warmMax,
                                                        accentColor = PitColors.Amber
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Demo Triggers
            if (state.snapshot.activeTransport == TransportKind.SIMULATOR) {
                item {
                    PitCard(
                        radius = 18.dp,
                        containerColor = PitColors.AmberHighlightBg,
                        borderColor = PitColors.Amber.copy(alpha = 0.4f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = PitColors.Amber)
                                Text("Demo Triggers", style = MaterialTheme.typography.titleMedium, color = PitColors.Amber)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                FilledTonalButton(onClick = { viewModel.simTriggerPitSpike() }, modifier = Modifier.weight(1f)) { Text("Too Hot") }
                                FilledTonalButton(onClick = { viewModel.simTriggerPitDrop() }, modifier = Modifier.weight(1f)) { Text("Too Cold") }
                                FilledTonalButton(onClick = { viewModel.toggleSimulatorLidOpen() }, modifier = Modifier.weight(1f)) { Text("Open Lid") }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                FilledTonalButton(onClick = { viewModel.simFastForwardMeat() }, modifier = Modifier.weight(1f)) { Text("Almost Done") }
                                FilledTonalButton(onClick = { viewModel.simTriggerPacketLoss() }, modifier = Modifier.weight(1f)) { Text("Lost Signal") }
                            }
                        }
                    }
                }
            }
        }
    }

    renamingProbe?.let { cfg ->
        var draftName by rememberSaveable(cfg.probeIndex) {
            mutableStateOf(if (ProbeAlarmConfig.isDefaultLabel(cfg.probeIndex, cfg.label)) "" else cfg.label)
        }
        AlertDialog(
            onDismissRequest = { renamingProbe = null },
            title = { Text("Rename Probe ${cfg.probeIndex}") },
            text = {
                OutlinedTextField(
                    value = draftName,
                    onValueChange = { draftName = it },
                    label = { Text("Name (optional)") },
                    placeholder = { Text(ProbeAlarmConfig.defaultLabel(cfg.probeIndex)) },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.renameProbe(cfg.probeIndex, draftName)
                    renamingProbe = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renamingProbe = null }) { Text("Cancel") }
            }
        )
    }
}
