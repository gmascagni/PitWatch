package com.pitwatch.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pitwatch.app.protocol.TemperatureUnits
import com.pitwatch.app.protocol.TransportKind
import com.pitwatch.app.transport.ControllerSnapshot
import com.pitwatch.app.ui.theme.PitCard
import com.pitwatch.app.ui.theme.PitColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun StatusHaloDial(
    snapshot: ControllerSnapshot,
    hasActiveAlarm: Boolean,
    isRamping: Boolean,
    pitRateDegPerHour: Float? = null,
    onStepSetpoint: (Int) -> Unit,
    onClickSetpoint: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val pitDisp = TemperatureUnits.wireToDisplayRounded(snapshot.pitWire, snapshot.scale)
    val setDisp = TemperatureUnits.wireToDisplayRounded(snapshot.setTempWire, snapshot.scale)
    val validPit = TemperatureUnits.isValidReading(snapshot.pitWire)
    val offline = snapshot.activeTransport == TransportKind.NONE && !validPit
    val controlsEnabled = snapshot.activeTransport != TransportKind.NONE
    val holdingTolWire = TemperatureUnits.deltaFahrenheitToWire(7)
    val isHolding = validPit && abs(snapshot.pitWire - snapshot.setTempWire) <= holdingTolWire

    val targetHaloColor = when {
        hasActiveAlarm -> PitColors.CriticalRed
        snapshot.lidOpen || isRamping -> PitColors.Amber
        offline || !validPit -> PitColors.SurfaceBorder
        isHolding -> PitColors.PitOk
        snapshot.pitWire < snapshot.setTempWire -> PitColors.PitCool
        else -> PitColors.Ember
    }

    val haloColor by animateColorAsState(
        targetValue = targetHaloColor,
        animationSpec = tween(durationMillis = 500),
        label = "haloColor"
    )

    val shouldPulse = hasActiveAlarm || snapshot.lidOpen || isRamping
    val pulseAlpha = if (shouldPulse) {
        val pulse = rememberInfiniteTransition(label = "haloPulse")
        val animated by pulse.animateFloat(
            initialValue = 0.28f,
            targetValue = 0.72f,
            animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
            label = "pulseAlpha"
        )
        animated
    } else {
        if (validPit) 0.42f else 0f
    }

    val rawTargetRatio = if (validPit && setDisp > 0) {
        (pitDisp.toFloat() / (setDisp * 1.25f)).coerceIn(0.04f, 1f)
    } else {
        0f
    }
    val animatedRatio by animateFloatAsState(
        targetValue = rawTargetRatio,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "dialRatio"
    )
    val animatedBlower by animateFloatAsState(
        targetValue = snapshot.blowerPercent / 100f,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "blowerRatio"
    )

    val statusWord = when {
        snapshot.lidOpen -> "LID OPEN"
        hasActiveAlarm -> "ALARM"
        isRamping -> "SLOWING DOWN"
        offline -> "OFFLINE"
        !validPit -> "NO PROBE"
        isHolding -> "HOLDING"
        snapshot.pitWire < snapshot.setTempWire -> "HEATING"
        else -> "HOT"
    }

    val tempDescription = if (validPit) "$pitDisp${snapshot.scale.symbol}" else "Offline"
    val palette = PitColors.current
    val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 1.45f)
    val dialSize = (204f * (1f + (fontScale - 1f) * 0.45f)).dp.coerceAtMost(268.dp)

    PitCard(
        radius = 24.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(dialSize)
                    .semantics(mergeDescendants = true) {
                        contentDescription = "Pit status $statusWord, current temperature $tempDescription, target $setDisp${snapshot.scale.symbol}, fan ${snapshot.blowerPercent} percent"
                    }
            ) {
                Canvas(modifier = Modifier.size(dialSize)) {
                    val strokePx = 14.dp.toPx()
                    val inset = strokePx / 2f + 2.dp.toPx()
                    val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                    val topLeft = Offset(inset, inset)
                    val radius = arcSize.minDimension / 2f
                    val center = Offset(size.width / 2f, size.height / 2f)

                    if (pulseAlpha > 0f) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(haloColor.copy(alpha = pulseAlpha * 0.35f), Color.Transparent)
                            ),
                            radius = size.minDimension / 2f
                        )
                    }

                    // Background track + subtle dial tick marks around 270deg arc
                    for (step in 0..18) {
                        val frac = step / 18f
                        val tickRad = (135f + 270f * frac) * (PI / 180.0)
                        val isMajor = step % 3 == 0
                        val tickInner = radius + strokePx * 0.62f
                        val tickOuter = radius + strokePx * (if (isMajor) 0.96f else 0.80f)
                        drawLine(
                            color = palette.surfaceBorder.copy(alpha = if (isMajor) 0.85f else 0.45f),
                            start = Offset(
                                center.x + (tickInner * cos(tickRad)).toFloat(),
                                center.y + (tickInner * sin(tickRad)).toFloat()
                            ),
                            end = Offset(
                                center.x + (tickOuter * cos(tickRad)).toFloat(),
                                center.y + (tickOuter * sin(tickRad)).toFloat()
                            ),
                            strokeWidth = if (isMajor) 2.dp.toPx() else 1.2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }

                    drawArc(
                        color = palette.surfaceElevated,
                        startAngle = 135f,
                        sweepAngle = 270f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )

                    // Active gauge arc
                    if (animatedRatio > 0.005f) {
                        val sweep = 270f * animatedRatio
                        drawArc(
                            color = haloColor,
                            startAngle = 135f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                        // Luminous tip dot
                        val tipRad = (135f + sweep) * (PI / 180.0)
                        val tipOffset = Offset(
                            x = center.x + (radius * cos(tipRad)).toFloat(),
                            y = center.y + (radius * sin(tipRad)).toFloat()
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.85f),
                            radius = 3.5.dp.toPx(),
                            center = tipOffset
                        )
                    }

                    // Target setpoint notch at 80% of 270deg sweep (angle 351deg)
                    if (controlsEnabled) {
                        val targetAngleRad = (135f + 270f * 0.8f) * (PI / 180.0)
                        val innerR = radius - strokePx * 0.55f
                        val outerR = radius + strokePx * 0.55f
                        drawLine(
                            color = palette.amber,
                            start = Offset(
                                center.x + (innerR * cos(targetAngleRad)).toFloat(),
                                center.y + (innerR * sin(targetAngleRad)).toFloat()
                            ),
                            end = Offset(
                                center.x + (outerR * cos(targetAngleRad)).toFloat(),
                                center.y + (outerR * sin(targetAngleRad)).toFloat()
                            ),
                            strokeWidth = 2.5.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 30.dp)
                ) {
                    Text(
                        text = statusWord,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (offline) PitColors.TextSecondary else haloColor,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                        maxLines = 1
                    )
                    if (validPit) {
                        val annotatedTemp = buildAnnotatedString {
                            withStyle(
                                SpanStyle(
                                    fontSize = 46.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = PitColors.TextPrimary
                                )
                            ) {
                                append(pitDisp.toString())
                            }
                            withStyle(
                                SpanStyle(
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = PitColors.TextSecondary,
                                    baselineShift = BaselineShift(0.6f)
                                )
                            ) {
                                append(snapshot.scale.symbol)
                            }
                        }
                        Text(
                            text = annotatedTemp,
                            style = MaterialTheme.typography.displayLarge.copy(
                                fontSize = 46.sp,
                                lineHeight = 50.sp,
                                letterSpacing = (-1).sp
                            ),
                            maxLines = 1
                        )
                        val delta = pitDisp - setDisp
                        val trendSuffix = pitRateDegPerHour?.let { rate ->
                            val r = rate.toInt()
                            when {
                                r >= 3 -> " • ↑${r}°/hr"
                                r <= -3 -> " • ↓${abs(r)}°/hr"
                                else -> ""
                            }
                        }.orEmpty()
                        val deltaText = when {
                            abs(delta) <= 2 -> "On target$trendSuffix"
                            delta > 0 -> "+$delta° above$trendSuffix"
                            else -> "${abs(delta)}° below$trendSuffix"
                        }
                        Text(
                            text = deltaText,
                            style = MaterialTheme.typography.labelSmall,
                            color = PitColors.TextSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = TemperatureUnits.formatWireTemp(snapshot.pitWire, snapshot.scale),
                            style = MaterialTheme.typography.displayLarge.copy(fontSize = 44.sp, lineHeight = 48.sp),
                            color = PitColors.TextPrimary,
                            maxLines = 1
                        )
                    }
                }
            }

            val stepDisplay = if (snapshot.scale == com.pitwatch.app.protocol.TempScale.FAHRENHEIT) 5 else 2
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.alpha(if (controlsEnabled) 1f else 0.45f)
            ) {
                Surface(
                    enabled = controlsEnabled,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onStepSetpoint(-stepDisplay)
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = PitColors.SurfaceElevated
                ) {
                    Text(
                        text = "-$stepDisplay°",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = PitColors.TextPrimary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = PitColors.SurfaceElevated,
                    border = BorderStroke(1.dp, PitColors.Amber.copy(alpha = 0.35f)),
                    modifier = Modifier.clickable(enabled = controlsEnabled, onClick = onClickSetpoint)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = "Target $setDisp${snapshot.scale.symbol}",
                            style = MaterialTheme.typography.titleMedium,
                            color = PitColors.Amber,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            tint = PitColors.Amber.copy(alpha = 0.75f),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                Surface(
                    enabled = controlsEnabled,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onStepSetpoint(stepDisplay)
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = PitColors.SurfaceElevated
                ) {
                    Text(
                        text = "+$stepDisplay°",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = PitColors.TextPrimary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Air,
                        contentDescription = null,
                        tint = PitColors.FanBlue,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Fan Speed",
                        style = MaterialTheme.typography.labelMedium,
                        color = PitColors.TextSecondary
                    )
                }
                Text(
                    text = "${snapshot.blowerPercent}%",
                    style = MaterialTheme.typography.titleMedium,
                    color = PitColors.FanBlue,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            LinearProgressIndicator(
                progress = { animatedBlower },
                color = PitColors.FanBlue,
                trackColor = PitColors.SurfaceElevated,
                strokeCap = StrokeCap.Round,
                gapSize = 0.dp,
                drawStopIndicator = {},
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
            )
        }
    }
}
