package com.pofuduk.core.conversation

import com.pofuduk.core.data.TurkishProvinces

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
    data object Night : DayPart { override val hours = 21..23 }
    data class Hour(val hour: Int) : DayPart { override val hours get() = hour..hour }
}

enum class WeatherTopic {
    OVERVIEW, RAIN, RAIN_TIMING, UMBRELLA, TEMPERATURE, WIND, UV, CLOTHING, GOING_OUT, TRAVEL,
    /** "Detaylı hava analizini anlat.": the long-range report, told in sections. */
    LONG_RANGE,
    /** Answered from data the forecast already has: "kaç gibi hissettirecek?", "Nem kaç?", "Gün batımı kaçta?", "Sis var mı?". */
    FEELS_LIKE, HUMIDITY, SUN, FOG,
    /** Not about the weather: answered without a forecast and never kept as conversation context. */
    GREETING, THANKS,
    /** Nothing in the question could be matched: said so, never answered with a guessed overview. */
    UNKNOWN;

    val isSmallTalk: Boolean get() = this == GREETING || this == THANKS || this == UNKNOWN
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
)

/** Intent after merging with conversation context; ready to be answered. */
data class ResolvedQuery(
    val topic: WeatherTopic,
    val date: DateReference,
    val dayPart: DayPart? = null,
    /** null = the user's current place. */
    val province: TurkishProvinces.Province? = null,
)
