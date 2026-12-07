package com.pitwatch.app.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class AppThemeMode(val wire: String, val label: String) {
    DARK("dark", "Night Smoke"),
    DAYLIGHT("daylight", "Daylight Outdoor");

    companion object {
        fun fromWire(value: String?): AppThemeMode =
            entries.firstOrNull { it.wire.equals(value, ignoreCase = true) } ?: DARK
    }
}

@Immutable
data class PitPalette(
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceBorder: Color,
    val ember: Color,
    val amber: Color,
    val pitOk: Color,
    val pitCool: Color,
    val criticalRed: Color,
    val criticalRedFill: Color,
    val probe1: Color,
    val probe2: Color,
    val probe3: Color,
    val fanBlue: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val chartBackground: Color,
    val chartGrid: Color,
    val chartGhost: Color,
    val isDark: Boolean
)

val DarkPitPalette = PitPalette(
    background = Color(0xFF100E0D),
    surface = Color(0xFF191614),
    surfaceElevated = Color(0xFF231F1C),
    surfaceBorder = Color(0xFF38302B),
    ember = Color(0xFFFF6B2C),
    amber = Color(0xFFFFB020),
    pitOk = Color(0xFF22C55E),
    pitCool = Color(0xFF60A5FA),
    criticalRed = Color(0xFFFF4D4D),
    criticalRedFill = Color(0xFFDC2626),
    probe1 = Color(0xFF22D3EE),
    probe2 = Color(0xFF34D399),
    probe3 = Color(0xFFC084FC),
    fanBlue = Color(0xFF67B7E1),
    textPrimary = Color(0xFFF7F4F0),
    textSecondary = Color(0xFFB3AAA2),
    chartBackground = Color(0xFF0D0B0A),
    chartGrid = Color(0xFF332C28),
    chartGhost = Color(0xFFE7E2DC),
    isDark = true
)

val DaylightPitPalette = PitPalette(
    background = Color(0xFFF6F2EC),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFEDE6DC),
    surfaceBorder = Color(0xFFD0C5B7),
    ember = Color(0xFFD9480F),
    amber = Color(0xFFB45309),
    pitOk = Color(0xFF15803D),
    pitCool = Color(0xFF1D4ED8),
    criticalRed = Color(0xFFDC2626),
    criticalRedFill = Color(0xFFB91C1C),
    probe1 = Color(0xFF0284C7),
    probe2 = Color(0xFF059669),
    probe3 = Color(0xFF7E22CE),
    fanBlue = Color(0xFF0369A1),
    textPrimary = Color(0xFF171311),
    textSecondary = Color(0xFF574E47),
    chartBackground = Color(0xFFFAF7F2),
    chartGrid = Color(0xFFD6CEC2),
    chartGhost = Color(0xFF3D3632),
    isDark = false
)

val LocalPitColors = staticCompositionLocalOf { DarkPitPalette }

object PitColors {
    val current: PitPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalPitColors.current

    val Background: Color @Composable @ReadOnlyComposable get() = current.background
    val Surface: Color @Composable @ReadOnlyComposable get() = current.surface
    val SurfaceElevated: Color @Composable @ReadOnlyComposable get() = current.surfaceElevated
    val SurfaceBorder: Color @Composable @ReadOnlyComposable get() = current.surfaceBorder
    val Ember: Color @Composable @ReadOnlyComposable get() = current.ember
    val Amber: Color @Composable @ReadOnlyComposable get() = current.amber
    val PitOk: Color @Composable @ReadOnlyComposable get() = current.pitOk
    val PitCool: Color @Composable @ReadOnlyComposable get() = current.pitCool
    val CriticalRed: Color @Composable @ReadOnlyComposable get() = current.criticalRed
    val CriticalRedFill: Color @Composable @ReadOnlyComposable get() = current.criticalRedFill
    val Probe1: Color @Composable @ReadOnlyComposable get() = current.probe1
    val Probe2: Color @Composable @ReadOnlyComposable get() = current.probe2
    val Probe3: Color @Composable @ReadOnlyComposable get() = current.probe3
    val FanBlue: Color @Composable @ReadOnlyComposable get() = current.fanBlue
    val TextPrimary: Color @Composable @ReadOnlyComposable get() = current.textPrimary
    val TextSecondary: Color @Composable @ReadOnlyComposable get() = current.textSecondary
    val ChartBackground: Color @Composable @ReadOnlyComposable get() = current.chartBackground
    val ChartGrid: Color @Composable @ReadOnlyComposable get() = current.chartGrid
    val ChartGhost: Color @Composable @ReadOnlyComposable get() = current.chartGhost
    val AmberHighlightBg: Color
        @Composable @ReadOnlyComposable get() =
            if (current.isDark) Color(0xFF231C12) else Color(0xFFFFF4E5)
}

