package com.pofuduk.core.conversation

import com.pofuduk.core.engine.WeatherSummaryEngine
import com.pofuduk.core.engine.WeatherThresholds
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.util.foundationWeekday
import com.pofuduk.core.util.hour
import com.pofuduk.core.util.isSameDay
import com.pofuduk.core.util.localDate
import com.pofuduk.core.util.startOfHour
import java.time.Instant
import java.time.ZoneId

/**
 * The suggestion chips above the ask bar: questions worth asking now, from the time of day and the forecast.
 * Every suggestion is a question the parser understands (a test checks that).
 */
class QuestionSuggestionEngine(private val thresholds: WeatherThresholds = WeatherThresholds.DEFAULT) {
    private val parser = WeatherQueryParser()

    /**
     * [snapshot] may be null (not loaded yet): then only the time of day decides.
     * [lastTopic]: the topic just asked is left out, so a tap never repeats the previous question.
     */
    fun suggestions(
        now: Instant, zone: ZoneId, snapshot: WeatherSnapshot?, lastTopic: WeatherTopic? = null, limit: Int = 5,
    ): List<String> {
        val hour = now.hour(zone)
        val list = mutableListOf<String>()

        // What the weather itself makes worth asking, first.
        if (snapshot != null) {
            val hourStart = now.startOfHour(zone)
            val today = snapshot.hourly.filter { it.time.isSameDay(now, zone) && !it.time.isBefore(hourStart) }
            if (snapshot.current.condition.isPrecipitation) {
                list += "Yağmur ne zaman duracak?"
            } else if (WeatherSummaryEngine(thresholds).precipitationOutlook(today) != null) {
                list += listOf("Yağmur saat kaçta başlayacak?", "Şemsiye gerekir mi?")
            }
            val wind = (today.mapNotNull { it.windSpeedKmh } + snapshot.current.windSpeedKmh).max()
            if (wind >= thresholds.strongWindKmh) list += "Rüzgâr çok mu esecek?"
            if (hour in 8..16 && (today.mapNotNull { it.uvIndex }.maxOrNull() ?: 0.0) >= thresholds.highUVIndex) {
                list += "Güneş kremi gerekir mi?"
            }
            if (snapshot.current.condition == WeatherCondition.FOG || today.any { it.condition == WeatherCondition.FOG }) {
                list += "Sis var mı?"
            }
        }

        // Then the usual questions of this part of the day.
        list += when {
            hour < 12 -> listOf("Bugün ne giysem?", "Şemsiye gerekir mi?", "Akşam yağmur var mı?", "Yarın hava nasıl?")
            hour < 17 -> listOf("Akşam yağmur var mı?", "Şemsiye gerekir mi?", "Yarın hava nasıl?", "Yarın ne giysem?")
            else -> listOf("Yarın hava nasıl?", "Yarın ne giysem?", "Yarın yağmur var mı?", "Şemsiye gerekir mi?")
        }
        // Thursday, Friday: the weekend is near.
        val weekday = now.localDate(zone).foundationWeekday
        if (weekday == 5 || weekday == 6) list += "Hafta sonu hava nasıl?"
        if (hour in 12..18) list += "Gün batımı saat kaçta?"

        var chosen = list.distinct()
        if (lastTopic != null) chosen = chosen.filter { parser.parse(it).topic != lastTopic }
        val tail = if (lastTopic == WeatherTopic.LONG_RANGE) emptyList() else listOf(LONG_RANGE_QUESTION)
        return chosen.take(maxOf(0, limit - tail.size)) + tail
    }

    companion object {
        /** Always the last chip, so the long report stays easy to find. */
        const val LONG_RANGE_QUESTION = "Detaylı hava analizini anlat."
    }
}
