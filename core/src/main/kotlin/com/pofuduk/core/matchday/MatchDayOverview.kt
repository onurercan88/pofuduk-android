package com.pofuduk.core.matchday

import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.model.isDaylight
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * What the "Maç günü" card and screen write about a match. The short texts come from the same facts, clocks and rain rules
 * as the briefing, so what is read and what is heard cannot disagree.
 */
data class MatchDayOverview(
    /** "Fenerbahçe – Galatasaray", or only the club's name when there is no match to show. */
    val title: String,
    val competition: String? = null,
    /** "Yarın · 20.00", "27 Aralık Pazar · saati belli değil" */
    val whenText: String? = null,
    /** "Stadın saatiyle 19.00", only when the clocks differ. */
    val groundClock: String? = null,
    /** "Chobani Stadyumu · Evinde" */
    val place: String? = null,
    /** The weather in a few words, or why there is none; null once the match is about over. */
    val summary: String? = null,
    /** The symbol beside [summary]; null when it does not tell the weather. */
    val condition: WeatherCondition? = null,
    val isDay: Boolean = true,
    /** Empty when only the day is known, and once the match is about over. */
    val hours: List<Hour> = emptyList(),
    /** From today on; empty without a forecast, and once the match is about over. */
    val comingDays: List<Day> = emptyList(),
    /** Below the coming days. */
    val comingNote: String = MatchDayTexts.COMING_NOTE,
    /** What the reader has to know about the data: sample, old, not refreshed. */
    val notices: List<String> = emptyList(),
) {
    /** One of the forecast hours around the kick-off. */
    data class Hour(
        val time: Instant,
        /** On the user's clock, like the kick-off. */
        val clock: String,
        /** The match starts in this hour. */
        val isKickoff: Boolean,
        val condition: WeatherCondition,
        val isDay: Boolean,
        val temperature: String,
        /** Percent; null when it is unknown or too small to be told. */
        val chance: Int?,
        val accessibilityLabel: String,
    )

    /** One of the coming days at the ground. */
    data class Day(
        val date: Instant,
        /** "Bugün", "27 Aralık Pazar · maç günü" */
        val name: String,
        val condition: WeatherCondition,
        /** False for today once the sun has set. */
        val isDay: Boolean,
        /** "12° / 4°" */
        val temperatures: String,
        /** "Yağmur ihtimali %60 · kuvvetli rüzgâr" */
        val words: String,
        val accessibilityLabel: String,
    )
}

internal fun MatchDayCommentary.overview(facts: MatchDayFacts, now: Instant, userZone: ZoneId): MatchDayOverview {
    val isOld = Duration.between(facts.fixturesUpdatedAt, now) > MatchDayCommentary.staleFixturesAfter
    val notices = ArrayList<String>()
    if (isOld) notices += "Maç bilgisi birkaç gündür yenilenmedi"
    val fixture = facts.fixture
    if (fixture == null || facts.plan == MatchDayPlan.Passed) {
        return MatchDayOverview(
            facts.club.name,
            summary = if (fixture == null) "Önümüzdeki haftalarda kayıtlı maç yok." else "Sıradaki maçın bilgisi henüz gelmedi.",
            notices = notices,
        )
    }
    // Before the match has a forecast, only the coming days can be out of date: that is said beside them.
    val isStale = facts.snapshot?.isStale(now) == true
    val showsDaysOnly = facts.plan == MatchDayPlan.OutOfRange
    if (facts.snapshot?.source == WeatherDataSource.DEMO) notices.add(0, "Örnek veri — gerçek maç değil")
    if (isStale && !showsDaysOnly) notices += "Hava tahmini güncel olmayabilir"

    val timing = MatchDayCommentary.Timing.of(fixture, facts, now, userZone)
    if (timing.dayOffset > MatchDayCommentary.UNLISTED_MATCH_AFTER_DAYS) notices += "Bundan önce listede olmayan bir maç olabilir"
    val clock = (timing.userClock ?: "saati belli değil") + when {
        timing.hasStarted -> " (programa göre başladı)"
        facts.confidence == KickoffConfidence.PROVISIONAL -> " (kesinleşmedi)"
        else -> ""
    }
    val venue = facts.venue?.takeIf { it.name.isNotEmpty() }?.let { it.name + if (it.approximate) " (büyük ihtimalle)" else "" }
    val side = facts.side?.let { if (it == MatchDayFacts.Side.HOME) "Evinde" else "Deplasmanda" }
    val weather = shortWeather(facts, now)
    return MatchDayOverview(
        title = "${facts.homeName} – ${facts.awayName}",
        competition = fixture.competition,
        whenText = "${MatchDayCommentary.capitalized(timing.date)} · $clock",
        groundClock = timing.groundClock?.let { "Stadın saatiyle $it" },
        place = listOfNotNull(venue, side).joinToString(" · ").ifEmpty { null },
        summary = weather.text,
        condition = weather.condition,
        isDay = weather.isDay,
        hours = if (weather.text == null) emptyList() else hours(facts, userZone),
        comingDays = if (weather.text == null) emptyList() else comingDays(facts, now, userZone),
        comingNote = (if (isStale && showsDaysOnly) "Bu tahmin güncel olmayabilir. " else "") + MatchDayTexts.COMING_NOTE,
        notices = notices,
    )
}

