package com.pofuduk.core.conversation

import com.pofuduk.core.data.TurkishProvinces
import com.pofuduk.core.model.Place

sealed interface DateReference {
    data object Today : DateReference
    data object Tomorrow : DateReference
    data class InDays(val days: Int) : DateReference
    data object Weekend : DateReference
    /** Foundation weekday (1 = Sunday … 7 = Saturday); the next occurrence, today included. */
    data class Weekday(val weekday: Int) : DateReference
    /** "26 Aralık", or "ayın 26'sı" (no month): the next such day, today included. */
    data class CalendarDay(val month: Int?, val day: Int) : DateReference
}

sealed interface DayPart {
    /** Local hours covered (inclusive). */
    val hours: IntRange

    data object Morning : DayPart { override val hours = 6..11 }
    data object Noon : DayPart { override val hours = 11..14 }
    data object Afternoon : DayPart { override val hours = 12..17 }
    data object Evening : DayPart { override val hours = 18..22 }
    /** Goes on after midnight, until [SMALL_HOURS] of the next day are over. */
    data object Night : DayPart { override val hours = 21..23 }
    data class Hour(val hour: Int) : DayPart { override val hours get() = hour..hour }
    /** "Gece saat 2'de": one of the [SMALL_HOURS] of the night that begins on the day. */
    data class NightHour(val hour: Int) : DayPart { override val hours get() = hour..hour }

    companion object {
        /** After midnight, before morning. */
        val SMALL_HOURS = 0..5
    }
}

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
enum class LaterTime {
    /** "Bugün saat 8'de": the evening's eight. */
    EVENING,

    /** "Saat 8'de": the evening's, and after that tomorrow morning's. */
    EVENING_OR_TOMORROW,

    /** "Sabah", "sabah 9'dan akşam 6'ya kadar": tomorrow's when it is asked in the evening. */
    TOMORROW,

    /** "Sabah 6'ya kadar": the night when it is asked in the evening. */
    TONIGHT,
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
    /** The question says from when or until when ("akşama kadar"): the part of the day asked about before is not kept. */
    val namesSpan: Boolean = false,
    /** What is meant instead when the time asked about is over. */
    val later: LaterTime? = null,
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
) {
    /** No day and no part of the day was asked about: the coming days may be searched. */
    val looksAhead: Boolean get() = !datePhrased && dayPart == null
}
