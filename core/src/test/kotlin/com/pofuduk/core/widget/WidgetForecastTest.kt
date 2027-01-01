package com.pofuduk.core.widget

import com.pofuduk.core.TestClock
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.mock.MockWeatherData.Scenario.CLOUDY
import com.pofuduk.core.mock.MockWeatherData.Scenario.RAINY_AFTERNOON
import com.pofuduk.core.mock.MockWeatherData.Scenario.SUNNY
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.Place
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.store.InMemoryKeyValueStore
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WidgetForecastTest {
    private val eleven = TestClock.date(11)

    // What is kept

    @Test fun demoAndEmptyForecastsAreRefused() {
        assertNull(WidgetForecast.of(MockWeatherData.snapshot(SUNNY, eleven)))
        assertNull(WidgetForecast.of(WidgetData.snapshot(SUNNY, eleven) { it.copy(hourly = emptyList()) }))
        // Hours, but none of them near the time of the fetch.
        assertNull(WidgetForecast.of(WidgetData.snapshot(SUNNY, eleven) { it.copy(hourly = it.hourly.take(5)) }))
    }

    @Test fun onlyTheNeededHoursAndDaysAreKept() {
        val fetched = TestClock.date(11, 20)
        val s = WidgetData.forecast(SUNNY, fetched) {
            it.copy(
                daily = listOf(it.daily[0].copy(date = TestClock.date(0, day = 13))) + it.daily,
                expiresAt = fetched.plusSeconds(1234), crossCheckSource = WeatherDataSource.OPEN_METEO,
            )
        }.snapshot
        assertEquals(eleven, s.hourly.first().time)
        assertEquals(TestClock.date(3, day = 16), s.hourly.last().time)
        assertEquals(41, s.hourly.size)
        assertEquals(listOf(14, 15, 16).map { TestClock.date(0, day = it) }, s.daily.map { it.date })
        assertEquals(fetched.plusSeconds(1234), s.expiresAt)
        assertEquals(WeatherDataSource.OPEN_METEO, s.crossCheckSource)
        assertEquals(fetched, s.retrievedAt)
    }

    @Test fun thePlaceIsKeptToAboutOneKilometre() {
        val s = WidgetData.forecast(SUNNY, eleven) { it.copy(place = it.place.copy(coordinate = Coordinate(40.98765, 29.02512))) }
        assertEquals(Coordinate(40.99, 29.03), s.snapshot.place.coordinate)
        assertEquals("Kadıköy, İstanbul", s.snapshot.place.displayName)
    }

    @Test fun expiresAfterTwelveHoursOrWithTheLastHour() {
        assertEquals(TestClock.date(23), WidgetData.forecast(SUNNY, eleven).expiredFrom)
        val short = WidgetData.forecast(SUNNY, eleven) { it.copy(hourly = it.hourly.take(15)) }
        assertEquals(TestClock.date(15), short.expiredFrom)
    }

    // Storage

    @Test fun roundTrip() {
        val store = WidgetForecastStore(InMemoryKeyValueStore())
        assertNull(store.load())
        val f = WidgetData.forecast(RAINY_AFTERNOON, eleven.plusMillis(12_345)) { it.copy(crossCheckSource = WeatherDataSource.OPEN_METEO) }
        store.save(f)
        assertEquals(f, store.load())
        store.clear()
        assertNull(store.load())
    }

    @Test fun corruptDataAndOtherFormatsReadAsNothing() {
        val values = InMemoryKeyValueStore()
        val store = WidgetForecastStore(values)
        for (text in listOf("", "{\"schemaVersion\":1}")) {
            values.putString(WidgetForecastStore.KEY, text)
            assertNull(store.load())
        }
        store.save(WidgetData.forecast(SUNNY, eleven))
        val text = values.getString(WidgetForecastStore.KEY)!!
        val other = text.replace("\"schemaVersion\":1", "\"schemaVersion\":2")
        assertNotEquals(text, other)
        values.putString(WidgetForecastStore.KEY, other)
        assertNull(store.load())
    }

    @Test fun sampleIsLabelledAndFromElevenOClock() {
        val now = TestClock.date(21, 47)
        assertEquals(eleven, WidgetForecast.sampleMoment(now))
        val sample = WidgetForecast.sample(now)
        assertEquals(WeatherDataSource.DEMO, sample.snapshot.source)
        val content = WidgetContent(sample, WidgetForecast.sampleMoment(now))
        assertEquals(WidgetContent.State.READING, content.state)
        assertEquals("14.00 gibi yağmur bekliyorum.", content.sentence)
        assertEquals("Örnek veri", content.sourceText("Apple Weather"))
    }

    // Replacing

    private fun moved(s: WeatherSnapshot) =
        s.copy(place = Place("Ankara", coordinate = Coordinate(39.93, 32.86), timeZoneIdentifier = "Europe/Istanbul", source = LocationSource.MANUAL))

    @Test fun theSamePlaceIsReplacedOnlyByANewerForecast() {
        val stored = WidgetData.forecast(SUNNY, eleven)
        val now = TestClock.date(12)
        fun replaces(new: WidgetForecast) = WidgetForecast.shouldReplace(stored, new, now)
        assertTrue(WidgetForecast.shouldReplace(null, stored, now))
        assertFalse(replaces(WidgetData.forecast(CLOUDY, eleven)))
        assertFalse(replaces(WidgetData.forecast(CLOUDY, eleven.minusSeconds(60))))
        assertTrue(replaces(WidgetData.forecast(CLOUDY, eleven.plusSeconds(1))))
    }

    @Test fun anotherPlaceAlwaysReplaces() {
        val stored = WidgetData.forecast(SUNNY, eleven)
        assertTrue(WidgetForecast.shouldReplace(stored, WidgetData.forecast(SUNNY, TestClock.date(8), ::moved), eleven))
    }

    /** The first load had no answer from the second source; the next one reads the same forecast from the cache and has it. */
    @Test fun theSameForecastIsReplacedWhenItGainsTheSecondOpinion() {
        val plain = WidgetData.forecast(SUNNY, eleven)
        val checked = WidgetData.forecast(RAINY_AFTERNOON, eleven) { it.copy(crossCheckSource = WeatherDataSource.OPEN_METEO) }
        val now = TestClock.date(11, 10)
        assertEquals(checked, WidgetForecast.toStore(plain, checked, now))
        assertNull(WidgetForecast.toStore(checked, plain, now), "the added rain is never lost")
        assertNull(WidgetForecast.toStore(checked, checked, now))
        val older = WidgetData.forecast(SUNNY, TestClock.date(10)) { it.copy(crossCheckSource = WeatherDataSource.OPEN_METEO) }
        assertNull(WidgetForecast.toStore(plain, older, now))
    }

    /**
     * Without a connection or a fix the same spot comes back as "Son bilinen konum" or without its district, with an old
     * copy of the weather: only the label is taken over.
     */
    @Test fun theSameSpotUnderAnotherLabelKeepsTheStoredWeather() {
        val stored = WidgetData.forecast(RAINY_AFTERNOON, eleven) {
            it.copy(place = it.place.copy(source = LocationSource.GPS), crossCheckSource = WeatherDataSource.OPEN_METEO)
        }
        val now = TestClock.date(12)
        for (fetched in listOf(eleven, TestClock.date(8))) {
            val copy = WidgetData.forecast(SUNNY, fetched) { it.copy(place = it.place.copy(source = LocationSource.LAST_KNOWN, district = null)) }
            assertFalse(WidgetForecast.shouldReplace(stored, copy, now))
            assertEquals(stored.snapshot.copy(place = copy.snapshot.place), WidgetForecast.toStore(stored, copy, now)?.snapshot)
        }
        val newer = WidgetData.forecast(SUNNY, now) { it.copy(place = it.place.copy(source = LocationSource.LAST_KNOWN)) }
        assertEquals(newer, WidgetForecast.toStore(stored, newer, now))
        assertEquals(newer, WidgetForecast.toStore(null, newer, now))
        val elsewhere = WidgetData.forecast(SUNNY, TestClock.date(8), ::moved)
        assertEquals(elsewhere, WidgetForecast.toStore(stored, elsewhere, now))
    }

    /** The phone's clock was a day ahead and is right again: the widget must not sleep until the old date comes. */
    @Test fun aForecastFromTheFutureIsReplaced() {
        val stored = WidgetData.forecast(SUNNY, TestClock.date(11, day = 15))
        val new = WidgetData.forecast(SUNNY, eleven)
        assertTrue(WidgetForecast.shouldReplace(stored, new, eleven))
        assertTrue(WidgetForecast.ownFetchMayReplace(new.snapshot.place, stored, new, eleven))
    }

    @Test fun aLateOwnFetchUndoesNothing() {
        val asked = WidgetData.forecast(SUNNY, eleven)
        val now = TestClock.date(13)
        val new = WidgetData.forecast(SUNNY, now)
        fun may(stored: WidgetForecast?) = WidgetForecast.ownFetchMayReplace(asked.snapshot.place, stored, new, now)
        assertTrue(may(asked))
        assertFalse(may(null), "deleted meanwhile")
        assertFalse(may(WidgetData.forecast(SUNNY, eleven, ::moved)), "another place meanwhile")
        assertFalse(may(WidgetData.forecast(SUNNY, now)), "the app was faster")
    }

    // Refreshing

    @Test fun aRefreshIsDueAfter110Minutes() {
        val stored = WidgetData.forecast(SUNNY, eleven)
        val place = stored.snapshot.place
        fun isDue(seconds: Long, place: Place) = WidgetRefresh.isDue(stored, place, eleven.plusSeconds(seconds))
        assertFalse(isDue(0, place))
        assertFalse(isDue(109 * 60, place))
        assertTrue(isDue(110 * 60, place))
        assertTrue(isDue(-1, place), "clock set back")
        assertTrue(WidgetRefresh.isDue(null, place, eleven))

        assertFalse(isDue(60, place.copy(coordinate = Coordinate(40.9912, 29.0288))), "the same ~1 km square")
        assertTrue(isDue(60, place.copy(coordinate = Coordinate(41.02, 29.0288))))
    }

    @Test fun nextReload() {
        val stored = WidgetData.forecast(SUNNY, eleven)
        fun next(now: Instant, failed: Boolean = false) = WidgetRefresh.nextReload(stored, now, failed)
        assertNull(WidgetRefresh.nextReload(null, eleven, fetchFailed = true))
        assertEquals(TestClock.date(13, 30), next(TestClock.date(13), failed = true))
        assertEquals(TestClock.date(12, 50), next(TestClock.date(11, 5)))
        assertEquals(TestClock.date(13), next(TestClock.date(12, 45)))
    }
}
