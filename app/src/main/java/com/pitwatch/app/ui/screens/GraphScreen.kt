package com.pitwatch.app.ui.screens

import android.net.Uri
import android.text.format.DateFormat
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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pitwatch.app.data.ProbeAlarmConfig
import com.pitwatch.app.protocol.TemperatureUnits
import com.pitwatch.app.ui.PitWatchUiState
import com.pitwatch.app.ui.PitWatchViewModel
import com.pitwatch.app.ui.components.PitWatchChart
import com.pitwatch.app.ui.theme.PitCard
import com.pitwatch.app.ui.theme.PitColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GraphScreen(
    state: PitWatchUiState,
    viewModel: PitWatchViewModel,
    onShareFile: (Uri, String) -> Unit
) {
    var showNoteDialog by rememberSaveable { mutableStateOf(false) }
    var showShareDialog by rememberSaveable { mutableStateOf(false) }
    var showFullscreenChart by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val is24h = DateFormat.is24HourFormat(context)
    val fmt = remember(is24h) {
        SimpleDateFormat(if (is24h) "HH:mm:ss" else "h:mm:ss a", Locale.US)
    }

    val p1Cfg = state.alarmSettings.probeConfig(1)
    val p2Cfg = state.alarmSettings.probeConfig(2)
    val p3Cfg = state.alarmSettings.probeConfig(3)
    val pitLowW = if (state.alarmSettings.pitAlarmEnabled) state.alarmSettings.pitLowWire else null
    val pitHighW = if (state.alarmSettings.pitAlarmEnabled) state.alarmSettings.pitHighWire else null
    val m1TargetW = if (p1Cfg?.enabled == true) p1Cfg.targetWire else null
    val m1EtaMins = state.probeStats[1]?.etaMinutes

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
            item {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = state.activeSession?.title ?: "Temperature Graph",
                        style = MaterialTheme.typography.headlineSmall,
                        color = PitColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp)
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            enabled = state.activeSession != null,
                            onClick = { showNoteDialog = true }
                        ) {
                            Icon(Icons.Rounded.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Note")
                        }
                        FilledTonalButton(
                            enabled = state.chartTelemetry.isNotEmpty(),
                            onClick = { showShareDialog = true }
                        ) {
                            Icon(Icons.Rounded.IosShare, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Share")
                        }
                    }
                }
            }

            if (state.ghostTitle != null) {
                item {
                    PitCard(
                        radius = 12.dp,
                        containerColor = PitColors.SurfaceElevated,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Overlaying: ${state.ghostTitle}",
                                style = MaterialTheme.typography.labelMedium,
                                color = PitColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { viewModel.clearGhostOverlay() }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear comparison overlay")
                            }
                        }
                    }
                }
            }

            if (state.isPreCookPreview && state.chartTelemetry.isNotEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = PitColors.SurfaceElevated,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Live Preview • Start a Cook to save history & share",
                            style = MaterialTheme.typography.labelMedium,
                            color = PitColors.Amber,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            if (state.chartTelemetry.size >= 2) {
                item {
                    GraphHeroKpiRow(state)
                }
            }

            item {
                PitWatchChart(
                    points = state.chartTelemetry,
                    notes = state.notes,
                    ghostPoints = state.ghostPoints,
                    scale = state.snapshot.scale,
                    probe1Label = p1Cfg?.label ?: ProbeAlarmConfig.defaultLabel(1),
                    probe2Label = p2Cfg?.label ?: ProbeAlarmConfig.defaultLabel(2),
                    probe3Label = p3Cfg?.label ?: ProbeAlarmConfig.defaultLabel(3),
                    probe1Enabled = p1Cfg?.enabled ?: true,
                    probe2Enabled = p2Cfg?.enabled ?: false,
                    probe3Enabled = p3Cfg?.enabled ?: false,
                    pitLowWire = pitLowW,
                    pitHighWire = pitHighW,
                    meat1TargetWire = m1TargetW,
                    meat1EtaMinutes = m1EtaMins,
                    compact = false,
                    onToggleFullscreen = { showFullscreenChart = true }
                )
            }

            if (state.chartTelemetry.isNotEmpty() && state.probeStats.values.any { it.minWire != null }) {
                item {
                    CookTelemetryStatsCard(state)
                }
            }

            item {
                Text(
                    text = "Cook Notes (${state.notes.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = PitColors.TextPrimary
                )
            }

            if (state.notes.isEmpty()) {
                item {
                    PitCard(
                        radius = 14.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No notes added to this cook yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = PitColors.TextSecondary,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                items(state.notes.reversed(), key = { it.id }) { note ->
                    PitCard(
                        radius = 14.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = PitColors.Ember.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = note.tag.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = PitColors.Ember,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(note.text, color = PitColors.TextPrimary)
                                Text(
                                    text = fmt.format(Date(note.epochSec * 1000L)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = PitColors.TextSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNoteDialog) {
        var tag by rememberSaveable { mutableStateOf("Wrap") }
        var noteText by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNoteDialog = false },
            title = { Text("Add Timeline Marker") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Wrap", "Spritz", "Fuel", "Flip", "Log").forEach { option ->
                            val selected = tag == option
                            Surface(
                                onClick = { tag = option },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) PitColors.Ember else PitColors.SurfaceElevated,
                                modifier = Modifier.clip(RoundedCornerShape(10.dp))
                            ) {
                                Text(
                                    text = option,
                                    color = if (selected) Color.Black else PitColors.TextPrimary,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text("Note (e.g., Wrapped in peach paper)") }
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.addCookNote(tag, noteText.ifBlank { tag })
                    showNoteDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showNoteDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showShareDialog) {
        AlertDialog(
            onDismissRequest = { showShareDialog = false },
            title = { Text("Share Cook") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Share a clean cook summary graphic with friends, or save the full temperature log.",
                        style = MaterialTheme.typography.bodySmall,
                        color = PitColors.TextSecondary
                    )
                    Button(
                        onClick = {
                            showShareDialog = false
                            viewModel.shareCookCardImage { uri ->
                                onShareFile(uri, "image/png")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Share Cook Summary Card (Image)")
                    }
                    OutlinedButton(
                        enabled = state.activeSession != null && state.telemetry.isNotEmpty(),
                        onClick = {
                            showShareDialog = false
                            viewModel.exportCsv(null) { uri ->
                                onShareFile(uri, "text/csv")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.TableChart, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Export Full Spreadsheet Data")
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showShareDialog = false }) { Text("Close") }
            }
        )
    }

    if (showFullscreenChart) {
        Dialog(
            onDismissRequest = { showFullscreenChart = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                color = PitColors.Background,
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = state.activeSession?.title ?: "Live Temperature Graph",
                            style = MaterialTheme.typography.titleLarge,
                            color = PitColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { showFullscreenChart = false }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close Full Screen", tint = PitColors.TextPrimary)
                        }
                    }
                    PitWatchChart(
                        points = state.chartTelemetry,
                        notes = state.notes,
                        ghostPoints = state.ghostPoints,
                        scale = state.snapshot.scale,
                        probe1Label = p1Cfg?.label ?: ProbeAlarmConfig.defaultLabel(1),
                        probe2Label = p2Cfg?.label ?: ProbeAlarmConfig.defaultLabel(2),
                        probe3Label = p3Cfg?.label ?: ProbeAlarmConfig.defaultLabel(3),
                        probe1Enabled = p1Cfg?.enabled ?: true,
                        probe2Enabled = p2Cfg?.enabled ?: false,
                        probe3Enabled = p3Cfg?.enabled ?: false,
                        pitLowWire = pitLowW,
                        pitHighWire = pitHighW,
                        meat1TargetWire = m1TargetW,
                        meat1EtaMinutes = m1EtaMins,
                        compact = false
                    )
                }
            }
        }
    }
}

@Composable
private fun GraphHeroKpiRow(state: PitWatchUiState) {
    val pts = state.chartTelemetry
    val scale = state.snapshot.scale
    val avgPit = remember(pts, scale) {
        val vals = pts.mapNotNull { TemperatureUnits.wireToDisplayFloat(it.pitWire, scale) }
        if (vals.isNotEmpty()) "${vals.average().roundToInt()}${scale.symbol}" else "—"
    }
    val inRangePct = remember(pts, state.alarmSettings.pitLowWire, state.alarmSettings.pitHighWire) {
        val lo = state.alarmSettings.pitLowWire
        val hi = state.alarmSettings.pitHighWire
        val valid = pts.filter { TemperatureUnits.isValidReading(it.pitWire) }
        if (valid.isNotEmpty()) {
            val hits = valid.count { it.pitWire in lo..hi }
            "${((hits * 100f) / valid.size).roundToInt()}%"
        } else {
            "—"
        }
    }
    val peakFood = state.probeStats[1]?.maxWire?.let { TemperatureUnits.formatWireTemp(it, scale, true) } ?: "—"
    val avgFan = remember(pts) {
        if (pts.isNotEmpty()) "${pts.map { TemperatureUnits.blowerToPercent(it.blowerRaw) }.average().roundToInt()}%" else "—"
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            KpiStatTile("Avg Pit", avgPit, PitColors.Ember, Modifier.weight(1f))
            KpiStatTile("In Sweet Spot", inRangePct, PitColors.PitOk, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            KpiStatTile(
                label = "Peak ${state.alarmSettings.probeConfig(1)?.label ?: "Probe 1"}",
                value = peakFood,
                accent = PitColors.Probe1,
                modifier = Modifier.weight(1f)
            )
            KpiStatTile("Avg Airflow", avgFan, PitColors.FanBlue, Modifier.weight(1f))
        }
    }
}

@Composable
private fun KpiStatTile(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    PitCard(radius = 14.dp, modifier = modifier) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = PitColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = accent,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun CookTelemetryStatsCard(state: PitWatchUiState) {
    val context = LocalContext.current
    val is24h = DateFormat.is24HourFormat(context)
    val etaFmt = remember(is24h) {
        SimpleDateFormat(if (is24h) "HH:mm" else "h:mm a", Locale.US)
    }
    val scale = state.snapshot.scale
    val probeNames = mapOf(
        0 to "Pit",
        1 to (state.alarmSettings.probeConfig(1)?.label ?: "Probe 1"),
        2 to (state.alarmSettings.probeConfig(2)?.label ?: "Probe 2"),
        3 to (state.alarmSettings.probeConfig(3)?.label ?: "Probe 3")
    )
    val probeColors = mapOf(
        0 to PitColors.Ember,
        1 to PitColors.Probe1,
        2 to PitColors.Probe2,
        3 to PitColors.Probe3
    )

    PitCard(radius = 18.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Cook Summary", style = MaterialTheme.typography.titleMedium, color = PitColors.TextPrimary)
            (0..3).forEach { idx ->
                if (idx in 1..3 && state.alarmSettings.probeConfig(idx)?.enabled != true) return@forEach
                val st = state.probeStats[idx] ?: return@forEach
                val minW = st.minWire ?: return@forEach
                val maxW = st.maxWire ?: return@forEach
                val minS = TemperatureUnits.formatWireTemp(minW, scale, true)
                val maxS = TemperatureUnits.formatWireTemp(maxW, scale, true)
                val rateS = st.rateDegPerHour?.let {
                    val sign = if (it >= 0f) "+" else ""
                    " • ${sign}${"%.1f".format(Locale.US, it)}${scale.symbol}/hr"
                }.orEmpty()
                val etaS = st.etaMinutes?.let { mins ->
                    val dur = if (mins >= 60) "~${mins / 60}h ${mins % 60}m" else "~${mins}m"
                    val readyAt = etaFmt.format(Date(System.currentTimeMillis() + mins * 60_000L))
                    " • $dur (Ready ~$readyAt)"
                }.orEmpty()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = probeNames[idx] ?: "Probe $idx",
                        style = MaterialTheme.typography.labelMedium,
                        color = probeColors[idx] ?: PitColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "$minS–$maxS$rateS$etaS",
                        style = MaterialTheme.typography.labelMedium,
                        color = PitColors.TextSecondary,
                        maxLines = 2
                    )
                }
            }
        }
    }
}
