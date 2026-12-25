package com.pofuduk.core.conversation

import com.pofuduk.core.datetime.ForecastDateResolver
import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.datetime.TurkishGrammar
import com.pofuduk.core.engine.CharacterPersonalityEngine
import com.pofuduk.core.engine.ClothingRecommendationEngine
import com.pofuduk.core.engine.LaterPrecipitationRelation
import com.pofuduk.core.engine.PrecipitationIntensity
import com.pofuduk.core.engine.PrecipitationKind
import com.pofuduk.core.engine.PrecipitationWords
import com.pofuduk.core.engine.UmbrellaAdvisor
import com.pofuduk.core.engine.WeatherSummaryEngine
import com.pofuduk.core.engine.WeatherThresholds
import com.pofuduk.core.model.Briefing
import com.pofuduk.core.model.BriefingAction
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.util.capitalizedFirstTurkish
import com.pofuduk.core.util.endOfDay
import com.pofuduk.core.util.hour
import com.pofuduk.core.util.isSameDay
import com.pofuduk.core.util.localDate
import com.pofuduk.core.util.roundedInt
import com.pofuduk.core.util.secondsSince
import com.pofuduk.core.util.startOfHour
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * Answers a resolved question from a snapshot. Every number comes from the snapshot; if the requested
 * day or hours are not covered, it says so instead of guessing.
 */
class WeatherAnswerEngine(val thresholds: WeatherThresholds = WeatherThresholds.DEFAULT) {
    private val summary = WeatherSummaryEngine(thresholds)
    private val dates = ForecastDateResolver()
    private val outlooks = WeatherOutlookEngine(thresholds)

    /**
     * Whether the answer to this question looks at the long-range report: the app fetches it only then.
     * "Kar ne zaman yağacak?" and "Ne zaman güneşli günler olacak?" always do; "Yağmur ne zaman yağacak?" only when
     * nothing is falling now or expected for the rest of today.
     */
    fun needsLongRange(query: ResolvedQuery, snapshot: WeatherSnapshot, now: Instant): Boolean {
        @Suppress("NAME_SHADOWING")
        val query = settled(query, snapshot, now)
        if (!query.looksAhead) return false
        return when (query.topic) {
            WeatherTopic.SNOW, WeatherTopic.SUNNY -> true
            WeatherTopic.RAIN_TIMING -> {
                val day = dates.days(query.date, now, snapshot.place.timeZone).firstOrNull() ?: return false
                rainLooksAhead(DayContext(day, snapshot, now, null, multiDay = false))
            }
            else -> false
        }
    }

    /**
     * The day and the hours that are meant at this time. In the afternoon "saat 8'de" is 20.00, and in the evening "sabah"
     * is tomorrow's. "Öğlen yağmur var mı?" → "Yağmur ne zaman yağacak?" at three: noon was only carried over from the
     * question before. It is over, so this one is answered as if no part had been named; so is one that asks when it rains
     * after a part without rain. The sunscreen question is about the day's sun, even after one about the evening.
     */
    private fun settled(query: ResolvedQuery, snapshot: WeatherSnapshot, now: Instant): ResolvedQuery {
        val isEvening = now.hour(snapshot.place.timeZone) >= EVENING_START
        val part = query.dayPart
        if (part == null) {
            if (query.later == null || query.date != DateReference.Today || !isEvening) return query
            return if (query.later == LaterTime.TONIGHT) query.copy(dayPart = DayPart.Night)
            else query.copy(date = DateReference.Tomorrow, datePhrased = true)
        }
        val fresh = query.copy(dayPart = null, dayPartInherited = false)
        if (query.dayPartInherited && query.topic == WeatherTopic.UV) return fresh
        val zone = snapshot.place.timeZone
        val day = dates.days(query.date, now, zone).singleOrNull() ?: return query
        val asked = DayContext(day, snapshot, now, part, multiDay = false)
        if (asked.isOver) {
            val mayBeEvening = query.later == LaterTime.EVENING || query.later == LaterTime.EVENING_OR_TOMORROW
            val mayBeTomorrow = query.later == LaterTime.TOMORROW || query.later == LaterTime.EVENING_OR_TOMORROW
            return when {
                mayBeEvening && part is DayPart.Hour && part.hour + 12 >= now.hour(zone) -> query.copy(dayPart = DayPart.Hour(part.hour + 12))
                mayBeTomorrow && query.date == DateReference.Today && isEvening -> query.copy(date = DateReference.Tomorrow)
                else -> if (query.dayPartInherited) fresh else query
            }
        }
        if (!query.dayPartInherited || query.topic != WeatherTopic.RAIN_TIMING || !asked.isToday) return query
        val whole = DayContext(day, snapshot, now, null, multiDay = false)
        return if (whole.precipitatingNow || summary.precipitationOutlook(asked.hours) == null) fresh else query
    }

    /** Nothing is falling and nothing more is expected today: the rain answer goes on with the next rain. */
    private fun rainLooksAhead(c: DayContext): Boolean =
        c.isToday && !c.precipitatingNow && summary.precipitationOutlook(c.hours) == null

    /**
     * [longRange]: the long-range days of the place, for the questions about the coming days; null when the place has
     * none (outside its coverage, or they could not be had).
     */
    fun answer(query: ResolvedQuery, snapshot: WeatherSnapshot, now: Instant, longRange: List<OutlookDay>? = null): Briefing {
        val briefing = compose(query, snapshot, now, longRange)
        // A place outside the provinces is said first: most answers never name the place they are about.
        val place = query.namedPlace
        if (place == null || query.topic.isSmallTalk) return briefing
        return briefing.copy(sentences = listOf("${place.name} için bakıyorum.") + briefing.sentences)
    }

    /** The name of a place was in the question but nothing was found under it. */
    fun placeNotFound(mention: String): Briefing = Briefing(
        listOf(
            "$mention için bir yer bulamadım.",
            "Bir şehir adı söylersen bakarım; yazılışını ve internet bağlantını da kontrol edebilirsin.",
        ),
        CharacterMood.THINKING, WeatherTheme.CLOUDY,
    )

