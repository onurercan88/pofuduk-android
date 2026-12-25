package com.pofuduk.core.matchday

import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.engine.ClothingRules
import com.pofuduk.core.engine.PrecipitationIntensity
import com.pofuduk.core.engine.PrecipitationKind
import com.pofuduk.core.engine.PrecipitationOutlook
import com.pofuduk.core.engine.WeatherSummaryEngine
import com.pofuduk.core.engine.WeatherThresholds
import com.pofuduk.core.engine.WindOutlook
import com.pofuduk.core.model.Briefing
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.CurrentWeather
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.model.isDaylight
import com.pofuduk.core.provider.WeatherError
import com.pofuduk.core.util.TurkishLocale
import com.pofuduk.core.util.hour
import com.pofuduk.core.util.localDate
import com.pofuduk.core.util.roundedInt
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * Pofuduk's words about a match and its weather. Subtitles and voice read the same sentences, so they avoid what a Turkish
 * voice gets wrong: no case ending is hung on a club or stadium name (foreign ones have no safe ending), and minus degrees
 * are written "eksi". Every claim comes from [MatchDayFacts]; what is only possible is said as such.
 */
class MatchDayCommentary(
    internal val thresholds: WeatherThresholds = WeatherThresholds.DEFAULT,
    private val clothing: ClothingRules = ClothingRules.DEFAULT,
) {
    private val engine = WeatherSummaryEngine(thresholds)

    /**
     * [userZone]: the phone's zone. Days and times are told as the user lives them, with the stadium's own time beside it
     * when it differs.
     */
    fun briefing(facts: MatchDayFacts, now: Instant, userZone: ZoneId): Briefing {
        val isOld = Duration.between(facts.fixturesUpdatedAt, now) > staleFixturesAfter
        val fixture = facts.fixture ?: return Briefing(
            listOf(
                "${facts.club.name} için önümüzdeki haftalarda kayıtlı bir maç bulamadım.",
                if (isOld) "Maç bilgisi birkaç gündür yenilenmedi, yeni maçlar eklenmiş olabilir." else "Fikstür belli olunca buradan söylerim.",
            ),
            CharacterMood.IDLE, WeatherTheme.CLOUDY,
        )
        if (facts.plan == MatchDayPlan.Passed) {
            return Briefing(
                listOf("${facts.club.name} için sıradaki maçın bilgisi henüz gelmedi.", "Biraz sonra tekrar bakalım."),
                CharacterMood.IDLE, WeatherTheme.CLOUDY,
            )
        }

        val timing = Timing.of(fixture, facts, now, userZone)
        val s = ArrayList<String>()
        if (timing.hasStarted && timing.userClock != null) {
            s += "Programa göre ${facts.homeName} ile ${facts.awayName} maçının başlama saati ${timing.day} ${timing.userClock}."
        } else {
            // With its competition: the sources do not list every league and cup, so it is the next one of that competition.
            val next = fixture.competition?.let { "$it maçı" } ?: "maç"
            s += "Sıradaki $next ${facts.homeName} ile ${facts.awayName} arasında."
            s += whenSentence(timing, facts.confidence)
            if (timing.dayOffset > UNLISTED_MATCH_AFTER_DAYS) s += "Bundan önce listemde olmayan bir maç daha olabilir."
        }
        if (isOld) s += "Maç bilgisi birkaç gündür yenilenmedi, gün ve saat değişmiş olabilir."
        groundSentence(facts)?.let { s += it }

        if (facts.ground == null) {
            // A stadium that has just been named is not "not found": only its place on the map is missing.
            s += if (facts.venue?.name.isNullOrEmpty()) {
                "Bu maçın stadını bulamadım, o yüzden havasını söyleyemiyorum."
            } else {
                "Bu stadın hava durumunu henüz söyleyemiyorum."
            }
            return Briefing(s, CharacterMood.IDLE, WeatherTheme.CLOUDY)
        }
        val weather = weatherPart(facts, timing, now, userZone)
        s += weather.sentences
        if (facts.snapshot != null && weather.sentences.isNotEmpty()) {
            if (facts.snapshot.isStale(now)) s += "Bu bilgiler güncel olmayabilir."
            if (facts.snapshot.source == WeatherDataSource.DEMO) s += "Bu cevap örnek verilere dayanıyor."
        }
        if (tellsPastDays(timing)) pastSentence(facts.past)?.let { s += it }
        return Briefing(s, weather.mood, weather.theme)
    }

    // The match

    /** The kick-off as the user's clock and calendar have it. */
    internal class Timing(
        /** "bugün", "yarın", "27 Aralık Pazar günü". */
        val day: String,
        /** Days from the user's today to the match's day. */
        val dayOffset: Int,
        /** null when only the day is known. */
        val userClock: String? = null,
        /** Only when the ground's clock shows another time; with its day when that is another one too. */
        val groundClock: String? = null,
        /** The match falls on another calendar day at the ground than for the user. */
        val isOtherDayAtGround: Boolean = false,
        val hasStarted: Boolean = false,
    ) {
        /** [day] outside a sentence: "bugün", "yarın", "27 Aralık Pazar". */
        val date: String get() = day.removeSuffix(" günü")

        companion object {
            fun of(fixture: MatchFixture, facts: MatchDayFacts, now: Instant, userZone: ZoneId): Timing {
                val groundZone = facts.ground?.timeZone ?: ZoneOffset.UTC
                val today = now.localDate(userZone)
                val kickoff = fixture.kickoffUtc?.takeIf { facts.confidence != KickoffConfidence.UNKNOWN }
                if (kickoff == null) {
                    // A calendar date belongs to the ground; it is told as written, not moved into the user's zone.
                    val date = MatchDayHorizon.localDay(fixture, groundZone) ?: today
                    return Timing(name(date, today, hasStarted = false), daysBetween(today, date))
                }
                val hasStarted = !kickoff.isAfter(now)
                val date = kickoff.localDate(userZone)
                val groundDate = if (facts.ground == null) date else kickoff.localDate(groundZone)
                val differs = facts.ground != null && groundZone.rules.getOffset(kickoff) != userZone.rules.getOffset(kickoff)
                return Timing(
                    name(date, today, hasStarted), daysBetween(today, date), TurkishFormatting.clockTime(kickoff, userZone),
                    if (differs) {
                        (if (groundDate == date) "" else name(groundDate, today, hasStarted) + " ") + TurkishFormatting.clockTime(kickoff, groundZone)
                    } else {
                        null
                    },
                    groundDate != date, hasStarted,
                )
            }

            private fun daysBetween(from: LocalDate, to: LocalDate): Int = ChronoUnit.DAYS.between(from, to).toInt()

            /** [date], relative to the user's [today] where that is shorter. */
            private fun name(date: LocalDate, today: LocalDate, hasStarted: Boolean): String {
                val offset = daysBetween(today, date)
                return when {
                    offset == 0 -> "bugün"
                    offset == 1 -> "yarın"
                    offset == -1 && hasStarted -> "dün"
                    else -> TurkishFormatting.longDate(date.atStartOfDay(ZoneOffset.UTC).toInstant(), ZoneOffset.UTC) + " günü"
                }
            }
        }
    }

    private fun whenSentence(timing: Timing, confidence: KickoffConfidence): String {
        val clock = timing.userClock ?: return "Maç ${timing.day}, saati henüz kesinleşmedi."
        val start = "Maç ${timing.day}, başlama saati ${if (confidence == KickoffConfidence.PROVISIONAL) "şimdilik " else ""}"
        val groundClock = timing.groundClock ?: return "$start$clock."
        return "${start}senin saatinle $clock, stadın saatiyle $groundClock."
    }

    private fun groundSentence(facts: MatchDayFacts): String? {
        val stadium = facts.venue?.takeIf { it.name.isNotEmpty() }?.let { (if (it.approximate) "büyük ihtimalle " else "") + it.name }
        val place = when (facts.side) {
            MatchDayFacts.Side.HOME -> "${facts.club.name} kendi evinde"
            MatchDayFacts.Side.AWAY -> "${facts.club.name} deplasmanda"
            null -> return stadium?.let { "Maçın oynanacağı stat $it." }
        }
        return if (stadium != null) "$place, stat $stadium." else "$place."
    }

    // The weather

    private class Weather(
        val sentences: List<String>,
        val mood: CharacterMood = CharacterMood.IDLE,
        val theme: WeatherTheme = WeatherTheme.CLOUDY,
    )

    private fun weatherPart(facts: MatchDayFacts, timing: Timing, now: Instant, userZone: ZoneId): Weather {
        if (facts.plan == MatchDayPlan.OutOfRange) {
            return Weather(
                listOf("Hava tahmini maça yaklaşık ${MatchDayHorizon.FORECAST_DAYS} gün kala geliyor, o zaman tekrar bakalım.") +
                    comingSentences(facts, now, userZone),
            )
        }
        val ground = facts.ground
        val snapshot = facts.snapshot
        if (ground == null || snapshot == null) {
            return Weather(listOf("Stadın hava tahminine şu an ulaşamadım.", (facts.forecastError ?: WeatherError.NO_DATA).turkishExplanation))
        }
        val kickoff = (facts.plan as? MatchDayPlan.Hourly)?.kickoff
        // The match is about over: nothing left to say about its weather.
        if (kickoff != null && !now.isBefore(kickoff.plus(KickoffHours.matchTime))) return Weather(emptyList())
        val weather = kickoff?.let { matchHours(KickoffHours.during(snapshot.hourly, it, now), it, snapshot, ground.timeZone, now) }
            ?: facts.day?.let { matchDay(it, timing, snapshot, ground.timeZone, now) }
            ?: return Weather(listOf("Bu maç için hava tahmini henüz yok."))
        if (timing.dayOffset < UNCERTAIN_FROM_DAY_OFFSET) return weather
        return Weather(weather.sentences + "Maça daha birkaç gün var, tahmin değişebilir.", weather.mood, weather.theme)
    }

    /** The hours of the match. null when the forecast lacks the hour it starts in (or, once it has started, this hour). */
    private fun matchHours(hours: List<HourlyForecast>, kickoff: Instant, snapshot: WeatherSnapshot, zone: ZoneId, now: Instant): Weather? {
        val from = maxOf(kickoff, now)
        val first = hours.firstOrNull()?.takeIf { !it.time.isAfter(from) } ?: return null
        val started = !kickoff.isAfter(now)
        val isDay = snapshot.daily.isDaylight(from, zone)
        val told = falling(hours)

        // Rain in the first hour is told by its own sentence, with its chance; "hava yağmurlu" would make it certain.
        val sky = if (first.condition.isPrecipitation) "" else "hava ${TurkishFormatting.conditionName(first.condition, isDay)}, "
        var air = "${if (started) "Statta şu sıralar" else "Maç saatinde"} ${sky}sıcaklık ${TurkishFormatting.temperature(first.temperature)}"
        first.feelsLike?.let {
            if (abs(it - first.temperature) >= thresholds.notableFeelsLikeDifference) air += ", hissedilen ${TurkishFormatting.temperature(it)}"
        }
        val s = arrayListOf("$air.")

        val during = if (started) "Maçın kalanında" else "Maç sırasında"
        val slight = slightChance(hours.map { it.condition })
        if (told.isNotEmpty()) {
            told.sortedBy { it.start }.forEachIndexed { index, falling ->
                val lead = if (!started && falling.start.isAfter(first.time)) "Maçın ilerleyen dakikalarında" else during
                s += if (index == 0) "$lead ${chance(falling)}" else capitalized(chance(falling, also = " da", alsoPossible = " de"))
            }
        } else if (slight != null) {
            s += "$during $slight"
        } else if (isComplete(hours, kickoff.plus(KickoffHours.matchTime))) {
            s += "$during yağış beklenmiyor."
        }

        val isFoggyLater = first.condition != WeatherCondition.FOG && hours.any { it.condition == WeatherCondition.FOG }
        if (isFoggyLater) s += "${if (started) during else "Maçın ilerleyen dakikalarında"} sis olabilir."

        val wind = Wind(hours.mapNotNull { it.windSpeedKmh }.maxOrNull(), hours.mapNotNull { it.windGustKmh }.maxOrNull(), thresholds)
        if (wind.isStrong) s += wind.sentence
        if (!started) {
            val felt = hours.map { it.feelsLike ?: it.temperature }
            val isFoggy = first.condition == WeatherCondition.FOG || isFoggyLater
            s += remark(told.firstOrNull(), hours.map { it.condition }, isFoggy, wind, cold = felt.first(), heat = felt.max())
        }
        return look(first.time, first.temperature, first.condition, isDay, told.firstOrNull { it.isLikely } ?: told.firstOrNull(), wind, s)
    }

    /** Only the day is known, or the forecast has no hours for the match yet. */
    private fun matchDay(forecast: DailyForecast, timing: Timing, snapshot: WeatherSnapshot, zone: ZoneId, now: Instant): Weather {
        val day = ahead(forecast, snapshot, zone, now)
        val lead = when {
            timing.isOtherDayAtGround -> "Maç günü statta" // the user's "bugün" is another day than the forecast's
            timing.dayOffset == 0 -> "Bugün"
            timing.dayOffset == 1 -> "Yarın"
            else -> "O gün"
        }
        val falling = falling(day)
        val isDay = !isEvening(forecast, zone, now)
        val sky = if (day.condition.isPrecipitation) "" else "hava ${TurkishFormatting.conditionName(day.condition, isDay)}, "
        val s = arrayListOf("$lead ${sky}sıcaklık ${range(day.minTemperature, day.maxTemperature)}.")
        s += capitalized(falling?.let { chance(it) } ?: slightChance(listOf(day.condition)) ?: "yağış beklenmiyor.")

        val wind = Wind(day.maxWindKmh, null, thresholds)
        if (wind.isStrong) s += wind.sentence
        if (!timing.hasStarted) {
            // The hour is open: cold is judged between the day's lowest and highest, heat near the highest.
            s += remark(
                falling, listOf(day.condition), day.condition == WeatherCondition.FOG, wind,
                cold = (day.minTemperature + day.maxTemperature) / 2, heat = day.maxTemperature - COOLER_THAN_THE_DAYS_HIGH,
            )
        }
        return look(day.date, day.maxTemperature, day.condition, isDay = isDay, falling = falling, wind = wind, sentences = s)
    }

    /** The character's look goes with the words: a wet hour that is not told (its chance is too small) does not show. */
    private fun look(
        time: Instant, temperature: Double, condition: WeatherCondition, isDay: Boolean, falling: Falling?, wind: Wind, sentences: List<String>,
    ): Weather {
        val isTold = !condition.isPrecipitation || (falling != null && kind(listOf(condition)) == falling.kind)
        val current = CurrentWeather(
            time, temperature, temperature, if (isTold) condition else WeatherCondition.CLOUDY, humidity = 0,
            windSpeedKmh = wind.speed ?: 0.0, windGustKmh = wind.gust, isDay = isDay,
        )
        val outlook = falling?.let {
            PrecipitationOutlook(
                kind = it.kind ?: if (temperature <= 1) PrecipitationKind.SNOW else PrecipitationKind.RAIN, start = it.start, end = it.start.plusSeconds(3600L),
                lastsUntilEndOfDay = false, intensity = it.intensity, maxProbability = it.chance, totalMm = null, isLikely = it.isLikely,
            )
        }
        val theme = WeatherSummaryEngine.theme(current, outlook, WindOutlook(wind.speed ?: 0.0, wind.gust, wind.isStrong), time, Double.POSITIVE_INFINITY)
        return Weather(sentences, if (theme == WeatherTheme.STORMY || wind.isVeryStrong) CharacterMood.WARNING else CharacterMood.HAPPY, theme)
    }

    // Rain, snow and storms

    internal class Falling(
        /** null: the source gives a chance but not what falls. */
        val kind: PrecipitationKind?,
        /** Of the first of its hours, for the symbol. */
        val condition: WeatherCondition,
        val start: Instant,
        val chance: Int?,
        val isLikely: Boolean,
        val intensity: PrecipitationIntensity,
    ) {
        val noun: String
            get() = when (kind) {
                null -> "yağış"
                PrecipitationKind.THUNDERSTORM -> "gök gürültülü sağanak"
                PrecipitationKind.HAIL -> "dolu yağışı" // "dolu bekleniyor" about a stadium is also "expected to be full"
                PrecipitationKind.SNOW -> "kar yağışı" // a voice reads "kar bekleniyor" as "kâr" (profit)
                PrecipitationKind.SLEET -> "karla karışık yağmur"
                PrecipitationKind.RAIN -> when (intensity) {
                    PrecipitationIntensity.HEAVY -> "kuvvetli yağmur"
                    PrecipitationIntensity.LIGHT -> "hafif yağmur"
                    PrecipitationIntensity.MODERATE, PrecipitationIntensity.UNKNOWN -> "yağmur"
                }
            }
    }

    /**
     * What falls during the match, the most dangerous first. Every hour of it counts, not only the first wet spell: a
     * thunderstorm or hail that is at least possible is always told, with its own chance, and beside it the rain or snow
     * that is likely. Rain or snow that is only possible is told too, unless the storm's sentence already covers it.
     */
    internal fun falling(hours: List<HourlyForecast>): List<Falling> {
        val wet = hours.filter(engine::isWetCandidate)
        val dangerous = listOf(WeatherCondition.THUNDERSTORM, WeatherCondition.HAIL)
            .map { condition -> wet.filter { it.condition == condition } }.filter { it.isNotEmpty() }
        val other = wet.filter { it.condition != WeatherCondition.THUNDERSTORM && it.condition != WeatherCondition.HAIL }
        val likely = other.filter(engine::isLikelyWet)
        val storm = dangerous.flatten()
        val tellsPossible = likely.isEmpty() && storm.none(engine::isLikelyWet) && addsTo(storm, other)
        return (dangerous + listOf(if (tellsPossible) other else likely)).filter { it.isNotEmpty() }.map { group ->
            Falling(
                kind(group.map { it.condition }), group.first().condition, group.first().time, group.mapNotNull { it.precipitationProbability }.maxOrNull(),
                group.any(engine::isLikelyWet), engine.intensity(group, group.mapNotNull { it.precipitationMm }.maxOrNull()),
            )
        }
    }

    /** What falls on a day of which only the daily forecast is known. */
    internal fun falling(day: DailyForecast): Falling? {
        val outlook = engine.tomorrowOutlook(day)
        val isLikely = outlook?.precipitationLikely ?: false
        if (!isLikely && outlook?.precipitationPossible != true) return null
        return Falling(
            kind(listOf(day.condition)), day.condition, day.date, day.precipitationProbability, isLikely,
            if (day.condition == WeatherCondition.HEAVY_RAIN) PrecipitationIntensity.HEAVY else PrecipitationIntensity.UNKNOWN,
        )
    }

    /** "yağmur bekleniyor, ihtimal yüzde 80." / "kar yağışı ihtimali var, yüzde 40."; a second one is added with "da" / "de". */
    private fun chance(falling: Falling, also: String = "", alsoPossible: String = ""): String =
        if (falling.isLikely) {
            "${falling.noun}$also bekleniyor${falling.chance?.let { ", ihtimal yüzde $it" } ?: ""}."
        } else {
            "${falling.noun} ihtimali$alsoPossible var${falling.chance?.let { ", yüzde $it" } ?: ""}."
        }

    // Wind

    internal class Wind(val speed: Double?, val gust: Double?, thresholds: WeatherThresholds) {
        val isStrong = (speed ?: 0.0) >= thresholds.strongWindKmh || (gust ?: 0.0) >= thresholds.strongGustKmh

        /** Gale force; gusts count as such from one and a half times the speed, the ratio of the "strong" thresholds. */
        val isVeryStrong = (speed ?: 0.0) >= thresholds.veryStrongWindKmh || (gust ?: 0.0) >= thresholds.veryStrongWindKmh * 1.5

        val sentence: String
            get() {
                if (speed == null) return "Ani esintiler saatte ${(gust ?: 0.0).roundedInt()} kilometreyi bulabilir."
                val gusts = if (gust != null && gust > speed + 5) ", ani esintiler ${gust.roundedInt()} kilometreyi bulabilir" else ""
                return "Rüzgâr saatte ${speed.roundedInt()} kilometreye kadar çıkabilir$gusts."
            }
    }

    // The comment

    /**
     * One line of comment, the most important thing first: what can hurt, then what gets you wet or cold, then the game. It
     * gives advice to those who go, never news about the match. [cold] and [heat] are felt temperatures.
     */
    private fun remark(
        falling: Falling?, conditions: List<WeatherCondition>, isFoggy: Boolean, wind: Wind, cold: Double, heat: Double,
    ): String {
        val warmly = "stada gideceksen sıkı giyin"
        val hot = "Hava çok sıcak olabilir, stada gideceksen bol su iç."
        if (falling?.kind == PrecipitationKind.THUNDERSTORM) return "Gök gürültülü havada maç gecikebilir, yola çıkmadan önce duyurulara bak."
        if (wind.isVeryStrong) return "Rüzgâr çok kuvvetli, stada gideceksen açık alanlarda dikkatli ol."
        if (falling != null) {
            return when {
                falling.kind == PrecipitationKind.HAIL -> "Stada gideceksen üstü kapalı bir yer seç."
                falling.kind == PrecipitationKind.SNOW -> "${capitalized(warmly)}${if (falling.isLikely) ", belki turuncu top bile görürüz" else ""}."
                falling.kind == PrecipitationKind.SLEET || cold < clothing.cold ->
                    if (falling.isLikely) "Zemin ıslak olabilir, $warmly." else "${capitalized(warmly)}."
                // A raincoat, not an umbrella: many grounds do not let umbrellas in.
                falling.isLikely -> {
                    val pitch = if (falling.intensity == PrecipitationIntensity.HEAVY) "ağırlaşabilir" else "ıslak olabilir"
                    "Zemin $pitch, stada gideceksen yağmurluğunu al."
                }
                else -> if (heat >= HOT_FEELS_LIKE) hot else "Stada gideceksen yağmurluğun yanında olsun."
            }
        }
        return when {
            WeatherCondition.THUNDERSTORM in conditions -> "Yola çıkmadan önce tahmine bir daha bak."
            heat >= HOT_FEELS_LIKE -> hot
            cold < clothing.cold -> "Tribün buz gibi olabilir, stada gideceksen kat kat giyin."
            wind.isStrong -> "Rüzgâr uzun topları şaşırtabilir."
            isFoggy -> "Sis görüşü düşürebilir."
            cold < clothing.cool -> "Tribün soğuk olabilir, $warmly."
            cold < clothing.mild -> "Hava serin, stada gideceksen üzerine bir şey al."
            conditions.any { it.isPrecipitation } -> "Yine de futbol için fena bir hava değil."
            else -> "Futbol için güzel bir hava görünüyor."
        }
    }

    // The days before the match

    /** While the match is beyond the forecast: what the coming days at its ground are like. */
    private fun comingSentences(facts: MatchDayFacts, now: Instant, userZone: ZoneId): List<String> {
        val days = facts.comingDays(now)
        val zone = facts.ground?.timeZone
        val snapshot = facts.snapshot
        if (days.size < 2 || zone == null || snapshot == null) return emptyList()
        // This evening today's highest temperature is over.
        val highs = days.filterNot { isEvening(it, zone, now) }.map { it.maxTemperature }
        val told = days.map { ahead(it, snapshot, zone, now) }
        fun names(days: List<DailyForecast>): String {
            val names = days.map { nearDay(it.date, zone, now, userZone) ?: TurkishFormatting.weekdayName(it.date, zone) }
            return (if (names.size == 1) "" else names.dropLast(1).joinToString(", ") + " ve ") + names.last() +
                if (names.last() in listOf("bugün", "yarın")) "" else " günü"
        }
        val likely = told.filter { falling(it)?.isLikely == true }
        val possible = told.filter { falling(it)?.isLikely == false }
        val words = if (likely.isEmpty()) "ihtimali var" else "bekleniyor"
        val rain = when {
            likely.isEmpty() && possible.isEmpty() ->
                if (told.any { it.condition.isPrecipitation }) "Yağış ihtimali düşük." else "Yağış beklenmiyor."
            likely.size == told.size || possible.size == told.size -> "Her gün yağış $words."
            likely.isEmpty() || possible.isEmpty() -> "${capitalized(names(likely + possible))} yağış $words."
            else -> {
                // The nearer days first.
                val startsLikely = likely.first().date.isBefore(possible.first().date)
                val later = if (startsLikely) possible else likely
                val others = if (later.size > 1 && likely.size + possible.size == told.size) "diğer günlerde" else names(later)
                val too = if (others.endsWith("yarın")) "da" else "de"
                if (startsLikely) "${capitalized(names(likely))} yağış bekleniyor, $others $too yağış ihtimali var."
                else "${capitalized(names(possible))} yağış ihtimali var, $others yağış bekleniyor."
            }
        }
        return listOf("Stadın çevresinde önümüzdeki ${days.size} günde gündüz en yüksek sıcaklık ${range(highs.min(), highs.max())}.", rain)
    }

    /** The last days say something about the pitch, so only a match that is near has them. */
    internal fun tellsPastDays(facts: MatchDayFacts, now: Instant, userZone: ZoneId): Boolean =
        facts.fixture != null && tellsPastDays(Timing.of(facts.fixture, facts, now, userZone))

    private fun tellsPastDays(timing: Timing): Boolean = timing.dayOffset < UNCERTAIN_FROM_DAY_OFFSET

    /** Said only for five full days. */
    private fun pastSentence(past: PastWeather?): String? {
        val days = past?.days?.takeIf { it.size == OpenMeteoPastWeather.DAY_COUNT } ?: return null
        val warmth = "gündüz en yüksek sıcaklık ${range(days.minOf { it.maxTemperature }, days.maxOf { it.maxTemperature })}ydı."
        val amounts = days.mapNotNull { it.precipitationSumMm }
        if (amounts.size != days.size) return "Stadın çevresinde son ${days.size} günde $warmth"
        val total = amounts.sum()
        if (total >= 1) return "Stadın çevresine son ${days.size} günde toplam yaklaşık ${total.roundedInt()} milimetre yağış düştü, $warmth"
        val dry = if (total < thresholds.minimumWetHourMm) "yağışsız" else "neredeyse yağışsız"
        return "Stadın çevresinde son ${days.size} gün $dry geçti, $warmth"
    }

    /**
     * The day as far as it is still ahead: of the ground's today only the hours that are left tell what falls and blows,
     * not the rain of this morning.
     */
    internal fun ahead(forecast: DailyForecast, snapshot: WeatherSnapshot, zone: ZoneId, now: Instant): DailyForecast {
        val day = trusted(forecast, snapshot, zone)
        val date = day.date.localDate(zone)
        if (now.localDate(zone) != date || !coversEnd(day.date, snapshot.hourly, zone)) return day
        val left = snapshot.hourly.filter { it.time.isAfter(now.minusSeconds(3600L)) && it.time.localDate(zone) == date }
        val first = left.firstOrNull() ?: return day
        val told = falling(left)
        val rain = told.firstOrNull { it.isLikely } ?: told.firstOrNull()
        val chance = left.mapNotNull { it.precipitationProbability }.maxOrNull()
        val amounts = left.mapNotNull { it.precipitationMm }
        return day.copy(
            precipitationProbability = if (rain == null) chance?.coerceAtMost(thresholds.possiblePrecipitationProbability - 1) else rain.chance,
            precipitationSumMm = if (amounts.isEmpty()) null else amounts.sum(),
            maxWindKmh = left.mapNotNull { it.windSpeedKmh }.maxOrNull() ?: day.maxWindKmh,
            condition = rain?.condition ?: left.firstOrNull { it.condition.isPrecipitation }?.condition
                ?: if (left.any { it.condition == day.condition }) day.condition else first.condition,
        )
    }

    companion object {
        /** "bugün" or "yarın" for a day at the ground; null for later days, and while the ground has another date than the user. */
        internal fun nearDay(day: Instant, zone: ZoneId, now: Instant, userZone: ZoneId): String? {
            val today = now.localDate(zone)
            if (today != now.localDate(userZone)) return null
            return when (day.localDate(zone)) {
                today -> "bugün"
                today.plusDays(1) -> "yarın"
                else -> null
            }
        }

        /** Days ahead from which the forecast is called uncertain (as on the travel screen). */
        const val UNCERTAIN_FROM_DAY_OFFSET = 3

        /** The Worker refreshes twice a day; after this long without it a kick-off time may have moved unseen. */
        val staleFixturesAfter: Duration = Duration.ofHours(72)

        /** Clubs play about once a week: with a longer gap there may well be a match before it that no source lists (cup, league). */
        internal const val UNLISTED_MATCH_AFTER_DAYS = 7

        /** Felt temperature from which a match is hot for those who sit in the stand. */
        internal const val HOT_FEELS_LIKE = 30.0

        /** How much cooler than the day's highest temperature a match is taken to be while its hour is open. */
        internal const val COOLER_THAN_THE_DAYS_HIGH = 4.0

        private val rainConditions = setOf(WeatherCondition.DRIZZLE, WeatherCondition.RAIN, WeatherCondition.HEAVY_RAIN)

        /** Rain that comes before the storm or has a higher chance is news beside it. Always true without a storm. */
        private fun addsTo(storm: List<HourlyForecast>, rain: List<HourlyForecast>): Boolean {
            val stormStart = storm.minOfOrNull { it.time } ?: return true
            val rainStart = rain.minOfOrNull { it.time } ?: return true
            fun highest(hours: List<HourlyForecast>) = hours.mapNotNull { it.precipitationProbability }.maxOrNull() ?: 0
            return rainStart.isBefore(stormStart) || highest(rain) > highest(storm)
        }

        /** Snow in one hour and rain in another is told as both. null: no condition names anything that falls. */
        private fun kind(conditions: List<WeatherCondition>): PrecipitationKind? {
            val rain = conditions.any { it in rainConditions }
            return when {
                WeatherCondition.THUNDERSTORM in conditions -> PrecipitationKind.THUNDERSTORM
                WeatherCondition.HAIL in conditions -> PrecipitationKind.HAIL
                WeatherCondition.SLEET in conditions -> PrecipitationKind.SLEET
                WeatherCondition.SNOW in conditions -> if (rain) PrecipitationKind.SLEET else PrecipitationKind.SNOW
                rain -> PrecipitationKind.RAIN
                else -> null
            }
        }

        /** A wet condition whose chance is below "possible". */
        private fun slightChance(conditions: List<WeatherCondition>): String? = when {
            WeatherCondition.THUNDERSTORM in conditions -> "düşük bir gök gürültülü sağanak ihtimali var."
            conditions.any { it.isPrecipitation } -> "düşük bir yağış ihtimali var."
            else -> null
        }

        /** "4 ile 9 derece arasında", "eksi 2 ile 3 derece arasında", "5 derece civarında". */
        private fun range(low: Double, high: Double): String {
            val from = low.roundedInt()
            if (from == high.roundedInt()) return "${TurkishFormatting.temperature(low)} civarında"
            return "${if (from < 0) "eksi ${-from}" else "$from"} ile ${TurkishFormatting.temperature(high)} arasında"
        }

        /** Every hour until [until] is there, without a gap. */
        private fun isComplete(hours: List<HourlyForecast>, until: Instant): Boolean {
            val last = hours.lastOrNull() ?: return false
            if (last.time.plusSeconds(3600L).isBefore(until)) return false
            return hours.zipWithNext().all { (a, b) -> Duration.between(a.time, b.time) <= Duration.ofHours(1) }
        }

        /** Without its amount of rain when that was added up from the first hours only: it says nothing about the evening. */
        internal fun trusted(day: DailyForecast, snapshot: WeatherSnapshot, zone: ZoneId): DailyForecast =
            if (coversEnd(day.date, snapshot.hourly, zone)) day else day.copy(precipitationSumMm = null)

        /** It is this day at the ground and the sun has set there. */
        internal fun isEvening(day: DailyForecast, zone: ZoneId, now: Instant): Boolean =
            now.localDate(zone) == day.date.localDate(zone) && (day.sunset?.let { !now.isBefore(it) } ?: (now.hour(zone) >= 18))

        /** False when the hourly data stops inside the day that starts at [day]; a day without any hours is not cut short. */
        private fun coversEnd(day: Instant, hourly: List<HourlyForecast>, zone: ZoneId): Boolean {
            val end = day.localDate(zone).plusDays(1).atStartOfDay(zone).toInstant()
            val last = hourly.lastOrNull { !it.time.isBefore(day) && it.time.isBefore(end) } ?: return true
            return !last.time.plusSeconds(3600L).isBefore(end)
        }

        internal fun capitalized(text: String): String = text.take(1).uppercase(TurkishLocale) + text.drop(1)
    }
}
