package com.pofuduk.core

import com.pofuduk.core.conversation.ConversationManager
import com.pofuduk.core.conversation.WeatherAnswerEngine
import com.pofuduk.core.data.TurkishProvinces
import com.pofuduk.core.engine.CharacterPersonalityEngine
import com.pofuduk.core.engine.ClothingRecommendationEngine
import com.pofuduk.core.engine.WeatherProviderFallbackEngine
import com.pofuduk.core.engine.WeatherSummaryEngine
import com.pofuduk.core.matchday.KickoffHours
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.Place
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.notification.InMemoryNotificationLog
import com.pofuduk.core.notification.MorningBriefingEngine
import com.pofuduk.core.notification.NotificationCategory
import com.pofuduk.core.notification.NotificationPreferences
import com.pofuduk.core.notification.QuietHours
import com.pofuduk.core.notification.RainNotificationEngine
import com.pofuduk.core.provider.OpenMeteoProvider
import com.pofuduk.core.provider.UrlConnectionHttpClient
import com.pofuduk.core.provider.WeatherError
import com.pofuduk.core.provider.WeatherException
import com.pofuduk.core.provider.WeatherProvider
import com.pofuduk.core.provider.WeatherRepository
import com.pofuduk.core.provider.renewedSnapshot
import com.pofuduk.core.repository.CachedWeatherRepository
import com.pofuduk.core.repository.FileWeatherCacheStore
import com.pofuduk.core.repository.InMemoryWeatherCacheStore
import com.pofuduk.core.speech.PlaybackStatus
import com.pofuduk.core.speech.SubtitleTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.nio.file.Files
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Always fails with [error] (stands in for providers that are not shipped on Android yet). */
private class FailingProvider(private val error: WeatherError, override val source: WeatherDataSource = WeatherDataSource.WEATHER_API) : WeatherProvider {
    override val maxForecastDays = 3
    override suspend fun fetchSnapshot(place: Place): WeatherSnapshot = throw WeatherException(error)
}

class OpenMeteoProviderTest {
    private val place = MockWeatherData.istanbul
    private val now = TestClock.date(9, 20)

    @Test fun mapsCurrentHourlyDailyInLocalTime() = runTest {
        val snap = OpenMeteoProvider(StubHttpClient(Fixtures.OPEN_METEO), now = { now }).fetchSnapshot(place)
        assertEquals(WeatherDataSource.OPEN_METEO, snap.source)
        assertEquals(18.4, snap.current.temperature)
        assertEquals(WeatherCondition.PARTLY_CLOUDY, snap.current.condition)
        assertEquals(2.5, snap.current.uvIndex, "Current UV comes from the current hour")
        assertEquals(listOf(9, 10, 14).map { TestClock.date(it) }, snap.hourly.map { it.time }, "11.00 and 15.00 have no next stamp")
        assertEquals(21.5, snap.hourly[2].temperature)
        assertEquals(75, snap.hourly[2].precipitationProbability)
        assertEquals(WeatherCondition.RAIN, snap.hourly[2].condition)
        assertNull(snap.hourly[2].uvIndex)
        assertEquals(TestClock.date(0), snap.daily.first().date)
        assertEquals(TestClock.date(16, 52), snap.daily.first().sunset)
        assertEquals(now.plusSeconds(1800), snap.expiresAt)
    }

    @Test fun hoursBeyondAClockChangeKeepTheOffsetOfTheAnswer() = runTest {
        // Asked on 25 March 2027, answered with London's winter offset; summer time starts on the 28th. The stamp 19:00
        // of 1 April is 19:00 UTC (20.00 on London's clocks); the day is still London's own day.
        val json = """
            {"utc_offset_seconds":0,
             "current":{"time":"2027-03-25T09:00","temperature_2m":9.0,"weather_code":3},
             "hourly":{"time":["2027-04-01T19:00","2027-04-01T20:00"],"temperature_2m":[11.0,10.0],"weather_code":[3,61]},
             "daily":{"time":["2027-04-01"],"weather_code":[61],"temperature_2m_max":[12.0],"temperature_2m_min":[5.0],
                      "sunrise":["2027-04-01T05:36"],"sunset":["2027-04-01T18:33"]}}
        """.trimIndent()
        val london = Place(name = "Emirates Stadium", coordinate = Coordinate(51.55, -0.11), timeZoneIdentifier = "Europe/London", source = LocationSource.MANUAL)
        val snap = OpenMeteoProvider(StubHttpClient(json)).fetchSnapshot(london)
        assertEquals(listOf(Instant.parse("2027-04-01T19:00:00Z")), snap.hourly.map { it.time })
        assertEquals(listOf(Instant.parse("2027-03-31T23:00:00Z")), snap.daily.map { it.date })
        assertEquals(Instant.parse("2027-04-01T05:36:00Z"), snap.daily.first().sunrise)
        assertEquals(Instant.parse("2027-04-01T18:33:00Z"), snap.daily.first().sunset)
    }

