package com.pofuduk.core.matchday

import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.util.localDate
import com.pofuduk.core.util.startOfHour
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** What the screen can show for a match, given how far away it is. */
sealed class MatchDayPlan {
    /** The forecast hour of the kick-off (and the hours around it). */
    data class Hourly(val kickoff: Instant) : MatchDayPlan()

    /** Only the day is known and in range: [dayStart] up to [dayEnd] (local midnights; 23 or 25 hours on a DST day). */
    data class DayOnly(val dayStart: Instant, val dayEnd: Instant) : MatchDayPlan()

    /** The match is over: more than 3 hours after kick-off, or after the end of its day. */
    data object Passed : MatchDayPlan()

    /** Beyond the forecast ("henüz tahmin yok"), or no date to plan with. */
    data object OutOfRange : MatchDayPlan()
}

internal object MatchDayZone {
    private val knownIds: Set<String> by lazy { ZoneId.getAvailableZoneIds() }

    /** True for an IANA region id the platform knows ("Europe/Istanbul"); offsets such as "+03:00" are not region ids. */
    fun isKnown(id: String?): Boolean = id != null && id in knownIds

    /** The IANA zone [id], used exactly as written (no trimming); UTC when it is null, blank or unknown. */
    fun resolve(id: String?): ZoneId = if (id != null && id in knownIds) ZoneId.of(id) else ZoneOffset.UTC
}

object MatchDayHorizon {
    const val FORECAST_DAYS = 10

    /** How many of the coming days at the ground are told, today included. */
    const val LISTED_DAYS = 5

    /** A match counts as over this long after kick-off. */
    val matchLength: Duration = Duration.ofHours(3)

    /**
     * Where the forecast ends: the local midnight that starts day [forecastDays] counted from today in [zone] (today is
     * day 0, so 10 days are today and the 9 after it; a negative count is read as 0). It is the stadium's zone, so London
     * and Istanbul end at different instants, and a DST change inside the window moves the end by an hour.
     */
    fun windowEnd(now: Instant, zone: String?, forecastDays: Int = FORECAST_DAYS): Instant {
        val zoneId = MatchDayZone.resolve(zone)
        return now.localDate(zoneId).plusDays(maxOf(forecastDays, 0).toLong()).atStartOfDay(zoneId).toInstant()
    }

    /**
     * Hourly when the kick-off time is known ([confidence] final or provisional) and before [windowEnd]; day-only when
     * only a date is known and that local day is inside the window; passed when the kick-off was more than 3 hours ago
     * (or the day has ended); out of range beyond the window. [zone] is the stadium's IANA id (null or unknown: UTC). The
     * end of the window is exclusive: a kick-off exactly at that midnight is out of range.
     */
    fun plan(
        fixture: MatchFixture,
        confidence: KickoffConfidence,
        now: Instant,
        zone: String?,
        forecastDays: Int = FORECAST_DAYS,
    ): MatchDayPlan {
        val zoneId = MatchDayZone.resolve(zone)
        val end = windowEnd(now, zone, forecastDays)
        val kickoff = fixture.kickoffUtc
        if (kickoff != null && confidence != KickoffConfidence.UNKNOWN) {
            return when {
                kickoff.plus(matchLength).isBefore(now) -> MatchDayPlan.Passed
                kickoff.isBefore(end) -> MatchDayPlan.Hourly(kickoff)
                else -> MatchDayPlan.OutOfRange
            }
        }
        val day = localDay(fixture, zoneId) ?: return MatchDayPlan.OutOfRange
        val dayStart = day.atStartOfDay(zoneId).toInstant()
        val dayEnd = day.plusDays(1).atStartOfDay(zoneId).toInstant()
        return when {
            !dayEnd.isAfter(now) -> MatchDayPlan.Passed
            !dayStart.isBefore(end) -> MatchDayPlan.OutOfRange
            else -> MatchDayPlan.DayOnly(dayStart, dayEnd)
        }
    }

    /**
     * The match's day: its date as written (a date belongs to the stadium's zone). With no date it is the local day of the
     * kick-off in [zone]; the placeholder "midnight UTC" is a date too, not the evening before in a zone west of UTC.
     */
    internal fun localDay(fixture: MatchFixture, zone: ZoneId): LocalDate? =
        fixture.dateOnly?.let { MatchDayDates.parseDateOnly(it) }?.let { LocalDate.of(it.year, it.month, it.day) }
            ?: fixture.kickoffUtc?.let { it.localDate(if (KickoffRule.isMidnightUtc(it)) ZoneOffset.UTC else zone) }
}

/** The forecast hours around a kick-off: the one before, the one it falls in, and the two after. */
object KickoffHours {
    /**
     * The entries of [hourly] around [kickoff]: from one hour before to two hours after the forecast hour that contains
     * it (at most 4, fewer at the edges of the data). Hours are stamped with their start, like every hourly forecast in
     * the app: an entry belongs to the kick-off hour when `start <= kickoff < start + 1 h`, whatever the stamps are (on
     * the half hour for a half-hour zone, say). [zone] (the stadium's IANA id; null means UTC) only matters when the
     * forecast has no entry for that hour: the hour is then the local clock hour of the kick-off.
     */
    fun slice(hourly: List<HourlyForecast>, kickoff: Instant, zone: String?): List<HourlyForecast> {
        val ordered = hourly.sortedBy { it.time }
        val inside = ordered.lastOrNull { !it.time.isAfter(kickoff) && kickoff.isBefore(it.time.plusSeconds(3600L)) }
        val hourStart = inside?.time ?: kickoff.startOfHour(MatchDayZone.resolve(zone))
        val from = hourStart.minusSeconds(3600L)
        val until = hourStart.plusSeconds(3 * 3600L)
        return ordered.filter { !it.time.isBefore(from) && it.time.isBefore(until) }
    }

    /** How long a match keeps people at the ground: two halves, the break and the added time. */
    val matchTime: Duration = Duration.ofHours(2)

    /**
     * The hours of the match itself, for what is said about it: every entry that overlaps the two hours from the kick-off
     * (20.00: two entries, 20.30: three), without the ones already over at [now].
     */
    fun during(hourly: List<HourlyForecast>, kickoff: Instant, now: Instant): List<HourlyForecast> {
        val from = maxOf(kickoff, now)
        val until = kickoff.plus(matchTime)
        return hourly.sortedBy { it.time }.filter { it.time.isBefore(until) && it.time.plusSeconds(3600L).isAfter(from) }
    }
}
