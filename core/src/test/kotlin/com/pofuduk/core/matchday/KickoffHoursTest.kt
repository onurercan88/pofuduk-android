package com.pofuduk.core.matchday

import com.pofuduk.core.TestClock
import com.pofuduk.core.hourly
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.WeatherCondition
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KickoffHoursTest {
    private val istanbul = "Europe/Istanbul"

    /** 2026-11-14, one entry per hour from local midnight (İstanbul), the temperature is the hour of the day. */
    private val day: List<HourlyForecast> = TestClock.hours(24) { i, time -> hourly(time, i.toDouble(), WeatherCondition.CLEAR) }

    private fun hoursOf(slice: List<HourlyForecast>) = slice.map { it.temperature.toInt() }

    private fun hours(kickoff: Instant, forecast: List<HourlyForecast> = day) = hoursOf(KickoffHours.slice(forecast, kickoff, istanbul))

    /** Entries from [start] on, an hour apart; the temperature of an entry is [firstTemperature] plus its index. */
    private fun entries(start: String, count: Int, firstTemperature: Int = 0) =
        (0 until count).map { i ->
            hourly(Instant.parse(start).plusSeconds(i * 3600L), (firstTemperature + i).toDouble(), WeatherCondition.CLEAR)
        }

    @Test
    fun `takes the hour before the kick-off hour and two after`() {
        assertEquals(listOf(19, 20, 21, 22), hours(TestClock.date(20, 45)))
        assertEquals(listOf(11, 12, 13, 14), hours(TestClock.date(12, 30)))
    }

    @Test
    fun `a kick-off exactly on the hour belongs to that hour`() {
        assertEquals(listOf(19, 20, 21, 22), hours(TestClock.date(20)))
        // one second before it still belongs to the hour before
        assertEquals(listOf(18, 19, 20, 21), hours(TestClock.date(20).minusSeconds(1)))
        assertEquals(listOf(19, 20, 21, 22), hours(TestClock.date(20, 59).plusSeconds(59)))
    }

    @Test
    fun `an entry belongs to the hour when its start is at or before the kick-off and less than an hour before it`() {
        val expected = listOf(19, 20, 21, 22)
        assertEquals(expected, hoursOf(KickoffHours.slice(day, TestClock.date(20, 0), istanbul)))
        assertEquals(expected, hoursOf(KickoffHours.slice(day, TestClock.date(20, 59), istanbul)))
        assertEquals(expected, hoursOf(KickoffHours.slice(day, TestClock.date(20, 59).plusSeconds(59), istanbul)))
        assertEquals(listOf(20, 21, 22, 23), hoursOf(KickoffHours.slice(day, TestClock.date(21, 0), istanbul)))
        assertEquals(listOf(17, 18, 19, 20), hoursOf(KickoffHours.slice(day, TestClock.date(19, 0).minusSeconds(1), istanbul)))
    }

    @Test
    fun `during takes every hour the two hours of the match touch`() {
        fun during(kickoff: Instant, now: Instant = TestClock.date(9), forecast: List<HourlyForecast> = day) =
            hoursOf(KickoffHours.during(forecast, kickoff, now))
        assertEquals(listOf(20, 21), during(TestClock.date(20)))
        assertEquals(listOf(20, 21, 22), during(TestClock.date(20, 30), forecast = day.reversed()))
        assertEquals(listOf(23), during(TestClock.date(23)))
        // once it has started, only what is left of it
        assertEquals(listOf(20, 21), during(TestClock.date(20), now = TestClock.date(20, 59)))
        assertEquals(listOf(21), during(TestClock.date(20), now = TestClock.date(21)))
        assertEquals(emptyList(), during(TestClock.date(20), now = TestClock.date(22)))
    }

    @Test
    fun `fewer hours where the forecast starts or ends`() {
        assertEquals(listOf(0, 1, 2), hours(TestClock.date(0, 30)))
        assertEquals(listOf(0, 1, 2, 3), hours(TestClock.date(1, 10)))
        assertEquals(listOf(21, 22, 23), hours(TestClock.date(22, 10)))
        assertEquals(listOf(22, 23), hours(TestClock.date(23, 15)))
    }

    @Test
    fun `fewer entries at the edges of the data`() {
        assertEquals(listOf(0, 1, 2), hoursOf(KickoffHours.slice(day, TestClock.date(0, 30), istanbul)))
        assertEquals(listOf(0, 1, 2, 3), hoursOf(KickoffHours.slice(day, TestClock.date(1, 30), istanbul)))
        assertEquals(listOf(22, 23), hoursOf(KickoffHours.slice(day, TestClock.date(23, 30), istanbul)))
        assertEquals(listOf(21, 22, 23), hoursOf(KickoffHours.slice(day, TestClock.date(22, 0), istanbul)))
    }

    @Test
    fun `the entries come sorted whatever their order`() {
        assertEquals(listOf(14, 15, 16, 17), hours(TestClock.date(15, 5), day.reversed()))
    }

    @Test
    fun `a missing hour leaves a gap but keeps the neighbours`() {
        val withoutKickoffHour = day.filter { it.temperature.toInt() != 20 }
        assertEquals(listOf(19, 21, 22), hours(TestClock.date(20, 30), withoutKickoffHour))
    }

    @Test
    fun `a kick-off outside the forecast gives nothing`() {
        assertEquals(emptyList<Int>(), hours(TestClock.date(12, day = 16)))
        assertEquals(emptyList<Int>(), hours(TestClock.date(12, day = 12)))
        assertEquals(emptyList<Int>(), hours(TestClock.date(20), emptyList()))
    }

    @Test
    fun `nothing when the kick-off is outside the data or there is no data`() {
        assertTrue(KickoffHours.slice(day, TestClock.date(12, 0, day = 20), istanbul).isEmpty())
        assertTrue(KickoffHours.slice(day, TestClock.date(12, 0, day = 10), istanbul).isEmpty())
        assertTrue(KickoffHours.slice(emptyList(), TestClock.date(20, 0), istanbul).isEmpty())
    }

    @Test
    fun `the result is in time order and tolerates gaps`() {
        val shuffled = day.filter { it.temperature.toInt() in 18..23 && it.temperature.toInt() != 20 }.reversed()
        assertEquals(listOf(19, 21, 22), hoursOf(KickoffHours.slice(shuffled, TestClock.date(20, 15), istanbul)))
    }

    @Test
    fun `keeps the entries themselves`() {
        val slice = KickoffHours.slice(day, TestClock.date(20, 45), istanbul)
        assertEquals(day.subList(19, 23), slice)
    }

    // ---- stamps that are not on the zone's clock hours -----------------------------------------------------------

    @Test
    fun `hours stamped on the half hour belong to the entry that contains the kick-off, whatever the zone`() {
        // Asia/Kolkata is UTC+5:30: the forecast hours start at :30 UTC
        val kolkata = entries("2026-11-14T08:30:00Z", 6)
        // 10:00 UTC lies in the entry that starts at 09:30 UTC (index 1): the entries from 08:30 to 11:30
        assertEquals(listOf(0, 1, 2, 3), hoursOf(KickoffHours.slice(kolkata, Instant.parse("2026-11-14T10:00:00Z"), "Asia/Kolkata")))
        assertEquals(listOf(0, 1, 2, 3), hoursOf(KickoffHours.slice(kolkata, Instant.parse("2026-11-14T10:00:00Z"), null)))
        assertEquals(listOf(0, 1, 2, 3), hoursOf(KickoffHours.slice(kolkata, Instant.parse("2026-11-14T10:00:00Z"), istanbul)))
    }

    @Test
    fun `an entry that contains the kick-off wins over the clock hour of the zone`() {
        // hours at :00 UTC, temperatures 6..17 for 06:00 to 17:00
        val utcHours = entries("2026-11-14T06:00:00Z", 12, firstTemperature = 6)
        // 09:45 UTC is 15:15 in Kolkata (clock hour from 09:30 UTC), but the forecast's own entry is the one at 09:00
        assertEquals(listOf(8, 9, 10, 11), hoursOf(KickoffHours.slice(utcHours, Instant.parse("2026-11-14T09:45:00Z"), "Asia/Kolkata")))
        assertEquals(listOf(8, 9, 10, 11), hoursOf(KickoffHours.slice(utcHours, Instant.parse("2026-11-14T09:45:00Z"), null)))
    }

    @Test
    fun `the zone is used only when no entry contains the kick-off`() {
        // an entry for every hour of 2026-11-14 (UTC) except 10:00; the temperature is the hour
        val gap = entries("2026-11-14T00:00:00Z", 24).filter { it.temperature.toInt() != 10 }
        val kickoff = Instant.parse("2026-11-14T10:40:00Z")
        // Kolkata: 16:10 local, the clock hour 16:00 local = 10:30 UTC, so from 09:30 to 13:30 UTC
        assertEquals(listOf(11, 12, 13), hoursOf(KickoffHours.slice(gap, kickoff, "Asia/Kolkata")))
        // UTC: the hour 10:00 to 11:00, so from 09:00 to 13:00
        assertEquals(listOf(9, 11, 12), hoursOf(KickoffHours.slice(gap, kickoff, null)))
        assertEquals(listOf(9, 11, 12), hoursOf(KickoffHours.slice(gap, kickoff, "Mars/Olympus")))
        // an offset is not a zone id
        assertEquals(listOf(9, 11, 12), hoursOf(KickoffHours.slice(gap, kickoff, "+05:30")))
    }

    @Test
    fun `no zone means UTC hours`() {
        val utc = entries("2026-11-14T00:00:00Z", 24)
        assertEquals(listOf(9, 10, 11, 12), hoursOf(KickoffHours.slice(utc, Instant.parse("2026-11-14T10:20:00Z"), null)))
        assertEquals(listOf(9, 10, 11, 12), hoursOf(KickoffHours.slice(utc, Instant.parse("2026-11-14T10:20:00Z"), "Mars/Olympus")))
    }

    @Test
    fun `the hour of the clock change in London is found by its instant`() {
        // 2026-10-25: 01:00 BST = 00:00 UTC, then the hour 01:00-02:00 repeats as GMT = 01:00 UTC
        val utc = entries("2026-10-24T22:00:00Z", 8)
        // 01:30 GMT = 01:30 UTC, in the entry that starts at 01:00 UTC (index 3)
        assertEquals(listOf(2, 3, 4, 5), hoursOf(KickoffHours.slice(utc, Instant.parse("2026-10-25T01:30:00Z"), "Europe/London")))
        // 01:30 BST = 00:30 UTC, in the entry that starts at 00:00 UTC (index 2)
        assertEquals(listOf(1, 2, 3, 4), hoursOf(KickoffHours.slice(utc, Instant.parse("2026-10-25T00:30:00Z"), "Europe/London")))
    }
}