    // Values that belong to the hour before their stamp

    @Test fun rainChanceGustsAndUVBelongToTheHourBeforeTheirStamp() = runTest {
        val json = """
            {"utc_offset_seconds":10800,"current":{"time":"2026-12-22T20:15","temperature_2m":18.0,"weather_code":3},
             "hourly":{"time":["2026-12-22T20:00","2026-12-22T21:00","2026-12-22T22:00","2026-12-22T23:00"],
                       "temperature_2m":[18.0,17.0,16.0,15.0],"apparent_temperature":[17.5,16.5,15.5,14.5],
                       "precipitation":[1.5,0.0,6.0,0.0],"precipitation_probability":[80,5,95,10],"weather_code":[61,3,63,45],
                       "wind_speed_10m":[10,20,30,40],"wind_gusts_10m":[15,25,60,45],"uv_index":[4.0,3.0,2.0,1.0]}}
        """.trimIndent()
        val hours = OpenMeteoProvider(StubHttpClient(json)).fetchSnapshot(place).hourly
        fun at(hour: Int) = Instant.parse("2026-12-22T${hour - 3}:00:00Z")
        assertEquals(
            listOf(
                // The rain stamped 20.00 fell before 20.00; the sky at 21.00 is all that is known of this hour.
                HourlyForecast(at(20), 18.0, 17.5, WeatherCondition.CLOUDY, 5, 0.0, 10.0, 25.0, 3.0),
                HourlyForecast(at(21), 17.0, 16.5, WeatherCondition.RAIN, 95, 6.0, 20.0, 60.0, 2.0),
                HourlyForecast(at(22), 16.0, 15.5, WeatherCondition.FOG, 10, 0.0, 30.0, 45.0, 1.0),
            ),
            hours,
        )
        // A match from 20.00 to 22.00 has that rain.
        val match = KickoffHours.during(hours, kickoff = at(20), now = at(18))
        assertEquals(listOf(0.0, 6.0), match.map { it.precipitationMm })
    }

    @Test fun rainThatEndedOnTheHourIsNotSaidToGoOnUntilTheNextRain() = runTest {
        // Rain from 13.00 to 14.00 and from 16.00 to 18.00; "now" (14.05) is the reading of 13.45 to 14.00.
        val json = """
            {"utc_offset_seconds":10800,"current":{"time":"2026-11-14T14:00","temperature_2m":12.0,"weather_code":61,"precipitation":0.4},
             "hourly":{"time":["2026-11-14T13:00","2026-11-14T14:00","2026-11-14T15:00","2026-11-14T16:00","2026-11-14T17:00","2026-11-14T18:00","2026-11-14T19:00"],
                       "temperature_2m":[12,12,12,12,12,12,12],"precipitation":[0,1.5,0,0,1.2,1.2,0],
                       "precipitation_probability":[5,90,5,5,80,80,5],"weather_code":[3,61,3,3,61,61,3]}}
        """.trimIndent()
        val snap = OpenMeteoProvider(StubHttpClient(json)).fetchSnapshot(place)
        val text = CharacterPersonalityEngine().briefing(WeatherSummaryEngine().analyze(snap, TestClock.date(14, 5))).fullText
        assertTrue(text.contains("Şu anki yağmur ara verebilir; saat 16.00 civarında yeniden başlaması bekleniyor"), text)
        assertFalse(text.contains("saat daha sürebilir"), text)
    }