    private fun compose(asked: ResolvedQuery, snapshot: WeatherSnapshot, now: Instant, longRange: List<OutlookDay>?): Briefing {
        smallTalk(asked)?.let { return it }
        val query = settled(asked, snapshot, now)
        val zone = snapshot.place.timeZone
        val requested = dates.days(query.date, now, zone)
        val covered = dates.covered(requested, snapshot)
        val theme = WeatherSummaryEngine().analyze(snapshot, now).theme
        val askedDate = if (query.date is DateReference.CalendarDay) requested.firstOrNull() else null

        // "Kar ne zaman yağacak?", "Ne zaman güneşli günler olacak?": no day named, so the coming days are looked at.
        val outlookKind = outlookKindOf(query.topic)
        if (query.looksAhead && outlookKind != null) {
            return outlookBriefing(outlooks.outlook(outlookKind, snapshot, longRange, now), query, snapshot, now, theme)
        }

        if (askedDate != null && askedDate.localDate(zone).isBefore(now.localDate(zone))) {
            return Briefing(
                listOf("${TurkishFormatting.dayMonth(askedDate, zone)} geride kaldı.", "Bugünü ve sonrasını sorabilirsin."),
                CharacterMood.THINKING, theme,
            )
        }

        if (covered.isEmpty()) {
            val maxDays = if (snapshot.daily.isNotEmpty()) snapshot.daily.size else 1
            val missing = askedDate?.let { "${TurkishFormatting.longDate(it, zone)} için henüz bir tahminim yok." }
                ?: "Bu tarih için henüz bir tahminim yok."
            val reply = mutableListOf(missing, "Şu an en fazla $maxDays günlük tahmin verebiliyorum.")
            // The long-range screen looks further, in likelihoods; it is about the place on the home screen.
            if (askedDate != null && query.province == null && query.namedPlace == null &&
                askedDate.secondsSince(now) < (LONG_RANGE_DAYS - 1) * 86_400
            ) {
                reply += "Uzak günlerin olasılıklarına \"Önümüzdeki Günlerde Hava Nasıl?\" ekranından bakabilirsin."
            }
            return Briefing(reply, CharacterMood.SAD, theme)
        }

        val sentences = mutableListOf<String>()
        var rainOutlook: WeatherOutlook? = null
        var stormFound = false
        var hailFound = false
        var over: String? = null
        for (day in covered) {
            // Sunrise and sunset belong to the day, whatever part of it was named.
            val part = if (query.topic == WeatherTopic.SUN) null else query.dayPart
            var ctx = DayContext(
                day, snapshot, now, part, multiDay = covered.size > 1, dated = askedDate != null, namesDay = query.date != DateReference.Today,
            )
            // "Öğlen yağmur var mı?" at four: said to be over. The rest of today is told instead, unless other days were
            // asked too.
            if (ctx.isOver) {
                val rest = DayContext(day, snapshot, now, null, multiDay = ctx.multiDay, dated = ctx.dated)
                over = overSentence(ctx, goesOn = query.topic in HOURLY_TOPICS && rest.hours.isNotEmpty())
                if (ctx.multiDay) continue
                ctx = rest
            }
            if (query.topic == WeatherTopic.HAIL || query.topic == WeatherTopic.THUNDER) {
                val result = storm(ctx, asksHail = query.topic == WeatherTopic.HAIL)
                sentences += result.sentences
                stormFound = stormFound || result.found
                hailFound = hailFound || result.hail
            } else {
                sentences += answer(query.topic, ctx)
            }
            // "Yağmur ne zaman yağacak?" and none is coming today: the next rain is told too.
            if (query.topic == WeatherTopic.RAIN_TIMING && query.looksAhead && covered.size == 1 && rainLooksAhead(ctx)) {
                val next = outlooks.outlook(OutlookKind.RAIN, snapshot, longRange, now, includeToday = false)
                sentences += next.sentences
                rainOutlook = next
            }
        }
        // Said once, however many days were asked. Hail the forecast shows ends with that it is very local. Without any,
        // a thunderstorm found stands in for it: the answer says so first and ends with what that does not tell.
        if (query.topic == WeatherTopic.HAIL) {
            if (stormFound) {
                if (!hailFound) sentences.add(0, WeatherOutlookEngine.HAIL_PREFACE)
                sentences += WeatherOutlookEngine.HAIL_CAVEAT
            } else if (hailFound) {
                sentences += WeatherOutlookEngine.HAIL_LOCAL_CAVEAT
            }
        }
        over?.let { sentences.add(0, it) }
        if (covered.size < requested.size) sentences += "Sonraki günler için tahmin henüz yayımlanmadı."
        rainOutlook?.let {
            return outlookBriefing(WeatherOutlook(sentences, it.offersLongRange), query, snapshot, now, theme)
        }
        if (snapshot.isStale(now)) sentences += "Bu bilgiler güncel olmayabilir."
        return Briefing(sentences, mood(theme), theme)
    }

    /** [goesOn]: the answer that follows is about the hours left of today. */
    private fun overSentence(c: DayContext, goesOn: Boolean): String {
        val part = when (val asked = c.dayPart) {
            DayPart.Morning -> "sabah saatleri"
            DayPart.Noon -> "öğle saatleri"
            DayPart.Afternoon -> "öğleden sonrası"
            DayPart.Evening -> "akşam saatleri"
            DayPart.Night -> "gece saatleri"
            is DayPart.Hour -> "saat " + clock(asked.hour)
            is DayPart.NightHour, null -> "" // never over
        }
        if (c.multiDay) return "Bugün $part geride kaldı."
        return "$part geride kaldı".capitalizedFirstTurkish() + if (goesOn) ", günün kalanına bakıyorum." else "."
    }

    /**
     * The outlook's sentences, the note about old data, and, when the long-range screen has the detail, the sentence
     * and the button that lead to it.
     */
    private fun outlookBriefing(
        outlook: WeatherOutlook, query: ResolvedQuery, snapshot: WeatherSnapshot, now: Instant, theme: WeatherTheme,
    ): Briefing {
        val sentences = outlook.sentences.toMutableList()
        if (snapshot.isStale(now)) sentences += "Bu bilgiler güncel olmayabilir."
        var action: BriefingAction? = null
        if (outlook.offersLongRange) {
            sentences += WeatherOutlookEngine.DETAIL_SENTENCE
            action = BriefingAction.OpenLongRange(query.namedPlace ?: query.province?.place)
        }
        return Briefing(sentences, mood(theme), theme, action = action)
    }

