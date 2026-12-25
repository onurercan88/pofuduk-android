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
import java.time.temporal.ChronoUnit

/** Resolves date references to local days in the place's time zone (DST- and midnight-safe). */
class ForecastDateResolver {
    /** Start-of-day instants for the reference, in [zone]; none when all the days asked about are over. */
    fun days(reference: DateReference, now: Instant, zone: ZoneId): List<Instant> {
        val today = now.localDate(zone)
        fun plus(n: Int): Instant = today.plusDays(n.toLong()).startInstant(zone)
        fun offset(day: Instant): Int = ChronoUnit.DAYS.between(today, day.localDate(zone)).toInt()

        return when (reference) {
            DateReference.Today -> listOf(plus(0))
            DateReference.Tomorrow -> listOf(plus(1))
            is DateReference.InDays -> listOf(plus(maxOf(0, reference.days)))
            is DateReference.Weekday -> listOf(plus((reference.weekday - today.foundationWeekday + 7) % 7))
            is DateReference.WeekdayNextWeek -> {
                // The week begins on Monday.
                val current = (today.foundationWeekday + 5) % 7
                listOf(plus(7 - current + (reference.weekday + 5) % 7))
            }
            DateReference.Weekend -> when (val w = today.foundationWeekday) {
                7 -> listOf(plus(0), plus(1)) // Saturday
                1 -> listOf(plus(0)) // Sunday
                else -> listOf(plus(7 - w), plus(8 - w))
            }
            is DateReference.CalendarDay -> listOf(next(reference.month, reference.day, today).startInstant(zone))
            is DateReference.Both -> {
                val first = days(reference.first, now, zone).map(::offset)
                var second = days(reference.second, now, zone).map(::offset)
                // "Cumartesi ve pazar" said on a Sunday: the Sunday after that Saturday.
                if (reference.second is DateReference.Weekday && (first.lastOrNull() ?: 0) - (second.firstOrNull() ?: 0) > 3) {
                    second = second.map { it + 7 }
                }
                (first + second).toSortedSet().map(::plus)
            }
            is DateReference.Days -> {
                val from = reference.from
                val to = reference.to
                var first = from?.let {
                    val days = days(it.day, now, zone)
                    if (it.isIncluded) offset(days.first()) else offset(days.last()) + 1
                } ?: 0
                var last = first + FURTHEST_DAY
                if (to != null) {
                    val days = days(to.day, now, zone)
                    last = if (to.isIncluded) offset(days.last()) else offset(days.first()) - 1
                    // "Cumaya kadar" said on a Friday, "cumadan salıya kadar": the one after it.
                    if (to.day is DateReference.Weekday && (last < first || (from == null && to.isIncluded && last == 0))) last += 7
                    if (to.day is DateReference.CalendarDay && last < 0) return emptyList()
                    // "Ayın 13'ünden 15'ine kadar" said on the 14th.
                    if (from?.day is DateReference.CalendarDay && last < first) first = 0
                }
                first = maxOf(0, first)
                (first..minOf(maxOf(first, last), first + FURTHEST_DAY)).map(::plus)
            }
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

        /** No forecast goes further. */
        const val FURTHEST_DAY = 15
    }
}
