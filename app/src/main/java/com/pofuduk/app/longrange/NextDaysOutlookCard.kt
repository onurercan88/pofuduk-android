package com.pofuduk.app.longrange

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pofuduk.app.home.HomeCard
import com.pofuduk.app.home.WeatherIcon
import com.pofuduk.app.ui.PofudukIcons
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.engine.DayColumnFacts
import com.pofuduk.core.engine.DayOutlookSeries
import com.pofuduk.core.engine.DayTendency
import com.pofuduk.core.engine.WindLevel
import com.pofuduk.core.model.WeatherCondition
import kotlin.math.cos
import kotlin.math.sin

/**
 * "Yarından Sonraki Günler": every day after tomorrow the regular daily forecast has, then the days the long-range
 * report has after it (up to day 16), one column each, side by side; the row scrolls sideways, so more days never make
 * the screen longer (port of the iOS `NextDaysOutlookCard`).
 * Each column: date, condition icon with a word under it, a low…high temperature bar on one shared scale, rain chance
 * and wind. A day of the report is only a tendency and looks like one: a pale bar and the word "eğilim".
 * The columns widen with the text size. TalkBack reads one sentence per day.
 */
@Composable
internal fun NextDaysOutlookCard(series: DayOutlookSeries) {
    val palette = LocalPalette.current
    val fontScale = LocalDensity.current.fontScale
    HomeCard {
        Text(
            "Yarından Sonraki Günler", color = palette.ink, fontWeight = FontWeight.Bold, fontSize = 17.sp,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            series.title, color = palette.inkSecondary, fontSize = 13.sp,
            modifier = Modifier.semantics { contentDescription = series.spokenTitle },
        )
        Row(
            Modifier.padding(vertical = 6.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val width = 92.dp * fontScale
            val barHeight = 96.dp * fontScale
            series.days.forEach { day ->
                DayColumn(day, series, width, barHeight, chance = day.rainChance, label = day.accessibilityLabel(titleOf(day))) {
                    WeatherIcon(day.condition, night = false, Modifier.size(34.dp))
                }
            }
            series.tendencies.forEach { day ->
                DayColumn(
                    day, series, width, barHeight, chance = day.chance, label = day.accessibilityLabel(titleOf(day)),
                    chanceIsSnow = day.symbol == DayTendency.Symbol.SNOW, isTendency = true,
                ) { TendencyIcon(day.symbol) }
            }
        }
        Text(series.note, color = palette.inkSecondary, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

private fun titleOf(day: DayColumnFacts) = "${day.dayMonth} ${day.weekday}"

/** [label]: what TalkBack reads for the whole column. [chanceIsSnow]: the chance is one of snow, not of any precipitation. */
@Composable
private fun DayColumn(
    day: DayColumnFacts, series: DayOutlookSeries, width: Dp, barHeight: Dp, chance: Int?, label: String,
    chanceIsSnow: Boolean = false, isTendency: Boolean = false, icon: @Composable () -> Unit,
) {
    val palette = LocalPalette.current
    Column(
        Modifier.width(width).clearAndSetSemantics { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(day.weekday, color = palette.inkSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
            Text(day.dayMonth, color = palette.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
        icon()
        DayWord(day.shortName)
        Text(TurkishFormatting.shortTemperature(day.high), color = palette.ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        TemperatureBar(series.bar(day), barHeight, isPale = isTendency)
        Text(TurkishFormatting.shortTemperature(day.low), color = palette.inkSecondary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        DayFacts(day, chance, chanceIsSnow)
        // Last in the column: anywhere above it would push the bar out of line with the other days.
        if (isTendency) {
            Text(
                DayTendency.WORD, color = palette.ink, fontSize = 13.sp,
                modifier = Modifier.background(palette.ink.copy(alpha = 0.08f), CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

/**
 * The word under the icon. Always one line of the same height, a long word shrinks in it: so the bars of all columns
 * stand side by side.
 */
@Composable
private fun DayWord(word: String) {
    val style = LocalTextStyle.current.copy(color = LocalPalette.current.ink, fontSize = 13.sp, textAlign = TextAlign.Center)
    Box(contentAlignment = Alignment.Center) {
        BasicText(" ", style = style)
        BasicText(
            word, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 13.sp, stepSize = 0.5.sp),
        )
    }
}

/**
 * What takes the place of the weather icon on a day of the report, in the same space: a drop, a snowflake or both when
 * that is likely, otherwise the sky like everywhere else, or a thermometer when the report has no clouds for the day.
 */
@Composable
private fun TendencyIcon(symbol: DayTendency.Symbol) {
    val palette = LocalPalette.current
    Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
        when (symbol) {
            DayTendency.Symbol.RAIN -> Drop(palette.accent, Modifier.size(width = 18.dp, height = 25.dp))
            DayTendency.Symbol.SNOW -> Flake(palette.accent, Modifier.size(26.dp))
            DayTendency.Symbol.RAIN_OR_SNOW -> Row(
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Drop(palette.accent, Modifier.size(width = 12.dp, height = 17.dp))
                Flake(palette.accent, Modifier.size(18.dp))
            }
            DayTendency.Symbol.CLEAR -> WeatherIcon(WeatherCondition.CLEAR, night = false, Modifier.size(34.dp))
            DayTendency.Symbol.PARTLY_CLOUDY -> WeatherIcon(WeatherCondition.PARTLY_CLOUDY, night = false, Modifier.size(34.dp))
            DayTendency.Symbol.CLOUDY -> WeatherIcon(WeatherCondition.CLOUDY, night = false, Modifier.size(34.dp))
            DayTendency.Symbol.NEUTRAL -> Icon(PofudukIcons.Thermometer, null, Modifier.size(28.dp), tint = palette.inkSecondary)
        }
    }
}

/** Rain chance and wind, the same lines in every column so the columns line up. */
@Composable
private fun DayFacts(day: DayColumnFacts, chance: Int?, chanceIsSnow: Boolean) {
    val palette = LocalPalette.current
    val rainColor = if ((chance ?: 0) >= 20) palette.accent else palette.inkSecondary
    // The strength in words too; bold from "kuvvetli" up, so it never relies on the number alone.
    val strong = (day.wind ?: WindLevel.LIGHT) >= WindLevel.STRONG
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            if (chanceIsSnow) Flake(rainColor, Modifier.size(12.dp)) else Drop(rainColor, Modifier.size(width = 8.dp, height = 11.dp))
            Text(chance?.let { "%$it" } ?: "–", color = rainColor, fontSize = 13.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            WeatherIcon(WeatherCondition.WINDY, night = false, Modifier.size(14.dp))
            Text(day.windValueText ?: "–", color = palette.inkSecondary, fontSize = 13.sp)
        }
        Text(
            day.windLevelText ?: " ", color = if (strong) palette.ink else palette.inkSecondary, fontSize = 13.sp,
            fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Drop(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w / 2, 0f)
            cubicTo(w * 0.7f, h * 0.3f, w, h * 0.45f, w, h * 0.66f)
            cubicTo(w, h * 1.11f, 0f, h * 1.11f, 0f, h * 0.66f)
            cubicTo(0f, h * 0.45f, w * 0.3f, h * 0.3f, w / 2, 0f)
            close()
        }
        drawPath(path, color)
    }
}

/** Six arms with a small fork at the end of each. */
@Composable
private fun Flake(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val radius = size.minDimension * 0.46f
        val stroke = size.minDimension * 0.09f
        fun at(angle: Double, distance: Float) =
            Offset(center.x + distance * cos(angle).toFloat(), center.y + distance * sin(angle).toFloat())
        for (arm in 0 until 6) {
            val angle = Math.toRadians(arm * 60.0 - 90)
            drawLine(color, center, at(angle, radius), stroke, StrokeCap.Round)
            for (side in listOf(-0.35, 0.35)) {
                drawLine(color, at(angle, radius * 0.6f), at(angle + side, radius * 0.92f), stroke * 0.8f, StrokeCap.Round)
            }
        }
    }
}

/**
 * A vertical capsule: the track is the shared scale, the filled part is this day's low…high. [isPale]: a tendency, whose
 * outline keeps the pale filling readable on the track.
 */
@Composable
private fun TemperatureBar(bar: ClosedFloatingPointRange<Double>, height: Dp, isPale: Boolean) {
    val palette = LocalPalette.current
    val track = palette.ink.copy(alpha = 0.10f)
    Canvas(Modifier.width(12.dp).height(height)) {
        val radius = CornerRadius(size.width / 2)
        drawRoundRect(track, cornerRadius = radius)
        val top = (size.height * (1 - bar.endInclusive)).toFloat()
        val filled = (size.height * (bar.endInclusive - bar.start)).toFloat()
        if (isPale) {
            val line = 1.dp.toPx()
            drawRoundRect(palette.accent.copy(alpha = 0.3f), Offset(0f, top), Size(size.width, filled), radius)
            drawRoundRect(
                palette.accent.copy(alpha = 0.8f), Offset(line / 2, top + line / 2), Size(size.width - line, filled - line),
                CornerRadius((size.width - line) / 2), Stroke(line),
            )
        } else {
            drawRoundRect(palette.accent, Offset(0f, top), Size(size.width, filled), radius)
        }
    }
}