    /**
     * Questions that need no forecast: a greeting, thanks, or something that is not about the weather.
     * null for a weather question. Asked first, so no forecast is fetched for these.
     */
    fun smallTalk(query: ResolvedQuery): Briefing? = when (query.topic) {
        WeatherTopic.GREETING -> Briefing(
            listOf("Merhaba!", "Hava durumuyla ilgili merak ettiğini sorabilirsin."),
            CharacterMood.HAPPY, WeatherTheme.CLOUDY,
        )
        WeatherTopic.THANKS -> Briefing(listOf("Rica ederim!", "Başka bir şey merak edersen sor."), CharacterMood.HAPPY, WeatherTheme.CLOUDY)
        WeatherTopic.UNKNOWN -> didNotUnderstand()
        else -> null
    }

    fun didNotUnderstand(): Briefing = Briefing(
        listOf(
            "Bunu anlayamadım; ben hava durumuyla ilgili soruları cevaplayabiliyorum.",
            "Örneğin \"Yarın hava nasıl?\" ya da \"Akşam yağmur var mı?\" diye sorabilirsin.",
        ),
        CharacterMood.THINKING, WeatherTheme.CLOUDY,
    )

    // Context

    internal class DayContext(
        val day: Instant,
        val snapshot: WeatherSnapshot,
        val now: Instant,
        val dayPart: DayPart?,
        val multiDay: Boolean,
        /** The question named a date, so the answer does too ("16 Kasım Pazartesi"). */
        val dated: Boolean = false,
        /** Another day than today was named, whichever it turned out to be: "Cumartesi gecesi" on that Saturday. */
        val namesDay: Boolean = false,
    ) {
        val zone get() = snapshot.place.timeZone
        val isToday: Boolean get() = day.isSameDay(now, zone)
        /** The day alone ("Yarın", "Cumartesi"), without the part of it; its night goes on into the next day, so it is named. */
        val dayName: String
            get() {
                val part = if (dayPart == DayPart.Night || dayPart is DayPart.NightHour) DayPart.Night else null
                return DayContext(day, snapshot, now, part, multiDay, dated, namesDay).label
            }
        /** One clock hour was asked about: the label already says it. */
        val asksHour: Boolean get() = dayPart is DayPart.Hour || dayPart is DayPart.NightHour
        /** The day's summary. Never for an hour after midnight without hourly data: that hour is the next day's. */
        val daily: DailyForecast?
            get() = if (dayPart is DayPart.NightHour && hours.isEmpty()) null else snapshot.daily.firstOrNull { it.date.isSameDay(day, zone) }

        private val isAfterMidnight: Boolean get() = isToday && now.hour(zone) in DayPart.SMALL_HOURS

        /**
         * After midnight, "bu gece" is the night still going on; otherwise a night runs into the next day. So does the
         * one named by its day: "Cumartesi gecesi", asked half an hour into that Saturday, has not begun.
         */
        private val isNightGoingOn: Boolean get() = isAfterMidnight && !namesDay

        /** The asked hour after midnight belongs to the next day. */
        private fun isNextDays(hour: Int): Boolean = !isNightGoingOn || hour < now.hour(zone)

        /** Hourly entries for this day/day part; for today only from the current hour on. */
        val hours: List<HourlyForecast>
            get() {
                val hourStart = now.startOfHour(zone)
                val nextDay = day.endOfDay(zone)
                return snapshot.hourly.filter { h ->
                    if (isToday && h.time.isBefore(hourStart)) return@filter false
                    val hour = h.time.hour(zone)
                    val isSmall = hour in DayPart.SMALL_HOURS
                    val onDay = h.time.isSameDay(day, zone)
                    when (dayPart) {
                        DayPart.Night -> if (isNightGoingOn) onDay && isSmall else (onDay && hour in dayPart.hours) || (isSmall && h.time.isSameDay(nextDay, zone))
                        is DayPart.NightHour -> hour == dayPart.hour && if (isNextDays(hour)) h.time.isSameDay(nextDay, zone) else onDay
                        null -> onDay
                        else -> onDay && hour in dayPart.hours
                    }
                }
            }

        /** The asked part of today is over: no hour of it is left, and the day's values are not that part's. */
        val isOver: Boolean
            get() = isToday && dayPart != null && dayPart !is DayPart.NightHour && dayPart.hours.last < now.hour(zone)

        /** The asked hours start with the current hour and it is precipitating right now. */
        val precipitatingNow: Boolean
            get() {
                if (!isToday || !snapshot.current.condition.isPrecipitation) return false
                val first = hours.firstOrNull() ?: return false
                return first.time.startOfHour(zone) == now.startOfHour(zone)
            }

        /** "Yarın akşam", "Bugün saat 17.00 civarında", "Cumartesi" */
        val label: String
            get() {
                val offset = ChronoUnit.DAYS.between(now.localDate(zone), day.localDate(zone)).toInt()
                val weekday = TurkishFormatting.weekdayName(day, zone)
                val base = when (offset) {
                    0 -> "Bugün"
                    1 -> "Yarın"
                    else -> if (dated && offset > 1) TurkishFormatting.longDate(day, zone) else weekday
                }
                val comingNight = if (isAfterMidnight && namesDay) "$weekday gecesi" else null
                if (offset == 0) {
                    // Natural Turkish: "Bu sabah / Bu akşam / Bu gece" rather than "Bugün sabah".
                    when (dayPart) {
                        DayPart.Morning -> return "Bu sabah"
                        DayPart.Evening -> return "Bu akşam"
                        DayPart.Night -> return comingNight ?: "Bu gece"
                        else -> Unit
                    }
                }
                return when (dayPart) {
                    DayPart.Morning -> "$base sabah"
                    DayPart.Noon -> "$base öğle saatlerinde"
                    DayPart.Afternoon -> "$base öğleden sonra"
                    DayPart.Evening -> "$base akşam"
                    DayPart.Night -> "$base gece"
                    is DayPart.Hour -> "$base saat ${clock(dayPart.hour)} civarında"
                    is DayPart.NightHour -> when {
                        offset != 0 -> "$base gece"
                        isNightGoingOn && isNextDays(dayPart.hour) -> "Yarın"
                        else -> comingNight ?: "Bu gece"
                    } + " saat ${clock(dayPart.hour)} civarında"
                    null -> base
                }
            }

        val place: String get() = TurkishGrammar.locative(snapshot.place.name)
    }

