package com.pofuduk.core.matchday

import com.pofuduk.core.StubHttpClient
import com.pofuduk.core.datetime.LocalTimeParser
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.Place
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.networkError
import com.pofuduk.core.provider.WeatherError
import com.pofuduk.core.provider.WeatherException
import kotlinx.coroutines.test.runTest
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Open-Meteo's `past_days` at a ground; mirrors the iOS `MatchDayPastWeatherTests`. */
class PastWeatherTest {
    private val place = Place(
        name = "Şükrü Saracoğlu Stadyumu", coordinate = Coordinate(40.98768, 29.03692),
        timeZoneIdentifier = "Europe/Istanbul", source = LocationSource.MANUAL,
    )

    /** 22 December 2026, 12.00 in Istanbul. */
    private val now = MatchDayTestData.utc("2026-12-22T09:00:00Z")

    private fun provider(http: StubHttpClient, at: Instant = now) = OpenMeteoPastWeather(http, now = { at })

    private fun day(iso: String): Instant = LocalTimeParser.day(iso, place.timeZone)!!

    private val json = """
        {"timezone":"Europe/Istanbul","daily":{
          "time":["2026-12-17","2026-12-18","2026-12-19","2026-12-20","2026-12-21","2026-12-22"],
          "weather_code":[61,3,0,73,2,95],
          "temperature_2m_max":[11.2,10.1,8.4,3.0,7.7,9.9],
          "temperature_2m_min":[6.0,5.5,2.1,-1.2,1.9,4.0],
          "precipitation_sum":[7.4,0.0,0.0,4.6,null,12.0],
          "wind_speed_10m_max":[31.0,12.0,9.5,28.4,15.0,40.0]}}
    """.trimIndent()

    @Test
    fun `asks for five past days at the rounded ground in its own zone`() = runTest {
        val http = StubHttpClient(json)
        provider(http).pastDays(place)
        assertEquals(
            listOf(
                "https://api.open-meteo.com/v1/forecast?latitude=40.99&longitude=29.04" +
                    "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum,wind_speed_10m_max" +
                    "&timezone=Europe/Istanbul&past_days=5&forecast_days=1&wind_speed_unit=kmh",
            ),
            http.requestedUrls,
        )
    }

    @Test
    fun `gives the five days before today, oldest first`() = runTest {
        val past = provider(StubHttpClient(json)).pastDays(place)
        assertEquals(now, past.retrievedAt)
        assertEquals(
            listOf(
                DailyForecast(day("2026-12-17"), 6.0, 11.2, WeatherCondition.RAIN, precipitationSumMm = 7.4, maxWindKmh = 31.0),
                DailyForecast(day("2026-12-18"), 5.5, 10.1, WeatherCondition.CLOUDY, precipitationSumMm = 0.0, maxWindKmh = 12.0),
                DailyForecast(day("2026-12-19"), 2.1, 8.4, WeatherCondition.CLEAR, precipitationSumMm = 0.0, maxWindKmh = 9.5),
                DailyForecast(day("2026-12-20"), -1.2, 3.0, WeatherCondition.SNOW, precipitationSumMm = 4.6, maxWindKmh = 28.4),
                DailyForecast(day("2026-12-21"), 1.9, 7.7, WeatherCondition.PARTLY_CLOUDY, precipitationSumMm = null, maxWindKmh = 15.0),
            ),
            past.days,
        )
    }

    @Test
    fun `the day of a clock change at midnight still has five days before it`() = runTest {
        // 28 March 2027 has no 00.00 in the Azores; the five days before it start at midnight as usual.
        val ponta = Place(
            name = "Estádio de São Miguel", coordinate = Coordinate(37.76, -25.62), timeZoneIdentifier = "Atlantic/Azores", source = LocationSource.MANUAL,
        )
        val json = """
            {"daily":{"time":["2027-03-23","2027-03-24","2027-03-25","2027-03-26","2027-03-27","2027-03-28"],"weather_code":[0,0,0,0,0,0],
              "temperature_2m_max":[15.0,15.0,15.0,15.0,15.0,15.0],"temperature_2m_min":[9.0,9.0,9.0,9.0,9.0,9.0]}}
        """.trimIndent()
        val past = provider(StubHttpClient(json), MatchDayTestData.utc("2027-03-28T12:00:00Z")).pastDays(ponta)
        assertEquals((23..27).map { MatchDayTestData.utc("2027-03-${it}T01:00:00Z") }, past.days.map { it.date })
    }

    @Test
    fun `today is decided by the ground's clock, not by the answer`() = runTest {
        // 22.30 UTC on the 21st is already 01.30 on the 22nd in Istanbul: the 21st is over.
        val late = provider(StubHttpClient(json), MatchDayTestData.utc("2026-12-21T22:30:00Z")).pastDays(place)
        assertEquals(listOf("2026-12-17", "2026-12-18", "2026-12-19", "2026-12-20", "2026-12-21").map(::day), late.days.map { it.date })
        // An hour before midnight the 21st is still today, and the server has sent one day less than wanted.
        val early = provider(StubHttpClient(json), MatchDayTestData.utc("2026-12-21T20:00:00Z")).pastDays(place)
        assertEquals(listOf("2026-12-17", "2026-12-18", "2026-12-19", "2026-12-20").map(::day), early.days.map { it.date })
        // After midnight the 22nd is over too, and the 17th would be a sixth day.
        val next = provider(StubHttpClient(json), MatchDayTestData.utc("2026-12-22T21:30:00Z")).pastDays(place)
        assertEquals(listOf("2026-12-18", "2026-12-19", "2026-12-20", "2026-12-21", "2026-12-22").map(::day), next.days.map { it.date })
    }

    @Test
    fun `a day without both temperatures or with a broken date is left out and a repeat counts once`() = runTest {
        val json = """
            {"daily":{"time":["2026-12-18","2026-12-19","19 Aralık","2026-12-20","2026-12-20"],"weather_code":[0,0,0,0],
              "temperature_2m_max":[10.0,null,9.0,8.0,1.0],"temperature_2m_min":[1.0,1.0,1.0,2.0,0.0]}}
        """.trimIndent()
        assertEquals(
            listOf(
                DailyForecast(day("2026-12-18"), 1.0, 10.0, WeatherCondition.CLEAR),
                DailyForecast(day("2026-12-20"), 2.0, 8.0, WeatherCondition.CLEAR),
            ),
            provider(StubHttpClient(json)).pastDays(place).days,
        )
    }

    @Test
    fun `errors are typed`() = runTest {
        suspend fun check(http: StubHttpClient, expected: WeatherError) =
            assertEquals(expected, assertFailsWith<WeatherException> { provider(http).pastDays(place) }.error)
        check(StubHttpClient(status = 429), WeatherError.RATE_LIMITED)
        check(StubHttpClient(status = 500), WeatherError.INVALID_RESPONSE)
        check(StubHttpClient("<html>"), WeatherError.INVALID_RESPONSE)
        check(StubHttpClient("{}"), WeatherError.NO_DATA)
        check(StubHttpClient("""{"daily":{"time":["2026-12-22"],"temperature_2m_max":[9.0],"temperature_2m_min":[1.0]}}"""), WeatherError.NO_DATA)
        check(StubHttpClient(error = networkError), WeatherError.NETWORK)
    }
}