    @Test fun theCodeOfAnHour() {
        assertEquals(2, OpenMeteoProvider.hourCode(start = 2, end = 3), "the sky at the start")
        assertEquals(45, OpenMeteoProvider.hourCode(start = 45, end = 0))
        assertEquals(51, OpenMeteoProvider.hourCode(start = 2, end = 51))
        assertEquals(61, OpenMeteoProvider.hourCode(start = 95, end = 61))
        assertEquals(1, OpenMeteoProvider.hourCode(start = 63, end = 1))
        assertNull(OpenMeteoProvider.hourCode(start = 63, end = null))
        assertEquals(2, OpenMeteoProvider.hourCode(start = null, end = 2))
        assertEquals(2, OpenMeteoProvider.hourCode(start = 2, end = null))
    }

    private class Wet(val mm: Double?, val chance: Int, val code: Int)

    /**
     * [days] whole days from 00:00 of [first], cloudy and dry but for [wet] (by stamp), with daily values formed as
     * Open-Meteo forms them: from the stamps 00:00 to 23:00 (checked with live answers on 2026-12-22).
     */
    private fun answer(first: String, wet: Map<String, Wet> = emptyMap(), days: Int = 11, offset: Int = 10_800): String {
        val start = LocalDate.parse(first).atStartOfDay()
        val stamps = (0 until days * 24L).map { start.plusHours(it).toString() } // "2026-12-22T00:00"
        val hours = stamps.map { wet[it] ?: Wet(0.0, 10, 3) }
        val byDay = hours.chunked(24)
        fun text(values: List<String>) = values.joinToString(",", "[", "]") { "\"$it\"" }
        return """
            {"utc_offset_seconds":$offset,"current":{"time":"${first}T09:15","temperature_2m":9.0,"weather_code":3},
             "hourly":{"time":${text(stamps)},"temperature_2m":${stamps.map { 9.0 }},"precipitation":${hours.map { it.mm }},
                       "precipitation_probability":${hours.map { it.chance }},"weather_code":${hours.map { it.code }}},
             "daily":{"time":${text(stamps.chunked(24).map { it.first().take(10) })},
                      "temperature_2m_max":${byDay.map { 12.0 }},"temperature_2m_min":${byDay.map { 5.0 }},
                      "precipitation_sum":${byDay.map { day -> day.sumOf { it.mm ?: 0.0 } }},
                      "precipitation_probability_max":${byDay.map { day -> day.maxOf { it.chance } }},
                      "weather_code":${byDay.map { day -> day.maxOf { it.code } }}}}
        """.trimIndent()
    }

    @Test fun theTenthDayIsCompleteAndTheEleventhIsNotShown() = runTest {
        val http = StubHttpClient(answer("2026-12-22", mapOf("2027-01-01T00:00" to Wet(2.5, 85, 61))))
        val snap = OpenMeteoProvider(http).fetchSnapshot(place)
        assertTrue(http.requestedUrls[0].contains("forecast_days=11"), http.requestedUrls[0])
        assertEquals(10, snap.daily.size)
        assertEquals(240, snap.hourly.size)
        // 31 December, 23.00: its rain is stamped with the midnight after it.
        assertEquals(
            HourlyForecast(
                Instant.parse("2026-12-31T20:00:00Z"), 9.0, condition = WeatherCondition.RAIN, precipitationProbability = 85, precipitationMm = 2.5,
            ),
            snap.hourly.last(),
        )
        assertEquals(2.5, snap.daily.last().precipitationSumMm)
    }

    @Test fun aDayHasTheRainOfItsOwnHours() = runTest {
        // Rain from 23.00 to midnight on the 22nd: the source's daily values give it to the 23rd.
        val wet = mapOf("2026-12-22T00:00" to Wet(3.0, 90, 63), "2026-12-23T00:00" to Wet(4.2, 80, 65), "2026-12-24T05:00" to Wet(null, 60, 61))
        val daily = OpenMeteoProvider(StubHttpClient(answer("2026-12-22", wet))).fetchSnapshot(place).daily
        assertEquals(listOf<Double?>(4.2, 0.0), daily.take(2).map { it.precipitationSumMm })
        assertEquals(listOf<Int?>(80, 10), daily.take(2).map { it.precipitationProbability })
        assertEquals(listOf(WeatherCondition.HEAVY_RAIN, WeatherCondition.CLOUDY), daily.take(2).map { it.condition })
        // An hour without an amount: the day keeps the source's sum, its chance and code are known.
        assertEquals(0.0, daily[2].precipitationSumMm)
        assertEquals(60, daily[2].precipitationProbability)
        assertEquals(WeatherCondition.RAIN, daily[2].condition)
    }