private class ShortWeather(val text: String?, val condition: WeatherCondition? = null, val isDay: Boolean = true)

private fun MatchDayCommentary.shortWeather(facts: MatchDayFacts, now: Instant): ShortWeather {
    val ground = facts.ground ?: return ShortWeather(
        if (facts.venue?.name.isNullOrEmpty()) "Bu maçın stadını bulamadım." else "Bu stadın havasını henüz söyleyemiyorum.",
    )
    if (facts.plan == MatchDayPlan.OutOfRange) {
        return ShortWeather("Hava tahmini maça yaklaşık ${MatchDayHorizon.FORECAST_DAYS} gün kala geliyor.")
    }
    val snapshot = facts.snapshot ?: return ShortWeather("Stadın hava tahminine şu an ulaşamadım.")

    val kickoff = (facts.plan as? MatchDayPlan.Hourly)?.kickoff
    if (kickoff != null) {
        if (!now.isBefore(kickoff.plus(KickoffHours.matchTime))) return ShortWeather(null)
        val from = maxOf(kickoff, now)
        val hours = KickoffHours.during(snapshot.hourly, kickoff, now)
        val first = hours.firstOrNull()
        if (first != null && !first.time.isAfter(from)) {
            val isDay = snapshot.daily.isDaylight(from, ground.timeZone)
            val wind = MatchDayCommentary.Wind(hours.mapNotNull { it.windSpeedKmh }.maxOrNull(), hours.mapNotNull { it.windGustKmh }.maxOrNull(), thresholds)
            val (words, condition) = sky(falling(hours).firstOrNull(), hours.map { it.condition }, isDay, wind)
            val lead = if (!kickoff.isAfter(now)) "Statta şu sıralar" else "Maç saatinde"
            return ShortWeather("$lead ${TurkishFormatting.shortTemperature(first.temperature)} · $words", condition, isDay)
        }
    }
    val forecast = facts.day ?: return ShortWeather("Bu maç için hava tahmini henüz yok.")
    val isDay = !MatchDayCommentary.isEvening(forecast, ground.timeZone, now)
    val (words, condition) = sky(forecast, isDay, snapshot, ground.timeZone, now)
    return ShortWeather("Maç günü ${temperatures(forecast)} · $words", condition, isDay)
}

private fun MatchDayCommentary.sky(
    forecast: DailyForecast, isDay: Boolean, snapshot: WeatherSnapshot, zone: ZoneId, now: Instant,
): Pair<String, WeatherCondition> {
    val day = ahead(forecast, snapshot, zone, now)
    return sky(falling(day), listOf(day.condition), isDay, MatchDayCommentary.Wind(day.maxWindKmh, null, thresholds))
}

