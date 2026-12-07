package com.pitwatch.app.ui.screens

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SettingsInputAntenna
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pitwatch.app.data.ProbeAlarmConfig
import com.pitwatch.app.protocol.TempScale
import com.pitwatch.app.protocol.TemperatureUnits
import com.pitwatch.app.protocol.TransportKind
import com.pitwatch.app.transport.TransportPreference
import com.pitwatch.app.ui.PitDestination
import com.pitwatch.app.ui.PitWatchUiState
import com.pitwatch.app.ui.PitWatchViewModel
import com.pitwatch.app.ui.ProbeTelemetryStats
import com.pitwatch.app.ui.components.PitWatchChart
import com.pitwatch.app.ui.components.StatusHaloDial
import com.pitwatch.app.ui.theme.AppThemeMode
import com.pitwatch.app.ui.theme.PitCard
import com.pitwatch.app.ui.theme.PitColors
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    state: PitWatchUiState,
    viewModel: PitWatchViewModel,
    twoPane: Boolean,
    onNavigate: (PitDestination) -> Unit
) {
    var showSetpointDialog by rememberSaveable { mutableStateOf(false) }
    var showStartCookDialog by rememberSaveable { mutableStateOf(false) }
    var showAddNoteDialog by rememberSaveable { mutableStateOf(false) }
    var showStopConfirmDialog by rememberSaveable { mutableStateOf(false) }
    var showSaveCookConfirmDialog by rememberSaveable { mutableStateOf(false) }
    var showCookProgramDialog by rememberSaveable { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        if (twoPane) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item { StatusHeaderBar(state, viewModel, onNavigate) }
                    item {
                        StatusHaloDial(
                            snapshot = state.snapshot,
                            hasActiveAlarm = state.activeAlarms.isNotEmpty(),
                            isRamping = state.rampStatus.isRamping,
                            pitRateDegPerHour = state.probeStats[0]?.rateDegPerHour,
                            onStepSetpoint = viewModel::adjustSetpointByDisplayStep,
                            onClickSetpoint = { showSetpointDialog = true }
                        )
                    }
                    item {
                        CookSessionControlBar(
                            state = state,
                            onNavigate = onNavigate,
                            onTryDemo = { viewModel.setPreference(TransportPreference.SIMULATOR) },
                            onStartCook = { showStartCookDialog = true },
                            onRequestStopCook = { showStopConfirmDialog = true },
                            onSaveCook = { showSaveCookConfirmDialog = true },
                            onAddNote = { showAddNoteDialog = true }
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1.1f),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item { ProbeCardsSection(state, viewModel) }
                    item { RestTimerCard(state, viewModel) }
                    if (state.isPreCookPreview && state.chartTelemetry.isNotEmpty()) {
                        item { PreCookPreviewBadge() }
                    }
                    item {
                        PitWatchChart(
                            points = state.chartTelemetry,
                            notes = state.notes,
                            ghostPoints = state.ghostPoints,
                            scale = state.snapshot.scale,
                            probe1Label = state.alarmSettings.probeConfig(1)?.label ?: ProbeAlarmConfig.defaultLabel(1),
                            probe2Label = state.alarmSettings.probeConfig(2)?.label ?: ProbeAlarmConfig.defaultLabel(2),
                            probe3Label = state.alarmSettings.probeConfig(3)?.label ?: ProbeAlarmConfig.defaultLabel(3),
                            probe1Enabled = state.alarmSettings.probeConfig(1)?.enabled ?: true,
                            probe2Enabled = state.alarmSettings.probeConfig(2)?.enabled ?: false,
                            probe3Enabled = state.alarmSettings.probeConfig(3)?.enabled ?: false,
                            pitLowWire = if (state.alarmSettings.pitAlarmEnabled) state.alarmSettings.pitLowWire else null,
                            pitHighWire = if (state.alarmSettings.pitAlarmEnabled) state.alarmSettings.pitHighWire else null,
                            meat1TargetWire = if (state.alarmSettings.probeConfig(1)?.enabled == true) state.alarmSettings.probeConfig(1)?.targetWire else null,
                            meat1EtaMinutes = state.probeStats[1]?.etaMinutes,
                            compact = true
                        )
                    }
                    item { SmartPitControlsCard(state, viewModel, onOpenCookProgram = { showCookProgramDialog = true }) }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item { StatusHeaderBar(state, viewModel, onNavigate) }
                item {
                    StatusHaloDial(
                        snapshot = state.snapshot,
                        hasActiveAlarm = state.activeAlarms.isNotEmpty(),
                        isRamping = state.rampStatus.isRamping,
                        pitRateDegPerHour = state.probeStats[0]?.rateDegPerHour,
                        onStepSetpoint = viewModel::adjustSetpointByDisplayStep,
                        onClickSetpoint = { showSetpointDialog = true }
                    )
                }
                item {
                    CookSessionControlBar(
                        state = state,
                        onNavigate = onNavigate,
                        onTryDemo = { viewModel.setPreference(TransportPreference.SIMULATOR) },
                        onStartCook = { showStartCookDialog = true },
                        onRequestStopCook = { showStopConfirmDialog = true },
                        onSaveCook = { showSaveCookConfirmDialog = true },
                        onAddNote = { showAddNoteDialog = true }
                    )
                }
                item { ProbeCardsSection(state, viewModel) }
                item { RestTimerCard(state, viewModel) }
                item { SmartPitControlsCard(state, viewModel, onOpenCookProgram = { showCookProgramDialog = true }) }
                if (state.isPreCookPreview && state.chartTelemetry.isNotEmpty()) {
                    item { PreCookPreviewBadge() }
                }
                item {
                    PitWatchChart(
                        points = state.chartTelemetry,
                        notes = state.notes,
                        ghostPoints = state.ghostPoints,
                        scale = state.snapshot.scale,
                        probe1Label = state.alarmSettings.probeConfig(1)?.label ?: ProbeAlarmConfig.defaultLabel(1),
                        probe2Label = state.alarmSettings.probeConfig(2)?.label ?: ProbeAlarmConfig.defaultLabel(2),
                        probe3Label = state.alarmSettings.probeConfig(3)?.label ?: ProbeAlarmConfig.defaultLabel(3),
                        probe1Enabled = state.alarmSettings.probeConfig(1)?.enabled ?: true,
                        probe2Enabled = state.alarmSettings.probeConfig(2)?.enabled ?: false,
                        probe3Enabled = state.alarmSettings.probeConfig(3)?.enabled ?: false,
                        pitLowWire = if (state.alarmSettings.pitAlarmEnabled) state.alarmSettings.pitLowWire else null,
                        pitHighWire = if (state.alarmSettings.pitAlarmEnabled) state.alarmSettings.pitHighWire else null,
                        meat1TargetWire = if (state.alarmSettings.probeConfig(1)?.enabled == true) state.alarmSettings.probeConfig(1)?.targetWire else null,
                        meat1EtaMinutes = state.probeStats[1]?.etaMinutes,
                        compact = true
                    )
                }
            }
        }
    }

    if (showSetpointDialog) {
        val currentDisp = TemperatureUnits.wireToDisplayRounded(state.snapshot.setTempWire, state.snapshot.scale)
        val minDisp = TemperatureUnits.wireToDisplayRounded(state.snapshot.minSetTempWire, state.snapshot.scale)
        val maxDisp = TemperatureUnits.wireToDisplayRounded(state.snapshot.maxSetTempWire, state.snapshot.scale)
        var text by rememberSaveable { mutableStateOf(currentDisp.toString()) }
        val entered = text.toIntOrNull()
        val isValid = entered != null && entered in minDisp..maxDisp
        AlertDialog(
            onDismissRequest = { showSetpointDialog = false },
            title = { Text("Set Pit Target (${state.snapshot.scale.symbol})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Target Temp ($minDisp–$maxDisp${state.snapshot.scale.symbol})") },
                        isError = text.isNotEmpty() && !isValid,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = isValid,
                    onClick = {
                        entered?.let { viewModel.setSetpointDisplay(it) }
                        showSetpointDialog = false
                    }
                ) { Text("Set") }
            },
            dismissButton = {
                TextButton(onClick = { showSetpointDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showStartCookDialog) {
        var title by rememberSaveable { mutableStateOf("Backyard Smoke") }
        var cut by rememberSaveable { mutableStateOf("Pork Butt") }
        var weightText by rememberSaveable { mutableStateOf("8.5") }
        var showProbeNames by rememberSaveable { mutableStateOf(false) }
        fun initialDraftName(idx: Int): String {
            val cur = state.alarmSettings.probeConfig(idx)?.label.orEmpty()
            return if (ProbeAlarmConfig.isDefaultLabel(idx, cur)) "" else cur
        }
        var probe1Name by rememberSaveable { mutableStateOf(initialDraftName(1)) }
        var probe2Name by rememberSaveable { mutableStateOf(initialDraftName(2)) }
        var probe3Name by rememberSaveable { mutableStateOf(initialDraftName(3)) }
        AlertDialog(
            onDismissRequest = { showStartCookDialog = false },
            title = { Text("Start Cook") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true)
                    OutlinedTextField(value = cut, onValueChange = { cut = it }, label = { Text("Meat / Cut") }, singleLine = true)
                    OutlinedTextField(
                        value = weightText,
                        onValueChange = { weightText = it },
                        label = { Text("Weight (lbs)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showProbeNames = !showProbeNames }
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Name Probes (Optional)",
                            style = MaterialTheme.typography.labelLarge,
                            color = PitColors.TextSecondary
                        )
                        Icon(
                            imageVector = if (showProbeNames) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = PitColors.TextSecondary
                        )
                    }
                    AnimatedVisibility(visible = showProbeNames) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                1 to Pair(probe1Name, { v: String -> probe1Name = v }),
                                2 to Pair(probe2Name, { v: String -> probe2Name = v }),
                                3 to Pair(probe3Name, { v: String -> probe3Name = v })
                            ).forEach { (idx, pair) ->
                                OutlinedTextField(
                                    value = pair.first,
                                    onValueChange = pair.second,
                                    label = { Text("Probe $idx Name (optional)") },
                                    placeholder = { Text(ProbeAlarmConfig.defaultLabel(idx)) },
                                    singleLine = true
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val customNames = if (showProbeNames) {
                        mapOf(1 to probe1Name, 2 to probe2Name, 3 to probe3Name)
                    } else {
                        emptyMap()
                    }
                    viewModel.startNewCook(title, cut, weightText.toFloatOrNull() ?: 8f, customNames)
                    showStartCookDialog = false
                }) { Text("Start") }
            },
            dismissButton = {
                TextButton(onClick = { showStartCookDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showStopConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showStopConfirmDialog = false },
            title = { Text("End Active Cook?") },
            text = { Text("Stop recording temperatures for \"${state.activeSession?.title ?: "this cook"}\", or finish now and start a 30-minute carryover rest timer.") },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = {
                        val title = state.activeSession?.title ?: "Cook"
                        viewModel.stopActiveCook(saveAsRecipe = false)
                        viewModel.startRestTimer(30, title)
                        showStopConfirmDialog = false
                    }) { Text("End & Rest 30m") }
                    Button(
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PitColors.CriticalRedFill,
                            contentColor = Color.White
                        ),
                        onClick = {
                            viewModel.stopActiveCook(saveAsRecipe = false)
                            showStopConfirmDialog = false
                        }
                    ) { Text("End Cook") }
                }
            },
            dismissButton = {
                TextButton(onClick = { showStopConfirmDialog = false }) { Text("Keep Logging") }
            }
        )
    }

    if (showCookProgramDialog) {
        CookProgramConfigDialog(
            state = state,
            onDismiss = { showCookProgramDialog = false },
            onApplyProgram = { smokeW, smokeDurSec, cookW, endByTemp, cookDurSec, cookTargetW, holdW ->
                viewModel.sendCookProgram(
                    smokeTempWire = smokeW,
                    smokeDurationSec = smokeDurSec,
                    cookTempWire = cookW,
                    endByTemp = endByTemp,
                    cookDurationSec = cookDurSec,
                    cookTargetTempWire = cookTargetW,
                    holdTempWire = holdW
                )
                showCookProgramDialog = false
            }
        )
    }

    if (showSaveCookConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showSaveCookConfirmDialog = false },
            title = { Text("Save Cook as Recipe?") },
            text = {
                Text("Save \"${state.activeSession?.title ?: "this cook"}\" to Recipes and end logging, or bookmark it now and keep recording live temps.")
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.stopActiveCook(saveAsRecipe = true)
                    showSaveCookConfirmDialog = false
                }) { Text("Finish & Save") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { showSaveCookConfirmDialog = false }) { Text("Cancel") }
                    TextButton(onClick = {
                        viewModel.bookmarkActiveCookAsRecipe()
                        showSaveCookConfirmDialog = false
                    }) { Text("Save & Keep Cooking") }
                }
            }
        )
    }

    if (showAddNoteDialog) {
        var tag by rememberSaveable { mutableStateOf("Wrap") }
        var noteText by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddNoteDialog = false },
            title = { Text("Add Cook Note") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Wrap", "Spritz", "Fuel", "Flip").forEach { option ->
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
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text("Details") }
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.addCookNote(tag, noteText.ifBlank { tag })
                    showAddNoteDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddNoteDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun StatusHeaderBar(
    state: PitWatchUiState,
    viewModel: PitWatchViewModel,
    onNavigate: (PitDestination) -> Unit
) {
    val snap = state.snapshot
    val dotColor = when (snap.activeTransport) {
        TransportKind.LAN, TransportKind.SOFTAP -> PitColors.PitOk
        TransportKind.BLE -> PitColors.Probe1
        TransportKind.SIMULATOR -> PitColors.Amber
        TransportKind.NONE -> PitColors.SurfaceBorder
    }
    PitCard(
        radius = 14.dp,
        onClick = { onNavigate(PitDestination.DEVICE) },
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(modifier = Modifier.size(10.dp).background(dotColor, CircleShape))
                Text(
                    text = "${snap.controllerName} • ${snap.activeTransport.label}",
                    style = MaterialTheme.typography.titleSmall,
                    color = PitColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }

            if (state.isDozeProtectionActive) {
                Surface(
                    onClick = { onNavigate(PitDestination.ALARMS) },
                    shape = RoundedCornerShape(50),
                    color = PitColors.PitOk.copy(alpha = 0.16f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = PitColors.PitOk,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Guarded",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = PitColors.PitOk,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (snap.activeTransport == TransportKind.NONE) "Connect" else "Details",
                        style = MaterialTheme.typography.labelMedium,
                        color = PitColors.Ember
                    )
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = PitColors.Ember,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            IconButton(onClick = { viewModel.toggleThemeMode() }) {
                Icon(
                    imageVector = if (state.themeMode == AppThemeMode.DAYLIGHT) {
                        Icons.Rounded.DarkMode
                    } else {
                        Icons.Rounded.LightMode
                    },
                    contentDescription = if (state.themeMode == AppThemeMode.DAYLIGHT) {
                        "Switch to Night Smoke dark theme"
                    } else {
                        "Switch to Daylight Outdoor high-contrast theme"
                    },
                    tint = PitColors.Amber
                )
            }
        }
    }
}

@Composable
private fun PreCookPreviewBadge() {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = PitColors.SurfaceElevated,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "Live Preview Graph • Start Cook above to save history & export",
            style = MaterialTheme.typography.labelSmall,
            color = PitColors.Amber,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun CookSessionControlBar(
    state: PitWatchUiState,
    onNavigate: (PitDestination) -> Unit,
    onTryDemo: () -> Unit,
    onStartCook: () -> Unit,
    onRequestStopCook: () -> Unit,
    onSaveCook: () -> Unit,
    onAddNote: () -> Unit
) {
    val active = state.activeSession
    val isOffline = state.snapshot.activeTransport == TransportKind.NONE

    PitCard(
        radius = 18.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        when {
            active == null && isOffline -> {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Ready to Monitor Your Cook",
                        style = MaterialTheme.typography.titleMedium,
                        color = PitColors.TextPrimary
                    )
                    Text(
                        text = "Pair your EGG Genius over Bluetooth or home Wi-Fi, or launch Demo Mode to practice.",
                        style = MaterialTheme.typography.bodySmall,
                        color = PitColors.TextSecondary
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { onNavigate(PitDestination.DEVICE) },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.SettingsInputAntenna, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Find My EGG Genius",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        FilledTonalButton(
                            onClick = onTryDemo,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Try Demo Mode",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            active == null -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Cook Log",
                            style = MaterialTheme.typography.titleMedium,
                            color = PitColors.TextPrimary
                        )
                        Text(
                            text = "Track temps, timeline notes & recipes",
                            style = MaterialTheme.typography.bodySmall,
                            color = PitColors.TextSecondary
                        )
                    }
                    Button(
                        onClick = onStartCook,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Start Cook",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            else -> {
                var nowMs by remember(active.id) { mutableLongStateOf(System.currentTimeMillis()) }
                LaunchedEffect(active.id) {
                    while (true) {
                        nowMs = System.currentTimeMillis()
                        delay(30_000L)
                    }
                }
                val elapsedMin = ((nowMs - active.startedAtMs) / 60_000L).coerceAtLeast(0L)
                val elapsedLabel = if (elapsedMin >= 60) "${elapsedMin / 60}h ${elapsedMin % 60}m elapsed" else "${elapsedMin}m elapsed"
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(active.title, style = MaterialTheme.typography.titleMedium, color = PitColors.TextPrimary)
                            Text(elapsedLabel, style = MaterialTheme.typography.labelSmall, color = PitColors.TextSecondary)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(active.cutName, style = MaterialTheme.typography.labelMedium, color = PitColors.Amber)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = onAddNote,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Note", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                        FilledTonalButton(
                            onClick = onSaveCook,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Save", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = onRequestStopCook,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null, tint = PitColors.CriticalRed, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("End", color = PitColors.CriticalRed, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProbeCardsSection(state: PitWatchUiState, viewModel: PitWatchViewModel) {
    val context = LocalContext.current
    val is24h = DateFormat.is24HourFormat(context)
    val etaFmt = remember(is24h) {
        SimpleDateFormat(if (is24h) "HH:mm" else "h:mm a", Locale.US)
    }
    val probeColors = listOf(PitColors.Probe1, PitColors.Probe2, PitColors.Probe3)
    var editingProbe by remember { mutableStateOf<ProbeAlarmConfig?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.alarmSettings.probes.forEachIndexed { i, probeCfg ->
            val raw = state.snapshot.meatWire(probeCfg.probeIndex)
            val stats: ProbeTelemetryStats? = state.probeStats[probeCfg.probeIndex]
            val accent = probeColors[i]
            val isPlugged = TemperatureUnits.isValidReading(raw)

            if (!isPlugged) {
                PitCard(
                    radius = 14.dp,
                    onClick = { editingProbe = probeCfg },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(modifier = Modifier.size(8.dp).background(accent.copy(alpha = 0.4f), CircleShape))
                            Text(probeCfg.label, style = MaterialTheme.typography.bodyMedium, color = PitColors.TextSecondary)
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = null,
                                tint = PitColors.TextSecondary.copy(alpha = 0.65f),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("Not plugged in", style = MaterialTheme.typography.labelMedium, color = PitColors.TextSecondary)
                    }
                }
            } else {
                val curF = TemperatureUnits.wireToDisplayFloat(raw, TempScale.FAHRENHEIT)
                val targetF = TemperatureUnits.wireToDisplayFloat(probeCfg.targetWire, TempScale.FAHRENHEIT)
                val progress = if (curF != null && targetF != null && targetF > 45f) {
                    ((curF - 40f) / (targetF - 40f).coerceAtLeast(10f)).coerceIn(0f, 1f)
                } else {
                    0f
                }

                PitCard(
                    radius = 18.dp,
                    borderColor = accent.copy(alpha = 0.35f),
                    onClick = { editingProbe = probeCfg },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(modifier = Modifier.size(10.dp).background(accent, CircleShape))
                                Column {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(probeCfg.label, style = MaterialTheme.typography.titleMedium, color = PitColors.TextPrimary)
                                        Icon(
                                            imageVector = Icons.Rounded.Edit,
                                            contentDescription = null,
                                            tint = PitColors.TextSecondary.copy(alpha = 0.65f),
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    val targetPart = if (probeCfg.enabled) {
                                        "Target ${TemperatureUnits.formatWireTemp(probeCfg.targetWire, state.snapshot.scale, true)}"
                                    } else {
                                        "Alert off"
                                    }
                                    val etaPart = stats?.etaMinutes?.let { mins ->
                                        val dur = if (mins >= 60) "~${mins / 60}h ${mins % 60}m left" else "~${mins}m left"
                                        val readyAt = etaFmt.format(Date(System.currentTimeMillis() + mins * 60_000L))
                                        " • $dur (Ready ~$readyAt)"
                                    }.orEmpty()
                                    Text(
                                        text = targetPart,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = PitColors.TextSecondary
                                    )
                                    if (etaPart.isNotEmpty()) {
                                        Text(
                                            text = etaPart.removePrefix(" • "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = accent,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.width(8.dp))

                            Text(
                                text = TemperatureUnits.formatWireTemp(raw, state.snapshot.scale, true),
                                style = MaterialTheme.typography.headlineMedium,
                                color = accent
                            )
                        }

                        if (probeCfg.enabled) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { progress },
                                color = accent,
                                trackColor = PitColors.SurfaceElevated,
                                strokeCap = StrokeCap.Round,
                                gapSize = 0.dp,
                                drawStopIndicator = {},
                                modifier = Modifier.fillMaxWidth().height(6.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    editingProbe?.let { cfg ->
        var label by rememberSaveable(cfg.probeIndex) {
            mutableStateOf(if (ProbeAlarmConfig.isDefaultLabel(cfg.probeIndex, cfg.label)) "" else cfg.label)
        }
        var targetStr by rememberSaveable(cfg.probeIndex) {
            mutableStateOf(TemperatureUnits.wireToDisplayRounded(cfg.targetWire, state.snapshot.scale).toString())
        }
        var enabled by rememberSaveable(cfg.probeIndex) { mutableStateOf(cfg.enabled) }

        val minMeatD = if (state.snapshot.scale == TempScale.FAHRENHEIT) 100 else 38
        val maxMeatD = if (state.snapshot.scale == TempScale.FAHRENHEIT) 215 else 102
        val targetVal = targetStr.toIntOrNull()
        val isTargetValid = targetVal != null && targetVal in minMeatD..maxMeatD

        AlertDialog(
            onDismissRequest = { editingProbe = null },
            title = { Text("Probe ${cfg.probeIndex}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text("Name (optional)") },
                        placeholder = { Text(ProbeAlarmConfig.defaultLabel(cfg.probeIndex)) },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = targetStr,
                        onValueChange = { targetStr = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Target ($minMeatD–$maxMeatD${state.snapshot.scale.symbol})") },
                        isError = targetStr.isNotEmpty() && !isTargetValid,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(value = enabled, role = Role.Switch, onValueChange = { enabled = it })
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Enable Probe & Target Alert", color = PitColors.TextPrimary)
                            Text(
                                text = "Shows on live graph and alerts at target",
                                style = MaterialTheme.typography.labelSmall,
                                color = PitColors.TextSecondary
                            )
                        }
                        Switch(checked = enabled, onCheckedChange = null)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !enabled || isTargetValid,
                    onClick = {
                        viewModel.updateAlarmSettings { cur ->
                            cur.copy(probes = cur.probes.map {
                                if (it.probeIndex == cfg.probeIndex) {
                                    it.copy(
                                        label = label.trim().ifBlank { ProbeAlarmConfig.defaultLabel(cfg.probeIndex) },
                                        enabled = enabled,
                                        targetWire = targetVal?.takeIf { isTargetValid }?.let { d ->
                                            TemperatureUnits.displayToWire(d, state.snapshot.scale)
                                        } ?: it.targetWire
                                    )
                                } else it
                            })
                        }
                        editingProbe = null
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingProbe = null }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RestTimerCard(state: PitWatchUiState, viewModel: PitWatchViewModel) {
    val endMs = state.restTimer.endEpochMs
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(endMs) {
        while (endMs > 0L) {
            nowMs = System.currentTimeMillis()
            if (nowMs >= endMs) break
            delay(1_000L)
        }
    }
    val remainingSec = ((endMs - nowMs) / 1000L).coerceAtLeast(0L)
    val isTimerActive = endMs > 0L && remainingSec > 0L
    val anyPluggedOrCook = state.activeSession != null ||
        state.alarmSettings.probes.any { TemperatureUnits.isValidReading(state.snapshot.meatWire(it.probeIndex)) }
    if (!isTimerActive && !anyPluggedOrCook && state.pastCooks.isEmpty()) return

    PitCard(radius = 18.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Timer, contentDescription = null, tint = PitColors.Amber)
                    Column {
                        Text("Carryover & Rest Timer", style = MaterialTheme.typography.titleSmall, color = PitColors.TextPrimary)
                        if (isTimerActive) {
                            val h = remainingSec / 3600
                            val m = (remainingSec % 3600) / 60
                            val s = remainingSec % 60
                            val countdown = if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
                            Text(
                                text = "${state.restTimer.label.ifBlank { "Resting" }} • $countdown remaining",
                                style = MaterialTheme.typography.titleMedium,
                                color = PitColors.Amber,
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Text(
                                text = "Lock in juiciness with a timed rest after pulling",
                                style = MaterialTheme.typography.labelSmall,
                                color = PitColors.TextSecondary
                            )
                        }
                    }
                }
                if (isTimerActive) {
                    TextButton(onClick = { viewModel.cancelRestTimer() }) {
                        Text("Cancel", color = PitColors.CriticalRed)
                    }
                }
            }
            if (!isTimerActive) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(15 to "15m", 30 to "30m", 60 to "1 hr", 120 to "2 hr").forEach { (mins, label) ->
                        FilterChip(
                            selected = false,
                            onClick = { viewModel.startRestTimer(mins, state.activeSession?.title ?: "Carryover Rest") },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartPitControlsCard(
    state: PitWatchUiState,
    viewModel: PitWatchViewModel,
    onOpenCookProgram: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val activeStep = state.snapshot.activeSteps.values.firstOrNull { it.active }
    PitCard(
        radius = 18.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .toggleable(
                        value = state.snapshot.openPitEnabled,
                        role = Role.Switch,
                        onValueChange = { on ->
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.toggleOpenPit(on)
                        }
                    )
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.PauseCircleOutline, contentDescription = null, tint = PitColors.Probe1)
                    Column {
                        Text("Lid-Open Pause", style = MaterialTheme.typography.titleSmall, color = PitColors.TextPrimary)
                        Text(
                            text = if (state.snapshot.lidOpen) "Fan paused while lid is open"
                            else "Pauses fan when lid opens",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (state.snapshot.lidOpen) PitColors.Amber else PitColors.TextSecondary
                        )
                    }
                }
                Switch(checked = state.snapshot.openPitEnabled, onCheckedChange = null)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .toggleable(
                        value = state.rampConfig.enabled,
                        role = Role.Switch,
                        onValueChange = { en ->
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.updateRampConfig { it.copy(enabled = en) }
                        }
                    )
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.TrendingDown, contentDescription = null, tint = PitColors.Amber)
                    Column {
                        Text("Auto Slow-Down", style = MaterialTheme.typography.titleSmall, color = PitColors.TextPrimary)
                        val holdStr = TemperatureUnits.formatWireTemp(state.rampConfig.holdPitWire, state.snapshot.scale, true)
                        Text(
                            text = if (state.rampStatus.isRamping) "Stepping heat down to $holdStr"
                            else "Lowers pit to $holdStr as food finishes",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (state.rampStatus.isRamping) PitColors.Amber else PitColors.TextSecondary
                        )
                    }
                }
                Switch(checked = state.rampConfig.enabled, onCheckedChange = null)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        enabled = state.snapshot.activeTransport != TransportKind.NONE,
                        onClick = onOpenCookProgram
                    )
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null, tint = PitColors.Ember)
                    Column {
                        Text("3-Stage Cook Program", style = MaterialTheme.typography.titleSmall, color = PitColors.TextPrimary)
                        val stepText = if (activeStep != null) {
                            val stageName = when (activeStep.index) {
                                0 -> "Smoke"
                                1 -> "Cook"
                                else -> "Hold"
                            }
                            "Active: $stageName at ${TemperatureUnits.formatWireTemp(activeStep.setTempWire, state.snapshot.scale, true)}"
                        } else {
                            "Automate Smoke -> Cook -> Hold steps on controller"
                        }
                        Text(
                            text = stepText,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (activeStep != null) PitColors.PitOk else PitColors.TextSecondary
                        )
                    }
                }
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = PitColors.TextSecondary)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CookProgramConfigDialog(
    state: PitWatchUiState,
    onDismiss: () -> Unit,
    onApplyProgram: (
        smokeTempWire: Int,
        smokeDurationSec: Int,
        cookTempWire: Int,
        endByTemp: Boolean,
        cookDurationSec: Int,
        cookTargetTempWire: Int,
        holdTempWire: Int
    ) -> Unit
) {
    val scale = state.snapshot.scale
    val minD = TemperatureUnits.wireToDisplayRounded(state.snapshot.minSetTempWire, scale)
    val maxD = TemperatureUnits.wireToDisplayRounded(state.snapshot.maxSetTempWire, scale)
    val defSmoke = TemperatureUnits.wireToDisplayRounded(TemperatureUnits.fahrenheitToWire(190), scale)
    val defCook = TemperatureUnits.wireToDisplayRounded(state.snapshot.setTempWire, scale)
    val defTarget = TemperatureUnits.wireToDisplayRounded(
        state.alarmSettings.probeConfig(1)?.targetWire ?: TemperatureUnits.fahrenheitToWire(203),
        scale
    )
    val defHold = TemperatureUnits.wireToDisplayRounded(state.rampConfig.holdPitWire, scale)

    var smokeTempStr by rememberSaveable { mutableStateOf(defSmoke.toString()) }
    var smokeMins by rememberSaveable { mutableIntStateOf(60) }
    var cookTempStr by rememberSaveable { mutableStateOf(defCook.toString()) }
    var endByTemp by rememberSaveable { mutableStateOf(true) }
    var cookHours by rememberSaveable { mutableIntStateOf(4) }
    var cookTargetStr by rememberSaveable { mutableStateOf(defTarget.toString()) }
    var holdTempStr by rememberSaveable { mutableStateOf(defHold.toString()) }

    val smokeD = smokeTempStr.toIntOrNull()
    val cookD = cookTempStr.toIntOrNull()
    val targetD = cookTargetStr.toIntOrNull()
    val holdD = holdTempStr.toIntOrNull()
    val minMeatD = if (scale == TempScale.FAHRENHEIT) 90 else 32
    val maxMeatD = if (scale == TempScale.FAHRENHEIT) 220 else 105
    val valid = smokeD != null && smokeD in minD..maxD &&
        cookD != null && cookD in minD..maxD &&
        holdD != null && holdD in minD..maxD &&
        (!endByTemp || (targetD != null && targetD in minMeatD..maxMeatD))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("3-Stage Cook Program") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("1. Smoke Stage", style = MaterialTheme.typography.labelLarge, color = PitColors.Amber)
                OutlinedTextField(
                    value = smokeTempStr,
                    onValueChange = { smokeTempStr = it.filter(Char::isDigit) },
                    label = { Text("Smoke Pit Temp (${scale.symbol})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(30, 60, 120, 180).forEach { m ->
                        FilterChip(
                            selected = smokeMins == m,
                            onClick = { smokeMins = m },
                            label = { Text("${m}m") }
                        )
                    }
                }

                Text("2. Main Cook Stage", style = MaterialTheme.typography.labelLarge, color = PitColors.Ember)
                OutlinedTextField(
                    value = cookTempStr,
                    onValueChange = { cookTempStr = it.filter(Char::isDigit) },
                    label = { Text("Cook Pit Temp (${scale.symbol})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = endByTemp,
                        onClick = { endByTemp = true },
                        label = { Text("Until Probe 1 Target") }
                    )
                    FilterChip(
                        selected = !endByTemp,
                        onClick = { endByTemp = false },
                        label = { Text("Fixed Duration") }
                    )
                }
                if (endByTemp) {
                    OutlinedTextField(
                        value = cookTargetStr,
                        onValueChange = { cookTargetStr = it.filter(Char::isDigit) },
                        label = { Text("Probe 1 Pull Temp (${scale.symbol})") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(2, 4, 6, 8).forEach { h ->
                            FilterChip(
                                selected = cookHours == h,
                                onClick = { cookHours = h },
                                label = { Text("${h}h") }
                            )
                        }
                    }
                }

                Text("3. Hold Warm Stage", style = MaterialTheme.typography.labelLarge, color = PitColors.PitOk)
                OutlinedTextField(
                    value = holdTempStr,
                    onValueChange = { holdTempStr = it.filter(Char::isDigit) },
                    label = { Text("Hold Pit Temp (${scale.symbol})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            }
        },
        confirmButton = {
            Button(
                enabled = valid,
                onClick = {
                    onApplyProgram(
                        TemperatureUnits.displayToWire(smokeD!!, scale),
                        smokeMins * 60,
                        TemperatureUnits.displayToWire(cookD!!, scale),
                        endByTemp,
                        cookHours * 3600,
                        TemperatureUnits.displayToWire(targetD ?: defTarget, scale),
                        TemperatureUnits.displayToWire(holdD!!, scale)
                    )
                }
            ) { Text("Send Program") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
