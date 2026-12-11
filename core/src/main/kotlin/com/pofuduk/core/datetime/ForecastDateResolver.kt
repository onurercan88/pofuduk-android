package com.pofuduk.core.datetime

import com.pofuduk.core.conversation.DateReference
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.util.foundationWeekday
import com.pofuduk.core.util.isSameDay
import com.pofuduk.core.util.localDate
import com.pofuduk.core.util.startInstant
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Resolves date references to local days in the place's time zone (DST- and midnight-safe). */
class ForecastDateResolver {
    /** Start-of-day instants for the reference, in [zone]. */
    fun days(reference: DateReference, now: Instant, zone: ZoneId): List<Instant> {
        val today = now.localDate(zone)
        fun plus(n: Int): Instant = today.plusDays(n.toLong()).startInstant(zone)

        return when (reference) {
            DateReference.Today -> listOf(plus(0))
            DateReference.Tomorrow -> listOf(plus(1))
            is DateReference.InDays -> listOf(plus(maxOf(0, reference.days)))
            is DateReference.Weekday -> listOf(plus((reference.weekday - today.foundationWeekday + 7) % 7))
            DateReference.Weekend -> when (val w = today.foundationWeekday) {
                7 -> listOf(plus(0), plus(1)) // Saturday
                1 -> listOf(plus(0)) // Sunday
                else -> listOf(plus(7 - w), plus(8 - w))
            }
            is DateReference.CalendarDay -> listOf(next(reference.month, reference.day, today).startInstant(zone))
        }
    }

    private fun next(month: Int?, day: Int, today: LocalDate): LocalDate {
        // "26 Aralık": this year or a later one (29 February waits for a leap year).
        // "ayın 26'sı": this month or a later one that has such a day.
        for (step in 0..12) {
            val candidate = if (month != null) {
                YearMonth.of(today.year + step, month)
            } else {
                YearMonth.from(today).plusMonths(step.toLong())
            }
            if (!candidate.isValidDay(day)) continue
            val date = candidate.atDay(day)
            val justPassed = month != null && step == 0 && !date.isBefore(today.minusDays(JUST_PASSED_DAYS))
            if (!date.isBefore(today) || justPassed) return date
        }
        return today
    }

    /** The subset of [days] the snapshot actually covers (daily entry or at least one hourly entry). */
    fun covered(days: List<Instant>, snapshot: WeatherSnapshot): List<Instant> {
        val zone = snapshot.place.timeZone
        return days.filter { day ->
            snapshot.daily.any { it.date.isSameDay(day, zone) } || snapshot.hourly.any { it.time.isSameDay(day, zone) }
        }
    }

    private companion object {
        /** A date named with its month that went by this recently means the one just gone, not next year's. */
        const val JUST_PASSED_DAYS = 14L
    }
}