    // Topics

    private fun answer(topic: WeatherTopic, c: DayContext): List<String> = when (topic) {
        // LONG_RANGE is answered from the long-range report by the app; here it only falls back to the day.
        // Small talk never gets here: `answer(query, ...)` replies to it first.
        WeatherTopic.OVERVIEW, WeatherTopic.TRAVEL, WeatherTopic.LONG_RANGE,
        WeatherTopic.GREETING, WeatherTopic.THANKS, WeatherTopic.UNKNOWN,
        -> overview(c)
        WeatherTopic.SUNNY -> sunny(c)
        WeatherTopic.SNOW -> snow(c)
        WeatherTopic.HAIL, WeatherTopic.THUNDER -> storm(c, asksHail = topic == WeatherTopic.HAIL).sentences
        WeatherTopic.FEELS_LIKE -> listOf(feelsLike(c) ?: noData(c))
        WeatherTopic.HUMIDITY -> listOf(humidity(c) ?: noData(c))
        WeatherTopic.SUN -> listOf(sun(c) ?: noData(c))
        WeatherTopic.FOG -> listOf(fog(c))
        WeatherTopic.TEMPERATURE -> listOf(temperature(c) ?: noData(c))
        WeatherTopic.RAIN, WeatherTopic.RAIN_TIMING -> rain(c, timing = topic == WeatherTopic.RAIN_TIMING)
        WeatherTopic.UMBRELLA -> umbrella(c)
        WeatherTopic.WIND -> listOf(wind(c) ?: noData(c))
        WeatherTopic.UV -> listOf(uv(c) ?: noData(c))
        WeatherTopic.CLOTHING -> clothing(c)
        WeatherTopic.GOING_OUT -> goingOut(c)
    }

    private fun noData(c: DayContext): String {
        val time = if (c.dayPart == DayPart.Noon) "${c.dayName} öğle saatleri" else c.label.removeSuffix(" civarında")
        return "$time için bu bilgiye ait tahmin verisi yok."
    }

    private fun overview(c: DayContext): List<String> {
        val out = goingOut(c)
        return out.ifEmpty { listOf(noData(c)) }
    }

    /** "Bugün hava güneşli mi?": the sky first. For a whole day ahead and for one hour the overview tells it. */
    private fun sunny(c: DayContext): List<String> {
        val hours = c.hours
        if (hours.isEmpty() || c.asksHour || (!c.isToday && c.dayPart == null)) return overview(c)
        // An early summer sunrise does not make the night a day.
        val byDay = if (c.dayPart == DayPart.Night) emptyList() else hours.filter { outlooks.isDaylight(it.time, c.snapshot) }
        val told = byDay.ifEmpty { hours }
        val isWet = told.count { it.condition.isPrecipitation } * 2 >= told.size
        val sky = if (isWet) WeatherCondition.CLOUDY else dominantSky(told)
        val words = if (told.count(summary::isLikelyWet) * 2 >= told.size) "çoğunlukla yağışlı" else TurkishFormatting.conditionName(sky, byDay.isNotEmpty())
        val out = mutableListOf("${c.label} hava $words görünüyor.")
        val first = byDay.firstOrNull()
        val isSunnyNow = c.isToday && c.snapshot.current.isDay && outlooks.isSunnySky(c.snapshot.current.condition)
        val mayClear = first != null && !outlooks.isSunnySky(first.condition) && !(isSunnyNow && !first.time.isAfter(c.now))
        if (!outlooks.isSunnySky(sky) && mayClear) {
            outlooks.clearing(byDay, c.now, c.snapshot)?.let {
                out += "Saat ${TurkishFormatting.clockTime(it.time, c.snapshot.place.timeZone)} civarında hava açılacak gibi görünüyor."
            }
        }
        return out + rain(c, timing = false, repeatLabel = false)
    }

    private fun temperature(c: DayContext): String? {
        val hours = c.hours
        if (c.asksHour) {
            hours.firstOrNull()?.let { h ->
                return "${c.label} ${c.place} sıcaklık ${TurkishFormatting.temperature(h.temperature)}, " +
                    "hava ${TurkishFormatting.conditionName(h.condition, outlooks.isDaylight(h.time, c.snapshot))} olacak."
            }
        }
        if (c.dayPart != null && hours.isNotEmpty()) {
            return range("${c.label} ${c.place} sıcaklık", hours.minOf { it.temperature }, hours.maxOf { it.temperature })
        }
        if (c.isToday && c.dayPart == null && !c.multiDay) {
            val now = "${c.place} şu an ${TurkishFormatting.temperature(c.snapshot.current.temperature)}"
            val d = c.daily ?: return "$now."
            return "$now; gün içinde en düşük ${TurkishFormatting.temperature(d.minTemperature)}, " +
                "en yüksek ${TurkishFormatting.temperature(d.maxTemperature)}."
        }
        c.daily?.let { d ->
            val sky = if (unconfirmedPrecipitation(c) == null) d.condition else dominantSky(hours)
            return "${c.label} ${c.place} hava ${TurkishFormatting.conditionName(sky)}; " +
                "sıcaklık ${TurkishFormatting.temperature(d.minTemperature).replace(" derece", "")} ile " +
                "${TurkishFormatting.temperature(d.maxTemperature)} arasında olacak."
        }
        if (hours.isNotEmpty()) {
            return range("${c.label} ${c.place} sıcaklık", hours.minOf { it.temperature }, hours.maxOf { it.temperature })
        }
        return null
    }

