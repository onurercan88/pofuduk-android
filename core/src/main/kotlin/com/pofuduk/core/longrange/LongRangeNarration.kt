package com.pofuduk.core.longrange

import com.pofuduk.core.model.Briefing
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.WeatherTheme

/**
 * The long-range report as Pofuduk tells it: parts of a few sentences, each opening with its own title, in the order
 * the listener hears them (iOS `LongRangeNarration`). Only sentences of the report itself, so nothing is said that the
 * data doesn't contain.
 */
class LongRangeNarration(analysis: LongRangeAnalysis) {
    data class Part(
        val kind: LongRangeSummary.Section.Kind,
        /** Spoken as the first sentence of the part. */
        val title: String,
        /** The title first, then the sentences of the report section. */
        val sentences: List<String>,
    )

    val parts: List<Part>

    init {
        val parts = ORDER.mapNotNull { (kind, title) ->
            val section = analysis.summary.section(kind) ?: return@mapNotNull null
            Part(kind, title, listOf(title) + section.sentences)
        }.toMutableList()
        // Sample data must be said to be sample data, as on the screen.
        if (analysis.isDemo && parts.isNotEmpty()) {
            parts[0] = parts[0].copy(sentences = listOf(LongRangeForecastService.DEMO_NOTICE) + parts[0].sentences)
        }
        this.parts = parts
    }

    /** The first part, carrying the others as follow-ups; null if the report has nothing to tell. */
    fun briefing(theme: WeatherTheme): Briefing? {
        val briefings = parts.map { Briefing(sentences = it.sentences, restingMood = CharacterMood.IDLE, theme = theme) }
        val first = briefings.firstOrNull() ?: return null
        return first.copy(followUps = briefings.drop(1))
    }

    private companion object {
        /**
         * General outlook, first three days, days 4–7, the long-range trend, wind, pressure and humidity, how uncertain
         * the forecast is, advice. The source section stays on the screen: reading attributions out adds nothing.
         */
        val ORDER = listOf(
            LongRangeSummary.Section.Kind.OVERVIEW to "Genel hava görünümü.",
            LongRangeSummary.Section.Kind.FIRST_DAYS to "İlk üç gün.",
            LongRangeSummary.Section.Kind.MID_RANGE to "Dördüncü günden yedinci güne kadar.",
            LongRangeSummary.Section.Kind.LONG_RANGE to "Uzun vadeli hava eğilimi.",
            LongRangeSummary.Section.Kind.WIND to "Rüzgâr.",
            LongRangeSummary.Section.Kind.ATMOSPHERE to "Önemli atmosferik değişimler.",
            LongRangeSummary.Section.Kind.RELIABILITY to "Tahminin belirsizliği.",
            LongRangeSummary.Section.Kind.ADVICE to "Sana öneriler.",
        )
    }
}
