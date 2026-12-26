package com.pofuduk.app.longrange

import com.pofuduk.app.ui.theme.Nunito
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.longrange.LongRangeAnalysis
import com.pofuduk.core.longrange.LongRangeChartDay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

/** Formats shared by the long-range screen (iOS `LongRangeFormat`). */
internal object LongRangeFormat {
    private val turkish: Locale = Locale.forLanguageTag("tr-TR")

    fun date(instant: Instant, pattern: String, zone: ZoneId): String =
        DateTimeFormatter.ofPattern(pattern, turkish).format(instant.atZone(zone))

    /** "12,3" */
    fun number(value: Double): String = String.format(turkish, "%.1f", value)

    /** "3 Ara" for a day of the report. */
    fun day(number: Int, analysis: LongRangeAnalysis): String {
        val day = analysis.days.firstOrNull { it.dayNumber == number } ?: return ""
        return date(day.date, "d MMM", analysis.report.timeZone)
    }

    /** A few axis labels, so they stay readable on a phone. None on the last two days: it would be cut off. */
    fun axisDays(analysis: LongRangeAnalysis): List<Int> {
        val last = analysis.days.lastOrNull()?.dayNumber ?: 0
        return analysis.days.map { it.dayNumber }.filter { (it - 1) % 5 == 0 && it < last - 1 }
    }

    /** The x axis runs from 0 to the day after the last, so the first and last values are not on the edge. */
    fun domainEnd(analysis: LongRangeAnalysis): Int = (analysis.days.lastOrNull()?.dayNumber ?: 16) + 1
}

/** The value axis of a chart: its range and the values that get a grid line and a label. */
internal class ChartAxis(val low: Double, val high: Double, val ticks: List<Double>, val label: (Double) -> String) {
    companion object {
        val percent = ChartAxis(0.0, 100.0, listOf(0.0, 50.0, 100.0)) { "%${it.toInt()}" }

        /** Round steps around the values (like Swift Charts' automatic scale). */
        fun automatic(values: List<Double>, includesZero: Boolean): ChartAxis {
            var low = values.minOrNull() ?: 0.0
            var high = values.maxOrNull() ?: 1.0
            if (includesZero) {
                low = minOf(low, 0.0)
                high = maxOf(high, 0.0)
            }
            if (high - low < 1e-9) {
                low -= 1
                high += 1
            }
            val rough = (high - low) / 4
            val magnitude = 10.0.pow(floor(log10(rough)))
            val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * magnitude }.first { it >= rough }
            val start = floor(low / step) * step
            val end = ceil(high / step) * step
            val ticks = generateSequence(start) { it + step }.takeWhile { it <= end + step / 2 }.toList()
            val decimals = step < 1
            return ChartAxis(start, end, ticks) { value ->
                if (decimals) LongRangeFormat.number(value) else (if (abs(value) < 1e-9) 0 else value.toLong()).toString()
            }
        }
    }
}

/** What a chart draws, per day of the report. */
internal sealed interface ChartLayer {
    /** A shaded area between two values (P10–P90). */
    class Band(val range: (LongRangeChartDay) -> ClosedFloatingPointRange<Double>?, val color: Color) : ChartLayer

    /** A line through the days that have a value. */
    class Line(val value: (LongRangeChartDay) -> Double?, val color: Color, val dashed: Boolean = false, val width: Float = 2.5f) : ChartLayer

    /** One bar per day; days after the first week are paler (a tendency only). */
    class Bars(val value: (LongRangeChartDay) -> Int?, val color: Color) : ChartLayer
}

/**
 * The long-range charts, drawn on a canvas: day labels under a few days, value labels on the left, the layers on top.
 * [description] is what TalkBack reads instead of the drawing (null hides the chart from it).
 */