    /**
     * The day's summary says precipitation but neither the hours nor the probability back it up
     * (a short, weak shower). Said as such, never "çisentili" followed by "yağış beklenmiyor".
     */
    private fun unconfirmedPrecipitation(c: DayContext): WeatherCondition? {
        val d = c.daily ?: return null
        if (!d.condition.isPrecipitation || c.precipitatingNow) return null
        val hours = c.hours
        if (hours.isEmpty()) {
            val prob = d.precipitationProbability ?: return null
            if (prob >= thresholds.possiblePrecipitationProbability) return null
        } else if (summary.precipitationOutlook(hours) != null) {
            return null
        }
        return d.condition
    }

    /** The most frequent dry condition of the hours; cloudy when there is none (ties as on iOS: by name). */
    private fun dominantSky(hours: List<HourlyForecast>): WeatherCondition =
        hours.map { it.condition }.filter { !it.isPrecipitation }
            .groupingBy { it }.eachCount()
            .maxWithOrNull(compareBy<Map.Entry<WeatherCondition, Int>>({ it.value }, { it.key.name }))?.key
            ?: WeatherCondition.CLOUDY

    /** What the day's summary names falls, or fell, at an hour that was not asked about: no word on the asked ones. */
    private fun fallsAtAnotherTime(c: DayContext): Boolean {
        val hours = c.hours
        return hours.isNotEmpty() && hours.none { it.condition.isPrecipitation } &&
            c.snapshot.hourly.any { it.time.isSameDay(c.day, c.zone) && it.condition.isPrecipitation }
    }

    private fun noPrecipitation(c: DayContext, repeatLabel: Boolean): String {
        val text = when (if (fallsAtAnotherTime(c)) null else unconfirmedPrecipitation(c)) {
            null -> "yağış beklenmiyor."
            WeatherCondition.DRIZZLE -> "yer yer hafif çisenti olabilir ama belirgin bir yağış beklenmiyor."
            else -> "yağış ihtimali düşük; belirgin bir yağış beklenmiyor."
        }
        return if (repeatLabel) "${c.label} $text" else text.replaceFirstChar { it.uppercaseChar() }
    }

    private fun range(prefix: String, lo: Double, hi: Double): String {
        if (lo.roundedInt() == hi.roundedInt()) return "$prefix ${TurkishFormatting.temperature(hi)} civarında olacak."
        return "$prefix ${TurkishFormatting.temperature(lo).replace(" derece", "")} ile ${TurkishFormatting.temperature(hi)} arasında olacak."
    }

    /** `repeatLabel = false` is used after a sentence that already named the day (avoids "Yarın … Yarın …"). */
    private fun rain(c: DayContext, timing: Boolean, repeatLabel: Boolean = true): List<String> {
        val hours = c.hours
        val zone = c.zone
        if (hours.isNotEmpty()) {
            val p = summary.precipitationOutlook(hours) ?: return listOf(
                when {
                    !c.precipitatingNow -> noPrecipitation(c, repeatLabel)
                    // Only the asked hours are known to be dry: "bu sabah" says nothing about the afternoon.
                    c.asksHour -> "Şu an yağış var."
                    c.dayPart == null -> "Şu an yağış var ama sonraki saatlerde başka yağış beklenmiyor."
                    else -> "Şu an yağış var ama ${c.label.take(1).lowercase(Locale.ROOT) + c.label.drop(1)} başka yağış beklenmiyor."
                },
            )
            val noun = when (p.kind) {
                PrecipitationKind.SNOW -> "kar"
                PrecipitationKind.THUNDERSTORM -> "gök gürültülü sağanak"
                PrecipitationKind.HAIL -> "dolu"
                else -> "yağmur"
            }
            val start = TurkishFormatting.clockTime(p.start, zone)
            // Precipitating now while the forecast's period starts later: don't announce a "start".
            val current = c.snapshot.current
            val relation = if (c.precipitatingNow) {
                summary.laterPrecipitationRelation(current, p, c.snapshot.hourly, hours.first().time)
            } else {
                null
            }
            val nowNoun = CharacterPersonalityEngine.precipitationNoun(current.condition)
            if (relation != null && nowNoun != null) {
                val change = PrecipitationWords.change(current.condition, p, underWay = false)
                if (!p.isLikely) {
                    val prob = p.maxProbability?.let { " yüzde $it civarında" } ?: ""
                    val also = if (change == PrecipitationWords.Change.SAME) " da" else ""
                    return listOf("Şu an $nowNoun var. Saat $start sonrasında$also ${PrecipitationWords.noun(p.kind)} ihtimali$prob.")
                }
                return listOf(
                    when {
                        relation == LaterPrecipitationRelation.RESUMES && change == PrecipitationWords.Change.SAME ->
                            "Şu an $nowNoun var; ara verip saat $start civarında yeniden başlaması bekleniyor."
                        relation == LaterPrecipitationRelation.RESUMES ->
                            "Şu an $nowNoun var, ara verebilir; saat $start civarında ${PrecipitationWords.noun(p.kind)} bekleniyor."
                        change == PrecipitationWords.Change.OTHER ->
                            "Şu an $nowNoun var; saat $start civarında ${PrecipitationWords.turningInto(p.kind)} bekleniyor."
                        relation == LaterPrecipitationRelation.INTENSIFIES ->
                            "Şu an $nowNoun var; saat $start civarında kuvvetlenmesi bekleniyor."
                        change == PrecipitationWords.Change.MILDER ->
                            "Şu an $nowNoun var; yağışın sonraki saatlerde de sürmesi bekleniyor."
                        else -> "Şu an $nowNoun var ve sonraki saatlerde de sürmesi bekleniyor."
                    },
                )
            }
            // The wet period includes the current hour and it is falling: say so, no "start" time.
            val fallingNow = if (c.precipitatingNow && !p.start.isAfter(hours.first().time)) nowNoun else null
            val change = PrecipitationWords.change(current.condition, p, underWay = true)
            if (!p.isLikely) {
                if (fallingNow != null && change == PrecipitationWords.Change.OTHER) {
                    return listOf(PrecipitationWords.alsoPossible("Şu an $fallingNow var", p))
                }
                if (fallingNow != null) {
                    val prob = p.maxProbability?.let { ", yağış ihtimali yüzde $it civarında" } ?: ""
                    return listOf("Şu an $fallingNow var; sürüp sürmeyeceği kesin değil$prob.")
                }
                val prob = p.maxProbability?.let { "yüzde $it civarında" } ?: "düşük"
                return listOf("${c.label} yağış ihtimali $prob; kesin değil. En olası zaman saat $start civarı.")
            }
            // The rain does not stop where the asked hours do.
            val end = summary.endOfLikelyRain(p, c.snapshot.hourly)
            val s = if (fallingNow != null) {
                val hoursLeft = max(1, (end.secondsSince(c.now) / 3600).roundedInt())
                PrecipitationWords.goingOn(
                    "Şu an $fallingNow var", change, p.kind,
                    lasting = if (hoursLeft >= 2) "yaklaşık $hoursLeft saat daha sürebilir" else null,
                ).joinToString(" ")
            } else {
                val isHour = c.asksHour
                val showStart = (timing || c.dayPart == null) && !isHour
                val base = when {
                    repeatLabel && showStart -> "${c.label} saat $start civarında $noun bekleniyor."
                    repeatLabel -> "${c.label} $noun bekleniyor."
                    showStart -> "Saat $start civarında $noun bekleniyor."
                    else -> "O saatlerde $noun bekleniyor."
                }
                val duration = (end.secondsSince(p.start) / 3600).roundedInt()
                if (duration >= 2 && !isHour) base.dropLast(1) + ", yaklaşık $duration saat sürebilir." else base
            }
            val out = mutableListOf(s)
            when {
                p.intensity == PrecipitationIntensity.HEAVY -> out += "Yer yer kuvvetli olabilir."
                fallingNow != null && PrecipitationWords.contradicts(p.intensity, current.condition) -> Unit
                p.intensity == PrecipitationIntensity.MODERATE -> out += "Orta şiddette bir yağış görünüyor."
                p.intensity == PrecipitationIntensity.LIGHT -> out += "Hafif bir yağış görünüyor."
            }
            if (c.isToday && c.dayPart == null && !c.multiDay && p.kind != PrecipitationKind.SNOW) {
                WeatherSummaryEngine.totalSentence(summary.wetTotalMm(hours))?.let { out += it }
            }
            return out
        }
        val d = c.daily
        val prob = d?.precipitationProbability
        if (prob != null) {
            if (prob < thresholds.possiblePrecipitationProbability) return listOf(noPrecipitation(c, repeatLabel))
            return listOf("${c.label} yağış ihtimali yüzde $prob. Saatlik ayrıntı henüz yok.")
        }
        return listOf(noData(c))
    }

