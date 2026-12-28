package com.pofuduk.core

import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.WeatherCondition
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

/** The home screen's row of hours: the first one is called "Şimdi". */
class UpcomingHoursTest {
    private fun snapshot(offsetMinutes: Int = 0, now: Instant) = TestClock.snapshot(
        TestClock.hours(48) { i, t -> HourlyForecast(t.plusSeconds(offsetMinutes * 60L), i.toDouble(), condition = WeatherCondition.CLEAR) },
        now = now,
    )

    @Test fun startsWithTheHourThatIsNow() {
        for (now in listOf(TestClock.date(14), TestClock.date(14, 1), TestClock.date(14, 59))) {
            val hours = snapshot(now = now).upcomingHours(now)
            assertEquals(TestClock.date(14), hours.first().time, "at $now")
            assertEquals(12, hours.size)
        }
    }

    /** India is half an hour off the hours of a source that counts in UTC: at 14.10 the present hour is the one from 13.30. */
    @Test fun findsThePresentHourOfAHalfHourZone() {
        val now = TestClock.date(14, 10)
        assertEquals(TestClock.date(13, 30), snapshot(offsetMinutes = 30, now = now).upcomingHours(now).first().time)
    }

    @Test fun takesWhatIsLeftOfAnOldForecast() {
        val now = TestClock.date(20, 30, day = 15)
        assertEquals(listOf(20, 21, 22, 23), snapshot(now = now).upcomingHours(now).map { it.temperature.toInt() - 24 })
    }
}