/** The most important thing in the air. [conditions]: of the hours the match takes, the first one first. */
private fun sky(
    falling: MatchDayCommentary.Falling?, conditions: List<WeatherCondition>, isDay: Boolean, wind: MatchDayCommentary.Wind,
): Pair<String, WeatherCondition> {
    val first = conditions.firstOrNull() ?: WeatherCondition.CLOUDY
    // A chance too small to be told as rain is not drawn as rain either.
    val condition = falling?.condition ?: if (first.isPrecipitation) WeatherCondition.CLOUDY else first
    val words = when {
        falling != null ->
            falling.chance?.let { "${falling.noun} ihtimali %$it" } ?: "${falling.noun} ${if (falling.isLikely) "bekleniyor" else "ihtimali var"}"
        WeatherCondition.THUNDERSTORM in conditions -> "düşük gök gürültülü sağanak ihtimali"
        conditions.any { it.isPrecipitation } -> "düşük yağış ihtimali"
        else -> TurkishFormatting.conditionName(first, isDay)
    }
    return (words + if (wind.isStrong) " · kuvvetli rüzgâr" else "") to condition
}

private fun MatchDayCommentary.hours(facts: MatchDayFacts, userZone: ZoneId): List<MatchDayOverview.Hour> {
    val kickoff = (facts.plan as? MatchDayPlan.Hourly)?.kickoff ?: return emptyList()
    val ground = facts.ground ?: return emptyList()
    val snapshot = facts.snapshot ?: return emptyList()
    return facts.hours.map { hour ->
        val isKickoff = !hour.time.isAfter(kickoff) && kickoff.isBefore(hour.time.plusSeconds(3600L))
        val isDay = snapshot.daily.isDaylight(hour.time.plusSeconds(1800L), ground.timeZone)
        val clock = TurkishFormatting.clockTime(hour.time, userZone)
        val chance = hour.precipitationProbability?.takeIf { it >= thresholds.possiblePrecipitationProbability }
        // A match at 20.30 starts within the hour of 20.00: a screen reader must not hear 20.00 as its time.
        val start = when {
            !isKickoff -> ""
            hour.time == kickoff -> ", maçın başladığı saat"
            else -> ", maçın başlama saati ${TurkishFormatting.clockTime(kickoff, userZone)}"
        }
        MatchDayOverview.Hour(
            hour.time, clock, isKickoff, hour.condition, isDay, TurkishFormatting.shortTemperature(hour.temperature), chance,
            "Saat $clock$start, ${TurkishFormatting.temperature(hour.temperature)}, " +
                TurkishFormatting.conditionName(hour.condition, isDay) + (chance?.let { ", yağış ihtimali yüzde $it" } ?: ""),
        )
    }
}

private fun MatchDayCommentary.comingDays(facts: MatchDayFacts, now: Instant, userZone: ZoneId): List<MatchDayOverview.Day> {
    val zone = facts.ground?.timeZone ?: return emptyList()
    val snapshot = facts.snapshot ?: return emptyList()
    val matchDay = if (facts.plan == MatchDayPlan.OutOfRange) null else facts.day?.date
    return facts.comingDays(now).map { day ->
        val isDay = !MatchDayCommentary.isEvening(day, zone, now)
        val (words, condition) = sky(day, isDay, snapshot, zone, now)
        val name = MatchDayCommentary.capitalized(
            MatchDayCommentary.nearDay(day.date, zone, now, userZone) ?: TurkishFormatting.longDate(day.date, zone),
        ) + if (day.date == matchDay) " · maç günü" else ""
        val spoken = "$name, $words".replace(" · ", ", ").replace("%", "yüzde ")
        MatchDayOverview.Day(
            day.date, name, condition, isDay, temperatures(day), MatchDayCommentary.capitalized(words),
            "$spoken, en yüksek ${TurkishFormatting.temperature(day.maxTemperature)}, en düşük ${TurkishFormatting.temperature(day.minTemperature)}",
        )
    }
}

private fun temperatures(day: DailyForecast): String =
    "${TurkishFormatting.shortTemperature(day.maxTemperature)} / ${TurkishFormatting.shortTemperature(day.minTemperature)}"
