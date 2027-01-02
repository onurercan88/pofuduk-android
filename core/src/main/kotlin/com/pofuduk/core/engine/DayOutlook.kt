package com.pofuduk.core.engine

import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.longrange.EnsembleReport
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
import com.pofuduk.core.util.secondsSince
import com.pofuduk.core.util.startOfDay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.math.floor

// Port of the iOS `DayOutlook.swift`.

/** How strong a day's strongest wind is. Bands follow the Beaufort scale (see [WeatherThresholds]). */
enum class WindLevel(val turkishName: String) {
    LIGHT("hafif"), MODERATE("orta"), STRONG("kuvvetli"), VERY_STRONG("çok kuvvetli")
}

enum class RainExpectation { NONE, POSSIBLE, LIKELY }

/** A quarter of a day, as the "Yarın" card draws it, in the order a day is lived. */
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
    /**
     * What falls in the hours in which it is likely, not only possible: the rain when a storm beside it is only
     * possible. null when no hour is like that.
     */
    val likelyCondition: WeatherCondition?,
) {
    /** What falls here is likely, not only possible; false in a dry part. */
    val isLikely: Boolean get() = likelyCondition != null

    /** 06–12, 12–18, 18–24 and then 00–06 of the next day, in the place's time zone: the night follows the evening. */
    enum class Slot(val turkishName: String, internal val adverb: String) {
        MORNING("Sabah", "sabah"),
        /** "Öğlen kar" reads as speech; "Öğle" is the column's name. */
        AFTERNOON("Öğle", "öğlen"),
        EVENING("Akşam", "akşam"),
        NIGHT("Gece", "gece"),
        ;

        /** Hours after the day's midnight. */
        internal val startHour: Int get() = (ordinal + 1) * 6
    }

    /** One or two words under the icon. */
    val shortName: String get() = shortName(condition, isDay)

    companion object {
        fun shortName(condition: WeatherCondition, isDay: Boolean): String = when (condition) {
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
            WeatherCondition.HAIL -> "Dolu"
            WeatherCondition.WINDY -> "Rüzgârlı"
        }
    }
}

/**
 * What every column of "Yarından Sonraki Günler" has, whether the day comes from the regular forecast ([DayOutlook])
 * or from the scenarios of the long-range report ([DayTendency]).
 */
interface DayColumnFacts {
    val date: Instant
    val zone: ZoneId
    val low: Double
    val high: Double
    val windKmh: Double?
    val wind: WindLevel?

    /** One or two words under the icon, so that the icon alone never has to be understood. */
    val shortName: String

    /** "8 Aralık" */
    val dayMonth: String get() = TurkishFormatting.dayMonth(date, zone)

    /** "Salı" */
    val weekday: String get() = TurkishFormatting.weekdayName(date, zone)

    /** "28 km/sa", rounded; null without wind data. */
    val windValueText: String? get() = windKmh?.let { "${it.roundedInt()} km/sa" }

    /** "orta" etc. next to the number, so the strength never depends on the number alone. */
    val windLevelText: String? get() = wind?.turkishName
}