    /** A snow question about a named day: the snow when it is coming, otherwise that none is and what falls instead. */
    private fun snow(c: DayContext): List<String> {
        val hours = c.hours
        val current = c.snapshot.current
        if (hours.isNotEmpty()) {
            val wet = summary.precipitationOutlook(hours)
            // Falling now although the wet period of the hours is something else (the forecast missed it).
            if (c.precipitatingNow && current.condition == WeatherCondition.SNOW && wet?.kind != PrecipitationKind.SNOW) {
                return listOf("Şu an kar yağıyor.")
            }
            // Looked for hour by hour: the first wet period may start as rain and turn to snow, or be followed by it.
            val first = outlooks.firstSnowHour(hours)
            if (first != null) {
                if (wet != null && wet.kind == PrecipitationKind.SNOW && wet.start == first.time) return rain(c, timing = true)
                val out = mutableListOf<String>()
                val noun = CharacterPersonalityEngine.precipitationNoun(current.condition)
                if (c.precipitatingNow && current.condition != WeatherCondition.SNOW && noun != null) out += "Şu an $noun var."
                out += outlooks.snowSentence(first, c.label, c.snapshot, timed = !c.asksHour)
                return out
            }
            // The day's own forecast says snow, the hours do not: do not say "none" over a doubtful forecast. Not for
            // today, whose figures also cover the hours that have passed.
            val day = c.daily
            if (!c.isToday && c.dayPart == null && day != null && day.condition == WeatherCondition.SNOW &&
                (day.precipitationProbability ?: 100) >= thresholds.possiblePrecipitationProbability
            ) {
                val chance = day.precipitationProbability?.let { " Yağış ihtimali yüzde $it." } ?: ""
                return listOf("${c.label} kar ihtimali var.$chance")
            }
            val out = mutableListOf("${c.label} kar beklenmiyor.")
            val noun = CharacterPersonalityEngine.precipitationNoun(current.condition)
            if (c.precipitatingNow && noun != null) {
                out += "Şu an $noun var, kar değil."
            } else if (wet != null) {
                out += rain(c, timing = false, repeatLabel = false)
            }
            return out
        }
        val day = c.daily ?: return listOf(noData(c))
        val probability = day.precipitationProbability?.let { " Yağış ihtimali yüzde $it." } ?: ""
        return when (day.condition) {
            WeatherCondition.SNOW -> listOf("${c.label} kar bekleniyor.$probability")
            WeatherCondition.SLEET -> listOf("${c.label} karla karışık yağmur bekleniyor.$probability")
            else -> {
                val noun = CharacterPersonalityEngine.precipitationNoun(day.condition)
                if (noun != null) listOf("${c.label} kar beklenmiyor; $noun ihtimali var.$probability")
                else listOf("${c.label} kar beklenmiyor.")
            }
        }
    }

    /** The topics that look at the coming days when no day is named. */
    private fun outlookKindOf(topic: WeatherTopic): OutlookKind? = when (topic) {
        WeatherTopic.SNOW -> OutlookKind.SNOW
        WeatherTopic.SUNNY -> OutlookKind.SUNNY
        WeatherTopic.HAIL -> OutlookKind.HAIL
        WeatherTopic.THUNDER -> OutlookKind.THUNDER
        else -> null
    }

    /** What [storm] found for one day: [found]: a thunderstorm is expected that day; [hail]: the forecast shows hail. */
    private data class StormResult(val sentences: List<String>, val found: Boolean, val hail: Boolean)

