package com.pofuduk.app.longrange

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pofuduk.app.home.HomeCard
import com.pofuduk.app.home.WeatherIcon
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.engine.DayOutlook
import com.pofuduk.core.engine.DayOutlookSeries
import com.pofuduk.core.engine.WindLevel
import com.pofuduk.core.model.WeatherCondition

/**
 * "Yarından Sonraki Günler": every day after tomorrow the regular daily forecast has, one column each, side by side;
 * the row scrolls sideways, so more days never make the screen longer (port of the iOS `NextDaysOutlookCard`).
 * Each column: date, condition icon, a low…high temperature bar on one shared scale, rain chance and wind.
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
            series.days.forEach { DayColumn(it, series, width = 92.dp * fontScale, barHeight = 96.dp * fontScale) }
        }
        val more = if (series.days.size > 3) " Diğer günler için yana kaydır." else ""
        Text("Günlük tahmin; ilerleyen günlerde değişebilir.$more", color = palette.inkSecondary, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

@Composable
private fun DayColumn(day: DayOutlook, series: DayOutlookSeries, width: Dp, barHeight: Dp) {
    val palette = LocalPalette.current
    val label = day.accessibilityLabel("${day.dayMonth} ${day.weekday}")
    Column(
        Modifier.width(width).clearAndSetSemantics { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(day.weekday, color = palette.inkSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
            Text(day.dayMonth, color = palette.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
        WeatherIcon(day.condition, night = false, Modifier.size(34.dp))
        Text(TurkishFormatting.shortTemperature(day.high), color = palette.ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        TemperatureBar(series.bar(day), barHeight)
        Text(TurkishFormatting.shortTemperature(day.low), color = palette.inkSecondary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        DayFacts(day)
    }
}

/** Rain chance and wind, the same lines in every column so the columns line up. */
@Composable
private fun DayFacts(day: DayOutlook) {
    val palette = LocalPalette.current
    val chance = day.rainChance
    val rainColor = if ((chance ?: 0) >= 20) palette.accent else palette.inkSecondary
    // The strength in words too; bold from "kuvvetli" up, so it never relies on the number alone.
    val strong = (day.wind ?: WindLevel.LIGHT) >= WindLevel.STRONG
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Drop(rainColor)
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
private fun Drop(color: Color) {
    Canvas(Modifier.size(width = 8.dp, height = 11.dp)) {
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

/** A vertical capsule: the track is the shared scale, the filled part is this day's low…high. */
@Composable
private fun TemperatureBar(bar: ClosedFloatingPointRange<Double>, height: Dp) {
    val palette = LocalPalette.current
    val track = palette.ink.copy(alpha = 0.10f)
    Canvas(Modifier.width(12.dp).height(height)) {
        val radius = CornerRadius(size.width / 2)
        drawRoundRect(track, cornerRadius = radius)
        val top = (size.height * (1 - bar.endInclusive)).toFloat()
        val filled = (size.height * (bar.endInclusive - bar.start)).toFloat()
        drawRoundRect(palette.accent, Offset(0f, top), Size(size.width, filled), radius)
    }
}