/** One day of the regular forecast, ready to draw: tomorrow's card and the "yarından sonraki günler" columns. */
data class DayOutlook(
    override val date: Instant,
    override val zone: ZoneId,
    val condition: WeatherCondition,
    override val low: Double,
    override val high: Double,
    /** The provider's chance (0...100), shown as is. */
    val rainChance: Int?,
    val rain: RainExpectation,
    /** Strongest sustained wind of the day; null when the source gives none. */
    override val windKmh: Double?,
    override val wind: WindLevel?,
    /** Morning, afternoon, evening and the night after; only for tomorrow, and empty unless the hours cover all four. */
    val parts: List<DayQuarter> = emptyList(),
) : DayColumnFacts {
    override val shortName: String get() = DayQuarter.shortName(condition, isDay = true)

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

/** Several days drawn together: shared title and one temperature scale, so the bars compare. */
data class DayOutlookSeries(
    /** Days of the regular forecast; empty when there is none for the place. */
    val days: List<DayOutlook>,
    /** "8 – 9 – 10 Aralık" */
    val title: String,
    /** "8, 9 ve 10 Aralık" for the screen reader. */
    val spokenTitle: String,
    /** Whole degrees; at least [DayOutlookEngine.MINIMUM_SCALE_SPAN] wide, so a mild stretch is not drawn as a drama. */
    val scale: ClosedFloatingPointRange<Double>,
    /** The days right after [days], from the scenarios of the long-range report; empty without a report. */
    val tendencies: List<DayTendency> = emptyList(),
) {
    /** The line under the row: which kinds of days it holds, and that there is more to the side. */
    val note: String
        get() {
            val kinds = when {
                tendencies.isEmpty() -> "Günlük tahmin; ilerleyen günlerde değişebilir."
                days.isEmpty() -> "Bu günler kesin tahmin değil, eğilim: senaryoların orta değeri. Tarih uzaklaştıkça belirsizlik artar."
                else ->
                    "İlk günler günlük tahmin; “${DayTendency.WORD}” yazan günler kesin tahmin değil, senaryoların orta değeri. " +
                        "Tarih uzaklaştıkça belirsizlik artar."
            }
            return if (days.size + tendencies.size > 3) "$kinds Diğer günler için yana kaydır." else kinds
        }

    /** The day's low…high as fractions of the scale (0 = scale bottom), never thinner than a visible sliver. */
    fun bar(day: DayColumnFacts): ClosedFloatingPointRange<Double> {
        val span = scale.endInclusive - scale.start
        val low = ((day.low - scale.start) / span).coerceIn(0.0, 1.0)
        val high = ((day.high - scale.start) / span).coerceIn(0.0, 1.0)
        val sliver = DayOutlookEngine.MINIMUM_BAR_FRACTION
        if (high - low >= sliver) return low..high
        val start = minOf(low, 1 - sliver)
        return start..(start + sliver)
    }
}

/** 06 to 18 of a day: the hours whose sky stands for the day in its column. */
internal fun LocalDate.daytime(zone: ZoneId): Pair<Instant, Instant> =
    atTime(6, 0).atZone(zone).toInstant() to atTime(18, 0).atZone(zone).toInstant()

/**
 * Turns the regular daily forecast into [DayOutlook]s, and the long-range report's days after it into [DayTendency]s.
 * Facts only; the views decide how to draw them.
 */
class DayOutlookEngine(val thresholds: WeatherThresholds = WeatherThresholds.DEFAULT) {

    fun outlook(day: DailyForecast, zone: ZoneId): DayOutlook {
        val rainFacts = WeatherSummaryEngine(thresholds).tomorrowOutlook(day)
        val rain = when {
            rainFacts?.precipitationLikely == true -> RainExpectation.LIKELY
            rainFacts?.precipitationPossible == true -> RainExpectation.POSSIBLE
            else -> RainExpectation.NONE
        }
        return DayOutlook(
            date = day.date, zone = zone, condition = day.condition, low = day.minTemperature, high = day.maxTemperature,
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
        val parts = parts(forecast, snapshot.hourly, zone)
        var found = outlook(forecast, zone).copy(condition = columnCondition(forecast, snapshot.hourly, zone), parts = parts)
        // The hours before tomorrow's morning are tonight and not on the card: when only they are wet, the day's
        // own "rain" must not become the headline.
        val midnight = forecast.date.startOfDay(zone)
        val morning = midnight.plusSeconds(DayQuarter.Slot.MORNING.startHour * 3600.0)
        if (parts.isNotEmpty() && parts.none { it.condition.isPrecipitation } &&
            snapshot.hourly.any { !it.time.isBefore(midnight) && it.time.isBefore(morning) && it.condition.isPrecipitation }
        ) {
            found = found.copy(condition = condition(parts.map { it.condition }))
        }
        return found
    }

    /** All four or none: a part without hours is never filled in from the others. */
    private fun parts(day: DailyForecast, hourly: List<HourlyForecast>, zone: ZoneId): List<DayQuarter> {
        val midnight = day.date.startOfDay(zone)
        val rain = WeatherSummaryEngine(thresholds)
        val found = DayQuarter.Slot.entries.mapNotNull { slot ->
            val from = midnight.plusSeconds(slot.startHour * 3600.0)
            val to = from.plusSeconds(6 * 3600.0)
            val hours = hourly.filter { !it.time.isBefore(from) && it.time.isBefore(to) }
            if (hours.isEmpty()) return@mapNotNull null
            val middle = from.plusSeconds(3 * 3600.0)
            val likely = hours.filter {
                it.condition.isPrecipitation && rain.effectiveProbability(it) >= thresholds.likelyPrecipitationProbability
            }
            DayQuarter(
                slot = slot,
                condition = condition(hours.map { it.condition }),
                temperature = hours.map { it.temperature }.average(),
                rainChance = hours.mapNotNull { it.precipitationProbability }.maxOrNull(),
                isDay = listOf(day).isDaylight(middle, zone),
                likelyCondition = if (likely.isEmpty()) null else condition(likely.map { it.condition }),
            )
        }
        return if (found.size == DayQuarter.Slot.entries.size) found else emptyList()
    }

    /**
     * The condition a day's column shows. Some sources name a day after its worst hour, so an hour of fog at dawn makes it
     * a foggy day: when less than half of the daytime is foggy, the column takes what its other hours have. Without all of
     * these hours the source's word stays.
     */
    private fun columnCondition(day: DailyForecast, hourly: List<HourlyForecast>, zone: ZoneId): WeatherCondition {
        if (day.condition != WeatherCondition.FOG) return day.condition
        val (from, to) = day.date.localDate(zone).daytime(zone)
        val hours = hourly.filter { !it.time.isBefore(from) && it.time.isBefore(to) }.map { it.condition }
        val foggy = hours.count { it == WeatherCondition.FOG }
        if (hours.size * 3600 < to.secondsSince(from) || foggy * 2 >= hours.size) return day.condition
        return condition(hours.filter { it != WeatherCondition.FOG })
    }

    /**
     * The days after tomorrow (today 6 Aralık: 8, 9, 10 Aralık …), as far as the forecast goes unless [count] says
     * less. Only days the forecast really has: a source with a shorter forecast gives fewer.
     *
     * With a long-range [report] the row goes on with its days, up to day 16 (the default [count]): from the day after
     * the last regular one, or from the day after tomorrow when no regular forecast reaches it. They are kept apart
     * ([DayOutlookSeries.tendencies]), because they are no daily forecast. Neither kind of day: null.
     *
     * [snapshot]: null when there is no regular forecast for the place of the report.
     */
    fun daysAfterTomorrow(snapshot: WeatherSnapshot?, now: Instant, count: Int = 14, report: EnsembleReport? = null): DayOutlookSeries? {
        if (count <= 0) return null
        val zone = snapshot?.place?.timeZone ?: report?.timeZone ?: return null
        val today = now.localDate(zone)
        val days = mutableListOf<DayOutlook>()
        var nextOffset = 2
        for (offset in 2..(1 + count)) {
            val target = today.plusDays(offset.toLong())
            val day = snapshot?.daily?.firstOrNull { it.date.localDate(zone) == target } ?: continue
            days += outlook(day, zone).copy(condition = columnCondition(day, snapshot.hourly, zone))
            nextOffset = offset + 1
        }
        val later = (nextOffset..(1 + count)).map { today.plusDays(it.toLong()) }
        val tendencies = if (report != null && isSamePlace(snapshot, report)) tendencies(report, later, zone) else emptyList()
        val all: List<DayColumnFacts> = days + tendencies
        if (all.isEmpty()) return null
        return DayOutlookSeries(days, title(all), spokenTitle(all), scale(all), tendencies)
    }

    companion object {
        const val MINIMUM_SCALE_SPAN = 6.0
        const val MINIMUM_BAR_FRACTION = 0.08

        /**
         * "8 – 9 – 10 Aralık"; across a month change "30 Kasım – 1 – 2 Aralık" (a month name closes each run).
         * More than three days are named by their ends: "8 – 15 Aralık".
         */
        private fun title(days: List<DayColumnFacts>): String = dayNames(ends(days)).joinToString(" – ")

        private fun ends(days: List<DayColumnFacts>): List<DayColumnFacts> =
            if (days.size > 3) listOf(days.first(), days.last()) else days

        /** "8, 9 ve 10 Aralık"; "30 Kasım, 1 ve 2 Aralık"; "8 ile 15 Aralık arası". */
        private fun spokenTitle(days: List<DayColumnFacts>): String {
            val names = dayNames(ends(days))
            if (days.size > 3) return names.joinToString(" ile ") + " arası"
            return if (names.size == 1) names[0] else names.dropLast(1).joinToString(", ") + " ve " + names.last()
        }

        /** The day number, with the month name only on the last day of each same-month run. */
        private fun dayNames(days: List<DayColumnFacts>): List<String> = days.mapIndexed { index, day ->
            val month = day.dayMonth.substringAfter(' ')
            if (days.getOrNull(index + 1)?.dayMonth?.substringAfter(' ') == month) day.dayMonth.substringBefore(' ') else day.dayMonth
        }

        private fun scale(days: List<DayColumnFacts>): ClosedFloatingPointRange<Double> {
            var low = floor(days.minOf { it.low })
            var high = ceil(days.maxOf { it.high })
            val missing = MINIMUM_SCALE_SPAN - (high - low)
            if (missing > 0) {
                low -= floor(missing / 2)
                high += ceil(missing / 2)
            }
            return low..high
        }

        /**
         * Anything falling beats the sky, and the most notable kind beats the others. Without it, the condition of
         * most hours; a tie goes to the cloudier one.
         */
        internal fun condition(conditions: List<WeatherCondition>): WeatherCondition {
            val notable = listOf(
                WeatherCondition.DRIZZLE, WeatherCondition.RAIN, WeatherCondition.HEAVY_RAIN, WeatherCondition.SLEET,
                WeatherCondition.SNOW, WeatherCondition.HAIL, WeatherCondition.THUNDERSTORM,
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
