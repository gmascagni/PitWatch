package com.pitwatch.app.ui.screens

import android.net.Uri
import android.text.format.DateFormat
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pitwatch.app.data.CookPreset
import com.pitwatch.app.data.CookPresetsCatalog
import com.pitwatch.app.data.CookSessionEntity
import com.pitwatch.app.protocol.TempScale
import com.pitwatch.app.protocol.TemperatureUnits
import com.pitwatch.app.ui.HistoricalCookDetail
import com.pitwatch.app.ui.PitDestination
import com.pitwatch.app.ui.PitWatchUiState
import com.pitwatch.app.ui.PitWatchViewModel
import com.pitwatch.app.ui.components.PitSlider
import com.pitwatch.app.ui.components.PitWatchChart
import com.pitwatch.app.ui.theme.PitCard
import com.pitwatch.app.ui.theme.PitColors
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GuidesRecipesScreen(
    state: PitWatchUiState,
    viewModel: PitWatchViewModel,
    onShareFile: (Uri, String) -> Unit,
    onNavigate: (PitDestination) -> Unit = {}
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var selectedPresetId by rememberSaveable { mutableStateOf(CookPresetsCatalog.all.first().id) }
    val selectedPreset = CookPresetsCatalog.all.firstOrNull { it.id == selectedPresetId }
        ?: CookPresetsCatalog.all.first()
    var weightLbs by rememberSaveable(selectedPreset.id) { mutableFloatStateOf(selectedPreset.defaultWeightLbs) }
    var editingRecipeSession by remember { mutableStateOf<CookSessionEntity?>(null) }
    var pendingDeleteSession by remember { mutableStateOf<CookSessionEntity?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
        ) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 8.dp)
            ) {
                SegmentedButton(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                ) {
                    Text("Cook Guides", maxLines = 1)
                }
                SegmentedButton(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                ) {
                    Text("Saved Cooks (${state.pastCooks.size})", maxLines = 1)
                }
            }

            if (selectedTab == 0) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(CookPresetsCatalog.all, key = { it.id }) { preset ->
                                FilterChip(
                                    selected = selectedPreset.id == preset.id,
                                    onClick = { selectedPresetId = preset.id },
                                    label = { Text(preset.shortName, maxLines = 1) }
                                )
                            }
                        }
                    }

                    item {
                        PresetDetailCard(
                            preset = selectedPreset,
                            scale = state.snapshot.scale,
                            weightLbs = weightLbs,
                            onWeightChange = { weightLbs = it },
                            onApplyOnly = { viewModel.applyPreset(selectedPreset, weightLbs, startSessionNow = false) },
                            onApplyAndStart = {
                                viewModel.applyPreset(selectedPreset, weightLbs, startSessionNow = true)
                                onNavigate(PitDestination.PIT)
                            }
                        )
                    }
                }
            } else {
                val fmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.US) }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (state.pastCooks.isEmpty()) {
                        item {
                            PitCard(radius = 18.dp, modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.Restaurant, contentDescription = null, tint = PitColors.Ember, modifier = Modifier.size(36.dp))
                                    Text("No Saved Cooks Yet", style = MaterialTheme.typography.titleMedium, color = PitColors.TextPrimary)
                                    Text(
                                        text = "Start a cook on the Pit tab or from a Cook Guide to save it here for next time.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = PitColors.TextSecondary
                                    )
                                }
                            }
                        }
                    } else {
                        items(state.pastCooks, key = { it.id }) { session ->
                            PitCard(
                                radius = 18.dp,
                                onClick = { viewModel.openHistoricalCook(session.id) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    session.title,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = PitColors.TextPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                if (session.isRecipeTemplate) {
                                                    Surface(shape = RoundedCornerShape(6.dp), color = PitColors.Ember.copy(alpha = 0.2f)) {
                                                        Text(
                                                            "FAVORITE • ${session.ratingStars}★",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = PitColors.Ember,
                                                            fontWeight = FontWeight.Bold,
                                                            maxLines = 1,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                            }
                                            val pitTarget = TemperatureUnits.formatWireTemp(session.pitTargetWire, state.snapshot.scale, true)
                                            val m1Target = TemperatureUnits.formatWireTemp(session.meat1TargetWire, state.snapshot.scale, true)
                                            val weightDisp = if (state.snapshot.scale == TempScale.CELSIUS) {
                                                "${"%.1f".format(session.weightLbs * 0.453592f)} kg"
                                            } else {
                                                "${"%.1f".format(session.weightLbs)} lb"
                                            }
                                            Text(
                                                text = "${session.cutName} ($weightDisp) • Pit $pitTarget • ${session.meat1Name} $m1Target • ${fmt.format(Date(session.startedAtMs))}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = PitColors.TextSecondary
                                            )
                                        }

                                        IconButton(onClick = { pendingDeleteSession = session }) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = PitColors.TextSecondary)
                                        }
                                    }

                                    if (session.rubAndPrepNotes.isNotBlank() || session.fuelAndWoodSetup.isNotBlank() || session.outcomeNotes.isNotBlank()) {
                                        Text(
                                            text = listOf(session.rubAndPrepNotes, session.fuelAndWoodSetup, session.ambientWeather, session.outcomeNotes)
                                                .filter { it.isNotBlank() }
                                                .joinToString(" • "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = PitColors.TextSecondary
                                        )
                                    }

                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Button(onClick = {
                                            viewModel.launchRecipeTemplate(session)
                                            onNavigate(PitDestination.PIT)
                                        }) {
                                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Repeat")
                                        }
                                        FilledTonalButton(onClick = { viewModel.openHistoricalCook(session.id) }) {
                                            Icon(Icons.AutoMirrored.Rounded.ShowChart, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Graph")
                                        }
                                        OutlinedButton(onClick = { editingRecipeSession = session }) {
                                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Notes")
                                        }
                                        OutlinedButton(onClick = {
                                            viewModel.toggleGhostOverlay(session)
                                            onNavigate(PitDestination.GRAPH)
                                        }) {
                                            Icon(Icons.Rounded.Timeline, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Overlay")
                                        }
                                        OutlinedButton(onClick = {
                                            viewModel.exportCsv(session.id) { uri ->
                                                onShareFile(uri, "text/csv")
                                            }
                                        }) {
                                            Icon(Icons.Rounded.IosShare, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Export")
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

    pendingDeleteSession?.let { sess ->
        AlertDialog(
            onDismissRequest = { pendingDeleteSession = null },
            title = { Text("Delete Saved Cook?") },
            text = { Text("Remove \"${sess.title}\" and all recorded graph data permanently?") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PitColors.CriticalRedFill,
                        contentColor = Color.White
                    ),
                    onClick = {
                        viewModel.deleteSession(sess.id)
                        pendingDeleteSession = null
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteSession = null }) { Text("Cancel") }
            }
        )
    }

    editingRecipeSession?.let { sess ->
        var title by rememberSaveable(sess.id) { mutableStateOf(sess.title) }
        var rub by rememberSaveable(sess.id) { mutableStateOf(sess.rubAndPrepNotes) }
        var fuel by rememberSaveable(sess.id) { mutableStateOf(sess.fuelAndWoodSetup) }
        var weather by rememberSaveable(sess.id) { mutableStateOf(sess.ambientWeather) }
        var outcome by rememberSaveable(sess.id) { mutableStateOf(sess.outcomeNotes) }
        var rating by rememberSaveable(sess.id) { mutableIntStateOf(sess.ratingStars) }

        AlertDialog(
            onDismissRequest = { editingRecipeSession = null },
            title = { Text("Save Recipe & Cook Notes") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .imePadding()
                ) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Recipe Title") }, singleLine = true)
                    OutlinedTextField(value = rub, onValueChange = { rub = it }, label = { Text("Rub / Injection / Prep") })
                    OutlinedTextField(value = fuel, onValueChange = { fuel = it }, label = { Text("Fuel & Wood Chunks") })
                    OutlinedTextField(value = weather, onValueChange = { weather = it }, label = { Text("Ambient Weather / Wind") }, singleLine = true)
                    OutlinedTextField(value = outcome, onValueChange = { outcome = it }, label = { Text("Final Results & Notes") })
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("Rating:", style = MaterialTheme.typography.labelMedium)
                        Row(
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            (1..5).forEach { stars ->
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clickable { rating = stars }
                                ) {
                                    Text(
                                        text = if (stars <= rating) "★" else "☆",
                                        color = PitColors.Amber,
                                        style = MaterialTheme.typography.titleLarge
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.saveSessionAsRecipe(sess.id, title, rub, fuel, weather, outcome, rating)
                    editingRecipeSession = null
                }) { Text("Save Template") }
            },
            dismissButton = {
                TextButton(onClick = { editingRecipeSession = null }) { Text("Cancel") }
            }
        )
    }

    state.inspectingCook?.let { detail ->
        HistoricalCookDetailDialog(
            detail = detail,
            scale = state.snapshot.scale,
            onDismiss = { viewModel.closeHistoricalCook() },
            onCompareGhost = {
                viewModel.toggleGhostOverlay(detail.session)
                viewModel.closeHistoricalCook()
                onNavigate(PitDestination.GRAPH)
            },
            onExportCsv = {
                viewModel.exportCsv(detail.session.id) { uri ->
                    onShareFile(uri, "text/csv")
                }
            },
            onRepeat = {
                viewModel.launchRecipeTemplate(detail.session)
                viewModel.closeHistoricalCook()
                onNavigate(PitDestination.PIT)
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoricalCookDetailDialog(
    detail: HistoricalCookDetail,
    scale: TempScale,
    onDismiss: () -> Unit,
    onCompareGhost: () -> Unit,
    onExportCsv: () -> Unit,
    onRepeat: () -> Unit
) {
    val context = LocalContext.current
    val is24h = DateFormat.is24HourFormat(context)
    val timeFmt = remember(is24h) {
        SimpleDateFormat(if (is24h) "HH:mm:ss" else "h:mm:ss a", Locale.US)
    }
    val dateFmt = remember(is24h) {
        SimpleDateFormat(if (is24h) "MMM d, yyyy HH:mm" else "MMM d, yyyy h:mm a", Locale.US)
    }
    val sess = detail.session
    val durationMin = sess.endedAtMs?.let { ((it - sess.startedAtMs) / 60_000L).coerceAtLeast(0L) }
    val durationLabel = durationMin?.let {
        if (it >= 60) "${it / 60}h ${it % 60}m" else "${it}m"
    } ?: "--"
    val weightDisp = if (scale == TempScale.CELSIUS) {
        "${"%.1f".format(sess.weightLbs * 0.453592f)} kg"
    } else {
        "${"%.1f".format(sess.weightLbs)} lb"
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = PitColors.Background,
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
        ) {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(sess.title, style = MaterialTheme.typography.headlineSmall, color = PitColors.TextPrimary)
                            Text(
                                text = "${sess.cutName} ($weightDisp) • ${dateFmt.format(Date(sess.startedAtMs))} • $durationLabel • ${sess.ratingStars}★",
                                style = MaterialTheme.typography.labelMedium,
                                color = PitColors.TextSecondary
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close Cook Graph", tint = PitColors.TextPrimary)
                        }
                    }
                }

                item {
                    PitWatchChart(
                        points = detail.points,
                        notes = detail.notes,
                        ghostPoints = emptyList(),
                        scale = scale,
                        probe1Label = sess.meat1Name,
                        probe2Label = sess.meat2Name,
                        probe3Label = sess.meat3Name,
                        probe1Enabled = true,
                        probe2Enabled = detail.points.any { TemperatureUnits.isValidReading(it.meat2Wire) },
                        probe3Enabled = detail.points.any { TemperatureUnits.isValidReading(it.meat3Wire) },
                        pitLowWire = sess.pitTargetWire - 200,
                        pitHighWire = sess.pitTargetWire + 250,
                        meat1TargetWire = sess.meat1TargetWire,
                        compact = false
                    )
                }

                if (sess.rubAndPrepNotes.isNotBlank() || sess.fuelAndWoodSetup.isNotBlank() || sess.outcomeNotes.isNotBlank()) {
                    item {
                        PitCard(radius = 16.dp, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Cook Details", style = MaterialTheme.typography.titleMedium, color = PitColors.TextPrimary)
                                if (sess.rubAndPrepNotes.isNotBlank()) {
                                    Text("Prep: ${sess.rubAndPrepNotes}", style = MaterialTheme.typography.bodySmall, color = PitColors.TextSecondary)
                                }
                                if (sess.fuelAndWoodSetup.isNotBlank()) {
                                    Text("Fuel: ${sess.fuelAndWoodSetup}", style = MaterialTheme.typography.bodySmall, color = PitColors.TextSecondary)
                                }
                                if (sess.ambientWeather.isNotBlank()) {
                                    Text("Weather: ${sess.ambientWeather}", style = MaterialTheme.typography.bodySmall, color = PitColors.TextSecondary)
                                }
                                if (sess.outcomeNotes.isNotBlank()) {
                                    Text("Outcome: ${sess.outcomeNotes}", style = MaterialTheme.typography.bodyMedium, color = PitColors.Amber)
                                }
                            }
                        }
                    }
                }

                item {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(onClick = onRepeat) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Repeat Cook")
                        }
                        FilledTonalButton(onClick = onCompareGhost) {
                            Icon(Icons.Rounded.Timeline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Overlay on Graph")
                        }
                        OutlinedButton(onClick = onExportCsv) {
                            Icon(Icons.Rounded.IosShare, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Export Spreadsheet")
                        }
                    }
                }

                if (detail.notes.isNotEmpty()) {
                    item {
                        Text("Timeline Notes (${detail.notes.size})", style = MaterialTheme.typography.titleMedium, color = PitColors.TextPrimary)
                    }
                    items(detail.notes, key = { it.id }) { note ->
                        PitCard(radius = 12.dp, modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(shape = RoundedCornerShape(8.dp), color = PitColors.Ember.copy(alpha = 0.16f)) {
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
                                    Text(timeFmt.format(Date(note.epochSec * 1000L)), style = MaterialTheme.typography.labelSmall, color = PitColors.TextSecondary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetDetailCard(
    preset: CookPreset,
    scale: TempScale,
    weightLbs: Float,
    onWeightChange: (Float) -> Unit,
    onApplyOnly: () -> Unit,
    onApplyAndStart: () -> Unit
) {
    val pitDisp = TemperatureUnits.formatWireTemp(TemperatureUnits.fahrenheitToWire(preset.pitTempF), scale, true)
    val pullDisp = TemperatureUnits.formatWireTemp(TemperatureUnits.fahrenheitToWire(preset.pullTempF), scale, true)
    val warmDisp = TemperatureUnits.formatWireTemp(TemperatureUnits.fahrenheitToWire(preset.keepWarmF), scale, true)

    PitCard(radius = 20.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(preset.category.uppercase(), style = MaterialTheme.typography.labelSmall, color = PitColors.Ember)
                    Text(preset.name, style = MaterialTheme.typography.headlineSmall, color = PitColors.TextPrimary)
                }
                Surface(shape = RoundedCornerShape(12.dp), color = PitColors.SurfaceElevated) {
                    Text(
                        text = preset.formatEstimatedDuration(weightLbs),
                        style = MaterialTheme.typography.titleMedium,
                        color = PitColors.Amber,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            Column {
                val weightDisplay = if (scale == TempScale.CELSIUS) {
                    "Cut Weight: ${"%.1f".format(weightLbs * 0.453592f)} kg"
                } else {
                    "Cut Weight: ${"%.1f".format(weightLbs)} lbs"
                }
                Text(
                    text = weightDisplay,
                    style = MaterialTheme.typography.titleSmall,
                    color = PitColors.TextPrimary
                )
                PitSlider(
                    value = weightLbs,
                    onValueChange = onWeightChange,
                    valueRange = preset.minWeightLbs..preset.maxWeightLbs,
                    accentColor = PitColors.Ember
                )
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    MetricBox("Pit Temp", pitDisp, Modifier.weight(1f))
                    MetricBox("Pull Target", pullDisp, Modifier.weight(1f))
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    MetricBox("Rest Time", preset.formatRestDuration(), Modifier.weight(1f))
                    MetricBox("Keep Warm", warmDisp, Modifier.weight(1f))
                }
            }

            DinnerTimePlannerCard(
                cookMinutes = preset.estimatedCookMinutes(weightLbs),
                restMinutes = preset.restMinutes
            )

            Text("Wood Pairings", style = MaterialTheme.typography.labelMedium, color = PitColors.TextSecondary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                preset.woodPairings.forEach { wood ->
                    Surface(shape = RoundedCornerShape(10.dp), color = PitColors.SurfaceElevated) {
                        Text(
                            text = wood,
                            style = MaterialTheme.typography.labelMedium,
                            color = PitColors.TextPrimary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            Text("Fuel & Airflow Setup", style = MaterialTheme.typography.labelMedium, color = PitColors.TextSecondary)
            Text(preset.fuelSetup, style = MaterialTheme.typography.bodyMedium, color = PitColors.TextPrimary)

            Text("Tips", style = MaterialTheme.typography.labelMedium, color = PitColors.TextSecondary)
            Text(preset.wrapAdvice, style = MaterialTheme.typography.bodyMedium, color = PitColors.TextPrimary)

            Spacer(Modifier.height(2.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onApplyOnly, modifier = Modifier.weight(1f)) {
                    Text("Set Temps")
                }
                Button(onClick = onApplyAndStart, modifier = Modifier.weight(1f)) {
                    Text("Start This Cook")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DinnerTimePlannerCard(
    cookMinutes: Int,
    restMinutes: Int
) {
    val context = LocalContext.current
    val is24h = DateFormat.is24HourFormat(context)
    var serveHour24 by rememberSaveable { mutableIntStateOf(18) }
    var serveMin by rememberSaveable { mutableIntStateOf(0) }

    val schedule = remember(serveHour24, serveMin, cookMinutes, restMinutes, is24h) {
        val serveCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, serveHour24)
            set(Calendar.MINUTE, serveMin)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis < System.currentTimeMillis() - 3_600_000L) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        val pullCal = (serveCal.clone() as Calendar).apply { add(Calendar.MINUTE, -restMinutes) }
        val meatOnCal = (pullCal.clone() as Calendar).apply { add(Calendar.MINUTE, -cookMinutes) }
        val lightEggCal = (meatOnCal.clone() as Calendar).apply { add(Calendar.MINUTE, -30) }
        val fmt = SimpleDateFormat(if (is24h) "EEE HH:mm" else "EEE h:mm a", Locale.US)
        Triple(fmt.format(lightEggCal.time), fmt.format(meatOnCal.time), fmt.format(pullCal.time))
    }

    val serveLabel = remember(serveHour24, serveMin, is24h) {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, serveHour24)
            set(Calendar.MINUTE, serveMin)
        }
        SimpleDateFormat(if (is24h) "HH:mm" else "h:mm a", Locale.US).format(cal.time)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = PitColors.SurfaceElevated,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Dinner Time Planner",
                    style = MaterialTheme.typography.titleSmall,
                    color = PitColors.TextPrimary
                )
                Text(
                    text = "Eat at $serveLabel",
                    style = MaterialTheme.typography.labelLarge,
                    color = PitColors.Amber,
                    fontWeight = FontWeight.Bold
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(17 to "5:00 PM", 18 to "6:00 PM", 19 to "7:00 PM", 20 to "8:00 PM").forEach { (hr, lbl) ->
                    FilterChip(
                        selected = serveHour24 == hr && serveMin == 0,
                        onClick = {
                            serveHour24 = hr
                            serveMin = 0
                        },
                        label = { Text(lbl) }
                    )
                }
            }
            Text(
                text = "Light Egg: ${schedule.first}  •  Meat On: ${schedule.second}  •  Pull & Rest: ${schedule.third}",
                style = MaterialTheme.typography.labelMedium,
                color = PitColors.TextSecondary
            )
        }
    }
}

@Composable
private fun MetricBox(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = PitColors.SurfaceElevated,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp, horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = PitColors.TextSecondary,
                textAlign = TextAlign.Center,
                maxLines = 2
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = PitColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1
            )
        }
    }
}