    @Test fun daysBeyondAClockChangeAreComplete() = runTest {
        // Berlin on 26 October 2027 (summer time, +2 h for the whole answer); the clocks go back on the 31st.
        val berlin = Place(name = "Berlin", coordinate = Coordinate(52.52, 13.4), timeZoneIdentifier = "Europe/Berlin", source = LocationSource.MANUAL)
        // Stamped 01:00 on 5 November = 23:00Z on the 4th = midnight in Berlin: the last hour of the 4th.
        val json = answer("2027-10-26", mapOf("2027-11-05T01:00" to Wet(1.2, 70, 61)), offset = 7200)
        val snap = OpenMeteoProvider(StubHttpClient(json)).fetchSnapshot(berlin)
        assertEquals(241, snap.hourly.size, "the 31st has 25 hours")
        assertEquals(Instant.parse("2027-11-04T22:00:00Z"), snap.hourly.last().time)
        assertEquals(Instant.parse("2027-11-03T23:00:00Z"), snap.daily.last().date)
        assertEquals(1.2, snap.daily.last().precipitationSumMm)
        assertEquals(WeatherCondition.RAIN, snap.daily.last().condition)
    }

    @Test fun requestUsesPlaceTimeZoneAndNoKey() = runTest {
        val http = StubHttpClient(Fixtures.OPEN_METEO)
        OpenMeteoProvider(http).fetchSnapshot(place)
        val url = http.requestedUrls.first()
        assertTrue(url.contains("timezone=Europe/Istanbul"), url)
        assertTrue(url.contains("latitude=40.99"), url)
        assertTrue(!url.contains("key", ignoreCase = true), url)
    }

    @Test fun theRequestCarriesNoMoreThanTwoDecimalsOfTheLocation() = runTest {
        // A fix of a few metres: only about a kilometre leaves the device (three decimals count as a precise location).
        val precise = place.copy(coordinate = place.coordinate.copy(latitude = 41.012345, longitude = 28.976543))
        val http = StubHttpClient(Fixtures.OPEN_METEO)
        OpenMeteoProvider(http).fetchSnapshot(precise)
        val url = http.requestedUrls.first()
        assertTrue(url.contains("latitude=41.01&longitude=28.98"), url)
        assertTrue(!url.contains("41.012") && !url.contains("28.976"), url)
    }

    @Test fun httpErrorsMap() = runTest {
        suspend fun assertThrows(http: StubHttpClient, expected: WeatherError) {
            val e = assertFailsWith<WeatherException> { OpenMeteoProvider(http).fetchSnapshot(place) }
            assertEquals(expected, e.error)
        }
        assertThrows(StubHttpClient(status = 429), WeatherError.RATE_LIMITED)
        assertThrows(StubHttpClient(status = 500), WeatherError.INVALID_RESPONSE)
        assertThrows(StubHttpClient("not json"), WeatherError.INVALID_RESPONSE)
        assertThrows(StubHttpClient("{}"), WeatherError.NO_DATA)
    }

    @Test fun wmoCodes() {
        assertEquals(WeatherCondition.HEAVY_RAIN, OpenMeteoProvider.condition(65))
        assertEquals(WeatherCondition.THUNDERSTORM, OpenMeteoProvider.condition(95))
        assertEquals(WeatherCondition.SNOW, OpenMeteoProvider.condition(75))
        assertEquals(WeatherCondition.FOG, OpenMeteoProvider.condition(45))
    }
}

class FallbackAndCacheTest {
    private val place = MockWeatherData.istanbul
    private val now = TestClock.date(9)

    private fun openMeteo(http: StubHttpClient, at: Instant) = OpenMeteoProvider(http, now = { at })

    @Test fun fallbackUsesSecondProviderWhenFirstFails() = runTest {
        val outcome = WeatherProviderFallbackEngine(listOf(FailingProvider(WeatherError.NETWORK), openMeteo(StubHttpClient(Fixtures.OPEN_METEO), now))).fetch(place)
        assertEquals(WeatherDataSource.OPEN_METEO, outcome.snapshot.source)
        assertEquals(1, outcome.failures.size)
    }

