package com.pofuduk.core.matchday

import com.pofuduk.core.matchday.MatchDayTestData.fixture
import com.pofuduk.core.matchday.MatchDayTestData.istanbul
import com.pofuduk.core.matchday.MatchDayTestData.london
import com.pofuduk.core.matchday.MatchDayTestData.utc
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class MatchDayHorizonTest {
    /**
     * 2026-12-18 12:00 in İstanbul (UTC+3, no clock change). Today began 2026-12-17T21:00Z; the 10-day window ends at
     * 2026-12-28 00:00 local = 2026-12-27T21:00Z.
     */
    private val now = utc("2026-12-18T09:00:00Z")

    private fun plan(
        kickoff: Instant?,
        confidence: KickoffConfidence = KickoffConfidence.FINAL,
        dateOnly: String? = null,
        at: Instant = now,
        zone: String? = istanbul,
        days: Int = MatchDayHorizon.FORECAST_DAYS,
    ) = MatchDayHorizon.plan(fixture(kickoff = kickoff, dateOnly = dateOnly), confidence, at, zone, days)

    private fun timed(text: String) = utc(text)

    // ---- hourly ------------------------------------------------------------------------------------------------

    @Test
    fun `a kick-off inside the window is hourly whether final or provisional`() {
        val kickoff = utc("2026-12-20T17:00:00Z")
        assertEquals(MatchDayPlan.Hourly(kickoff), plan(kickoff, KickoffConfidence.FINAL))
        assertEquals(MatchDayPlan.Hourly(kickoff), plan(kickoff, KickoffConfidence.PROVISIONAL))
        assertEquals(MatchDayPlan.Hourly(now), plan(now))
    }

    @Test
    fun `a known time inside the window is hourly, final or provisional`() {
        assertEquals(MatchDayPlan.Hourly(utc("2026-12-18T17:00:00Z")), plan(timed("2026-12-18T17:00:00Z")))
        assertEquals(MatchDayPlan.Hourly(utc("2026-12-26T17:00:00Z")), plan(timed("2026-12-26T17:00:00Z"), KickoffConfidence.PROVISIONAL))
    }

    @Test
    fun `the default window is ten days`() {
        val kickoff = utc("2026-12-27T20:00:00Z")
        assertEquals(
            MatchDayPlan.Hourly(kickoff),
            MatchDayHorizon.plan(fixture(kickoff = kickoff), KickoffConfidence.FINAL, now, istanbul),
        )
        assertEquals(
            MatchDayPlan.OutOfRange,
            MatchDayHorizon.plan(fixture(kickoff = utc("2026-12-28T00:00:00Z")), KickoffConfidence.FINAL, now, istanbul),
        )
    }

    @Test
    fun `a kick-off at the window edge is the last moment in range`() {
        assertEquals(MatchDayPlan.Hourly(utc("2026-12-27T20:59:59Z")), plan(utc("2026-12-27T20:59:59Z")))
        assertEquals(MatchDayPlan.OutOfRange, plan(utc("2026-12-27T21:00:00Z")))
        assertEquals(MatchDayPlan.OutOfRange, plan(utc("2027-02-18T20:00:00Z")))
        assertEquals(MatchDayPlan.OutOfRange, plan(utc("2026-12-27T21:00:00Z"), KickoffConfidence.PROVISIONAL))
    }

    @Test
    fun `the window ends at the local midnight after 10 days and the end itself is out`() {
        assertEquals(utc("2026-12-27T21:00:00Z"), MatchDayHorizon.windowEnd(now, istanbul))
        // 23:59:59 on the 10th day (local) is in, midnight is out
        assertEquals(MatchDayPlan.Hourly(utc("2026-12-27T20:59:59Z")), plan(timed("2026-12-27T20:59:59Z")))
        assertEquals(MatchDayPlan.OutOfRange, plan(timed("2026-12-27T21:00:00Z")))
        assertEquals(MatchDayPlan.OutOfRange, plan(timed("2027-01-20T17:00:00Z"), KickoffConfidence.PROVISIONAL))
    }

    @Test
    fun `the window follows forecastDays`() {
        // 3 days: today, tomorrow and the day after; it ends at 2026-12-21 00:00 local = 2026-12-20T21:00Z
        assertEquals(MatchDayPlan.Hourly(utc("2026-12-20T20:59:00Z")), plan(utc("2026-12-20T20:59:00Z"), days = 3))
        assertEquals(MatchDayPlan.OutOfRange, plan(utc("2026-12-20T21:00:00Z"), days = 3))
        assertEquals(MatchDayPlan.Hourly(utc("2026-12-18T20:59:00Z")), plan(utc("2026-12-18T20:59:00Z"), days = 1))
        assertEquals(MatchDayPlan.OutOfRange, plan(utc("2026-12-18T21:00:00Z"), days = 1))
    }

    @Test
    fun `forecastDays moves the end of the window`() {
        assertEquals(utc("2026-12-20T21:00:00Z"), MatchDayHorizon.windowEnd(now, istanbul, 3))
        assertEquals(MatchDayPlan.Hourly(utc("2026-12-20T20:59:00Z")), plan(timed("2026-12-20T20:59:00Z"), days = 3))
        assertEquals(MatchDayPlan.OutOfRange, plan(timed("2026-12-20T21:00:00Z"), days = 3))
        assertEquals(MatchDayPlan.OutOfRange, plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-21", days = 3))
    }

    @Test
    fun `a negative forecastDays counts as zero`() {
        // 0 days: the window ends at the start of today (local midnight 2026-12-18 = 2026-12-17T21:00Z)
        assertEquals(utc("2026-12-17T21:00:00Z"), MatchDayHorizon.windowEnd(now, istanbul, 0))
        assertEquals(utc("2026-12-17T21:00:00Z"), MatchDayHorizon.windowEnd(now, istanbul, -3))
        assertEquals(utc("2026-12-17T21:00:00Z"), MatchDayHorizon.windowEnd(now, istanbul, Int.MIN_VALUE))
        // 01:00 local on the 18th, a match that began at 23:30 local on the 17th is still current, and before the window end of 0 days...
        val late = utc("2026-12-17T22:00:00Z")
        val kickoff = utc("2026-12-17T20:30:00Z")
        assertEquals(MatchDayPlan.Hourly(kickoff), plan(kickoff, at = late, days = 0))
        assertEquals(MatchDayPlan.Hourly(kickoff), plan(kickoff, at = late, days = -3))
        // ... and anything from today on is out of range
        assertEquals(MatchDayPlan.OutOfRange, plan(utc("2026-12-17T21:00:00Z"), at = late, days = -3))
        assertEquals(MatchDayPlan.OutOfRange, plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-18", at = late, days = -1))
    }

    @Test
    fun `a match stays current for three hours after kick-off`() {
        assertEquals(MatchDayPlan.Hourly(now.minusSeconds(3600)), plan(now.minusSeconds(3600)))
        assertEquals(MatchDayPlan.Hourly(now.minusSeconds(2 * 3600 + 59 * 60)), plan(now.minusSeconds(2 * 3600 + 59 * 60)))
        assertEquals(MatchDayPlan.Hourly(now.minusSeconds(3 * 3600)), plan(now.minusSeconds(3 * 3600)))
    }

    @Test
    fun `a match over for more than three hours has passed`() {
        assertEquals(MatchDayPlan.Passed, plan(now.minusSeconds(3 * 3600 + 1)))
        assertEquals(MatchDayPlan.Passed, plan(utc("2026-12-10T17:00:00Z")))
        assertEquals(MatchDayPlan.Passed, plan(utc("2026-12-10T17:00:00Z"), KickoffConfidence.PROVISIONAL))
    }

    @Test
    fun `a kick-off less than 3 hours ago is still hourly and a later one has passed`() {
        assertEquals(MatchDayPlan.Hourly(now), plan(timed("2026-12-18T09:00:00Z")))
        assertEquals(MatchDayPlan.Hourly(utc("2026-12-18T08:00:00Z")), plan(timed("2026-12-18T08:00:00Z")))
        assertEquals(MatchDayPlan.Hourly(utc("2026-12-18T06:00:00Z")), plan(timed("2026-12-18T06:00:00Z"))) // exactly 3 hours
        assertEquals(MatchDayPlan.Passed, plan(timed("2026-12-18T05:59:59Z")))
        assertEquals(MatchDayPlan.Passed, plan(timed("2026-12-10T17:00:00Z")))
    }

    // ---- day only ----------------------------------------------------------------------------------------------

    @Test
    fun `a date-only match today shows the whole local day`() {
        assertEquals(
            MatchDayPlan.DayOnly(utc("2026-12-17T21:00:00Z"), utc("2026-12-18T21:00:00Z")),
            plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-18"),
        )
    }

    @Test
    fun `a day without a time is day-only for its whole local day`() {
        assertEquals(
            MatchDayPlan.DayOnly(utc("2026-12-19T21:00:00Z"), utc("2026-12-20T21:00:00Z")),
            plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-20"),
        )
        assertEquals(
            MatchDayPlan.DayOnly(utc("2026-12-17T21:00:00Z"), utc("2026-12-18T21:00:00Z")),
            plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-18"),
        )
    }

    @Test
    fun `the date is read in the stadium's zone, not UTC`() {
        assertEquals(
            MatchDayPlan.DayOnly(utc("2026-12-19T21:00:00Z"), utc("2026-12-20T21:00:00Z")),
            plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-20"),
        )
        val utcDay = MatchDayPlan.DayOnly(utc("2026-12-20T00:00:00Z"), utc("2026-12-21T00:00:00Z"))
        assertEquals(utcDay, plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-20", zone = london))
        assertEquals(utcDay, plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-20", zone = null))
        assertEquals(utcDay, plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-20", zone = "Not/AZone"))
    }

    @Test
    fun `a day without a midnight ends at the next midnight`() {
        // In the Azores the clocks jump from 00.00 to 01.00 on 28 March 2027: that day starts at 01.00 (01:00Z) and the
        // next one at 00.00 (00:00Z).
        val zone = "Atlantic/Azores"
        assertEquals(
            MatchDayPlan.DayOnly(utc("2027-03-28T01:00:00Z"), utc("2027-03-29T00:00:00Z")),
            plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2027-03-28", at = utc("2027-03-25T12:00:00Z"), zone = zone),
        )
        val noon = utc("2027-03-28T12:00:00Z")
        assertEquals(MatchDayPlan.Hourly(utc("2027-03-28T23:30:00Z")), plan(utc("2027-03-28T23:30:00Z"), at = noon, zone = zone, days = 1))
        assertEquals(MatchDayPlan.OutOfRange, plan(utc("2027-03-29T00:30:00Z"), at = noon, zone = zone, days = 1))
    }

    @Test
    fun `the placeholder midnight names its UTC date everywhere`() {
        // Midnight UTC is still the evening of the 19th in the Azores, but the source means "some time on the 20th".
        val placeholder = utc("2026-12-20T00:00:00Z")
        assertEquals(
            MatchDayPlan.DayOnly(utc("2026-12-20T01:00:00Z"), utc("2026-12-21T01:00:00Z")),
            plan(placeholder, KickoffConfidence.UNKNOWN, zone = "Atlantic/Azores"),
        )
        assertEquals(MatchDayPlan.DayOnly(utc("2026-12-19T21:00:00Z"), utc("2026-12-20T21:00:00Z")), plan(placeholder, KickoffConfidence.UNKNOWN))
    }

    @Test
    fun `a day that ended has passed from its last instant`() {
        assertEquals(MatchDayPlan.Passed, plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-17"))
        // now = 2026-12-18 23:59:59 local: the day is still on; one second later it is over
        assertEquals(
            MatchDayPlan.DayOnly(utc("2026-12-17T21:00:00Z"), utc("2026-12-18T21:00:00Z")),
            plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-18", at = utc("2026-12-18T20:59:59Z")),
        )
        assertEquals(MatchDayPlan.Passed, plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-18", at = utc("2026-12-18T21:00:00Z")))
    }

    @Test
    fun `a day has passed from its local midnight on`() {
        assertEquals(MatchDayPlan.Passed, plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-17"))
        // the day of the match ends at 2026-12-18 21:00 UTC
        val oneSecondBefore = utc("2026-12-18T20:59:59Z")
        assertEquals(
            MatchDayPlan.DayOnly(utc("2026-12-17T21:00:00Z"), utc("2026-12-18T21:00:00Z")),
            plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-18", at = oneSecondBefore),
        )
        assertEquals(MatchDayPlan.Passed, plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-18", at = utc("2026-12-18T21:00:00Z")))
    }

    @Test
    fun `today is today in the stadium's zone`() {
        // 22:00 UTC on the 18th is already 01:00 on the 19th in Istanbul, but still the 18th in London
        val late = utc("2026-12-18T22:00:00Z")
        assertEquals(MatchDayPlan.Passed, plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-18", at = late))
        assertEquals(
            MatchDayPlan.DayOnly(utc("2026-12-18T00:00:00Z"), utc("2026-12-19T00:00:00Z")),
            plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-18", at = late, zone = london),
        )
    }

    @Test
    fun `the last day of the window is in range and the next is not`() {
        assertEquals(
            MatchDayPlan.DayOnly(utc("2026-12-26T21:00:00Z"), utc("2026-12-27T21:00:00Z")),
            plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-27"),
        )
        assertEquals(MatchDayPlan.OutOfRange, plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-28"))
        assertEquals(MatchDayPlan.OutOfRange, plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2027-01-20"))
        assertEquals(MatchDayPlan.OutOfRange, plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2027-02-01"))
    }

    @Test
    fun `an unknown time uses the day even if the fixture has a kick-off`() {
        // the caller says the time is not to be trusted: only the day counts, the kick-off's own local day
        val kickoff = utc("2026-12-20T20:30:00Z") // 23:30 on the 20th in Istanbul
        assertEquals(
            MatchDayPlan.DayOnly(utc("2026-12-19T21:00:00Z"), utc("2026-12-20T21:00:00Z")),
            plan(kickoff, KickoffConfidence.UNKNOWN),
        )
        // a stated date wins over the kick-off
        assertEquals(
            MatchDayPlan.DayOnly(utc("2026-12-21T21:00:00Z"), utc("2026-12-22T21:00:00Z")),
            plan(kickoff, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-22"),
        )
    }

    @Test
    fun `an untrusted time still names its day`() {
        // 2026-12-19 01:30 in İstanbul
        assertEquals(
            MatchDayPlan.DayOnly(utc("2026-12-18T21:00:00Z"), utc("2026-12-19T21:00:00Z")),
            plan(utc("2026-12-18T22:30:00Z"), KickoffConfidence.UNKNOWN),
        )
    }

    @Test
    fun `a trusted confidence without a time falls back to the day`() {
        assertEquals(
            MatchDayPlan.DayOnly(utc("2026-12-19T21:00:00Z"), utc("2026-12-20T21:00:00Z")),
            plan(null, KickoffConfidence.FINAL, dateOnly = "2026-12-20"),
        )
        assertEquals(
            MatchDayPlan.DayOnly(utc("2026-12-19T21:00:00Z"), utc("2026-12-20T21:00:00Z")),
            plan(null, KickoffConfidence.PROVISIONAL, dateOnly = "2026-12-20"),
        )
    }

    @Test
    fun `a fixture with no date at all is out of range`() {
        assertEquals(MatchDayPlan.OutOfRange, plan(null, KickoffConfidence.UNKNOWN))
        assertEquals(MatchDayPlan.OutOfRange, plan(null, KickoffConfidence.FINAL))
        assertEquals(MatchDayPlan.OutOfRange, plan(null, KickoffConfidence.UNKNOWN, dateOnly = "garbage"))
    }

    @Test
    fun `a fixture without a usable date is out of range`() {
        assertEquals(MatchDayPlan.OutOfRange, plan(null, KickoffConfidence.UNKNOWN, dateOnly = "garbage"))
        assertEquals(MatchDayPlan.OutOfRange, MatchDayHorizon.plan(MatchFixture(id = "x", home = "A", away = "B"), KickoffConfidence.UNKNOWN, now, istanbul))
        // a date that is not a real calendar date does not count either
        assertEquals(MatchDayPlan.OutOfRange, plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-02-30"))
        assertEquals(MatchDayPlan.OutOfRange, plan(null, KickoffConfidence.UNKNOWN, dateOnly = "0000-12-18"))
    }

    // ---- zones -------------------------------------------------------------------------------------------------

    @Test
    fun `no zone means UTC, and so does an unknown zone`() {
        // 2026-12-18 23:30 UTC is already the 19th in İstanbul
        val late = utc("2026-12-18T23:30:00Z")
        assertEquals(
            MatchDayPlan.DayOnly(utc("2026-12-18T00:00:00Z"), utc("2026-12-19T00:00:00Z")),
            plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-18", at = late, zone = null),
        )
        assertEquals(MatchDayPlan.Passed, plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-18", at = late, zone = istanbul))
        assertEquals(utc("2026-12-28T00:00:00Z"), MatchDayHorizon.windowEnd(late, null))
        assertEquals(MatchDayHorizon.windowEnd(late, null), MatchDayHorizon.windowEnd(late, "Mars/Olympus"))
        assertEquals(MatchDayHorizon.windowEnd(late, null), MatchDayHorizon.windowEnd(late, ""))
    }

    @Test
    fun `a zone id is used as written, so a padded one is unknown`() {
        val utcEnd = MatchDayHorizon.windowEnd(now, null)
        assertEquals(utc("2026-12-27T21:00:00Z"), MatchDayHorizon.windowEnd(now, istanbul))
        for (padded in listOf(" Europe/Istanbul", "Europe/Istanbul ", " Europe/Istanbul ", "Europe/Istanbul\n", "\tEurope/Istanbul")) {
            assertEquals(utcEnd, MatchDayHorizon.windowEnd(now, padded), padded)
        }
        assertEquals(
            MatchDayPlan.DayOnly(utc("2026-12-20T00:00:00Z"), utc("2026-12-21T00:00:00Z")),
            plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-20", zone = " Europe/Istanbul"),
        )
    }

    @Test
    fun `an offset is not a zone id and means UTC`() {
        val utcEnd = MatchDayHorizon.windowEnd(now, null)
        for (offset in listOf("+03:00", "+03", "+0300", "-05:00", "UTC+3", "GMT+3", "Z")) {
            assertEquals(utcEnd, MatchDayHorizon.windowEnd(now, offset), offset)
        }
        assertEquals(
            MatchDayPlan.DayOnly(utc("2026-12-20T00:00:00Z"), utc("2026-12-21T00:00:00Z")),
            plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-12-20", zone = "+03:00"),
        )
    }

    // ---- clock changes -----------------------------------------------------------------------------------------

    /**
     * London has summer time from 2027-03-28; Istanbul is on UTC+3 all year. On 2027-03-22 the 10-day window ends at
     * 2027-04-01 00:00 local: 23:00Z in London (BST), 21:00Z in Istanbul.
     */
    private val spring = utc("2027-03-22T12:00:00Z")

    @Test
    fun `the window ends at local midnight across the spring clock change`() {
        assertEquals(utc("2027-03-31T23:00:00Z"), MatchDayHorizon.windowEnd(spring, london))
        assertEquals(utc("2027-03-31T21:00:00Z"), MatchDayHorizon.windowEnd(spring, istanbul))
        assertEquals(utc("2027-04-01T00:00:00Z"), MatchDayHorizon.windowEnd(spring, null))
        // 23:30 BST on 31 March: in range in London, already 01:30 on 1 April in Istanbul
        val late = utc("2027-03-31T22:30:00Z")
        assertEquals(MatchDayPlan.Hourly(late), plan(late, at = spring, zone = london))
        assertEquals(MatchDayPlan.OutOfRange, plan(late, at = spring, zone = istanbul))
        // exactly the London window edge (not a 24-hour multiple from today's midnight: that would be 00:00Z)
        assertEquals(MatchDayPlan.Hourly(utc("2027-03-31T22:59:59Z")), plan(utc("2027-03-31T22:59:59Z"), at = spring, zone = london))
        assertEquals(MatchDayPlan.OutOfRange, plan(utc("2027-03-31T23:00:00Z"), at = spring, zone = london))
        // Istanbul: edge at 21:00Z
        assertEquals(MatchDayPlan.Hourly(utc("2027-03-31T20:59:59Z")), plan(utc("2027-03-31T20:59:59Z"), at = spring, zone = istanbul))
        assertEquals(MatchDayPlan.OutOfRange, plan(utc("2027-03-31T21:00:00Z"), at = spring, zone = istanbul))
        // a stadium with no zone is read in UTC: the edge is 2027-04-01T00:00Z
        assertEquals(MatchDayPlan.Hourly(utc("2027-03-31T23:30:00Z")), plan(utc("2027-03-31T23:30:00Z"), at = spring, zone = null))
        assertEquals(MatchDayPlan.OutOfRange, plan(utc("2027-04-01T00:00:00Z"), at = spring, zone = null))
    }

    @Test
    fun `the short day of the spring clock change lasts twenty-three hours`() {
        // 28 March 2027 in London: 00:00 GMT to 00:00 BST = 23 hours
        assertEquals(
            MatchDayPlan.DayOnly(utc("2027-03-28T00:00:00Z"), utc("2027-03-28T23:00:00Z")),
            plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2027-03-28", at = spring, zone = london),
        )
        // the day after, in BST, ends at 2027-03-29T23:00Z for the 29th
        assertEquals(
            MatchDayPlan.DayOnly(utc("2027-03-28T23:00:00Z"), utc("2027-03-29T23:00:00Z")),
            plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2027-03-29", at = spring, zone = london),
        )
        assertEquals(
            MatchDayPlan.DayOnly(utc("2027-03-28T21:00:00Z"), utc("2027-03-29T21:00:00Z")),
            plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2027-03-29", at = spring, zone = istanbul),
        )
    }

    @Test
    fun `the long day of the autumn clock change lasts twenty-five hours`() {
        // 25 October 2026 in London: 00:00 BST to 00:00 GMT = 25 hours
        val autumn = utc("2026-10-20T12:00:00Z")
        assertEquals(
            MatchDayPlan.DayOnly(utc("2026-10-24T23:00:00Z"), utc("2026-10-26T00:00:00Z")),
            plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-10-25", at = autumn, zone = london),
        )
        // the window from 20 October ends at 30 October 00:00 GMT
        assertEquals(MatchDayPlan.Hourly(utc("2026-10-29T23:59:00Z")), plan(utc("2026-10-29T23:59:00Z"), at = autumn, zone = london))
        assertEquals(MatchDayPlan.OutOfRange, plan(utc("2026-10-30T00:00:00Z"), at = autumn, zone = london))
    }

    @Test
    fun `a window that contains the clock change keeps local midnights`() {
        // from 24 October the 10 days end at 3 November 00:00 GMT = 03T00:00Z (the 25 Oct day has 25 hours)
        val before = utc("2026-10-24T12:00:00Z")
        assertEquals(MatchDayPlan.Hourly(utc("2026-11-02T23:30:00Z")), plan(utc("2026-11-02T23:30:00Z"), at = before, zone = london))
        assertEquals(MatchDayPlan.OutOfRange, plan(utc("2026-11-03T00:00:00Z"), at = before, zone = london))
    }

    @Test
    fun `london and istanbul end the window at different instants across the clock change`() {
        val tuesday = utc("2026-10-20T12:00:00Z") // London is on summer time until 2026-10-25
        // London: 2026-10-30 00:00 GMT. Ten times 24 hours from today's midnight would be an hour early.
        assertEquals(utc("2026-10-30T00:00:00Z"), MatchDayHorizon.windowEnd(tuesday, london))
        // İstanbul has no clock change: 2026-10-30 00:00 at UTC+3
        assertEquals(utc("2026-10-29T21:00:00Z"), MatchDayHorizon.windowEnd(tuesday, istanbul))

        assertEquals(MatchDayPlan.Hourly(utc("2026-10-29T23:30:00Z")), plan(timed("2026-10-29T23:30:00Z"), at = tuesday, zone = london))
        assertEquals(MatchDayPlan.OutOfRange, plan(timed("2026-10-30T00:00:00Z"), at = tuesday, zone = london))
        assertEquals(MatchDayPlan.Hourly(utc("2026-10-29T20:59:00Z")), plan(timed("2026-10-29T20:59:00Z"), at = tuesday, zone = istanbul))
        assertEquals(MatchDayPlan.OutOfRange, plan(timed("2026-10-29T21:00:00Z"), at = tuesday, zone = istanbul))
        // the same instant is inside for London and outside for İstanbul
        val edge = timed("2026-10-29T22:00:00Z")
        assertEquals(MatchDayPlan.Hourly(utc("2026-10-29T22:00:00Z")), plan(edge, at = tuesday, zone = london))
        assertEquals(MatchDayPlan.OutOfRange, plan(edge, at = tuesday, zone = istanbul))
    }

    @Test
    fun `a day with a clock change is 25 or 23 hours long`() {
        // 2026-10-25: clocks go back, 25 hours
        assertEquals(
            MatchDayPlan.DayOnly(utc("2026-10-24T23:00:00Z"), utc("2026-10-26T00:00:00Z")),
            plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2026-10-25", at = utc("2026-10-20T12:00:00Z"), zone = london),
        )
        // 2027-03-28: clocks go forward, 23 hours
        assertEquals(
            MatchDayPlan.DayOnly(utc("2027-03-28T00:00:00Z"), utc("2027-03-28T23:00:00Z")),
            plan(null, KickoffConfidence.UNKNOWN, dateOnly = "2027-03-28", at = utc("2027-03-25T12:00:00Z"), zone = london),
        )
    }
}