    /**
     * A hail or thunder question about a named day. Hail: the hail of the forecast when there is some, else the
     * thunderstorms it comes with (the answer says so: `compose` adds that once for all the days asked), else that none
     * is seen. Thunder: the thunderstorms only.
     */
    private fun storm(c: DayContext, asksHail: Boolean): StormResult {
        val none = if (asksHail) "${c.label} dolu ve gök gürültülü sağanak görünmüyor." else "${c.label} gök gürültülü sağanak görünmüyor."
        val notThis = if (asksHail) "dolu değil" else "gök gürültülü sağanak değil"
        val hours = c.hours
        val current = c.snapshot.current
        val possible = thresholds.possiblePrecipitationProbability
        val timed = !c.asksHour
        if (hours.isNotEmpty()) {
            if (asksHail) {
                if (c.precipitatingNow && current.condition == WeatherCondition.HAIL) {
                    return StormResult(listOf("Şu an dolu yağıyor."), found = false, hail = true)
                }
                val firstHail = outlooks.firstHailHour(hours)
                if (firstHail != null) {
                    return StormResult(listOf(outlooks.hailSentence(firstHail, c.label, c.snapshot, timed)), found = false, hail = true)
                }
                // The day's own forecast says hail, the hours do not: do not say "none" over a doubtful forecast. Not for
                // today, whose figures also cover the hours that have passed.
                val hailDay = c.daily
                if (!c.isToday && c.dayPart == null && hailDay != null && hailDay.condition == WeatherCondition.HAIL &&
                    (hailDay.precipitationProbability ?: 100) >= possible
                ) {
                    val chance = hailDay.precipitationProbability?.let { " Yağış ihtimali yüzde $it." } ?: ""
                    return StormResult(listOf("${c.label} dolu ihtimali var.$chance"), found = false, hail = true)
                }
            }
            if (c.precipitatingNow && current.condition == WeatherCondition.THUNDERSTORM) {
                return StormResult(listOf("Şu an gök gürültülü sağanak var."), found = true, hail = false)
            }
            val first = outlooks.firstStormHour(hours)
            if (first != null) {
                return StormResult(listOf(outlooks.stormSentence(first, c.label, c.snapshot, timed)), found = true, hail = false)
            }
            val day = c.daily
            if (!c.isToday && c.dayPart == null && day != null && day.condition == WeatherCondition.THUNDERSTORM &&
                (day.precipitationProbability ?: 100) >= possible
            ) {
                val chance = day.precipitationProbability?.let { " Yağış ihtimali yüzde $it." } ?: ""
                return StormResult(listOf("${c.label} gök gürültülü sağanak ihtimali var.$chance"), found = true, hail = false)
            }
            val out = mutableListOf(none)
            val noun = CharacterPersonalityEngine.precipitationNoun(current.condition)
            if (c.precipitatingNow && noun != null) {
                out += "Şu an $noun var, $notThis."
            } else if (summary.precipitationOutlook(hours) != null) {
                out += rain(c, timing = false, repeatLabel = false)
            }
            return StormResult(out, found = false, hail = false)
        }
        val day = c.daily ?: return StormResult(listOf(noData(c)), found = false, hail = false)
        val probability = day.precipitationProbability?.let { " Yağış ihtimali yüzde $it." } ?: ""
        val confirmed = (day.precipitationProbability ?: 100) >= possible
        if (asksHail && day.condition == WeatherCondition.HAIL && confirmed) {
            return StormResult(listOf("${c.label} dolu ihtimali var.$probability"), found = false, hail = true)
        }
        if (day.condition == WeatherCondition.THUNDERSTORM && confirmed) {
            return StormResult(listOf("${c.label} gök gürültülü sağanak ihtimali var.$probability"), found = true, hail = false)
        }
        // A doubtful thunderstorm (or hail) day is "none"; it must not be named again as a chance.
        val doubtful = day.condition == WeatherCondition.THUNDERSTORM || (asksHail && day.condition == WeatherCondition.HAIL)
        val noun = if (doubtful) null else CharacterPersonalityEngine.precipitationNoun(day.condition)
        val out = if (noun != null) listOf(none, "${c.label} $noun ihtimali var.$probability") else listOf(none)
        return StormResult(out, found = false, hail = false)
    }

    private fun umbrella(c: DayContext): List<String> {
        val rainInfo = rain(c, timing = true)
        // Same source as `rain`: hourly data decides when present. Today's daily probability also covers hours
        // already past, so using it here would contradict "yağış beklenmiyor".
        if (c.hours.isEmpty()) {
            val prob = c.daily?.precipitationProbability ?: return listOf(noData(c))
            return listOf(
                if (prob >= thresholds.possiblePrecipitationProbability) "Yanına bir şemsiye almanda fayda var."
                else "Şemsiyeye gerek yok gibi görünüyor.",
            ) + rainInfo
        }
        // A part of the day says nothing about what comes after it.
        val periodEnd = if (c.dayPart == null) c.day.endOfDay(c.zone) else Instant.MAX
        val advice = UmbrellaAdvisor(thresholds).advice(
            c.hours, if (c.precipitatingNow) c.snapshot.current.condition else null, periodEnd,
        )
        if (!advice.isNeeded) return listOf("Şemsiyeye gerek yok gibi görünüyor.") + rainInfo
        val words = advice.sentences(c.zone, day = if (c.isToday) null else c.dayName, period = if (c.dayPart == null) null else c.label)
        // While it is falling, the first sentence already is the answer.
        if (advice.fallingNow) return words
        return listOf(if (advice.isLikely) "Evet, şemsiye almanı öneririm." else "Belki lazım olur.") + words
    }

    /**
     * The highest value of the asked hours. The day's own maximum belongs to them only when a whole day ahead is asked
     * about; otherwise it stands in when no hour has a value.
     */
    private fun peak(c: DayContext, daily: Double?, hourly: (HourlyForecast) -> Double?): Double? {
        val ofHours = c.hours.mapNotNull(hourly).maxOrNull()
        val wholeDay = !c.isToday && c.dayPart == null
        return if (ofHours != null && !wholeDay) ofHours else listOfNotNull(ofHours, daily).maxOrNull()
    }