    @Test fun allProvidersFailingThrowsMostInformativeError() = runTest {
        val e = assertFailsWith<WeatherException> {
            WeatherProviderFallbackEngine(listOf(FailingProvider(WeatherError.RATE_LIMITED), openMeteo(StubHttpClient(error = networkError), now))).fetch(place)
        }
        assertEquals(WeatherError.RATE_LIMITED, e.error)
    }

    @Test fun freshCacheAvoidsNetwork() = runTest {
        val http = StubHttpClient(Fixtures.OPEN_METEO)
        val repo = CachedWeatherRepository(WeatherProviderFallbackEngine(listOf(openMeteo(http, now))), InMemoryWeatherCacheStore(), now = { now })
        repo.snapshot(place, false)
        repo.snapshot(place, false)
        assertEquals(1, http.requestedUrls.size)
    }

    /** The cache answers for half an hour, but opening the app asks for a newer forecast after ten minutes, and only once. */
    @Test fun openingTheAppRenewsAForecastOfTenMinutes() = runTest {
        val cache = InMemoryWeatherCacheStore()
        fun repository(http: StubHttpClient, later: Instant) =
            CachedWeatherRepository(WeatherProviderFallbackEngine(listOf(openMeteo(http, later))), cache, now = { later })
        suspend fun opened(http: StubHttpClient, minutes: Long, forceRefresh: Boolean = false): Long {
            val later = now.plusSeconds(minutes * 60)
            return Duration.between(now, repository(http, later).renewedSnapshot(place, forceRefresh, later).retrievedAt).toMinutes()
        }
        val online = StubHttpClient(Fixtures.OPEN_METEO)
        val offline = StubHttpClient(error = networkError)
        assertEquals(0, opened(online, minutes = 0))
        assertEquals(0, opened(online, minutes = 9))
        assertEquals(1, online.requestedUrls.size, "nine minutes are new enough")

        assertEquals(0, opened(offline, minutes = 10), "no connection: the old one is still current")
        assertEquals(now, repository(online, now.plusSeconds(600)).snapshot(place, false).retrievedAt)
        assertEquals(1, online.requestedUrls.size, "a question is answered from the cache")
        assertEquals(10, opened(online, minutes = 10))
        assertEquals(2, online.requestedUrls.size)
        assertEquals(11, opened(online, minutes = 11, forceRefresh = true))
        assertEquals(3, online.requestedUrls.size)

        val before = offline.requestedUrls.size
        assertEquals(11, opened(offline, minutes = 50), "marked as old")
        assertEquals(before + 1, offline.requestedUrls.size, "not asked twice")
    }

    /** Connected, but nothing answers: an empty screen shows the forecast of the cache after a moment. */
    @Test fun aRenewalThatDoesNotAnswerIsNotWaitedFor() = runBlocking {
        val cached = MockWeatherData.snapshot(MockWeatherData.Scenario.SUNNY, now, place)
        val silent = object : WeatherRepository {
            override suspend fun snapshot(place: Place, forceRefresh: Boolean): WeatherSnapshot {
                if (forceRefresh) withContext(Dispatchers.IO) { Thread.sleep(3_000) } // as a request: it does not react to being cancelled
                return cached
            }
        }
        val started = System.nanoTime()
        assertEquals(cached, silent.renewedSnapshot(place, now = now.plusSeconds(720), patienceMillis = 50))
        assertTrue(System.nanoTime() - started < 2_000_000_000)
    }

    /** The saved copy has none of the rain that the second forecast added to the one on screen. */
    @Test fun aForecastIsKeptInsteadOfItsSavedCopy() {
        val found = place.copy(source = LocationSource.GPS)
        val lastKnown = place.copy(source = LocationSource.LAST_KNOWN)
        val saved = MockWeatherData.snapshot(MockWeatherData.Scenario.SUNNY, now, lastKnown)
        val shown = saved.copy(crossCheckSource = WeatherDataSource.OPEN_METEO)
        assertEquals(shown, shown.keptInsteadOf(saved))
        assertEquals(shown.copy(place = found), shown.keptInsteadOf(saved.copy(place = found)), "the place was found this time")
        assertEquals(shown.copy(place = found), shown.copy(place = found).keptInsteadOf(saved), "a fix that failed does not spoil it")

        assertNull(shown.keptInsteadOf(saved.copy(place = TurkishProvinces.search("Bursa")[0].place)), "another place")
        assertNull(shown.keptInsteadOf(saved.copy(retrievedAt = now.plusSeconds(1))), "newer")
    }

