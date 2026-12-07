package com.pofuduk.app.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pofuduk.app.AppClock
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.engine.DayOutlook
import com.pofuduk.core.engine.DayOutlookEngine
import com.pofuduk.core.engine.DayQuarter
import com.pofuduk.core.engine.WindLevel
import com.pofuduk.core.model.WeatherCondition

/** From this text scale on, everything goes one under another instead of side by side. */
private const val HUGE_TEXT = 1.6f

/**
 * Tomorrow, split into night, morning, afternoon and evening, so a short spell is not read as the whole day (port of
 * the iOS `TomorrowCard`). Read by TalkBack as one sentence.
 */
@Composable
fun TomorrowCard(state: HomeUiState) {
    val snapshot = state.snapshot ?: return
    val day = DayOutlookEngine().tomorrow(snapshot, AppClock.now()) ?: return
    val palette = LocalPalette.current
    val fontScale = LocalDensity.current.fontScale
    val label = day.accessibilityLabel("Yarın")
    HomeCard(Modifier.clearAndSetSemantics { contentDescription = label }) {
        if (fontScale >= HUGE_TEXT) {
            TomorrowTitle(day)
            TomorrowTemperatures(day, Alignment.Start)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                TomorrowTitle(day, Modifier.weight(1f))
                TomorrowTemperatures(day, Alignment.End)
            }
        }
        if (day.parts.isNotEmpty()) PartsGrid(day.parts, fontScale)
        val value = day.windValueText
        val level = day.windLevelText
        if (value != null && level != null) {
            // The strength is a word as well as a number, and a stronger wind is drawn bolder.
            val strong = (day.wind ?: WindLevel.LIGHT) >= WindLevel.STRONG
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WeatherIcon(WeatherCondition.WINDY, night = false, Modifier.size(18.dp))
                Text(
                    "Rüzgâr: $level · $value", color = if (strong) palette.ink else palette.inkSecondary, fontSize = 14.sp,
                    fontWeight = if (strong) FontWeight.Bold else FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun TomorrowTitle(day: DayOutlook, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        // With the four parts below, one big icon would paint the whole day with one of them.
        if (day.parts.isEmpty()) WeatherIcon(day.condition, night = false, Modifier.size(40.dp))
        Column {
            Text("Yarın", color = palette.ink, fontWeight = FontWeight.Bold)
            Text(day.headline, color = palette.inkSecondary, fontSize = 14.sp)
        }
    }
}

@Composable
private fun TomorrowTemperatures(day: DayOutlook, alignment: Alignment.Horizontal) {
    val palette = LocalPalette.current
    Column(horizontalAlignment = alignment) {
        Text(
            "${TurkishFormatting.shortTemperature(day.high)} / ${TurkishFormatting.shortTemperature(day.low)}",
            color = palette.ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
        )
        val chance = day.rainChance
        if (day.parts.isEmpty() && chance != null && chance >= 20) {
            Text("Yağış %$chance", color = palette.accent, fontSize = 13.sp)
        }
    }
}

/** Four across, two across with larger text or a narrow screen, one under another at the largest text. */
@Composable
private fun PartsGrid(parts: List<DayQuarter>, fontScale: Float) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 6.dp
        // Wide enough for "Yağmurlu" at the current text size, so no word is broken.
        val cell = 68.dp * fontScale
        val across = when {
            fontScale >= HUGE_TEXT -> 1
            maxWidth >= cell * 4 + gap * 3 -> 4
            maxWidth >= cell * 2 + gap -> 2
            else -> 1
        }
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            parts.chunked(across).forEach { row ->
                // The cells of a row are equally tall.
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { PartCell(it, Modifier.weight(1f).fillMaxHeight()) }
                }
            }
        }
    }
}

@Composable
private fun PartCell(part: DayQuarter, modifier: Modifier) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .background(palette.surfaceStrong, shape)
            .border(1.dp, palette.accent.copy(alpha = 0.18f), shape)
            .padding(horizontal = 2.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(part.slot.turkishName, color = palette.inkSecondary, fontSize = 13.sp)
        WeatherIcon(part.condition, night = !part.isDay, Modifier.size(28.dp))
        Text(TurkishFormatting.shortTemperature(part.temperature), color = palette.ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text(part.shortName, color = palette.ink, fontSize = 13.sp, textAlign = TextAlign.Center)
        val chance = part.rainChance
        if (chance != null && chance >= 20) Text("%$chance", color = palette.accent, fontSize = 12.sp)
    }
}
