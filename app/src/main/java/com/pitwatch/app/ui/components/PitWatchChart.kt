package com.pitwatch.app.ui.components

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    compact: Boolean = false
) {
    val context = LocalContext.current
    val is24h = DateFormat.is24HourFormat(context)
    val haptics = LocalHapticFeedback.current
    val palette = PitColors.current
    var showPit by remember { mutableStateOf(true) }
    var showM1 by remember { mutableStateOf(true) }
    var showM2 by remember { mutableStateOf(true) }
    var showM3 by remember { mutableStateOf(true) }
    var showSet by remember { mutableStateOf(true) }
    var showFan by remember { mutableStateOf(true) }
    var showGhost by remember { mutableStateOf(true) }
    var scrubbedIndex by remember { mutableStateOf<Int?>(null) }
    var zoomWindowFrac by remember { mutableFloatStateOf(1f) }

    val plotM1 = probe1Enabled && showM1
    val plotM2 = probe2Enabled && showM2
    val plotM3 = probe3Enabled && showM3

    val timeFmtSec = remember(is24h) {
        SimpleDateFormat(if (is24h) "HH:mm:ss" else "h:mm:ss a", Locale.US)
    }
    val timeFmtAxis = remember(is24h) {
        SimpleDateFormat(if (is24h) "HH:mm" else "h:mm a", Locale.US)
    }

    val visiblePoints = remember(points, zoomWindowFrac) {
        val sliced = if (points.size <= 4 || zoomWindowFrac >= 0.99f) {
            points
        } else {
            val count = (points.size * zoomWindowFrac).toInt().coerceAtLeast(4)
            points.takeLast(count)
        }
        downsampleTelemetry(sliced, maxPoints = 360)
    }

    val visibleGhostPoints = remember(ghostPoints) {
        downsampleTelemetry(ghostPoints, maxPoints = 360)
    }

    val selectedPoint = scrubbedIndex?.let { idx -> visiblePoints.getOrNull(idx) } ?: visiblePoints.lastOrNull()

    PitCard(
        radius = 22.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (selectedPoint != null) {
                        val parts = buildList {
                            add(timeFmtSec.format(Date(selectedPoint.epochSec * 1000L)))
                            add("Pit ${TemperatureUnits.formatWireTemp(selectedPoint.pitWire, scale, true)}")
                            if (plotM1) add("$probe1Label ${TemperatureUnits.formatWireTemp(selectedPoint.meat1Wire, scale, true)}")
                            if (plotM2) add("$probe2Label ${TemperatureUnits.formatWireTemp(selectedPoint.meat2Wire, scale, true)}")
                            if (plotM3) add("$probe3Label ${TemperatureUnits.formatWireTemp(selectedPoint.meat3Wire, scale, true)}")
                            add("Fan ${TemperatureUnits.blowerToPercent(selectedPoint.blowerRaw)}%")
                        }
                        parts.joinToString(" • ")
                    } else {
                        "Live Graph"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = PitColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                if (scrubbedIndex != null) {
                    Surface(
                        onClick = { scrubbedIndex = null },
                        shape = RoundedCornerShape(10.dp),
                        color = PitColors.Ember.copy(alpha = 0.2f),
                        modifier = Modifier.heightIn(min = 36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Text(
                                text = "Live",
                                style = MaterialTheme.typography.labelSmall,
                                color = PitColors.Ember,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (!compact && points.size >= 8) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(1f to "All", 0.5f to "50%", 0.25f to "25%").forEach { (frac, label) ->
                            val selected = zoomWindowFrac == frac
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) PitColors.Ember else PitColors.SurfaceElevated,
                                onClick = {
                                    zoomWindowFrac = frac
                                    scrubbedIndex = null
                                },
                                modifier = Modifier.heightIn(min = 36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) Color.White else PitColors.TextSecondary,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            val chartHeight = if (compact) 190.dp else 280.dp
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(chartHeight)
                    .background(palette.chartBackground, RoundedCornerShape(14.dp))
                    .padding(horizontal = 10.dp, vertical = 10.dp)
            ) {
                if (visiblePoints.size < 2) {
                    Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Waiting for telemetry points to plot temperatures over time",
                            style = MaterialTheme.typography.bodyMedium,
                            color = PitColors.TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    val tempBounds = remember(visiblePoints, visibleGhostPoints, scale, showPit, plotM1, plotM2, plotM3, showSet, showGhost) {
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

                        val step = if (scale == TempScale.FAHRENHEIT) 25f else 10f
                        val rawMin = ((allTemps.minOrNull() ?: 60f) - step * 0.4f).coerceAtLeast(0f)
                        val rawMax = ((allTemps.maxOrNull() ?: 275f) + step * 0.4f)
                        val niceMin = floor(rawMin / step) * step
                        val niceMax = (ceil(rawMax / step) * step).coerceAtLeast(niceMin + step * 2f)
                        niceMin to niceMax
                    }

                    val firstSec = visiblePoints.first().epochSec
                    val lastSec = visiblePoints.last().epochSec
                    val midSec = firstSec + ((lastSec - firstSec) / 2)

                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            // Dedicated Y-axis label gutter so numbers never collide with lines
                            Column(
                                modifier = Modifier
                                    .widthIn(min = 46.dp)
                                    .fillMaxHeight(),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                val midT = ((tempBounds.first + tempBounds.second) / 2f).toInt()
                                Text("${tempBounds.second.toInt()}${scale.symbol}", style = MaterialTheme.typography.labelSmall, color = PitColors.TextSecondary, maxLines = 1)
                                Text("$midT°", style = MaterialTheme.typography.labelSmall, color = PitColors.TextSecondary.copy(alpha = 0.7f), maxLines = 1)
                                Text("${tempBounds.first.toInt()}${scale.symbol}", style = MaterialTheme.typography.labelSmall, color = PitColors.TextSecondary, maxLines = 1)
                            }

                            Canvas(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .semantics {
                                        contentDescription = "Cook temperature chart from ${tempBounds.first.toInt()} to ${tempBounds.second.toInt()} ${scale.symbol}"
                                    }
                                    .pointerInput(visiblePoints, firstSec, lastSec) {
                                        detectTapGestures { pos ->
                                            val frac = (pos.x / size.width.toFloat()).coerceIn(0f, 1f)
                                            scrubbedIndex = findNearestIndexByFraction(visiblePoints, firstSec, lastSec, frac)
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                    .pointerInput(visiblePoints, firstSec, lastSec) {
                                        detectHorizontalDragGestures(
                                            onHorizontalDrag = { change, _ ->
                                                change.consume()
                                                val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                                scrubbedIndex = findNearestIndexByFraction(visiblePoints, firstSec, lastSec, frac)
                                            }
                                        )
                                    }
                            ) {
                                val w = size.width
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

                                // Horizontal reference grid lines
                                val gridSteps = 4
                                for (i in 0..gridSteps) {
                                    val y = (h / gridSteps) * i
                                    drawLine(
                                        color = palette.chartGrid.copy(alpha = 0.45f),
                                        start = Offset(0f, y),
                                        end = Offset(w, y),
                                        strokeWidth = 1f
                                    )
                                }

                                // Fan % filled area on secondary 0..100% scale
                                if (showFan) {
                                    val fanPath = Path()
                                    fanPath.moveTo(0f, h)
                                    visiblePoints.forEachIndexed { idx, pt ->
                                        val x = xAtTime(pt.epochSec, idx, visiblePoints.size)
                                        val fanPct = TemperatureUnits.blowerToPercent(pt.blowerRaw) / 100f
                                        val y = h - (fanPct * h * 0.42f)
                                        fanPath.lineTo(x, y)
                                    }
                                    fanPath.lineTo(w, h)
                                    fanPath.close()
                                    drawPath(fanPath, color = palette.fanBlue.copy(alpha = 0.18f))
                                }

                                // Ghost template curve aligned by elapsed cook duration
                                if (showGhost && visibleGhostPoints.size >= 2) {
                                    val ghostStart = visibleGhostPoints.first().epochSec
                                    val ghostSpan = (visibleGhostPoints.last().epochSec - ghostStart).coerceAtLeast(1).toFloat()
                                    val ghostPath = Path()
                                    var started = false
                                    visibleGhostPoints.forEach { pt ->
                                        val t = TemperatureUnits.wireToDisplayFloat(pt.pitWire, scale) ?: return@forEach
                                        val x = (((pt.epochSec - ghostStart) / ghostSpan) * w).coerceIn(0f, w)
                                        val y = yForTemp(t)
                                        if (!started) {
                                            ghostPath.moveTo(x, y)
                                            started = true
                                        } else {
                                            ghostPath.lineTo(x, y)
                                        }
                                    }
                                    if (started) {
                                        drawPath(
                                            path = ghostPath,
                                            color = palette.chartGhost.copy(alpha = 0.35f),
                                            style = Stroke(
                                                width = 2.dp.toPx(),
                                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
                                            )
                                        )
                                    }
                                }

                                // Soft Ember gradient under Pit curve
                                if (showPit) {
                                    val areaPath = Path()
                                    var areaStarted = false
                                    var firstX = 0f
                                    var lastX = 0f
                                    visiblePoints.forEachIndexed { idx, pt ->
                                        val t = TemperatureUnits.wireToDisplayFloat(pt.pitWire, scale) ?: return@forEachIndexed
                                        val x = xAtTime(pt.epochSec, idx, visiblePoints.size)
                                        val y = yForTemp(t)
                                        if (!areaStarted) {
                                            firstX = x
                                            areaPath.moveTo(x, h)
                                            areaPath.lineTo(x, y)
                                            areaStarted = true
                                        } else {
                                            areaPath.lineTo(x, y)
                                        }
                                        lastX = x
                                    }
                                    if (areaStarted && lastX > firstX) {
                                        areaPath.lineTo(lastX, h)
                                        areaPath.close()
                                        drawPath(
                                            path = areaPath,
                                            brush = Brush.verticalGradient(
                                                colors = listOf(palette.ember.copy(alpha = 0.22f), Color.Transparent)
                                            )
                                        )
                                    }
                                }

                                fun drawSeries(
                                    color: Color,
                                    dashed: Boolean = false,
                                    selector: (TelemetryPointEntity) -> Int
                                ) {
                                    val path = Path()
                                    var started = false
                                    visiblePoints.forEachIndexed { idx, pt ->
                                        val t = TemperatureUnits.wireToDisplayFloat(selector(pt), scale)
                                        if (t == null) {
                                            started = false
                                            return@forEachIndexed
                                        }
                                        val x = xAtTime(pt.epochSec, idx, visiblePoints.size)
                                        val y = yForTemp(t)
                                        if (!started) {
                                            path.moveTo(x, y)
                                            started = true
                                        } else {
                                            path.lineTo(x, y)
                                        }
                                    }
                                    drawPath(
                                        path = path,
                                        color = color,
                                        style = Stroke(
                                            width = if (dashed) 1.8.dp.toPx() else 2.5.dp.toPx(),
                                            cap = StrokeCap.Round,
                                            join = StrokeJoin.Round,
                                            pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(12f, 8f)) else null
                                        )
                                    )
                                }

                                if (showSet) drawSeries(palette.amber.copy(alpha = 0.85f), dashed = true) { it.setTempWire }
                                if (showPit) drawSeries(palette.ember) { it.pitWire }
                                if (plotM1) drawSeries(palette.probe1) { it.meat1Wire }
                                if (plotM2) drawSeries(palette.probe2) { it.meat2Wire }
                                if (plotM3) drawSeries(palette.probe3) { it.meat3Wire }

                                // Timeline note pins
                                notes.forEach { note ->
                                    if (note.epochSec in firstSec..lastSec) {
                                        val x = xAtTime(note.epochSec, 0, 2)
                                        drawLine(
                                            color = palette.amber.copy(alpha = 0.6f),
                                            start = Offset(x, 0f),
                                            end = Offset(x, h),
                                            strokeWidth = 1.5f
                                        )
                                        drawCircle(color = palette.amber, radius = 4.5.dp.toPx(), center = Offset(x, 8.dp.toPx()))
                                    }
                                }

                                // Scrubbing crosshair + intersection dots
                                scrubbedIndex?.let { sIdx ->
                                    val pt = visiblePoints.getOrNull(sIdx) ?: return@let
                                    val x = xAtTime(pt.epochSec, sIdx, visiblePoints.size)
                                    drawLine(
                                        color = palette.textPrimary.copy(alpha = 0.6f),
                                        start = Offset(x, 0f),
                                        end = Offset(x, h),
                                        strokeWidth = 1.5f
                                    )
                                    fun drawDot(wire: Int, color: Color, show: Boolean) {
                                        if (!show) return
                                        val t = TemperatureUnits.wireToDisplayFloat(wire, scale) ?: return
                                        val y = yForTemp(t)
                                        drawCircle(color = palette.chartBackground, radius = 5.dp.toPx(), center = Offset(x, y))
                                        drawCircle(color = color, radius = 3.5.dp.toPx(), center = Offset(x, y))
                                    }
                                    drawDot(pt.pitWire, palette.ember, showPit)
                                    drawDot(pt.meat1Wire, palette.probe1, plotM1)
                                    drawDot(pt.meat2Wire, palette.probe2, plotM2)
                                    drawDot(pt.meat3Wire, palette.probe3, plotM3)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                        // Bottom X-axis time labels aligned under chart canvas
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 46.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(timeFmtAxis.format(Date(firstSec * 1000L)), style = MaterialTheme.typography.labelSmall, color = PitColors.TextSecondary)
                            Text(timeFmtAxis.format(Date(midSec * 1000L)), style = MaterialTheme.typography.labelSmall, color = PitColors.TextSecondary.copy(alpha = 0.7f))
                            Text(timeFmtAxis.format(Date(lastSec * 1000L)), style = MaterialTheme.typography.labelSmall, color = PitColors.TextSecondary)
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
                if (probe1Enabled) {
                    item { SeriesToggleChip(probe1Label, showM1, PitColors.Probe1) { showM1 = !showM1 } }
                }
                if (probe2Enabled) {
                    item { SeriesToggleChip(probe2Label, showM2, PitColors.Probe2) { showM2 = !showM2 } }
                }
                if (probe3Enabled) {
                    item { SeriesToggleChip(probe3Label, showM3, PitColors.Probe3) { showM3 = !showM3 } }
                }
                item { SeriesToggleChip("Fan%", showFan, PitColors.FanBlue) { showFan = !showFan } }
                if (ghostPoints.isNotEmpty()) {
                    item { SeriesToggleChip("Ghost", showGhost, PitColors.ChartGhost) { showGhost = !showGhost } }
                }
            }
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
