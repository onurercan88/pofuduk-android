package com.pofuduk.core.engine

import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.model.isDaylight
import com.pofuduk.core.util.capitalizedFirstTurkish
import com.pofuduk.core.util.hour
import com.pofuduk.core.util.localDate
import com.pofuduk.core.util.plusSeconds
import com.pofuduk.core.util.roundedHalfAway
import com.pofuduk.core.util.roundedInt
import com.pofuduk.core.util.startOfDay
import java.time.Instant
import java.time.ZoneId

/*
 * Port of the iOS `DayOutlook.swift`, as far as tomorrow's card needs it: the columns of the days after tomorrow
 * (`DayOutlookSeries`) are not on Android.
 */

/** How strong a day's strongest wind is. Bands follow the Beaufort scale (see [WeatherThresholds]). */
enum class WindLevel(val turkishName: String) {
    LIGHT("hafif"), MODERATE("orta"), STRONG("kuvvetli"), VERY_STRONG("çok kuvvetli")
}

enum class RainExpectation { NONE, POSSIBLE, LIKELY }

/** A quarter of a day, as the "Yarın" card draws it. */
data class DayQuarter(
    val slot: Slot,
    /** What falls in this part if anything does in any of its hours; otherwise the sky of most of them. */
    val condition: WeatherCondition,
    /** Average of the part's hours. */
    val temperature: Double,
    /** The highest hourly chance (0...100) in the part; null when the source gives none. */
    val rainChance: Int?,
    /** Daylight in the middle of the part (sun or moon). */
    val isDay: Boolean,
    /** What falls here is likely, not only possible; false in a dry part. */
    val isLikely: Boolean,
) {
    /** 00–06, 06–12, 12–18, 18–24 in the place's time zone. */
    enum class Slot(val turkishName: String, internal val adverb: String) {
        NIGHT("Gece", "gece"),
        MORNING("Sabah", "sabah"),
        /** "Öğlen kar" reads as speech; "Öğle" is the column's name. */
        AFTERNOON("Öğle", "öğlen"),
        EVENING("Akşam", "akşam"),
    }

    /** One or two words under the icon. */
    val shortName: String
        get() = when (condition) {
            WeatherCondition.CLEAR -> if (isDay) "Güneşli" else "Açık"
            WeatherCondition.PARTLY_CLOUDY -> "Parçalı"
            WeatherCondition.CLOUDY -> "Bulutlu"
            WeatherCondition.FOG -> "Sisli"
            WeatherCondition.DRIZZLE -> "Çisenti"
            WeatherCondition.RAIN -> "Yağmurlu"
            WeatherCondition.HEAVY_RAIN -> "Sağanak"
            WeatherCondition.THUNDERSTORM -> "Gök gürültülü"
            WeatherCondition.SNOW -> "Karlı"
            WeatherCondition.SLEET -> "Karla karışık"
            WeatherCondition.WINDY -> "Rüzgârlı"
        }
}

/** One day of the regular forecast, ready to draw on tomorrow's card. */
data class DayOutlook(
    val date: Instant,
    val condition: WeatherCondition,
    val low: Double,
    val high: Double,
    /** The provider's chance (0...100), shown as is. */
    val rainChance: Int?,
    val rain: RainExpectation,
    /** Strongest sustained wind of the day; null when the source gives none. */
    val windKmh: Double?,
    val wind: WindLevel?,
    /** Night, morning, afternoon and evening; only for tomorrow, and empty unless the hours cover all four. */
    val parts: List<DayQuarter> = emptyList(),
) {
    private class Falling(val noun: String, val slots: MutableList<DayQuarter.Slot>, var isLikely: Boolean)

    /**
     * The line under "Yarın": when something falls, not only that it does ("Sabah kar", "Gün boyu yağmur"),
     * and "ihtimali" when it is only possible.
     */
    val headline: String
        get() {
            val wholeDay = TurkishFormatting.conditionName(condition)
            if (parts.isEmpty()) return wholeDay.capitalizedFirstTurkish()

            // Neighbouring parts with the same thing falling are said together, as likely as the likeliest of them.
            val groups = mutableListOf<Falling>()
            for (part in parts) {
                val noun = CharacterPersonalityEngine.precipitationNoun(part.condition) ?: continue
                val last = groups.lastOrNull()
                if (last != null && last.noun == noun) {
                    last.slots += part.slot
                    last.isLikely = last.isLikely || part.isLikely
                } else {
                    groups += Falling(noun, mutableListOf(part.slot), part.isLikely)
                }
            }
            val first = groups.firstOrNull()
            if (first == null) {
                // The day as a whole is wet but no hour says when: only a chance, not a time.
                val noun = CharacterPersonalityEngine.precipitationNoun(condition) ?: return wholeDay.capitalizedFirstTurkish()
                return "$noun ihtimali var".capitalizedFirstTurkish()
            }
            fun what(group: Falling) = if (group.isLikely) group.noun else "${group.noun} ihtimali"
            if (groups.size == 1 && first.slots.size == parts.size) return "Gün boyu ${what(first)}"

            val said = groups.map { group ->
                val names = group.slots.map { it.adverb }
                val time = if (names.size == 1) names[0] else names.dropLast(1).joinToString(", ") + " ve " + names.last()
                "$time ${what(group)}"
            }
            return said.joinToString(", ").capitalizedFirstTurkish()
        }

    /** "28 km/sa", rounded; null without wind data. */
    val windValueText: String? get() = windKmh?.let { "${it.roundedInt()} km/sa" }

    /** "orta" etc. next to the number, so the strength never depends on the number alone. */
    val windLevelText: String? get() = wind?.turkishName

    /** One combined sentence-ish label for the screen reader, e.g. "Yarın, bulutlu, en yüksek 12 derece, …". */
    fun accessibilityLabel(title: String): String {
        val said = mutableListOf(
            title, if (parts.isEmpty()) TurkishFormatting.conditionName(condition) else headline,
            "en yüksek ${TurkishFormatting.temperature(high)}", "en düşük ${TurkishFormatting.temperature(low)}",
        )
        if (parts.isEmpty() && rainChance != null) said += "yağış ihtimali yüzde $rainChance"
        for (part in parts) {
            said += "${part.slot.turkishName} ${TurkishFormatting.conditionName(part.condition, part.isDay)}"
            said += TurkishFormatting.temperature(part.temperature)
            val chance = part.rainChance
            if (chance != null && chance >= 20) said += "yağış ihtimali yüzde $chance"
        }
        if (windKmh != null && wind != null) {
            said += "rüzgâr ${wind.turkishName}, saatte ${windKmh.roundedInt()} kilometreye kadar"
        }
        return said.joinToString(", ")
    }
}

