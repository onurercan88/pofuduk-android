package com.pofuduk.core.matchday

import com.pofuduk.core.matchday.MatchDayTestData.utc
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class KickoffRuleTest {
    private val now: Instant = utc("2026-12-18T09:00:00Z")

    private fun fixture(kickoff: Instant?, uefa: Boolean = false, dateOnly: String? = null) =
        MatchDayTestData.fixture(kickoff = kickoff, dateOnly = dateOnly, uefa = uefa)

    private fun classify(kickoff: Instant?, uefa: Boolean = false, dateOnly: String? = null, at: Instant = now) =
        KickoffRule.classify(fixture(kickoff, uefa, dateOnly), at)

    @Test
    fun `no time of day is unknown`() {
        assertEquals(KickoffConfidence.UNKNOWN, classify(null, dateOnly = "2026-12-20"))
        assertEquals(KickoffConfidence.UNKNOWN, classify(null))
    }

    @Test
    fun `a UEFA match without a time is still unknown`() {
        assertEquals(KickoffConfidence.UNKNOWN, classify(null, uefa = true, dateOnly = "2027-01-20"))
        assertEquals(KickoffConfidence.UNKNOWN, classify(null, uefa = true, dateOnly = "2027-02-17"))
    }

    @Test
    fun `a time within ten days is final`() {
        assertEquals(KickoffConfidence.FINAL, classify(now.plus(Duration.ofHours(3))))
        assertEquals(KickoffConfidence.FINAL, classify(utc("2026-12-27T17:00:00Z")))
    }

    @Test
    fun `a time within 10 days is final`() {
        assertEquals(KickoffConfidence.FINAL, classify(now.plus(Duration.ofHours(8))))
        assertEquals(KickoffConfidence.FINAL, classify(now.plus(Duration.ofDays(5))))
    }

    @Test
    fun `exactly 240 hours is still final`() {
        assertEquals(KickoffConfidence.FINAL, classify(now.plus(Duration.ofHours(240))))
    }

    @Test
    fun `one second beyond 240 hours is provisional`() {
        assertEquals(KickoffConfidence.PROVISIONAL, classify(now.plus(Duration.ofHours(240)).plusSeconds(1)))
        assertEquals(KickoffConfidence.PROVISIONAL, classify(utc("2027-01-05T17:00:00Z")))
    }

    @Test
    fun `exactly 240 hours is final and one second more is provisional`() {
        assertEquals(KickoffConfidence.FINAL, classify(now.plus(Duration.ofHours(240))))
        assertEquals(KickoffConfidence.PROVISIONAL, classify(now.plus(Duration.ofHours(240)).plusSeconds(1)))
        assertEquals(KickoffConfidence.FINAL, classify(now.plus(Duration.ofHours(240)).minusSeconds(1)))
    }

    @Test
    fun `a time more than 10 days away is provisional`() {
        assertEquals(KickoffConfidence.PROVISIONAL, classify(now.plus(Duration.ofDays(11))))
        assertEquals(KickoffConfidence.PROVISIONAL, classify(now.plus(Duration.ofDays(60))))
    }

    @Test
    fun `a UEFA match with a time is final however far away`() {
        assertEquals(KickoffConfidence.FINAL, classify(utc("2027-02-18T20:00:00Z"), uefa = true))
        assertEquals(KickoffConfidence.FINAL, classify(now.plus(Duration.ofHours(241)), uefa = true))
    }

    @Test
    fun `a UEFA fixture with a time is final however far away`() {
        assertEquals(KickoffConfidence.FINAL, classify(now.plus(Duration.ofDays(60)), uefa = true))
        assertEquals(KickoffConfidence.FINAL, classify(now.plus(Duration.ofHours(240)).plusSeconds(1), uefa = true))
    }

    @Test
    fun `a match in the past follows the same rules and is final`() {
        assertEquals(KickoffConfidence.FINAL, classify(now.minus(Duration.ofHours(1))))
        assertEquals(KickoffConfidence.FINAL, classify(utc("2026-01-10T17:00:00Z")))
        assertEquals(KickoffConfidence.FINAL, classify(utc("2026-01-10T17:00:00Z"), uefa = true))
    }

    @Test
    fun `a match in the past is classified by the same rules and is final`() {
        assertEquals(KickoffConfidence.FINAL, classify(now.minus(Duration.ofHours(1))))
        assertEquals(KickoffConfidence.FINAL, classify(now.minus(Duration.ofDays(30))))
        assertEquals(KickoffConfidence.FINAL, classify(now.minus(Duration.ofDays(30)), uefa = true))
        assertEquals(KickoffConfidence.FINAL, classify(now))
    }

    // ---- the midnight placeholder ------------------------------------------------------------------------------

    @Test
    fun `exactly midnight UTC is a placeholder and unknown`() {
        // however near, far or past
        assertEquals(KickoffConfidence.UNKNOWN, classify(utc("2026-12-19T00:00:00Z"))) // 15 hours ahead
        assertEquals(KickoffConfidence.UNKNOWN, classify(utc("2026-12-20T00:00:00Z")))
        assertEquals(KickoffConfidence.UNKNOWN, classify(utc("2027-03-01T00:00:00Z"))) // far ahead
        assertEquals(KickoffConfidence.UNKNOWN, classify(utc("2026-12-18T00:00:00Z"))) // today, already past
        assertEquals(KickoffConfidence.UNKNOWN, classify(utc("2026-01-10T00:00:00Z")))
        assertEquals(KickoffConfidence.UNKNOWN, classify(Instant.EPOCH))
    }

    @Test
    fun `a UEFA match at midnight UTC is unknown too`() {
        assertEquals(KickoffConfidence.UNKNOWN, classify(utc("2027-02-18T00:00:00Z"), uefa = true))
        assertEquals(KickoffConfidence.UNKNOWN, classify(utc("2026-12-19T00:00:00Z"), uefa = true))
    }

    @Test
    fun `one second off midnight UTC is a real time`() {
        assertEquals(KickoffConfidence.FINAL, classify(utc("2026-12-19T00:00:01Z")))
        assertEquals(KickoffConfidence.FINAL, classify(utc("2026-12-18T23:59:59Z")))
        assertEquals(KickoffConfidence.PROVISIONAL, classify(utc("2027-03-01T00:00:01Z")))
        assertEquals(KickoffConfidence.PROVISIONAL, classify(utc("2027-02-28T23:59:59Z")))
        assertEquals(KickoffConfidence.FINAL, classify(utc("2027-03-01T00:00:01Z"), uefa = true))
        // midnight in another zone is not midnight UTC
        assertEquals(KickoffConfidence.FINAL, classify(utc("2026-12-19T21:00:00Z"))) // 00:00 in Istanbul
    }
}
