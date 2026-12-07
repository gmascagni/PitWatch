package com.pitwatch.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import androidx.core.content.FileProvider
import com.pitwatch.app.protocol.TempScale
import com.pitwatch.app.protocol.TemperatureUnits
import com.pitwatch.app.ui.ProbeTelemetryStats
import java.io.File
import java.io.FileOutputStream
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Renders a high-contrast 1080x1350 shareable PNG summary card of a live or saved cook
 * (Big Green Egg temps, food probe curves, airflow strip, KPI cards, and timeline notes).
 */
object CookCardExporter {

    private const val WIDTH = 1080
    private const val HEIGHT = 1350

    fun exportSummaryPng(
        context: Context,
        title: String,
        subtitle: String,
        weightLbs: Float?,
        points: List<TelemetryPointEntity>,
        notes: List<CookNoteEntity>,
        scale: TempScale,
        probe1Label: String,
        probe2Label: String,
        probeStats: Map<Int, ProbeTelemetryStats>
    ): Uri? {
        if (points.isEmpty()) return null

        val bmp = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val bgColor = 0xFF100E0D.toInt()
        val surfaceColor = 0xFF191614.toInt()
        val chartBgColor = 0xFF0D0B0A.toInt()
        val borderColor = 0xFF38302B.toInt()
        val emberColor = 0xFFFF6B2C.toInt()
        val amberColor = 0xFFFFB020.toInt()
        val pitOkColor = 0xFF22C55E.toInt()
        val probe1Color = 0xFF22D3EE.toInt()
        val probe2Color = 0xFF34D399.toInt()
        val fanColor = 0xFF67B7E1.toInt()
        val textPrimary = 0xFFF7F4F0.toInt()
        val textSecondary = 0xFFB3AAA2.toInt()

        canvas.drawColor(bgColor)

        // Subtle ember ambient vignette in top-right corner
        val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                WIDTH * 0.88f,
                HEIGHT * 0.08f,
                560f,
                intArrayOf(0x36FF6B2C, 0x00FF6B2C),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), vignettePaint)

        val boldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val regularPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        // Kicker + Brand
        boldPaint.color = emberColor
        boldPaint.textSize = 24f
        boldPaint.letterSpacing = 0.08f
        canvas.drawText("PITWATCH  •  BIG GREEN EGG + EGG GENIUS", 64f, 84f, boldPaint)
        boldPaint.letterSpacing = 0f

        // Title
        boldPaint.color = textPrimary
        boldPaint.textSize = 54f
        val clippedTitle = if (title.length > 26) title.take(25) + "…" else title
        canvas.drawText(clippedTitle.ifBlank { "Backyard Cook" }, 64f, 148f, boldPaint)

        // Subtitle + Weight + Duration
        val durationSec = (points.last().epochSec - points.first().epochSec).coerceAtLeast(0)
        val hrs = durationSec / 3600
        val mins = (durationSec % 3600) / 60
        val durStr = if (hrs > 0) "${hrs}h ${mins}m logged" else "${mins}m logged"
        val wtStr = weightLbs?.takeIf { it > 0f }?.let {
            if (scale == TempScale.CELSIUS) " • ${"%.1f".format(it * 0.453592f)} kg" else " • ${"%.1f".format(it)} lbs"
        }.orEmpty()
        regularPaint.color = textSecondary
        regularPaint.textSize = 28f
        canvas.drawText("${subtitle.ifBlank { "Live Cook" }}$wtStr • $durStr", 64f, 192f, regularPaint)

        // 4 KPI Cards (2x2)
        val validPit = points.mapNotNull { TemperatureUnits.wireToDisplayFloat(it.pitWire, scale) }
        val avgPitStr = if (validPit.isNotEmpty()) "${validPit.average().roundToInt()}${scale.symbol}" else "—"
        val validTarget = points.mapNotNull { TemperatureUnits.wireToDisplayFloat(it.setTempWire, scale) }
        val avgTargetStr = if (validTarget.isNotEmpty()) "${validTarget.average().roundToInt()}${scale.symbol}" else "—"
        val peakMeat1Str = probeStats[1]?.maxWire?.let { TemperatureUnits.formatWireTemp(it, scale, true) }
            ?: points.mapNotNull { TemperatureUnits.wireToDisplayFloat(it.meat1Wire, scale) }.maxOrNull()
                ?.let { "${it.roundToInt()}${scale.symbol}" } ?: "—"
        val avgFanPct = points.map { TemperatureUnits.blowerToPercent(it.blowerRaw) }.average().roundToInt()

        val cardW = (WIDTH - 64f * 2f - 24f) / 2f
        val cardH = 112f
        val kpis = listOf(
            Triple("AVERAGE PIT", avgPitStr, emberColor),
            Triple("TARGET HOLD", avgTargetStr, pitOkColor),
            Triple("PEAK ${probe1Label.uppercase()}", peakMeat1Str, probe1Color),
            Triple("AVG AIRFLOW", "$avgFanPct%", fanColor)
        )
        val cardFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = surfaceColor }
        val cardStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderColor
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        kpis.forEachIndexed { idx, (label, valStr, accent) ->
            val col = idx % 2
            val row = idx / 2
            val left = 64f + col * (cardW + 24f)
            val top = 236f + row * (cardH + 20f)
            val rect = RectF(left, top, left + cardW, top + cardH)
            canvas.drawRoundRect(rect, 22f, 22f, cardFillPaint)
            canvas.drawRoundRect(rect, 22f, 22f, cardStrokePaint)

            boldPaint.color = textSecondary
            boldPaint.textSize = 20f
            canvas.drawText(label, left + 24f, top + 38f, boldPaint)

            boldPaint.color = accent
            boldPaint.textSize = 42f
            canvas.drawText(valStr, left + 24f, top + 88f, boldPaint)
        }

        // Chart Card
        val chartLeft = 64f
        val chartTop = 508f
        val chartRight = WIDTH - 64f
        val chartBottom = 1154f
        val chartRect = RectF(chartLeft, chartTop, chartRight, chartBottom)
        val chartBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = chartBgColor }
        canvas.drawRoundRect(chartRect, 26f, 26f, chartBgPaint)
        canvas.drawRoundRect(chartRect, 26f, 26f, cardStrokePaint)

        // Plot Area inside Chart
        val plotLeft = chartLeft + 92f
        val plotRight = chartRight - 32f
        val plotTop = chartTop + 36f
        val mainPlotBottom = chartBottom - 150f
        val fanTop = mainPlotBottom + 24f
        val fanBottom = chartBottom - 46f
        val plotW = plotRight - plotLeft
        val plotH = mainPlotBottom - plotTop

        val sampled = downsample(points, 280)
        val hasM1 = sampled.any { TemperatureUnits.isValidReading(it.meat1Wire) }
        val hasM2 = sampled.any { TemperatureUnits.isValidReading(it.meat2Wire) }

        val allYTemps = buildList {
            sampled.forEach { pt ->
                TemperatureUnits.wireToDisplayFloat(pt.pitWire, scale)?.let(::add)
                TemperatureUnits.wireToDisplayFloat(pt.setTempWire, scale)?.let(::add)
                if (hasM1) TemperatureUnits.wireToDisplayFloat(pt.meat1Wire, scale)?.let(::add)
                if (hasM2) TemperatureUnits.wireToDisplayFloat(pt.meat2Wire, scale)?.let(::add)
            }
        }
        val step = if (scale == TempScale.FAHRENHEIT) 25f else 10f
        val rawMin = ((allYTemps.minOrNull() ?: 60f) - step * 0.4f).coerceAtLeast(0f)
        val rawMax = ((allYTemps.maxOrNull() ?: 260f) + step * 0.4f)
        val minT = floor(rawMin / step) * step
        val maxT = (ceil(rawMax / step) * step).coerceAtLeast(minT + step * 2f)
        val rangeT = (maxT - minT).coerceAtLeast(1f)

        val firstSec = sampled.first().epochSec
        val lastSec = sampled.last().epochSec
        val spanSec = (lastSec - firstSec).coerceAtLeast(1).toFloat()

        fun xFor(sec: Int, idx: Int, total: Int): Float = if (lastSec > firstSec) {
            plotLeft + ((sec - firstSec) / spanSec) * plotW
        } else if (total <= 1) plotLeft else plotLeft + (idx.toFloat() / (total - 1)) * plotW

        fun yFor(t: Float): Float = mainPlotBottom - ((t - minT) / rangeT) * plotH

        // Grid + Y axis
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x5538302B
            strokeWidth = 2f
        }
        regularPaint.color = textSecondary
        regularPaint.textSize = 22f
        for (i in 0..4) {
            val frac = i / 4f
            val y = plotTop + plotH * frac
            canvas.drawLine(plotLeft, y, plotRight, y, gridPaint)
            val tempVal = (maxT - (maxT - minT) * frac).roundToInt()
            canvas.drawText("$tempVal°", chartLeft + 18f, y + 7f, regularPaint)
        }

        // Ember fill under pit curve
        val pitCoords = sampled.mapIndexedNotNull { idx, pt ->
            val t = TemperatureUnits.wireToDisplayFloat(pt.pitWire, scale) ?: return@mapIndexedNotNull null
            xFor(pt.epochSec, idx, sampled.size) to yFor(t)
        }
        if (pitCoords.size >= 2) {
            val fillPath = buildSmoothPath(pitCoords).apply {
                lineTo(pitCoords.last().first, mainPlotBottom)
                lineTo(pitCoords.first().first, mainPlotBottom)
                close()
            }
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f,
                    plotTop,
                    0f,
                    mainPlotBottom,
                    0x44FF6B2C,
                    0x00FF6B2C,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawPath(fillPath, fillPaint)
        }

        // Set temp dashed line
        val setCoords = sampled.mapIndexedNotNull { idx, pt ->
            val t = TemperatureUnits.wireToDisplayFloat(pt.setTempWire, scale) ?: return@mapIndexedNotNull null
            xFor(pt.epochSec, idx, sampled.size) to yFor(t)
        }
        if (setCoords.size >= 2) {
            val setPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = amberColor
                alpha = 180
                style = Paint.Style.STROKE
                strokeWidth = 3f
                pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
            }
            canvas.drawPath(buildSmoothPath(setCoords), setPaint)
        }

        fun drawTempCurve(color: Int, coords: List<Pair<Float, Float>>, glow: Boolean = false) {
            if (coords.size < 2) return
            val path = buildSmoothPath(coords)
            if (glow) {
                val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                    alpha = 60
                    style = Paint.Style.STROKE
                    strokeWidth = 14f
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                canvas.drawPath(path, glowPaint)
            }
            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.STROKE
                strokeWidth = 5f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            canvas.drawPath(path, linePaint)
        }

        drawTempCurve(emberColor, pitCoords, glow = true)
        if (hasM1) {
            val m1Coords = sampled.mapIndexedNotNull { idx, pt ->
                val t = TemperatureUnits.wireToDisplayFloat(pt.meat1Wire, scale) ?: return@mapIndexedNotNull null
                xFor(pt.epochSec, idx, sampled.size) to yFor(t)
            }
            drawTempCurve(probe1Color, m1Coords)
        }
        if (hasM2) {
            val m2Coords = sampled.mapIndexedNotNull { idx, pt ->
                val t = TemperatureUnits.wireToDisplayFloat(pt.meat2Wire, scale) ?: return@mapIndexedNotNull null
                xFor(pt.epochSec, idx, sampled.size) to yFor(t)
            }
            drawTempCurve(probe2Color, m2Coords)
        }

        // Timeline notes pins
        val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = amberColor
            strokeWidth = 3f
        }
        notes.forEach { note ->
            if (note.epochSec in firstSec..lastSec) {
                val x = xFor(note.epochSec, 0, 2)
                canvas.drawLine(x, plotTop, x, mainPlotBottom, notePaint)
                canvas.drawCircle(x, plotTop + 10f, 8f, notePaint)
            }
        }

        // Fan Airflow Strip
        canvas.drawText("FAN", chartLeft + 18f, fanBottom - 8f, regularPaint)
        val fanFill = Path().apply {
            moveTo(plotLeft, fanBottom)
            sampled.forEachIndexed { idx, pt ->
                val x = xFor(pt.epochSec, idx, sampled.size)
                val pct = TemperatureUnits.blowerToPercent(pt.blowerRaw) / 100f
                val y = fanBottom - pct * (fanBottom - fanTop)
                lineTo(x, y)
            }
            lineTo(plotRight, fanBottom)
            close()
        }
        canvas.drawPath(fanFill, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x4467B7E1 })

        // Legend & Footer
        var legX = 64f
        val legY = 1222f
        val legItems = buildList {
            add("Pit" to emberColor)
            add("Target" to amberColor)
            if (hasM1) add(probe1Label to probe1Color)
            if (hasM2) add(probe2Label to probe2Color)
            add("Airflow %" to fanColor)
        }
        boldPaint.textSize = 24f
        legItems.forEach { (lbl, col) ->
            canvas.drawCircle(legX + 10f, legY - 8f, 9f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col })
            boldPaint.color = textPrimary
            canvas.drawText(lbl, legX + 28f, legY, boldPaint)
            legX += boldPaint.measureText(lbl) + 64f
        }

        regularPaint.color = textSecondary
        regularPaint.textSize = 23f
        canvas.drawText("Tracked locally on PitWatch  •  Digital Trail Labs LLC", 64f, 1292f, regularPaint)

        return runCatching {
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(exportDir, "pitwatch-cook-${System.currentTimeMillis()}.png")
            FileOutputStream(file).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
            bmp.recycle()
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull()
    }

    private fun buildSmoothPath(pts: List<Pair<Float, Float>>): Path {
        val path = Path()
        path.moveTo(pts.first().first, pts.first().second)
        for (i in 0 until pts.lastIndex) {
            val p0 = pts[i]
            val p1 = pts[i + 1]
            val cx = (p0.first + p1.first) / 2f
            path.cubicTo(cx, p0.second, cx, p1.second, p1.first, p1.second)
        }
        return path
    }

    private fun downsample(input: List<TelemetryPointEntity>, maxPts: Int): List<TelemetryPointEntity> {
        if (input.size <= maxPts) return input
        val out = ArrayList<TelemetryPointEntity>(maxPts)
        val step = input.size.toFloat() / maxPts
        var i = 0f
        while (i.toInt() < input.size - 1) {
            out.add(input[i.toInt()])
            i += step
        }
        out.add(input.last())
        return out
    }
}