    /** The label of a [peak]: today's maximum may be over already, then the value is only that of the hours left. */
    private fun peakLabel(c: DayContext, value: Double, daily: Double?): String {
        val isLess = daily != null && value.roundedInt() < daily.roundedInt()
        return if (c.isToday && c.dayPart == null && isLess) "Bugünün kalanında" else c.label
    }

    private fun maxWind(c: DayContext): Double? = peak(c, c.daily?.maxWindKmh) { it.windSpeedKmh }

    private fun maxGust(c: DayContext): Double? = c.hours.mapNotNull { it.windGustKmh }.maxOrNull()

    private fun isWindy(c: DayContext): Boolean =
        (maxWind(c) ?: 0.0) >= thresholds.strongWindKmh || (maxGust(c) ?: 0.0) >= thresholds.strongGustKmh

    private fun wind(c: DayContext): String? {
        val speed = maxWind(c) ?: return null
        val gust = maxGust(c)
        var s = "${peakLabel(c, speed, c.daily?.maxWindKmh)} rüzgâr saatte ${speed.roundedInt()} kilometreye kadar çıkabilir"
        if (gust != null && gust > speed + 5) s += ", ani esintiler ${gust.roundedInt()} kilometreyi bulabilir"
        return s + if (isWindy(c)) ". Açık alanlarda dikkatli ol." else "."
    }

    private fun uv(c: DayContext): String? {
        val uv = peak(c, c.daily?.uvIndexMax) { it.uvIndex } ?: return null
        val label = peakLabel(c, uv, c.daily?.uvIndexMax)
        val level = uv.roundedInt()
        return when {
            uv >= thresholds.highUVIndex -> "$label UV indeksi $level seviyesine çıkıyor; güneş kremi kullanmanı öneririm."
            uv >= 3 -> "$label UV indeksi $level, orta seviyede. Uzun süre güneşte kalacaksan güneş kremi iyi olur."
            else -> "$label UV indeksi $level, düşük seviyede."
        }
    }

    /** "Hava kaç gibi hissettirecek?": now, or the range of the felt temperature over the asked hours. */
    private fun feelsLike(c: DayContext): String? {
        if (c.isToday && c.dayPart == null && !c.multiDay) {
            val current = c.snapshot.current
            val actual = TurkishFormatting.temperature(current.temperature)
            if (abs(current.feelsLike - current.temperature) < 1) {
                return "${c.place} şu an hava $actual; hissedilen sıcaklık da buna yakın."
            }
            return "${c.place} şu an hava $actual ama ${TurkishFormatting.temperature(current.feelsLike)} gibi hissediliyor."
        }
        val felt = c.hours.mapNotNull { it.feelsLike }
        val lo = felt.minOrNull() ?: return null
        val hi = felt.maxOrNull() ?: return null
        return range("${c.label} ${c.place} hissedilen sıcaklık", lo, hi)
    }

    /** Humidity is only known for now; a day or hour later is said not to be known. */
    private fun humidity(c: DayContext): String? {
        val value = c.snapshot.current.humidity
        if (!c.isToday || c.dayPart != null || c.multiDay || value <= 0) return null
        val text = "${c.place} şu an nem yüzde $value."
        return when {
            value >= 80 -> "$text Hava bunaltıcı hissettirebilir."
            value <= 30 -> "$text Hava oldukça kuru."
            else -> text
        }
    }

    /** Sunrise and sunset of the day, from the daily forecast. */
    private fun sun(c: DayContext): String? {
        val day = c.daily ?: return null
        val rise = day.sunrise?.let { "gün doğumu saat ${TurkishFormatting.clockTime(it, c.zone)}" }
        val set = day.sunset?.let { "gün batımı saat ${TurkishFormatting.clockTime(it, c.zone)}" }
        val parts = listOfNotNull(rise, set)
        if (parts.isEmpty()) return null
        return "${c.label} ${c.place} ${parts.joinToString(", ")}."
    }

    private fun fog(c: DayContext): String {
        val hours = c.hours
        val foggy = hours.filter { it.condition == WeatherCondition.FOG }
        if (foggy.isNotEmpty() && c.asksHour) return "${c.label} sis bekleniyor."
        if (foggy.isNotEmpty()) {
            val start = TurkishFormatting.clockTime(foggy.first().time, c.zone)
            val end = TurkishFormatting.clockTime(foggy.last().time, c.zone)
            return if (foggy.size == 1) {
                "${c.label} saat $start civarında sis bekleniyor."
            } else {
                "${c.label} saat $start ile $end arasında sis bekleniyor."
            }
        }
        if (hours.isNotEmpty()) return "${c.label} sis beklenmiyor."
        return if (c.daily?.condition == WeatherCondition.FOG) "${c.label} sisli bir hava bekleniyor." else noData(c)
    }

    private fun clothing(c: DayContext): List<String> {
        val rec = ClothingRecommendationEngine(thresholds = thresholds).recommend(c.snapshot, c.day, c.now)
            ?: return listOf(noData(c))
        return rec.sentences
    }

    private fun goingOut(c: DayContext): List<String> {
        val out = mutableListOf<String>()
        temperature(c)?.let { out += it }
        out += rain(c, timing = false, repeatLabel = out.isEmpty())
        if (isWindy(c)) wind(c)?.let { out += it }
        return out
    }

    private fun mood(theme: WeatherTheme): CharacterMood = when (theme) {
        WeatherTheme.STORMY -> CharacterMood.WARNING
        WeatherTheme.SUNNY -> CharacterMood.HAPPY
        else -> CharacterMood.IDLE
    }

    private companion object {
        fun clock(hour: Int): String = String.format(Locale.ROOT, "%02d.00", hour)

        /** From this hour on "sabah" is tomorrow's. */
        const val EVENING_START = 18

        /** Days the long-range report covers, today included (16 days of GEFS). */
        const val LONG_RANGE_DAYS = 16

        /** Answered from the hours of the day; the others also use the whole day's values, or what is measured now. */
        val HOURLY_TOPICS = setOf(
            WeatherTopic.RAIN, WeatherTopic.RAIN_TIMING, WeatherTopic.UMBRELLA, WeatherTopic.SNOW,
            WeatherTopic.HAIL, WeatherTopic.THUNDER, WeatherTopic.FOG, WeatherTopic.SUNNY,
        )
    }
}
