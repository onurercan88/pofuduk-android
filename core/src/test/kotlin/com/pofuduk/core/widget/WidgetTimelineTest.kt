package com.pofuduk.core.widget

import com.pofuduk.core.TestClock
import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.mock.MockWeatherData.Scenario.SUNNY
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.model.WeatherTheme
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class WidgetTimelineTest {
    private fun clock(dates: List<Instant>) = dates.map { TurkishFormatting.clockTime(it, TestClock.istanbul) }

    @Test fun everyHourTheEndOfTheReadingAndTheEndOfAll() {
        val fetched = TestClock.date(11, 10)
        val f = WidgetData.forecast(SUNNY, fetched)
        val changes = WidgetTimeline.changes(f, fetched)
        assertEquals(
            listOf("11.40", "12.00", "13.00", "14.00", "15.00", "16.00", "17.00", "17.30", "18.00", "19.00", "20.00", "21.00", "22.00", "23.00", "23.10"),
            clock(changes),
        )
        assertEquals(changes.distinct().sorted(), changes)
        assertEquals(f.expiredFrom, changes.last())
        assertEquals(listOf(fetched) + changes, WidgetTimeline.entryDates(f, fetched))
    }

    @Test fun theLookChangesWithTheSun() {
        val sunrise = TestClock.date(7, 30)
        val sunset = TestClock.date(17, 45)
        fun sun(s: WeatherSnapshot) = s.copy(daily = listOf(s.daily[0].copy(sunrise = sunrise, sunset = sunset)) + s.daily.drop(1))
        val day = WidgetData.forecast(SUNNY, TestClock.date(14, 30), ::sun)
        assertEquals(sunset, WidgetTimeline.changes(day, TestClock.date(17)).first())
        assertEquals(WeatherTheme.SUNNY, WidgetContent(day, TestClock.date(17)).theme)
        assertEquals(WeatherTheme.NIGHT, WidgetContent(day, sunset).theme)
        assertEquals(CharacterMood.SLEEPING, WidgetContent(day, sunset).mood)

        val night = WidgetData.forecast(SUNNY, TestClock.date(1), ::sun)
        assertEquals(sunrise, WidgetTimeline.changes(night, TestClock.date(7)).first())
        assertEquals(WeatherTheme.NIGHT, WidgetContent(night, TestClock.date(7)).theme)
        assertEquals(WeatherTheme.SUNNY, WidgetContent(night, sunrise).theme)
        assertFalse(sunset in WidgetTimeline.changes(night, TestClock.date(1)), "after the end of all")
    }

    @Test fun aMomentThatIsAChangeItselfIsNotRepeated() {
        val f = WidgetData.forecast(SUNNY, TestClock.date(11))
        assertEquals(listOf("22.00", "23.00"), clock(WidgetTimeline.changes(f, TestClock.date(21))))
        assertEquals(emptyList(), WidgetTimeline.changes(f, f.expiredFrom))
        assertEquals(listOf(f.expiredFrom), WidgetTimeline.entryDates(f, f.expiredFrom))
    }

    @Test fun theEndOfTheReadingIsLeftOutJustBeforeAStoredHour() {
        fun first(minute: Int): String {
            val fetched = TestClock.date(11, minute)
            return clock(WidgetTimeline.changes(WidgetData.forecast(SUNNY, fetched), fetched))[0]
        }
        assertEquals("11.54", first(24))
        assertEquals("12.00", first(25))
        assertEquals("12.00", first(30))
        assertEquals("12.00", first(31))
    }

    @Test fun anHourWithoutASuccessorEndsAfterAnHour() {
        val fetched = TestClock.date(11)
        val f = WidgetData.forecast(SUNNY, fetched) { s ->
            s.copy(hourly = s.hourly.filter { it.time != TestClock.date(14) && it.time <= TestClock.date(16) })
        }
        assertEquals(listOf("11.30", "12.00", "13.00", "14.00", "15.00", "16.00", "17.00"), clock(WidgetTimeline.changes(f, fetched)))
        assertEquals(WidgetContent.State.ASLEEP, WidgetContent(f, TestClock.date(14)).state)
        assertEquals(WidgetContent.State.FORECAST, WidgetContent(f, TestClock.date(15)).state)
        assertEquals(WidgetContent.State.ASLEEP, WidgetContent(f, TestClock.date(17)).state)
    }

    /** The changes are the stored hours, also where they are not the clock's. */
    @Test fun halfHourZone() {
        val f = WidgetData.forecast(SUNNY, TestClock.date(11)) { it.copy(place = it.place.copy(timeZoneIdentifier = "Asia/Kolkata")) }
        val changes = WidgetTimeline.changes(f, TestClock.date(12))
        assertEquals(TestClock.date(13), changes.first())
        assertEquals("15.30 tahmini", WidgetContent(f, changes[0]).forecastNote)
        assertEquals("16.30", WidgetContent(f, changes[0]).hours.first().label)
    }

    @Test fun noForecastHasOneEntry() {
        val now = TestClock.date(11)
        assertEquals(listOf(now), WidgetTimeline.entryDates(null, now))
    }
}
