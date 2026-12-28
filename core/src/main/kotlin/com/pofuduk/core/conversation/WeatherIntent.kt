package com.pofuduk.core.conversation

import com.pofuduk.core.data.TurkishProvinces
import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.model.Place
import com.pofuduk.core.util.foundationWeekday
import com.pofuduk.core.util.hour
import com.pofuduk.core.util.localDate
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

sealed interface DateReference {
    data object Today : DateReference
    data object Tomorrow : DateReference
    data class InDays(val days: Int) : DateReference
    data object Weekend : DateReference
    /** Foundation weekday (1 = Sunday … 7 = Saturday); the next occurrence, today included. */
    data class Weekday(val weekday: Int) : DateReference
    /** "Haftaya cuma", "bir sonraki cuma": the one of next week. */
    data class WeekdayNextWeek(val weekday: Int) : DateReference
    /** "26 Aralık", or "ayın 26'sı" (no month): the next such day, today included. */
    data class CalendarDay(val month: Int?, val day: Int) : DateReference
    /** "Pazara kadar", "perşembeden sonra", "cumadan pazara kadar"; null: from today, as far as the forecast goes. */
    data class Days(val from: DayBound?, val to: DayBound?) : DateReference
    /** "Cuma mı cumartesi mi?", "bugün ve yarın": two days, told one after the other. */
    data class Both(val first: DateReference, val second: DateReference) : DateReference
}

/** Where the days asked about begin or end: "cumaya kadar" has the Friday in it, "cumadan önce" has not. */
data class DayBound(val day: DateReference, val isIncluded: Boolean = true)

sealed interface DayPart {
    /** The local hours covered, counted from the day's midnight: those of the next day go on from 24. */
    val span: IntRange

    data object Morning : DayPart { override val span = 6 until 12 }
    data object Noon : DayPart { override val span = 11 until 15 }
    data object Afternoon : DayPart { override val span = 12 until 18 }
    data object Evening : DayPart { override val span = 18 until 23 }
    /** Goes on after midnight, until [SMALL_HOURS] of the next day are over. */
    data object Night : DayPart { override val span = 21 until 30 }
    data class Hour(val hour: Int) : DayPart { override val span get() = hour..hour }
    /** "Gece saat 2'de": one of the [SMALL_HOURS] of the night that begins on the day. */
    data class NightHour(val hour: Int) : DayPart { override val span get() = hour + 24..hour + 24 }
    /**
     * "13 ile 16 arası", counted as in [span], without the hour [to]. From 0 it is an "until" ("akşama kadar"), up to 24 or
     * 30 an "after" ("saat 14'ten sonra").
     */
    data class Span(val from: Int, val to: Int) : DayPart { override val span get() = from until to }

    companion object {
        /** After midnight, before morning. */
        val SMALL_HOURS = 0..5

        /** Past midnight "yarın" may be either day: an answer calls the next day by its name then ("Pazar"). */
        fun namesTomorrow(now: Instant, zone: ZoneId): Boolean = now.hour(zone) in SMALL_HOURS

        /** "Bugün", "Yarın", "Cumartesi", "Haftaya Pazar": what an answer calls the day so many days from now. */
        internal fun nameOfDay(offset: Int, now: Instant, zone: ZoneId): String {
            if (offset == 0) return "Bugün"
            if (offset == 1 && !namesTomorrow(now, zone)) return "Yarın"
            val today = now.foundationWeekday(zone)
            val name = TurkishFormatting.weekdayNames[(today - 1 + offset).mod(7)]
            if (offset < 7) return name
            // The week begins on Monday: on a Sunday "haftaya pazartesi" is the next day, not the Monday after.
            val endOfNextWeek = 13 - (today + 5) % 7
            if (offset <= endOfNextWeek) return "Haftaya $name"
            return TurkishFormatting.longDate(now.atZone(zone).plusDays(offset.toLong()).toInstant(), zone)
        }

        /** A [Span], by the name of the part when it is the night. */
        internal fun hours(from: Int, to: Int): DayPart = if (from until to == Night.span) Night else Span(from, to)
    }
}