/** Turns the regular daily forecast into [DayOutlook]s. Facts only; the views decide how to draw them. */
class DayOutlookEngine(val thresholds: WeatherThresholds = WeatherThresholds.DEFAULT) {

    fun outlook(day: DailyForecast): DayOutlook {
        val rainFacts = WeatherSummaryEngine(thresholds).tomorrowOutlook(day)
        val rain = when {
            rainFacts?.precipitationLikely == true -> RainExpectation.LIKELY
            rainFacts?.precipitationPossible == true -> RainExpectation.POSSIBLE
            else -> RainExpectation.NONE
        }
        return DayOutlook(
            date = day.date, condition = day.condition, low = day.minTemperature, high = day.maxTemperature,
            rainChance = day.precipitationProbability, rain = rain, windKmh = day.maxWindKmh,
            // The word is chosen from the number the card shows: 19.6 reads "20", which is "orta".
            wind = day.maxWindKmh?.let { windLevel(it.roundedHalfAway()) },
        )
    }

    fun windLevel(kmh: Double): WindLevel = when {
        kmh >= thresholds.veryStrongWindKmh -> WindLevel.VERY_STRONG
        kmh >= thresholds.strongWindKmh -> WindLevel.STRONG
        kmh >= thresholds.moderateWindKmh -> WindLevel.MODERATE
        else -> WindLevel.LIGHT
    }

    /** Tomorrow in the place's time zone, with its four parts; null when the forecast doesn't reach it. */
    fun tomorrow(snapshot: WeatherSnapshot, now: Instant): DayOutlook? {
        val zone = snapshot.place.timeZone
        val target = now.localDate(zone).plusDays(1)
        val forecast = snapshot.daily.firstOrNull { it.date.localDate(zone) == target } ?: return null
        return outlook(forecast).copy(parts = parts(forecast, snapshot.hourly, zone))
    }

    /** All four or none: a part without hours is never filled in from the others. */
    private fun parts(day: DailyForecast, hourly: List<HourlyForecast>, zone: ZoneId): List<DayQuarter> {
        val date = day.date.localDate(zone)
        val bySlot = hourly.filter { it.time.localDate(zone) == date }.groupBy { it.time.hour(zone) / 6 }
        val rain = WeatherSummaryEngine(thresholds)
        val found = DayQuarter.Slot.entries.mapNotNull { slot ->
            val hours = bySlot[slot.ordinal] ?: return@mapNotNull null
            val middle = day.date.startOfDay(zone).plusSeconds((slot.ordinal * 6 + 3) * 3600.0)
            DayQuarter(
                slot = slot,
                condition = condition(hours.map { it.condition }),
                temperature = hours.map { it.temperature }.average(),
                rainChance = hours.mapNotNull { it.precipitationProbability }.maxOrNull(),
                isDay = listOf(day).isDaylight(middle, zone),
                isLikely = hours.any {
                    it.condition.isPrecipitation && rain.effectiveProbability(it) >= thresholds.likelyPrecipitationProbability
                },
            )
        }
        return if (found.size == DayQuarter.Slot.entries.size) found else emptyList()
    }

    internal companion object {
        /**
         * Anything falling beats the sky, and the most notable kind beats the others. Without it, the condition of
         * most hours; a tie goes to the cloudier one.
         */
        fun condition(conditions: List<WeatherCondition>): WeatherCondition {
            val notable = listOf(
                WeatherCondition.DRIZZLE, WeatherCondition.RAIN, WeatherCondition.HEAVY_RAIN, WeatherCondition.SLEET,
                WeatherCondition.SNOW, WeatherCondition.THUNDERSTORM,
            )
            notable.lastOrNull { it in conditions }?.let { return it }
            val cloudier = listOf(
                WeatherCondition.CLEAR, WeatherCondition.WINDY, WeatherCondition.PARTLY_CLOUDY, WeatherCondition.CLOUDY,
                WeatherCondition.FOG,
            )
            var best = WeatherCondition.CLOUDY
            var bestCount = 0
            for (sky in cloudier) {
                val count = conditions.count { it == sky }
                if (count > 0 && count >= bestCount) {
                    best = sky
                    bestCount = count
                }
            }
            return best
        }
    }
}
