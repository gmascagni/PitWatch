package com.pitwatch.app.service

import android.app.NotificationManager
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.pitwatch.app.PitWatchApplication
import com.pitwatch.app.data.AlarmSettings
import com.pitwatch.app.protocol.TemperatureUnits
import com.pitwatch.app.ui.theme.PitColors
import com.pitwatch.app.ui.theme.PitWatchTheme
import kotlin.math.roundToInt

class AlarmAlertActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val app = application as PitWatchApplication
        setContent {
            PitWatchTheme {
                // Require explicit Snooze or Slide-to-Silence; Back cannot silently dismiss an emergency alert
                BackHandler(enabled = true) { }

                val haptics = LocalHapticFeedback.current
                val alarms by app.alarmEngine.activeAlarms.collectAsState()
                val snapshot by app.transportManager.snapshot.collectAsState()
                val settings by app.preferencesStore.alarmSettings.collectAsState(initial = AlarmSettings())
                val primary = alarms.firstOrNull()
                val isCritical = primary?.severity != AlarmSeverity.APPROACH

                LaunchedEffect(primary) {
                    if (primary == null && !isFinishing) {
                        finish()
                    }
                }

                val probeIdx = primary?.probeIndex ?: 1
                val probeName = settings.probeConfig(probeIdx)?.label?.uppercase() ?: "PROBE $probeIdx"
                val probeWire = snapshot.meatWire(probeIdx)

                val pulse = rememberInfiniteTransition(label = "alertPulse")
                val haloScale by pulse.animateFloat(
                    initialValue = 1f,
                    targetValue = 1.24f,
                    animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
                    label = "haloScale"
                )

                val accentColor = if (isCritical) Color(0xFFFF5A5A) else PitColors.Amber
                val gradientColors = if (isCritical) {
                    listOf(Color(0xFF450B0B), Color(0xFF190707), Color(0xFF0D0E12))
                } else {
                    listOf(Color(0xFF3E2605), Color(0xFF1B1306), Color(0xFF0D0E12))
                }
                val subtitleColor = if (isCritical) Color(0xFFFFD6D6) else Color(0xFFFFE5B8)

                fun performSnooze() {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    app.alarmEngine.snoozeAll(5)
                    app.alarmAudioPlayer.stop()
                    getSystemService(NotificationManager::class.java)
                        ?.cancel(CookMonitorService.NOTIFICATION_ID_ALARM)
                    finish()
                }

                fun performAcknowledge() {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    app.alarmEngine.acknowledgeAll()
                    app.alarmAudioPlayer.stop()
                    getSystemService(NotificationManager::class.java)
                        ?.cancel(CookMonitorService.NOTIFICATION_ID_ALARM)
                    app.transportManager.sendAlarmAck()
                    finish()
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(gradientColors))
                        .systemBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        modifier = Modifier
                            .widthIn(max = 520.dp)
                            .fillMaxWidth()
                    ) {
                        if (alarms.size > 1) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = accentColor.copy(alpha = 0.25f)
                            ) {
                                Text(
                                    text = "1 OF ${alarms.size} ACTIVE ALERTS",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = subtitleColor,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(112.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(96.dp)
                                    .scale(haloScale)
                                    .background(accentColor.copy(alpha = 0.16f), CircleShape)
                            )
                            Box(
                                modifier = Modifier
                                    .size(84.dp)
                                    .background(accentColor.copy(alpha = 0.25f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.NotificationsActive,
                                    contentDescription = null,
                                    tint = accentColor,
                                    modifier = Modifier.size(44.dp)
                                )
                            }
                        }

                        Text(
                            text = primary?.title ?: "EGG Genius Alert",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )

                        Text(
                            text = primary?.message ?: "Check your Big Green Egg right away.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = subtitleColor,
                            textAlign = TextAlign.Center
                        )

                        val pitHighlighted = primary?.category == AlarmCategory.PIT_LOW ||
                            primary?.category == AlarmCategory.PIT_HIGH ||
                            primary?.category == AlarmCategory.LID_OPEN_EXTENDED
                        val probeHighlighted = primary?.probeIndex != null ||
                            primary?.category == AlarmCategory.MEAT_DONE ||
                            primary?.category == AlarmCategory.MEAT_APPROACH

                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = Color(0x33000000),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TempReadoutColumn(
                                    label = "PIT",
                                    value = TemperatureUnits.formatWireTemp(snapshot.pitWire, snapshot.scale, true),
                                    highlighted = pitHighlighted,
                                    accent = accentColor,
                                    modifier = Modifier.weight(1f)
                                )
                                TempReadoutColumn(
                                    label = "TARGET",
                                    value = TemperatureUnits.formatWireTemp(snapshot.setTempWire, snapshot.scale, true),
                                    highlighted = false,
                                    accent = accentColor,
                                    modifier = Modifier.weight(1f)
                                )
                                TempReadoutColumn(
                                    label = probeName,
                                    value = TemperatureUnits.formatWireTemp(probeWire, snapshot.scale, true),
                                    highlighted = probeHighlighted,
                                    accent = accentColor,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        OutlinedButton(
                            onClick = ::performSnooze,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                        ) {
                            Icon(Icons.Rounded.Snooze, contentDescription = null, tint = Color.White)
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                text = "Snooze 5 Minutes",
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        SlideToSilenceButton(
                            accentFill = if (isCritical) PitColors.CriticalRedFill else PitColors.Amber,
                            accentContent = if (isCritical) Color.White else Color.Black,
                            onConfirmed = ::performAcknowledge
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SlideToSilenceButton(
    accentFill: Color,
    accentContent: Color,
    onConfirmed: () -> Unit
) {
    val thumbSizeDp = 56.dp
    val density = LocalDensity.current
    val thumbSizePx = with(density) { thumbSizeDp.toPx() }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    var triggered by remember { mutableStateOf(false) }

    fun confirmOnce() {
        if (!triggered) {
            triggered = true
            onConfirmed()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 66.dp)
            .semantics {
                onClick(label = "Silence alarm") {
                    confirmOnce()
                    true
                }
            }
    ) {
        val trackPaddingPx = with(density) { 8.dp.toPx() }
        val maxDragPx = (constraints.maxWidth.toFloat() - thumbSizePx - trackPaddingPx).coerceAtLeast(1f)
        val progress = (dragOffsetPx / maxDragPx).coerceIn(0f, 1f)

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = accentFill.copy(alpha = 0.25f + (0.35f * progress)),
            border = BorderStroke(1.dp, accentFill.copy(alpha = 0.7f)),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .alpha(1f - progress * 0.85f),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Slide to Silence Alarm",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.size(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.85f)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = accentFill,
                    contentColor = accentContent,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .offset { IntOffset(dragOffsetPx.roundToInt(), 0) }
                        .size(thumbSizeDp)
                        .pointerInput(maxDragPx) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    if (dragOffsetPx >= maxDragPx * 0.78f) {
                                        confirmOnce()
                                    } else if (!triggered) {
                                        dragOffsetPx = 0f
                                    }
                                },
                                onDragCancel = { if (!triggered) dragOffsetPx = 0f },
                                onHorizontalDrag = { change, dragAmount ->
                                    if (triggered) return@detectHorizontalDragGestures
                                    change.consume()
                                    dragOffsetPx = (dragOffsetPx + dragAmount).coerceIn(0f, maxDragPx)
                                    if (dragOffsetPx >= maxDragPx * 0.92f) {
                                        confirmOnce()
                                    }
                                }
                            )
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeOff,
                            contentDescription = "Silence Alarm Handle",
                            tint = accentContent,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TempReadoutColumn(
    label: String,
    value: String,
    highlighted: Boolean,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (highlighted) accent.copy(alpha = 0.16f) else Color.Transparent,
        border = if (highlighted) BorderStroke(1.dp, accent.copy(alpha = 0.7f)) else null,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (highlighted) Color.White else Color(0xFFCCCCCC),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1
            )
        }
    }
}