/**
 * An hour said without its half of the day, after a question about the evening or the night: "Peki 9'da?" is 21.00, and
 * after "bu gece" "peki 2'de?" is two at night. Null when it does not fall into it.
 */
internal fun DayPart.inTheEveningOf(before: DayPart): DayPart? {
    val earlier = before.span
    val own = span
    val night = DayPart.Night.span
    if (earlier.first < LaterTime.EVENING_HOUR) return null
    val evening = if (earlier.end <= 24) LaterTime.EVENING_HOUR until 25 else minOf(earlier.first, night.first) until night.end
    val isOneHour = own.first == own.last
    // "9'a kadar"
    if (own.first == 0 && !isOneHour) return if (own.end + 11 in evening) DayPart.Span(0, own.end + 12) else null
    val from = own.first + 12
    if (from !in evening) return null
    if (isOneHour) return if (from < 24) DayPart.Hour(from) else DayPart.NightHour(from - 24)
    // "9'dan sonra" goes on to midnight, or through the night.
    if (own.end == 24) return DayPart.Span(from, if (from < night.first) 24 else night.end)
    return DayPart.hours(from, own.end + 12)
}

/** The hour these hours end at. */
internal val IntRange.end: Int get() = last + 1

enum class WeatherTopic {
    OVERVIEW, RAIN, RAIN_TIMING, UMBRELLA, TEMPERATURE, WIND, UV, CLOTHING, GOING_OUT, TRAVEL,
    /** "Kar var mı?", "Kar ne zaman yağacak?". */
    SNOW,
    /** "Ne zaman güneşli günler olacak?", "Hava ne zaman açılacak?". */
    SUNNY,
    /**
     * "Dolu ne zaman yağacak?", "Dolu var mı?": looks for hail in the forecast first (`WeatherCondition.HAIL`, Apple
     * Weather only); where it shows none, it is answered from the thunderstorms hail comes with and says so. Never
     * answered with the rain talk. Without a day named it looks at the coming days.
     */
    HAIL,
    /** "Gök gürültüsü olacak mı?", "Yıldırım düşer mi?": the thunderstorms of the forecast, with the same look ahead. */
    THUNDER,
    /** "Detaylı hava analizini anlat.": the long-range report, told in sections. */
    LONG_RANGE,
    /** Answered from data the forecast already has: "kaç gibi hissettirecek?", "Nem kaç?", "Gün batımı kaçta?", "Sis var mı?". */
    FEELS_LIKE, HUMIDITY, SUN, FOG,
    /** Not about the weather: answered without a forecast and never kept as conversation context. */
    GREETING, THANKS,
    /** Nothing in the question could be matched: said so, never answered with a guessed overview. */
    UNKNOWN;

    val isSmallTalk: Boolean get() = this == GREETING || this == THANKS || this == UNKNOWN

    /**
     * Questions about when something will happen: with no day named they look at the coming days, and "ne zaman" does
     * not keep the day of the conversation ("Yarın hava nasıl?" → "Kar ne zaman yağacak?").
     */
    val looksAheadWhenUndated: Boolean get() = this == SNOW || this == SUNNY || this == HAIL || this == THUNDER
}

/** What a time without a day stands for once it is over today; the engine knows the clock, the parser does not. */
sealed interface LaterTime {
    /** "Bugün saat 8'de": the evening's eight. [minute]: "8 buçukta" is still to come at twenty past. */
    data class Evening(val minute: Int = 0) : LaterTime

    /** "Saat 8'de": the next time the clock shows it (12 hours on); "akşama kadar": until the next evening (24). */
    data class Next(val every: Int, val minute: Int = 0) : LaterTime

    /** "Sabah": tomorrow's when it is asked at this hour or later. */
    data class Tomorrow(val from: Int) : LaterTime

    /** "3 saat sonra": whatever the hour then is. */
    data class FromNow(val minutes: Int) : LaterTime

    companion object {
        /** From 18.00 on nobody asks about this morning. */
        const val EVENING_HOUR = 18
    }
}