    @Test fun staleCacheIsReturnedMarkedStaleWhenOffline() = runTest {
        val cache = InMemoryWeatherCacheStore()
        CachedWeatherRepository(WeatherProviderFallbackEngine(listOf(openMeteo(StubHttpClient(Fixtures.OPEN_METEO), now))), cache, now = { now })
            .snapshot(place, false)
        val later = now.plusSeconds(2 * 3600)
        val offline = CachedWeatherRepository(WeatherProviderFallbackEngine(listOf(openMeteo(StubHttpClient(error = networkError), later))), cache, now = { later })
        val snap = offline.snapshot(place, false)
        assertTrue(snap.isStale(later), "Old data must stay flagged as stale")
        val a = WeatherSummaryEngine().analyze(snap, later)
        assertTrue(CharacterPersonalityEngine().briefing(a).fullText.contains("güncel olmayabilir"))
    }

    @Test fun tooOldCacheIsNotUsed() = runTest {
        val cache = InMemoryWeatherCacheStore()
        CachedWeatherRepository(WeatherProviderFallbackEngine(listOf(openMeteo(StubHttpClient(Fixtures.OPEN_METEO), now))), cache, now = { now })
            .snapshot(place, false)
        val muchLater = now.plusSeconds(7 * 3600)
        val offline = CachedWeatherRepository(WeatherProviderFallbackEngine(listOf(openMeteo(StubHttpClient(error = networkError), muchLater))), cache, now = { muchLater })
        assertEquals(WeatherError.NETWORK, assertFailsWith<WeatherException> { offline.snapshot(place, false) }.error)
    }

    /** A question during the load of the same place: its own request fails, but the load has saved the forecast by then. */
    @Test fun failedRequestUsesTheForecastSavedMeanwhile() = runTest {
        var requests = 0
        val provider = object : WeatherProvider {
            override val source = WeatherDataSource.OPEN_METEO
            override val maxForecastDays = 3
            override suspend fun fetchSnapshot(place: Place): WeatherSnapshot {
                if (requests++ == 0) {
                    delay(1_000)
                    return MockWeatherData.snapshot(MockWeatherData.Scenario.SUNNY, now, place)
                }
                delay(5_000)
                throw networkError
            }
        }
        val repo = CachedWeatherRepository(WeatherProviderFallbackEngine(listOf(provider)), InMemoryWeatherCacheStore(), now = { now })
        val load = async { repo.snapshot(place, false) }
        val question = async { runCatching { repo.snapshot(place, false) } }
        assertEquals(load.await(), question.await().getOrNull())
        assertEquals(2, requests)
    }

    @Test fun cacheFromTheFutureIsNotFresh() = runTest {
        // Stored when the device clock was 16 h ahead; the clock is now back to normal.
        val cache = InMemoryWeatherCacheStore()
        val future = now.plusSeconds(16 * 3600)
        CachedWeatherRepository(WeatherProviderFallbackEngine(listOf(openMeteo(StubHttpClient(Fixtures.OPEN_METEO), future))), cache, now = { future })
            .snapshot(place, false)
        val http = StubHttpClient(Fixtures.OPEN_METEO)
        val snap = CachedWeatherRepository(WeatherProviderFallbackEngine(listOf(openMeteo(http, now))), cache, now = { now }).snapshot(place, false)
        assertEquals(1, http.requestedUrls.size, "Must refetch")
        assertEquals(now, snap.retrievedAt)
        // Offline: a future-dated entry is not offered as a stale fallback either.
        val offline = CachedWeatherRepository(WeatherProviderFallbackEngine(listOf(openMeteo(StubHttpClient(error = networkError), now))),
            InMemoryWeatherCacheStore().also { c -> c.save(snap.copy(retrievedAt = future), CachedWeatherRepository.key(place)) }, now = { now })
        assertEquals(WeatherError.NETWORK, assertFailsWith<WeatherException> { offline.snapshot(place, false) }.error)
    }

