package com.pitwatch.app.ui.components

import android.text.format.DateFormat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pitwatch.app.data.CookNoteEntity
import com.pitwatch.app.data.TelemetryPointEntity
import com.pitwatch.app.protocol.TempScale
import com.pitwatch.app.protocol.TemperatureUnits
import com.pitwatch.app.ui.theme.PitCard
import com.pitwatch.app.ui.theme.PitColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sign

private enum class ChartTimeWindow(val label: String, val durationSec: Int?) {
    ALL("Full", null),
    H6("6h", 6 * 3600),
    H3("3h", 3 * 3600),
    H1("1h", 3600),
    M30("30m", 1800)
}

@Composable
fun PitWatchChart(
    points: List<TelemetryPointEntity>,
    notes: List<CookNoteEntity>,
    ghostPoints: List<TelemetryPointEntity>,
    scale: TempScale,
    probe1Label: String,
    probe2Label: String,
    probe3Label: String,
    modifier: Modifier = Modifier,
    probe1Enabled: Boolean = true,
    probe2Enabled: Boolean = true,
    probe3Enabled: Boolean = true,
    pitLowWire: Int? = null,
    pitHighWire: Int? = null,
    meat1TargetWire: Int? = null,
    meat1EtaMinutes: Int? = null,
    compact: Boolean = false,
    onToggleFullscreen: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val is24h = DateFormat.is24HourFormat(context)
    val haptics = LocalHapticFeedback.current
    val palette = PitColors.current
    val textMeasurer = rememberTextMeasurer()

    var showPit by remember { mutableStateOf(true) }
    var showM1 by remember { mutableStateOf(true) }
    var showM2 by remember { mutableStateOf(true) }
    var showM3 by remember { mutableStateOf(true) }
    var showSet by remember { mutableStateOf(true) }
    var showFan by remember { mutableStateOf(true) }
    var showGhost by remember { mutableStateOf(true) }
    var scrubbedIndex by remember { mutableStateOf<Int?>(null) }
    var selectedWindow by remember { mutableStateOf(ChartTimeWindow.ALL) }

    // Plot whenever a probe is enabled OR physically plugged in with live readings
    val hasLiveM1 = remember(points) { points.any { TemperatureUnits.isValidReading(it.meat1Wire) } }
    val hasLiveM2 = remember(points) { points.any { TemperatureUnits.isValidReading(it.meat2Wire) } }
    val hasLiveM3 = remember(points) { points.any { TemperatureUnits.isValidReading(it.meat3Wire) } }

    val availableM1 = probe1Enabled || hasLiveM1
    val availableM2 = probe2Enabled || hasLiveM2
    val availableM3 = probe3Enabled || hasLiveM3

    val plotM1 = availableM1 && showM1
    val plotM2 = availableM2 && showM2
    val plotM3 = availableM3 && showM3

    val timeFmtSec = remember(is24h) {
        SimpleDateFormat(if (is24h) "HH:mm:ss" else "h:mm:ss a", Locale.US)
    }
    val timeFmtAxis = remember(is24h) {
        SimpleDateFormat(if (is24h) "HH:mm" else "h:mm a", Locale.US)
    }

    val totalDurationSec = remember(points) {
        if (points.size >= 2) (points.last().epochSec - points.first().epochSec).coerceAtLeast(0) else 0
    }

    val visiblePoints = remember(points, selectedWindow) {
        val winSec = selectedWindow.durationSec
        val sliced = if (winSec == null || points.size < 4) {
            points
        } else {
            val cutoffSec = points.last().epochSec - winSec
            val filtered = points.filter { it.epochSec >= cutoffSec }
            if (filtered.size >= 4) filtered else points.takeLast(minOf(points.size, 8))
        }
        downsampleTelemetry(sliced, maxPoints = 320)
    }

    val visibleGhostPoints = remember(ghostPoints) {
        downsampleTelemetry(ghostPoints, maxPoints = 280)
    }

    // Stall detector: Probe 1 rising slower than 2°F/hr inside 145..180°F over at least 20 mins
    val inStallZone = remember(visiblePoints) {
        if (visiblePoints.size < 12) {
            false
        } else {
            val span = visiblePoints.last().epochSec - visiblePoints.first().epochSec
            if (span < 1200) {
                false
            } else {
                val recentCutoff = visiblePoints.last().epochSec - 1200
                val recentStart = visiblePoints.firstOrNull { it.epochSec >= recentCutoff } ?: visiblePoints.first()
                val recentEnd = visiblePoints.last()
                val dtHr = ((recentEnd.epochSec - recentStart.epochSec).coerceAtLeast(1) / 3600f)
                val m1StartF = TemperatureUnits.wireToDisplayFloat(recentStart.meat1Wire, TempScale.FAHRENHEIT)
                val m1EndF = TemperatureUnits.wireToDisplayFloat(recentEnd.meat1Wire, TempScale.FAHRENHEIT)
                if (m1StartF != null && m1EndF != null && m1EndF in 145f..180f && dtHr >= 0.25f) {
                    val rateF = (m1EndF - m1StartF) / dtHr
                    rateF in -1.5f..2.2f
                } else {
                    false
                }
            }
        }
    }

    val activePoint = scrubbedIndex?.let { visiblePoints.getOrNull(it) } ?: visiblePoints.lastOrNull()

    // Subtle pulsing live beacon animation
    val pulseTransition = rememberInfiniteTransition(label = "liveBeacon")
    val beaconScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 2.2f,
        animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Restart),
        label = "beaconRadius"
    )
    val beaconAlpha by pulseTransition.animateFloat(
        initialValue = 0.65f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Restart),
        label = "beaconAlpha"
    )

    PitCard(
        radius = 22.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Non-truncating Live Telemetry Pill Header + Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (activePoint != null) {
                        LiveReadoutPill(
                            label = "Pit",
                            value = TemperatureUnits.formatWireTemp(activePoint.pitWire, scale, true),
                            color = PitColors.Ember
                        )
                        if (plotM1 && TemperatureUnits.isValidReading(activePoint.meat1Wire)) {
                            LiveReadoutPill(
                                label = probe1Label,
                                value = TemperatureUnits.formatWireTemp(activePoint.meat1Wire, scale, true),
                                color = PitColors.Probe1
                            )
                        }
                        if (plotM2 && TemperatureUnits.isValidReading(activePoint.meat2Wire)) {
                            LiveReadoutPill(
                                label = probe2Label,
                                value = TemperatureUnits.formatWireTemp(activePoint.meat2Wire, scale, true),
                                color = PitColors.Probe2
                            )
                        }
                        if (plotM3 && TemperatureUnits.isValidReading(activePoint.meat3Wire)) {
                            LiveReadoutPill(
                                label = probe3Label,
                                value = TemperatureUnits.formatWireTemp(activePoint.meat3Wire, scale, true),
                                color = PitColors.Probe3
                            )
                        }
                        LiveReadoutPill(
                            label = "Fan",
                            value = "${TemperatureUnits.blowerToPercent(activePoint.blowerRaw)}%",
                            color = PitColors.FanBlue
                        )
                    } else {
                        Text(
                            text = "Live Graph",
                            style = MaterialTheme.typography.titleSmall,
                            color = PitColors.TextPrimary
                        )
                    }
                }

                if (inStallZone) {
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = PitColors.Amber.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = "Stall Zone",
                            style = MaterialTheme.typography.labelSmall,
                            color = PitColors.Amber,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                if (onToggleFullscreen != null && visiblePoints.size >= 2) {
                    IconButton(
                        onClick = onToggleFullscreen,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Fullscreen,
                            contentDescription = "Full-Screen Graph",
                            tint = PitColors.TextSecondary
                        )
                    }
                }
            }

            // Time-window controls (meaningful durations + Return to Live button)
            if (visiblePoints.size >= 4 && (!compact || scrubbedIndex != null || totalDurationSec >= 1800)) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        ChartTimeWindow.entries.forEach { win ->
                            val enabled = win.durationSec == null || totalDurationSec >= (win.durationSec / 3)
                            if (enabled || selectedWindow == win) {
                                val selected = selectedWindow == win
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) PitColors.Ember else PitColors.SurfaceElevated,
                                    onClick = {
                                        selectedWindow = win
                                        scrubbedIndex = null
                                    },
                                    modifier = Modifier.heightIn(min = 32.dp)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = win.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) Color.White else PitColors.TextSecondary,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (scrubbedIndex != null) {
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            onClick = { scrubbedIndex = null },
                            shape = RoundedCornerShape(10.dp),
                            color = PitColors.Ember.copy(alpha = 0.22f),
                            modifier = Modifier.heightIn(min = 32.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = "Back to Live",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = PitColors.Ember,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            val tempCanvasHeight = if (compact) 172.dp else 252.dp
            val fanStripHeight = if (showFan) 44.dp else 0.dp
            val containerHeight = tempCanvasHeight + fanStripHeight + 34.dp

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(containerHeight)
                    .background(palette.chartBackground, RoundedCornerShape(16.dp))
                    .padding(horizontal = 10.dp, vertical = 10.dp)
            ) {
                if (visiblePoints.size < 2) {
                    Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Waiting for temperature readings to plot your cook curve",
                            style = MaterialTheme.typography.bodyMedium,
                            color = PitColors.TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    val hasEtaProjection = !compact &&
                        scrubbedIndex == null &&
                        plotM1 &&
                        meat1TargetWire != null &&
                        meat1EtaMinutes != null &&
                        meat1EtaMinutes in 2..960 &&
                        TemperatureUnits.isValidReading(visiblePoints.last().meat1Wire)

                    val rightRunwayFrac = if (hasEtaProjection) 0.16f else 0.08f

                    val tempBounds = remember(
                        visiblePoints,
                        visibleGhostPoints,
                        scale,
                        showPit,
                        plotM1,
                        plotM2,
                        plotM3,
                        showSet,
                        showGhost,
                        pitLowWire,
                        pitHighWire,
                        meat1TargetWire
                    ) {
                        val allTemps = mutableListOf<Float>()
                        fun collectFrom(pt: TelemetryPointEntity, pitOnly: Boolean) {
                            if (showPit || pitOnly) TemperatureUnits.wireToDisplayFloat(pt.pitWire, scale)?.let(allTemps::add)
                            if (!pitOnly) {
                                if (showSet) TemperatureUnits.wireToDisplayFloat(pt.setTempWire, scale)?.let(allTemps::add)
                                if (plotM1) TemperatureUnits.wireToDisplayFloat(pt.meat1Wire, scale)?.let(allTemps::add)
                                if (plotM2) TemperatureUnits.wireToDisplayFloat(pt.meat2Wire, scale)?.let(allTemps::add)
                                if (plotM3) TemperatureUnits.wireToDisplayFloat(pt.meat3Wire, scale)?.let(allTemps::add)
                            }
                        }
                        visiblePoints.forEach { collectFrom(it, false) }
                        if (showGhost) visibleGhostPoints.forEach { collectFrom(it, true) }
                        if (showPit && pitLowWire != null) TemperatureUnits.wireToDisplayFloat(pitLowWire, scale)?.let(allTemps::add)
                        if (showPit && pitHighWire != null) TemperatureUnits.wireToDisplayFloat(pitHighWire, scale)?.let(allTemps::add)
                        if (plotM1 && meat1TargetWire != null) TemperatureUnits.wireToDisplayFloat(meat1TargetWire, scale)?.let(allTemps::add)

                        val step = if (scale == TempScale.FAHRENHEIT) 25f else 10f
                        val rawMin = ((allTemps.minOrNull() ?: 60f) - step * 0.45f).coerceAtLeast(0f)
                        val rawMax = ((allTemps.maxOrNull() ?: 275f) + step * 0.45f)
                        val niceMin = floor(rawMin / step) * step
                        val niceMax = (ceil(rawMax / step) * step).coerceAtLeast(niceMin + step * 2f)
                        niceMin to niceMax
                    }

                    val firstSec = visiblePoints.first().epochSec
                    val lastSec = visiblePoints.last().epochSec
                    val midSec = firstSec + ((lastSec - firstSec) / 2)

                    Column(modifier = Modifier.fillMaxSize()) {
                        // Top Main Temperature Canvas + Left Y Axis + Floating Frosted Inspect Tooltip
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        ) {
                            Column(
                                modifier = Modifier
                                    .widthIn(min = 42.dp)
                                    .fillMaxHeight(),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                val midT = ((tempBounds.first + tempBounds.second) / 2f).toInt()
                                Text(
                                    "${tempBounds.second.toInt()}${scale.symbol}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = PitColors.TextSecondary,
                                    maxLines = 1
                                )
                                Text(
                                    "$midT°",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = PitColors.TextSecondary.copy(alpha = 0.72f),
                                    maxLines = 1
                                )
                                Text(
                                    "${tempBounds.first.toInt()}${scale.symbol}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = PitColors.TextSecondary,
                                    maxLines = 1
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            ) {
                                val plotFraction = 1f - rightRunwayFrac

                                Canvas(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .semantics {
                                            contentDescription =
                                                "Cook temperature chart from ${tempBounds.first.toInt()} to ${tempBounds.second.toInt()} ${scale.symbol}"
                                        }
                                        .pointerInput(visiblePoints, firstSec, lastSec, plotFraction) {
                                            detectTapGestures { pos ->
                                                val frac = ((pos.x / size.width.toFloat()) / plotFraction).coerceIn(0f, 1f)
                                                scrubbedIndex = findNearestIndexByFraction(visiblePoints, firstSec, lastSec, frac)
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                        .pointerInput(visiblePoints, firstSec, lastSec, plotFraction) {
                                            detectHorizontalDragGestures(
                                                onHorizontalDrag = { change, _ ->
                                                    change.consume()
                                                    val frac = ((change.position.x / size.width.toFloat()) / plotFraction).coerceIn(0f, 1f)
                                                    scrubbedIndex = findNearestIndexByFraction(visiblePoints, firstSec, lastSec, frac)
                                                }
                                            )
                                        }
                                ) {
                                    val totalW = size.width
                                    val w = totalW * plotFraction
                                    val h = size.height
                                    val (minT, maxT) = tempBounds
                                    val rangeT = (maxT - minT).coerceAtLeast(1f)
                                    val spanSec = (lastSec - firstSec).coerceAtLeast(1).toFloat()

                                    fun xAtTime(epochSec: Int, fallbackIdx: Int, total: Int): Float {
                                        return if (lastSec > firstSec) {
                                            (((epochSec - firstSec).toFloat() / spanSec) * w).coerceIn(0f, w)
                                        } else if (total <= 1) {
                                            0f
                                        } else {
                                            (fallbackIdx.toFloat() / (total - 1).toFloat()) * w
                                        }
                                    }

                                    fun yForTemp(temp: Float): Float =
                                        h - (((temp - minT) / rangeT) * h)

                                    // 1. Horizontal reference gridlines
                                    val gridSteps = 4
                                    for (i in 0..gridSteps) {
                                        val y = (h / gridSteps) * i
                                        drawLine(
                                            color = palette.chartGrid.copy(alpha = 0.42f),
                                            start = Offset(0f, y),
                                            end = Offset(totalW, y),
                                            strokeWidth = 1f
                                        )
                                    }

                                    // 2. Lid-Open shaded vertical event zones
                                    var lidSpanStart: Float? = null
                                    visiblePoints.forEachIndexed { idx, pt ->
                                        val x = xAtTime(pt.epochSec, idx, visiblePoints.size)
                                        if (pt.isLidOpen && lidSpanStart == null) {
                                            lidSpanStart = x
                                        } else if ((!pt.isLidOpen || idx == visiblePoints.lastIndex) && lidSpanStart != null) {
                                            val startX = lidSpanStart!!
                                            val rectW = (x - startX).coerceAtLeast(6.dp.toPx())
                                            drawRect(
                                                color = palette.amber.copy(alpha = 0.11f),
                                                topLeft = Offset(startX, 0f),
                                                size = Size(rectW, h)
                                            )
                                            lidSpanStart = null
                                        }
                                    }

                                    // 3. Pit Sweet-Spot Comfort Band (between Pit Low & High limits)
                                    if (showPit && pitLowWire != null && pitHighWire != null) {
                                        val lowD = TemperatureUnits.wireToDisplayFloat(pitLowWire, scale)
                                        val highD = TemperatureUnits.wireToDisplayFloat(pitHighWire, scale)
                                        if (lowD != null && highD != null && highD > lowD) {
                                            val bandTop = yForTemp(highD).coerceIn(0f, h)
                                            val bandBottom = yForTemp(lowD).coerceIn(0f, h)
                                            if (bandBottom > bandTop) {
                                                drawRect(
                                                    color = palette.pitOk.copy(alpha = if (palette.isDark) 0.08f else 0.11f),
                                                    topLeft = Offset(0f, bandTop),
                                                    size = Size(w, bandBottom - bandTop)
                                                )
                                            }
                                        }
                                    }

                                    // 4. Meat 1 Pull Target dashed horizontal goal line
                                    if (plotM1 && meat1TargetWire != null) {
                                        val pullD = TemperatureUnits.wireToDisplayFloat(meat1TargetWire, scale)
                                        if (pullD != null) {
                                            val pullY = yForTemp(pullD).coerceIn(4f, h - 4f)
                                            drawLine(
                                                color = palette.probe1.copy(alpha = 0.45f),
                                                start = Offset(0f, pullY),
                                                end = Offset(totalW, pullY),
                                                strokeWidth = 1.4.dp.toPx(),
                                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
                                            )
                                        }
                                    }

                                    // 5. Prior Cook (Ghost) smooth curve
                                    if (showGhost && visibleGhostPoints.size >= 2) {
                                        val ghostStart = visibleGhostPoints.first().epochSec
                                        val ghostSpan = (visibleGhostPoints.last().epochSec - ghostStart).coerceAtLeast(1).toFloat()
                                        val ghostPts = visibleGhostPoints.mapNotNull { pt ->
                                            val t = TemperatureUnits.wireToDisplayFloat(pt.pitWire, scale) ?: return@mapNotNull null
                                            Offset((((pt.epochSec - ghostStart) / ghostSpan) * w).coerceIn(0f, w), yForTemp(t))
                                        }
                                        if (ghostPts.size >= 2) {
                                            drawPath(
                                                path = buildMonotonePath(ghostPts),
                                                color = palette.chartGhost.copy(alpha = 0.35f),
                                                style = Stroke(
                                                    width = 1.9.dp.toPx(),
                                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                                                )
                                            )
                                        }
                                    }

                                    // Helper to extract Offset list for any wire series cleanly
                                    fun collectCoords(selector: (TelemetryPointEntity) -> Int): List<List<Offset>> {
                                        val segments = mutableListOf<MutableList<Offset>>()
                                        var current = mutableListOf<Offset>()
                                        visiblePoints.forEachIndexed { idx, pt ->
                                            val t = TemperatureUnits.wireToDisplayFloat(selector(pt), scale)
                                            if (t == null) {
                                                if (current.isNotEmpty()) {
                                                    segments.add(current)
                                                    current = mutableListOf()
                                                }
                                            } else {
                                                current.add(Offset(xAtTime(pt.epochSec, idx, visiblePoints.size), yForTemp(t)))
                                            }
                                        }
                                        if (current.isNotEmpty()) segments.add(current)
                                        return segments
                                    }

                                    // 6. Soft Ember gradient fill under smooth Pit curve
                                    if (showPit) {
                                        collectCoords { it.pitWire }.forEach { seg ->
                                            if (seg.size >= 2) {
                                                val fillPath = buildMonotonePath(seg).apply {
                                                    lineTo(seg.last().x, h)
                                                    lineTo(seg.first().x, h)
                                                    close()
                                                }
                                                drawPath(
                                                    path = fillPath,
                                                    brush = Brush.verticalGradient(
                                                        colors = listOf(palette.ember.copy(alpha = 0.26f), Color.Transparent)
                                                    )
                                                )
                                            }
                                        }
                                    }

                                    fun drawSmoothSeries(
                                        color: Color,
                                        dashed: Boolean = false,
                                        glow: Boolean = false,
                                        strokeWidthDp: Float = 2.6f,
                                        selector: (TelemetryPointEntity) -> Int
                                    ) {
                                        collectCoords(selector).forEach { seg ->
                                            if (seg.size >= 2) {
                                                val smooth = buildMonotonePath(seg)
                                                if (glow && palette.isDark) {
                                                    drawPath(
                                                        path = smooth,
                                                        color = color.copy(alpha = 0.22f),
                                                        style = Stroke(
                                                            width = (strokeWidthDp + 5f).dp.toPx(),
                                                            cap = StrokeCap.Round,
                                                            join = StrokeJoin.Round
                                                        )
                                                    )
                                                }
                                                drawPath(
                                                    path = smooth,
                                                    color = color,
                                                    style = Stroke(
                                                        width = strokeWidthDp.dp.toPx(),
                                                        cap = StrokeCap.Round,
                                                        join = StrokeJoin.Round,
                                                        pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(12f, 8f)) else null
                                                    )
                                                )
                                            }
                                        }
                                    }

                                    if (showSet) drawSmoothSeries(palette.amber.copy(alpha = 0.85f), dashed = true, strokeWidthDp = 1.8f) { it.setTempWire }
                                    if (showPit) drawSmoothSeries(palette.ember, glow = true, strokeWidthDp = 2.7f) { it.pitWire }
                                    if (plotM1) drawSmoothSeries(palette.probe1, strokeWidthDp = 2.5f) { it.meat1Wire }
                                    if (plotM2) drawSmoothSeries(palette.probe2, strokeWidthDp = 2.3f) { it.meat2Wire }
                                    if (plotM3) drawSmoothSeries(palette.probe3, strokeWidthDp = 2.3f) { it.meat3Wire }

                                    // 7. ETA Future Projection Runway for Probe 1
                                    if (hasEtaProjection) {
                                        val lastPt = visiblePoints.last()
                                        val m1Now = TemperatureUnits.wireToDisplayFloat(lastPt.meat1Wire, scale)
                                        val pullD = TemperatureUnits.wireToDisplayFloat(meat1TargetWire!!, scale)
                                        if (m1Now != null && pullD != null) {
                                            val startPt = Offset(w, yForTemp(m1Now))
                                            val targetEnd = Offset(totalW - 6.dp.toPx(), yForTemp(pullD).coerceIn(8f, h - 8f))
                                            drawLine(
                                                color = palette.probe1.copy(alpha = 0.65f),
                                                start = startPt,
                                                end = targetEnd,
                                                strokeWidth = 2.dp.toPx(),
                                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                                            )
                                            drawCircle(
                                                color = palette.probe1,
                                                radius = 4.dp.toPx(),
                                                center = targetEnd
                                            )
                                        }
                                    }

                                    // 8. Timeline note pins + mini tag badges
                                    notes.forEach { note ->
                                        if (note.epochSec in firstSec..lastSec) {
                                            val x = xAtTime(note.epochSec, 0, 2)
                                            drawLine(
                                                color = palette.amber.copy(alpha = 0.6f),
                                                start = Offset(x, 16.dp.toPx()),
                                                end = Offset(x, h),
                                                strokeWidth = 1.4f,
                                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f))
                                            )
                                            drawCircle(color = palette.amber, radius = 4.dp.toPx(), center = Offset(x, 12.dp.toPx()))
                                            if (!compact) {
                                                drawMiniTagBadge(
                                                    textMeasurer = textMeasurer,
                                                    text = note.tag.take(7),
                                                    centerX = x,
                                                    topY = 2.dp.toPx(),
                                                    maxW = totalW,
                                                    bgColor = palette.amber,
                                                    textColor = Color(0xFF1A1000)
                                                )
                                            }
                                        }
                                    }

                                    // 9. Right-Edge Live Endpoint Beacons + Inline Value Pills
                                    if (scrubbedIndex == null) {
                                        val lastPt = visiblePoints.last()
                                        val drawnPillYs = mutableListOf<Float>()
                                        fun drawEndpoint(wire: Int, color: Color, show: Boolean, pulse: Boolean) {
                                            if (!show) return
                                            val t = TemperatureUnits.wireToDisplayFloat(wire, scale) ?: return
                                            val y = yForTemp(t).coerceIn(8.dp.toPx(), h - 8.dp.toPx())
                                            val center = Offset(w, y)
                                            if (pulse) {
                                                drawCircle(
                                                    color = color.copy(alpha = beaconAlpha),
                                                    radius = 4.dp.toPx() * beaconScale,
                                                    center = center
                                                )
                                            }
                                            drawCircle(color = palette.chartBackground, radius = 4.5.dp.toPx(), center = center)
                                            drawCircle(color = color, radius = 3.2.dp.toPx(), center = center)

                                            // Collision-avoid right-edge pill Y
                                            var pillY = y
                                            drawnPillYs.forEach { prevY ->
                                                if (abs(pillY - prevY) < 18.dp.toPx()) {
                                                    pillY = (prevY + if (pillY >= prevY) 18.dp.toPx() else -18.dp.toPx())
                                                        .coerceIn(10.dp.toPx(), h - 10.dp.toPx())
                                                }
                                            }
                                            drawnPillYs.add(pillY)
                                            drawValuePillAtEdge(
                                                textMeasurer = textMeasurer,
                                                label = "${t.roundToInt()}°",
                                                startX = w + 5.dp.toPx(),
                                                centerY = pillY,
                                                maxW = totalW,
                                                pillColor = color
                                            )
                                        }
                                        drawEndpoint(lastPt.pitWire, palette.ember, showPit, pulse = true)
                                        drawEndpoint(lastPt.meat1Wire, palette.probe1, plotM1, pulse = true)
                                        drawEndpoint(lastPt.meat2Wire, palette.probe2, plotM2, pulse = false)
                                        drawEndpoint(lastPt.meat3Wire, palette.probe3, plotM3, pulse = false)
                                    }

                                    // 10. Scrubbing crosshair + intersection dots
                                    scrubbedIndex?.let { sIdx ->
                                        val pt = visiblePoints.getOrNull(sIdx) ?: return@let
                                        val x = xAtTime(pt.epochSec, sIdx, visiblePoints.size)
                                        drawLine(
                                            color = palette.textPrimary.copy(alpha = 0.65f),
                                            start = Offset(x, 0f),
                                            end = Offset(x, h),
                                            strokeWidth = 1.5f
                                        )
                                        fun drawDot(wire: Int, color: Color, show: Boolean) {
                                            if (!show) return
                                            val t = TemperatureUnits.wireToDisplayFloat(wire, scale) ?: return
                                            val y = yForTemp(t)
                                            drawCircle(color = palette.chartBackground, radius = 5.5.dp.toPx(), center = Offset(x, y))
                                            drawCircle(color = color, radius = 3.8.dp.toPx(), center = Offset(x, y))
                                        }
                                        drawDot(pt.pitWire, palette.ember, showPit)
                                        drawDot(pt.meat1Wire, palette.probe1, plotM1)
                                        drawDot(pt.meat2Wire, palette.probe2, plotM2)
                                        drawDot(pt.meat3Wire, palette.probe3, plotM3)
                                    }
                                }

                                // Floating Frosted Inspect Tooltip Card when Scrubbing
                                scrubbedIndex?.let { sIdx ->
                                    val pt = visiblePoints.getOrNull(sIdx)
                                    if (pt != null) {
                                        val scrubOnRight = sIdx > visiblePoints.size / 2
                                        val tooltipAlign = if (scrubOnRight) Alignment.TopStart else Alignment.TopEnd
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = PitColors.SurfaceElevated.copy(alpha = 0.94f),
                                            border = BorderStroke(1.dp, PitColors.SurfaceBorder),
                                            shadowElevation = 6.dp,
                                            modifier = Modifier
                                                .align(tooltipAlign)
                                                .padding(6.dp)
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                                verticalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Text(
                                                    text = timeFmtSec.format(Date(pt.epochSec * 1000L)) +
                                                        if (pt.isLidOpen) " • Lid Open" else "",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (pt.isLidOpen) PitColors.Amber else PitColors.TextSecondary,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Text(
                                                    text = "Pit ${TemperatureUnits.formatWireTemp(pt.pitWire, scale, true)}" +
                                                        " / ${TemperatureUnits.formatWireTemp(pt.setTempWire, scale, true)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = PitColors.Ember,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                if (plotM1 && TemperatureUnits.isValidReading(pt.meat1Wire)) {
                                                    Text(
                                                        text = "$probe1Label ${TemperatureUnits.formatWireTemp(pt.meat1Wire, scale, true)}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = PitColors.Probe1
                                                    )
                                                }
                                                if (plotM2 && TemperatureUnits.isValidReading(pt.meat2Wire)) {
                                                    Text(
                                                        text = "$probe2Label ${TemperatureUnits.formatWireTemp(pt.meat2Wire, scale, true)}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = PitColors.Probe2
                                                    )
                                                }
                                                Text(
                                                    text = "Airflow ${TemperatureUnits.blowerToPercent(pt.blowerRaw)}%",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = PitColors.FanBlue
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Dedicated Synchronized Airflow (Fan %) Strip underneath temp plot
                        if (showFan) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(fanStripHeight),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .widthIn(min = 42.dp)
                                        .fillMaxHeight(),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Text(
                                        text = "FAN",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = PitColors.FanBlue,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Canvas(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                ) {
                                    val w = size.width * (1f - rightRunwayFrac)
                                    val h = size.height
                                    val spanSec = (lastSec - firstSec).coerceAtLeast(1).toFloat()

                                    fun xFan(epochSec: Int, idx: Int): Float = if (lastSec > firstSec) {
                                        (((epochSec - firstSec).toFloat() / spanSec) * w).coerceIn(0f, w)
                                    } else if (visiblePoints.size <= 1) 0f else (idx.toFloat() / (visiblePoints.size - 1)) * w

                                    drawLine(
                                        color = palette.chartGrid.copy(alpha = 0.5f),
                                        start = Offset(0f, h - 1f),
                                        end = Offset(w, h - 1f),
                                        strokeWidth = 1f
                                    )

                                    val strokePts = visiblePoints.mapIndexed { idx, pt ->
                                        val pct = TemperatureUnits.blowerToPercent(pt.blowerRaw) / 100f
                                        Offset(xFan(pt.epochSec, idx), h - (pct * (h - 4.dp.toPx())) - 1f)
                                    }
                                    if (strokePts.size >= 2) {
                                        val smooth = buildMonotonePath(strokePts)
                                        val fillPath = Path().apply {
                                            addPath(smooth)
                                            lineTo(strokePts.last().x, h)
                                            lineTo(strokePts.first().x, h)
                                            close()
                                        }
                                        drawPath(fillPath, color = palette.fanBlue.copy(alpha = 0.24f))
                                        drawPath(
                                            path = smooth,
                                            color = palette.fanBlue,
                                            style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                                        )
                                    }

                                    scrubbedIndex?.let { sIdx ->
                                        val pt = visiblePoints.getOrNull(sIdx) ?: return@let
                                        val x = xFan(pt.epochSec, sIdx)
                                        drawLine(
                                            color = palette.textPrimary.copy(alpha = 0.55f),
                                            start = Offset(x, 0f),
                                            end = Offset(x, h),
                                            strokeWidth = 1.5f
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                        // Bottom X-axis time labels aligned under chart canvas
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 42.dp, end = 24.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                timeFmtAxis.format(Date(firstSec * 1000L)),
                                style = MaterialTheme.typography.labelSmall,
                                color = PitColors.TextSecondary
                            )
                            Text(
                                timeFmtAxis.format(Date(midSec * 1000L)),
                                style = MaterialTheme.typography.labelSmall,
                                color = PitColors.TextSecondary.copy(alpha = 0.72f)
                            )
                            Text(
                                timeFmtAxis.format(Date(lastSec * 1000L)),
                                style = MaterialTheme.typography.labelSmall,
                                color = PitColors.TextSecondary
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item { SeriesToggleChip("Pit", showPit, PitColors.Ember) { showPit = !showPit } }
                item { SeriesToggleChip("Target", showSet, PitColors.Amber) { showSet = !showSet } }
                if (availableM1) {
                    item { SeriesToggleChip(probe1Label, showM1, PitColors.Probe1) { showM1 = !showM1 } }
                }
                if (availableM2) {
                    item { SeriesToggleChip(probe2Label, showM2, PitColors.Probe2) { showM2 = !showM2 } }
                }
                if (availableM3) {
                    item { SeriesToggleChip(probe3Label, showM3, PitColors.Probe3) { showM3 = !showM3 } }
                }
                item { SeriesToggleChip("Airflow", showFan, PitColors.FanBlue) { showFan = !showFan } }
                if (ghostPoints.isNotEmpty()) {
                    item { SeriesToggleChip("Prior Cook", showGhost, PitColors.ChartGhost) { showGhost = !showGhost } }
                }
            }
        }
    }
}

/**
 * Fritsch-Carlson monotonic cubic Hermite spline path so temperature curves look smooth and
 * organic without artificial overshoot or ringing after rapid setpoint changes or lid events.
 */
private fun buildMonotonePath(pts: List<Offset>): Path {
    val path = Path()
    if (pts.isEmpty()) return path
    path.moveTo(pts.first().x, pts.first().y)
    if (pts.size == 2) {
        path.lineTo(pts[1].x, pts[1].y)
        return path
    }
    val n = pts.size
    val dx = FloatArray(n - 1)
    val dy = FloatArray(n - 1)
    val m = FloatArray(n - 1)
    for (i in 0 until n - 1) {
        dx[i] = (pts[i + 1].x - pts[i].x).coerceAtLeast(0.5f)
        dy[i] = pts[i + 1].y - pts[i].y
        m[i] = dy[i] / dx[i]
    }
    val tangents = FloatArray(n)
    tangents[0] = m[0]
    for (i in 1 until n - 1) {
        val mPrev = m[i - 1]
        val mNext = m[i]
        tangents[i] = if (mPrev * mNext <= 0f) {
            0f
        } else {
            val common = dx[i - 1] + dx[i]
            (3f * common) / ((common + dx[i]) / mPrev + (common + dx[i - 1]) / mNext)
        }
    }
    tangents[n - 1] = m[n - 2]

    // Clamp overshoots
    for (i in 0 until n - 1) {
        if (abs(m[i]) < 1e-4f) {
            tangents[i] = 0f
            tangents[i + 1] = 0f
        } else {
            val a = tangents[i] / m[i]
            val b = tangents[i + 1] / m[i]
            val sq = a * a + b * b
            if (sq > 9f) {
                val tau = 3f / kotlin.math.sqrt(sq)
                tangents[i] = tau * a * m[i]
                tangents[i + 1] = tau * b * m[i]
            }
        }
    }

    for (i in 0 until n - 1) {
        val segDx = dx[i] / 3f
        val cp1 = Offset(pts[i].x + segDx, pts[i].y + tangents[i] * segDx)
        val cp2 = Offset(pts[i + 1].x - segDx, pts[i + 1].y - tangents[i + 1] * segDx)
        path.cubicTo(cp1.x, cp1.y, cp2.x, cp2.y, pts[i + 1].x, pts[i + 1].y)
    }
    return path
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawValuePillAtEdge(
    textMeasurer: TextMeasurer,
    label: String,
    startX: Float,
    centerY: Float,
    maxW: Float,
    pillColor: Color
) {
    val style = TextStyle(
        color = Color.White,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold
    )
    val layout = textMeasurer.measure(label, style)
    val padH = 4.dp.toPx()
    val padV = 1.5.dp.toPx()
    val pillW = layout.size.width + padH * 2f
    val pillH = layout.size.height + padV * 2f
    if (startX + pillW > maxW + 2.dp.toPx()) return
    val top = (centerY - pillH / 2f).coerceIn(0f, size.height - pillH)
    drawRoundRect(
        color = pillColor.copy(alpha = 0.92f),
        topLeft = Offset(startX, top),
        size = Size(pillW, pillH),
        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
    )
    drawText(
        textLayoutResult = layout,
        topLeft = Offset(startX + padH, top + padV)
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMiniTagBadge(
    textMeasurer: TextMeasurer,
    text: String,
    centerX: Float,
    topY: Float,
    maxW: Float,
    bgColor: Color,
    textColor: Color
) {
    val style = TextStyle(
        color = textColor,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold
    )
    val layout = textMeasurer.measure(text, style)
    val padH = 4.dp.toPx()
    val padV = 1.dp.toPx()
    val pillW = layout.size.width + padH * 2f
    val pillH = layout.size.height + padV * 2f
    val left = (centerX - pillW / 2f).coerceIn(2f, (maxW - pillW - 2f).coerceAtLeast(2f))
    drawRoundRect(
        color = bgColor,
        topLeft = Offset(left, topY),
        size = Size(pillW, pillH),
        cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
    )
    drawText(
        textLayoutResult = layout,
        topLeft = Offset(left + padH, topY + padV)
    )
}

@Composable
private fun LiveReadoutPill(
    label: String,
    value: String,
    color: Color
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = color.copy(alpha = 0.14f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(color, CircleShape)
            )
            Text(
                text = "$label $value",
                style = MaterialTheme.typography.labelSmall,
                color = PitColors.TextPrimary,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

private fun findNearestIndexByFraction(
    points: List<TelemetryPointEntity>,
    firstSec: Int,
    lastSec: Int,
    fraction: Float
): Int {
    if (points.isEmpty()) return 0
    if (lastSec <= firstSec) {
        return (fraction * (points.size - 1)).toInt().coerceIn(0, points.lastIndex)
    }
    val targetSec = firstSec + ((lastSec - firstSec) * fraction).toInt()
    var lo = 0
    var hi = points.lastIndex
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (points[mid].epochSec < targetSec) lo = mid + 1 else hi = mid
    }
    return if (lo > 0 && abs(points[lo - 1].epochSec - targetSec) <= abs(points[lo].epochSec - targetSec)) {
        lo - 1
    } else {
        lo
    }
}

private fun downsampleTelemetry(
    input: List<TelemetryPointEntity>,
    maxPoints: Int
): List<TelemetryPointEntity> {
    if (input.size <= maxPoints) return input
    val result = ArrayList<TelemetryPointEntity>(maxPoints)
    val step = input.size.toFloat() / maxPoints.toFloat()
    var i = 0f
    while (i.toInt() < input.size - 1) {
        result.add(input[i.toInt()])
        i += step
    }
    result.add(input.last())
    return result
}

@Composable
private fun SeriesToggleChip(
    label: String,
    selected: Boolean,
    color: Color,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        leadingIcon = {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(if (selected) color else color.copy(alpha = 0.3f), CircleShape)
            )
        },
        label = {
            Text(
                text = label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = color.copy(alpha = 0.18f),
            selectedLabelColor = PitColors.TextPrimary,
            containerColor = PitColors.SurfaceElevated,
            labelColor = PitColors.TextSecondary
        )
    )
}