/** A time asked about since the day was last named. */
data class EarlierTime(val part: DayPart, val later: LaterTime?) {
    /** "3 saat sonra"; null for "3 saat içinde" and for times that are not counted from now. */
    internal val minutesToTheHour: Int?
        get() = if (part.span.end - part.span.first == 1) (later as? LaterTime.FromNow)?.minutes else null
}

/** Parsed from one utterance. Null fields mean "not mentioned" (may be inherited from context). */
data class WeatherIntent(
    val topic: WeatherTopic,
    val date: DateReference? = null,
    val dayPart: DayPart? = null,
    /** Province mentioned in the query (resolved against the offline province list). */
    val province: TurkishProvinces.Province? = null,
    val isFollowUp: Boolean = false,
    /** False for a bare "Peki akşam?" / "Peki Ankara?": no topic word, so a follow-up keeps the previous topic. */
    val hasTopic: Boolean = true,
    /** A place outside the provinces, from the offline city list. */
    val namedPlace: Place? = null,
    /** A name that looks like a place but is in no offline list ("Kadıköy'de hava nasıl?"): the app looks it up. */
    val placeMention: String? = null,
    /** The mention is written without an apostrophe: it may be no place at all. */
    val placeMentionIsGuess: Boolean = false,
    /** The question says "ne zaman". */
    val asksWhen: Boolean = false,
    /** What is meant instead when the time asked about is over. */
    val later: LaterTime? = null,
    /** "3 saat boyunca dışarıdayız": how long it takes; the hours from now on only when no other time is talked about. */
    val isLength: Boolean = false,
)

/** Intent after merging with conversation context; ready to be answered. */
data class ResolvedQuery(
    val topic: WeatherTopic,
    val date: DateReference,
    val dayPart: DayPart? = null,
    /** null = the user's current place (unless [namedPlace] is set). */
    val province: TurkishProvinces.Province? = null,
    /** A place outside the provinces: from the city list, or found by the app for [placeMention]. */
    val namedPlace: Place? = null,
    /**
     * A name still to be looked up: the app answers with [namedPlace] once it is found. When it is not: a sure name is
     * said not to be found; a guess is dropped and the conversation's place stays.
     */
    val placeMention: String? = null,
    val placeMentionIsGuess: Boolean = false,
    /** A day was named, in this question or the one it follows up. */
    val datePhrased: Boolean = false,
    /** [dayPart] comes from the question before, not from this one. */
    val dayPartInherited: Boolean = false,
    /** As in [WeatherIntent], for the time in effect. */
    val later: LaterTime? = null,
    /** "Sabah yağmur var mı?" → "Peki öğlen?" in the evening: both are tomorrow's. */
    val earlier: List<EarlierTime> = emptyList(),
) {
    /** No day and no part of the day was asked about: the coming days may be searched. */
    val looksAhead: Boolean get() = !datePhrased && dayPart == null

    /** Cannot be answered without the user's current place: none is named. A trip only compares with it. */
    val needsCurrentPlace: Boolean
        get() = province == null && namedPlace == null && topic != WeatherTopic.TRAVEL && !topic.isSmallTalk

    /** Another day than today, or a time of it that is not just "the next hours". */
    internal val namesOtherTime: Boolean
        get() = date != DateReference.Today ||
            (dayPart != null && (later !is LaterTime.FromNow || EarlierTime(dayPart, later).minutesToTheHour != null))

    /** The day of a trip: "48 saat sonra Ankara'ya gidiyorum" is the day after tomorrow's, and so is "Peki akşam?" after it. */
    fun tripDate(now: Instant, zone: ZoneId): DateReference {
        val times = earlier + listOfNotNull(dayPart?.let { EarlierTime(it, later) })
        val minutes = times.mapNotNull { it.minutesToTheHour }.lastOrNull()
        if (date != DateReference.Today || minutes == null) return date
        val days = ChronoUnit.DAYS.between(now.localDate(zone), now.plusSeconds(minutes * 60L).localDate(zone)).toInt()
        return if (days == 0) DateReference.Today else DateReference.InDays(days)
    }
}