@Composable
internal fun LongRangeChart(
    analysis: LongRangeAnalysis,
    axis: ChartAxis,
    description: String?,
    heightDp: Int,
    layers: List<ChartLayer>,
    xGrid: Boolean = true,
) {
    val palette = LocalPalette.current
    val labelStyle = TextStyle(color = palette.ink, fontSize = 11.sp, fontFamily = Nunito)
    val gridColor = palette.inkSecondary.copy(alpha = 0.2f)
    val axisDays = LongRangeFormat.axisDays(analysis)
    val domainEnd = LongRangeFormat.domainEnd(analysis).toFloat()
    val semantics = if (description == null) Modifier.clearAndSetSemantics {} else Modifier.clearAndSetSemantics { contentDescription = description }
    val density = LocalDensity.current
    // The labels share a drawing of a fixed height, so they grow only a little; the sentences around it grow with the text size.
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.15f))) {
        // Asked for in here: it measures with the text size it finds.
        val measurer = rememberTextMeasurer()
        Canvas(Modifier.fillMaxWidth().height(heightDp.dp).then(semantics)) {
            val left = axis.ticks.maxOf { measurer.measure(axis.label(it), labelStyle).size.width }.toFloat() + 6.dp.toPx()
            val bottom = measurer.measure("0", labelStyle).size.height + 3.dp.toPx()
            val top = 6.dp.toPx()
            val plotWidth = size.width - left
            val plotHeight = size.height - bottom - top
            val x = { day: Number -> left + day.toFloat() / domainEnd * plotWidth }
            val y = { value: Double -> (top + (1 - (value - axis.low) / (axis.high - axis.low)) * plotHeight).toFloat() }

            for (tick in axis.ticks) {
                drawLine(gridColor, Offset(left, y(tick)), Offset(size.width, y(tick)), 1.dp.toPx())
                val text = measurer.measure(axis.label(tick), labelStyle)
                drawText(text, topLeft = Offset(left - 4.dp.toPx() - text.size.width, y(tick) - text.size.height / 2f))
            }
            for (number in axisDays) {
                if (xGrid) drawLine(gridColor, Offset(x(number), top), Offset(x(number), top + plotHeight), 1.dp.toPx())
                val text = measurer.measure(LongRangeFormat.day(number, analysis), labelStyle)
                drawText(text, topLeft = Offset(x(number) - text.size.width / 2f, top + plotHeight + 3.dp.toPx()))
            }
            for (layer in layers) drawLayer(layer, analysis.days, x, y)
        }
    }
}

private fun DrawScope.drawLayer(layer: ChartLayer, days: List<LongRangeChartDay>, x: (Number) -> Float, y: (Double) -> Float) {
    when (layer) {
        is ChartLayer.Band -> {
            // Consecutive days with a range form one shaded area; a day without one breaks it.
            val runs = mutableListOf<MutableList<Pair<Int, ClosedFloatingPointRange<Double>>>>()
            var previous: Int? = null
            for (day in days) {
                val range = layer.range(day)
                if (range == null) {
                    previous = null
                    continue
                }
                if (previous == null || day.dayNumber != previous + 1) runs.add(mutableListOf())
                runs.last().add(day.dayNumber to range)
                previous = day.dayNumber
            }
            for (run in runs.filter { it.size >= 2 }) {
                val path = Path()
                run.forEachIndexed { i, (day, range) ->
                    if (i == 0) path.moveTo(x(day), y(range.endInclusive)) else path.lineTo(x(day), y(range.endInclusive))
                }
                run.asReversed().forEach { (day, range) -> path.lineTo(x(day), y(range.start)) }
                path.close()
                drawPath(path, layer.color)
            }
        }
        is ChartLayer.Line -> {
            val points = days.mapNotNull { day -> layer.value(day)?.let { Offset(x(day.dayNumber), y(it)) } }
            if (points.size < 2) return
            val path = Path().apply {
                moveTo(points[0].x, points[0].y)
                points.drop(1).forEach { lineTo(it.x, it.y) }
            }
            val effect = if (layer.dashed) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) else null
            drawPath(path, layer.color, style = Stroke(width = layer.width.dp.toPx(), cap = StrokeCap.Round, pathEffect = effect))
        }
        is ChartLayer.Bars -> {
            val width = 10.dp.toPx()
            for (day in days) {
                val value = layer.value(day) ?: continue
                val top = y(value.toDouble())
                val base = y(0.0)
                val color = if (day.dayNumber > 7) layer.color.copy(alpha = layer.color.alpha * 0.45f) else layer.color
                drawRect(color, Offset(x(day.dayNumber) - width / 2, top), androidx.compose.ui.geometry.Size(width, max(1f, base - top)))
            }
        }
    }
}