private val PitWatchDarkScheme = darkColorScheme(
    primary = DarkPitPalette.ember,
    onPrimary = Color(0xFF1B0A00),
    primaryContainer = Color(0xFF4B210B),
    onPrimaryContainer = Color(0xFFFFDCCB),
    secondary = DarkPitPalette.amber,
    onSecondary = Color(0xFF211400),
    secondaryContainer = Color(0xFF2B2420),
    onSecondaryContainer = DarkPitPalette.textPrimary,
    tertiary = DarkPitPalette.probe1,
    background = DarkPitPalette.background,
    onBackground = DarkPitPalette.textPrimary,
    surface = DarkPitPalette.surface,
    onSurface = DarkPitPalette.textPrimary,
    surfaceVariant = DarkPitPalette.surfaceElevated,
    onSurfaceVariant = DarkPitPalette.textSecondary,
    surfaceContainerLowest = Color(0xFF0A0908),
    surfaceContainerLow = Color(0xFF141210),
    surfaceContainer = DarkPitPalette.surface,
    surfaceContainerHigh = DarkPitPalette.surfaceElevated,
    surfaceContainerHighest = Color(0xFF2E2824),
    outline = DarkPitPalette.surfaceBorder,
    outlineVariant = DarkPitPalette.surfaceBorder.copy(alpha = 0.55f),
    error = DarkPitPalette.criticalRed,
    onError = Color.White
)

private val PitWatchDaylightScheme = lightColorScheme(
    primary = DaylightPitPalette.ember,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE5D9),
    onPrimaryContainer = Color(0xFF431407),
    secondary = DaylightPitPalette.amber,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE7DFD4),
    onSecondaryContainer = DaylightPitPalette.textPrimary,
    tertiary = DaylightPitPalette.probe1,
    background = DaylightPitPalette.background,
    onBackground = DaylightPitPalette.textPrimary,
    surface = DaylightPitPalette.surface,
    onSurface = DaylightPitPalette.textPrimary,
    surfaceVariant = DaylightPitPalette.surfaceElevated,
    onSurfaceVariant = DaylightPitPalette.textSecondary,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFAF7F2),
    surfaceContainer = DaylightPitPalette.surface,
    surfaceContainerHigh = DaylightPitPalette.surfaceElevated,
    surfaceContainerHighest = Color(0xFFE4DDD2),
    outline = DaylightPitPalette.surfaceBorder,
    outlineVariant = DaylightPitPalette.surfaceBorder.copy(alpha = 0.7f),
    error = DaylightPitPalette.criticalRed,
    onError = Color.White
)

private val PitWatchTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 48.sp,
        lineHeight = 52.sp,
        fontFeatureSettings = "tnum"
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontFeatureSettings = "tnum"
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 21.sp,
        lineHeight = 26.sp,
        fontFeatureSettings = "tnum"
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 19.sp,
        lineHeight = 24.sp,
        fontFeatureSettings = "tnum"
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontFeatureSettings = "tnum"
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontFeatureSettings = "tnum"
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum"
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum"
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontFeatureSettings = "tnum"
    )
)

@Composable
fun PitCard(
    modifier: Modifier = Modifier,
    radius: Dp = 18.dp,
    containerColor: Color = PitColors.Surface,
    borderColor: Color = PitColors.SurfaceBorder.copy(alpha = 0.65f),
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(radius)
    val border = BorderStroke(1.dp, borderColor)
    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = shape,
            color = containerColor,
            border = border,
            modifier = modifier,
            content = content
        )
    } else {
        Surface(
            shape = shape,
            color = containerColor,
            border = border,
            modifier = modifier,
            content = content
        )
    }
}

@Composable
fun PitWatchTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val palette = if (themeMode == AppThemeMode.DAYLIGHT) DaylightPitPalette else DarkPitPalette
    val scheme = if (themeMode == AppThemeMode.DAYLIGHT) PitWatchDaylightScheme else PitWatchDarkScheme
    CompositionLocalProvider(LocalPitColors provides palette) {
        MaterialTheme(
            colorScheme = scheme,
            typography = PitWatchTypography,
            content = content
        )
    }
}
