package com.pofuduk.core.matchday

import java.time.Duration
import java.time.Instant

/** How far a match's kick-off time can be trusted. */
enum class KickoffConfidence {
    /** A time of day within 10 days, or a UEFA fixture with a time. */
    FINAL,

    /** A time of day more than 10 days away: often a template slot that the broadcaster still moves. */
    PROVISIONAL,

    /** Only a day is known (date-only or a midnight placeholder). */
    UNKNOWN,
}

/** No source has a "kick-off confirmed" flag, so the time of day is judged by its distance (MATCHDAY.md). */
object KickoffRule {
    /** A time at most this far ahead is final (exactly 240 h is still final). */
    val finalWindow: Duration = Duration.ofHours(240)

    /**
     * No time, or exactly 00:00:00 UTC (the placeholder some calendars give a day whose time is not set) is unknown, even
     * for a UEFA match; a UEFA match with a real time is final; any other time is final up to [finalWindow] ahead (a match
     * in the past is "at most 10 days away" and so final) and provisional beyond.
     */
    fun classify(fixture: MatchFixture, now: Instant): KickoffConfidence {
        val kickoff = fixture.kickoffUtc ?: return KickoffConfidence.UNKNOWN
        if (isMidnightUtc(kickoff)) return KickoffConfidence.UNKNOWN
        if (fixture.isUefa) return KickoffConfidence.FINAL
        return if (Duration.between(now, kickoff) <= finalWindow) KickoffConfidence.FINAL else KickoffConfidence.PROVISIONAL
    }

    internal fun isMidnightUtc(instant: Instant): Boolean = instant.nano == 0 && Math.floorMod(instant.epochSecond, 86_400L) == 0L
}
