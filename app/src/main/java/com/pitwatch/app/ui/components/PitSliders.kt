package com.pitwatch.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.pitwatch.app.ui.theme.PitColors

/**
 * Tactile single-value slider with a circular 22dp glowing thumb and rounded track.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PitSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChangeFinished: (() -> Unit)? = null,
    accentColor: Color = PitColors.Ember,
    modifier: Modifier = Modifier
) {
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-3f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val trackInactive = PitColors.SurfaceBorder.copy(alpha = 0.7f)
    val thumbBorder = if (PitColors.current.isDark) Color.White.copy(alpha = 0.92f) else Color.White

    Slider(
        value = value,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        valueRange = valueRange,
        modifier = modifier,
        thumb = {
            PitSliderThumb(accentColor = accentColor, borderColor = thumbBorder)
        },
        track = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .background(trackInactive, RoundedCornerShape(99.dp)),
                contentAlignment = Alignment.CenterStart
            ) {
                if (fraction > 0.005f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .height(6.dp)
                            .background(accentColor, RoundedCornerShape(99.dp))
                    )
                }
            }
        }
    )
}

/**
 * Tactile two-thumb range slider with circular 22dp handles and filled sweet-spot track.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PitRangeSlider(
    value: ClosedFloatingPointRange<Float>,
    onValueChange: (ClosedFloatingPointRange<Float>) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChangeFinished: (() -> Unit)? = null,
    accentColor: Color = PitColors.Ember,
    modifier: Modifier = Modifier
) {
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-3f)
    val startFrac = ((value.start - valueRange.start) / span).coerceIn(0f, 1f)
    val endFrac = ((value.endInclusive - valueRange.start) / span).coerceIn(startFrac, 1f)
    val trackInactive = PitColors.SurfaceBorder.copy(alpha = 0.7f)
    val thumbBorder = if (PitColors.current.isDark) Color.White.copy(alpha = 0.92f) else Color.White

    RangeSlider(
        value = value,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        valueRange = valueRange,
        modifier = modifier,
        startThumb = {
            PitSliderThumb(accentColor = accentColor, borderColor = thumbBorder)
        },
        endThumb = {
            PitSliderThumb(accentColor = accentColor, borderColor = thumbBorder)
        },
        track = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .background(trackInactive, RoundedCornerShape(99.dp))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(endFrac)
                        .height(6.dp)
                ) {
                    val activeRatio = if (endFrac > 0.005f) ((endFrac - startFrac) / endFrac).coerceIn(0f, 1f) else 0f
                    if (activeRatio > 0f) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxWidth(activeRatio)
                                .height(6.dp)
                                .background(accentColor, RoundedCornerShape(99.dp))
                        )
                    }
                }
            }
        }
    )
}

@Composable
private fun PitSliderThumb(
    accentColor: Color,
    borderColor: Color
) {
    Box(
        modifier = Modifier
            .size(22.dp)
            .shadow(4.dp, CircleShape, clip = false)
            .background(accentColor, CircleShape)
            .border(2.5.dp, borderColor, CircleShape)
    )
}