    @Test fun fileCacheRoundTrip() = runTest {
        val dir = Files.createTempDirectory("pofuduk-cache").toFile()
        val store = FileWeatherCacheStore(dir)
        val snap = MockWeatherData.snapshot(MockWeatherData.Scenario.SUNNY, now)
        store.save(snap, "k")
        assertEquals(snap, store.load("k"))
        store.removeAll()
        assertNull(store.load("k"))
        dir.deleteRecursively()
    }
}

/** End-to-end pipelines with deterministic fixtures (no live network). */
class IntegrationTest {
    private val now = TestClock.date(9, 20)
    private val place = TurkishProvinces.search("İstanbul")[0].place

    @Test fun providerToSpokenBriefingWithMatchingSubtitles() = runTest {
        val repo = CachedWeatherRepository(
            WeatherProviderFallbackEngine(listOf(FailingProvider(WeatherError.NETWORK), OpenMeteoProvider(StubHttpClient(Fixtures.OPEN_METEO), now = { now }))),
            InMemoryWeatherCacheStore(), now = { now },
        )
        val snapshot = repo.snapshot(place, false)
        assertEquals(WeatherDataSource.OPEN_METEO, snapshot.source, "Fell back to the second provider")

        val analysis = WeatherSummaryEngine().analyze(snapshot, now)
        val clothing = ClothingRecommendationEngine().recommend(snapshot, now = now)
        val briefing = CharacterPersonalityEngine().briefing(analysis, clothing = clothing)
        assertTrue(briefing.fullText.contains("İstanbul'da şu an 18 derece"), briefing.fullText)
        assertTrue(briefing.fullText.contains("Saat 14.00 civarında yağmur"), briefing.fullText)

        var track = SubtitleTrack.load(briefing.sentences)
        for (i in briefing.sentences.indices) track = track.didStart(i).didFinish(i)
        assertEquals(briefing.sentences, track.spokenSentences, "Subtitles equal spoken text")
        assertEquals(PlaybackStatus.FINISHED, track.status)
    }

    @Test fun conversationOverOpenMeteoFixture() = runTest {
        val snapshot = OpenMeteoProvider(StubHttpClient(Fixtures.OPEN_METEO), now = { now }).fetchSnapshot(place)
        val answer = WeatherAnswerEngine().answer(ConversationManager().interpret("Bugün şemsiye gerekir mi?", now), snapshot, now)
        assertTrue(answer.fullText.startsWith("Evet, şemsiye almanı öneririm."), answer.fullText)
        assertTrue(answer.fullText.contains("Saat 14.00 ile 15.00 arasında şemsiye"), answer.fullText)
        assertFalse(answer.fullText.contains("kuvvetli"), "3.1 mm/h → moderate: no heavy rain warning")
    }

    @Test fun forecastToNotificationsToMorningBriefing() = runTest {
        val snapshot = OpenMeteoProvider(StubHttpClient(Fixtures.OPEN_METEO), now = { now }).fetchSnapshot(place)
        val prefs = NotificationPreferences(isEnabled = true, quietHours = QuietHours(enabled = false))
        val plan = RainNotificationEngine().plan(snapshot, preferences = prefs, log = InMemoryNotificationLog(), now = now)
        assertEquals(NotificationCategory.RAIN_SOON, plan.firstOrNull()?.category)
        assertEquals(TestClock.date(13, 30), plan.firstOrNull()?.fireDate)

        val morning = MorningBriefingEngine().briefing(snapshot, WeatherSummaryEngine().analyze(snapshot, now), clothing = null, now = now)
        assertEquals("Günaydın!", morning.sentences.first())
    }

    /** Opt-in live check of the real provider: POFUDUK_LIVE_TESTS=1. Skipped in normal runs. */
    @Test fun liveOpenMeteo() = runTest {
        assumeTrue(System.getenv("POFUDUK_LIVE_TESTS") == "1", "Live network tests are opt-in (POFUDUK_LIVE_TESTS=1).")
        val snapshot = OpenMeteoProvider(UrlConnectionHttpClient()).fetchSnapshot(place)
        assertTrue(snapshot.hourly.size >= 72)
        assertTrue(snapshot.daily.size >= 3)
    }
}
