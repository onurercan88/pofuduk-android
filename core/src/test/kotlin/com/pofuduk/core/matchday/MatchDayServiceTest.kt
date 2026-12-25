package com.pofuduk.core.matchday

import com.pofuduk.core.StubHttpClient
import com.pofuduk.core.matchday.MatchDayTestData.fixture
import com.pofuduk.core.matchday.MatchDayTestData.utc
import com.pofuduk.core.model.CurrentWeather
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.Place
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.networkError
import com.pofuduk.core.provider.WeatherError
import com.pofuduk.core.provider.WeatherException
import com.pofuduk.core.provider.WeatherRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The fixtures Worker's client and the service that puts "Maç günü" together; the twin of the iOS `MatchDayServiceTests`. */
class MatchDayServiceTest {
    /** Holds a request until the test lets it go on. */
    private class Gate {
        val arrival = CompletableDeferred<Unit>()
        val open = CompletableDeferred<Unit>()
    }

    /** A clock the test moves. */
    private class Clock(iso: String) {
        var now: Instant = utc(iso)
        fun forward(seconds: Long) {
            now = now.plusSeconds(seconds)
        }
    }

    private class FakeMatches(var answer: Result<NextMatchResponse>) : NextMatchProvider {
        /** The next request waits here and then gets the answer that was set when it was made. */
        var gate: Gate? = null
        val asked = mutableListOf<String>()

        override suspend fun nextMatch(clubId: String): NextMatchResponse {
            asked += clubId
            val answer = answer
            val gate = gate
            this.gate = null
            if (gate != null) {
                gate.arrival.complete(Unit)
                withContext(NonCancellable) { gate.open.await() } // the app's HTTP client does not notice a cancellation either
            }
            return answer.getOrThrow()
        }
    }

    private class FakeWeather : WeatherRepository {
        var error: Exception? = null
        val asked = mutableListOf<Pair<Place, Boolean>>()

        override suspend fun snapshot(place: Place, forceRefresh: Boolean): WeatherSnapshot {
            asked += place to forceRefresh
            error?.let { throw it }
            val start = utc("2026-12-22T00:00:00Z")
            return WeatherSnapshot(
                place, CurrentWeather(start, 18.0, 18.0, WeatherCondition.CLOUDY, humidity = 50, windSpeedKmh = 5.0),
                (0 until 72).map { HourlyForecast(start.plusSeconds(it * 3600L), 18.0, condition = WeatherCondition.CLOUDY) },
                emptyList(), WeatherDataSource.OPEN_METEO, start, start.plusSeconds(30 * 86_400L),
            )
        }
    }

    private class FakePast(private val clock: Clock) : PastWeatherProvider {
        var error: Exception? = null
        var dayCount = 5
        val asked = mutableListOf<Place>()

        override suspend fun pastDays(place: Place): PastWeather {
            asked += place
            error?.let { throw it }
            val first = clock.now.minusSeconds(6 * 86_400L)
            return PastWeather(
                (0 until dayCount).map { DailyForecast(first.plusSeconds(it * 86_400L), 5.0, 10.0, WeatherCondition.CLOUDY, precipitationSumMm = 0.0) },
                clock.now,
            )
        }
    }

    private val istanbul = ZoneId.of("Europe/Istanbul")
    private val club = MatchDayTestData.fenerbahce
    private val galatasaray = MatchDayTestData.galatasaray
    private val tomorrow = fixture(kickoff = utc("2026-12-23T17:00:00Z"))

    private fun answer(match: MatchFixture?, club: String = "fenerbahce") = NextMatchResponse(club, utc("2026-12-22T06:00:00Z"), match)

    private fun failure(error: MatchDayError) = Result.failure<NextMatchResponse>(MatchDayFailure(error))

    private inner class Setup(match: MatchFixture?) {
        val clock = Clock("2026-12-22T09:00:00Z")
        val matches = FakeMatches(Result.success(answer(match)))
        val weather = FakeWeather()
        val past = FakePast(clock)
        val service = MatchDayService(matches, weather, past, { MatchDayTestData.catalog }, now = { clock.now })

        suspend fun report(club: Club = this@MatchDayServiceTest.club, forceRefresh: Boolean = false) = service.report(club, istanbul, forceRefresh)
        suspend fun error(): MatchDayError = assertFailsWith<MatchDayFailure> { report() }.error
        val counts get() = listOf(matches.asked.size, past.asked.size)
    }

    // Service

    @Test
    fun `a report has the match, the forecast at the ground and the last days`() = runTest {
        val t = Setup(tomorrow)
        val report = t.report()
        assertEquals(listOf("fenerbahce"), t.matches.asked)
        assertEquals(listOf("Recep Tayyip Erdoğan Stadyumu"), t.weather.asked.map { it.first.name })
        assertEquals(t.weather.asked.map { it.first }, t.past.asked)
        assertEquals(4, report.facts.hours.size)
        assertEquals(5, report.facts.past?.days?.size)
        assertEquals(
            listOf(
                "Sıradaki Süper Lig maçı Kasımpaşa ile Fenerbahçe arasında.", "Maç yarın, başlama saati 20.00.",
                "Fenerbahçe deplasmanda, stat Recep Tayyip Erdoğan Stadyumu.", "Maç saatinde hava bulutlu, sıcaklık 18 derece.",
                "Maç sırasında yağış beklenmiyor.", "Futbol için güzel bir hava görünüyor.",
                "Stadın çevresinde son 5 gün yağışsız geçti, gündüz en yüksek sıcaklık 10 derece civarındaydı.",
            ),
            report.briefing.sentences,
        )
    }

    @Test
    fun `the match is asked once per hour and the last days once per day`() = runTest {
        val t = Setup(tomorrow)
        t.report()
        t.clock.forward(3599)
        t.report()
        assertEquals(listOf(1, 1), t.counts)
        t.clock.forward(1)
        t.report()
        assertEquals(listOf(2, 1), t.counts)
        t.clock.now = utc("2026-12-22T21:00:00Z") // midnight at the ground
        t.report()
        assertEquals(listOf(3, 2), t.counts)
    }

    @Test
    fun `refreshing asks again and tells the weather source so`() = runTest {
        val t = Setup(tomorrow)
        t.report()
        t.report(forceRefresh = true)
        assertEquals(2, t.matches.asked.size)
        assertEquals(listOf(false, true), t.weather.asked.map { it.second })
    }

    @Test
    fun `another club and clearing forget the old match`() = runTest {
        val t = Setup(tomorrow)
        t.report()
        t.matches.answer = Result.success(answer(null, "galatasaray"))
        assertNull(t.report(galatasaray).facts.fixture)
        assertEquals(listOf("fenerbahce", "galatasaray"), t.matches.asked)
        t.service.clear()
        t.report(galatasaray)
        assertEquals(3, t.matches.asked.size)
    }

    @Test
    fun `without a connection the last answer is shown for a day`() = runTest {
        val t = Setup(tomorrow)
        t.report()
        t.clock.forward(5 * 3600L)
        for (error in listOf(MatchDayError.NETWORK, MatchDayError.NOT_READY)) {
            t.matches.answer = failure(error)
            assertEquals(tomorrow, t.report().facts.fixture)
        }
        // An answer the app cannot read, or a club the service does not know, is not covered up.
        for (error in listOf(MatchDayError.INVALID_RESPONSE, MatchDayError.UNKNOWN_CLUB)) {
            t.matches.answer = failure(error)
            assertEquals(error, t.error())
        }
        t.clock.forward(19 * 3600L) // a day old
        for (error in listOf(MatchDayError.NETWORK, MatchDayError.NOT_READY)) {
            t.matches.answer = failure(error)
            assertEquals(error, t.error())
        }
    }

    @Test
    fun `a clock set back asks again but does not hide the match`() = runTest {
        val t = Setup(tomorrow)
        t.report()
        t.clock.forward(-120)
        t.matches.answer = failure(MatchDayError.NETWORK)
        assertEquals(tomorrow, t.report().facts.fixture)
        assertEquals(2, t.matches.asked.size)
    }

    /** Starts a report whose request for the match waits at the gate, does [meanwhile], lets it go on: it must end as cancelled. */
    private suspend fun assertCancelled(t: Setup, meanwhile: suspend (Deferred<MatchDayReport>) -> Unit) = supervisorScope {
        val gate = Gate()
        t.matches.gate = gate
        var thrown: Throwable? = null
        val report = async {
            try {
                t.report()
            } catch (e: Throwable) {
                thrown = e
                throw e
            }
        }
        gate.arrival.await()
        meanwhile(report)
        gate.open.complete(Unit)
        assertFailsWith<CancellationException> { report.await() }
        // What the service itself threw: awaiting a cancelled job gives a cancellation in any case.
        assertEquals(true, thrown is CancellationException, "$thrown")
    }

    @Test
    fun `an answer that comes after clearing is not kept`() = runTest {
        val t = Setup(tomorrow)
        assertCancelled(t) { t.service.clear() }
        assertEquals(listOf(0, 0), listOf(t.weather.asked.size, t.past.asked.size))
        t.report()
        assertEquals(listOf("fenerbahce", "fenerbahce"), t.matches.asked)
    }

    @Test
    fun `a late answer about the old club does not push out the new one`() = runTest {
        val t = Setup(tomorrow)
        assertCancelled(t) {
            t.matches.answer = Result.success(answer(tomorrow, "galatasaray"))
            t.report(galatasaray)
        }
        t.report(galatasaray)
        assertEquals(listOf("fenerbahce", "galatasaray"), t.matches.asked)
    }

    @Test
    fun `a cancelled report is a cancellation whatever the request says`() = runTest {
        // The app's HTTP client reports a cancelled request as a network failure.
        for (error in listOf(MatchDayError.NETWORK, MatchDayError.INVALID_RESPONSE)) {
            val t = Setup(tomorrow)
            t.matches.answer = failure(error)
            assertCancelled(t) { it.cancel() }
        }
    }

    @Test
    fun `a match that is over is asked again within the hour`() = runTest {
        val t = Setup(fixture(kickoff = utc("2026-12-22T06:30:00Z")))
        t.report()
        t.clock.forward(1800) // three hours after the kick-off: still "now"
        t.report()
        assertEquals(1, t.matches.asked.size)
        t.clock.forward(1)
        t.matches.answer = Result.success(answer(tomorrow))
        val next = t.report()
        assertEquals(2, t.matches.asked.size)
        assertEquals(tomorrow, next.facts.fixture)
    }

    @Test
    fun `failed weather still names the match`() = runTest {
        val t = Setup(tomorrow)
        t.weather.error = WeatherException(WeatherError.RATE_LIMITED)
        t.past.error = networkError
        val report = t.report()
        assertEquals(WeatherError.RATE_LIMITED, report.facts.forecastError)
        assertNull(report.facts.past)
        assertEquals(5, report.briefing.sentences.size)
        t.weather.error = IOException("timeout")
        assertEquals(WeatherError.NETWORK, t.report().facts.forecastError)
    }

    @Test
    fun `past days that are short of five are asked again`() = runTest {
        val t = Setup(tomorrow)
        t.past.dayCount = 4
        t.report()
        t.report()
        assertEquals(2, t.past.asked.size)
    }

    @Test
    fun `no weather is asked without a match or a ground, and no last days for a match weeks away`() = runTest {
        val matches = listOf(
            null, fixture(home = "Bodø/Glimt", kickoff = utc("2026-12-23T17:00:00Z")), fixture(kickoff = utc("2026-12-22T05:00:00Z")),
        )
        for (match in matches) {
            val t = Setup(match)
            t.report()
            assertEquals(listOf(0, 0), listOf(t.weather.asked.size, t.past.asked.size))
        }
        val far = Setup(fixture(kickoff = utc("2027-01-10T16:00:00Z")))
        val report = far.report()
        assertEquals(listOf(1, 0), listOf(far.weather.asked.size, far.past.asked.size))
        assertNotNull(report.facts.snapshot)
        far.weather.error = WeatherException(WeatherError.RATE_LIMITED)
        val failed = far.report()
        assertEquals(WeatherError.RATE_LIMITED, failed.facts.forecastError)
        assertEquals(report.briefing.sentences, failed.briefing.sentences, "the match has no forecast yet in any case")
    }

    // The Worker's client

    private val json = """
        {"club":"Q6601875","generatedAt":"2026-12-22T06:00:00Z","match":{"id":"m1","uefa":false,"home":"Kasimpasa","away":"Fenerbahce",
         "kickoffUtc":"2026-12-23T17:00:00Z","dateOnly":null,"finished":false}}
    """.trimIndent()

    private fun client(http: StubHttpClient) = WorkerNextMatchProvider(http, "https://fixtures.example.invalid")

    @Test
    fun `asks the Worker for one club and reads the answer`() = runTest {
        val http = StubHttpClient(json)
        val next = client(http).nextMatch("Q6601875")
        assertEquals(listOf("https://fixtures.example.invalid/next?club=Q6601875"), http.requestedUrls)
        assertEquals("Kasimpasa", next.match?.home)
        assertEquals(utc("2026-12-23T17:00:00Z"), next.match?.kickoffUtc)
        runCatching { client(http).nextMatch("manual:bucaspor-1928") }
        assertEquals("https://fixtures.example.invalid/next?club=manual:bucaspor-1928", http.requestedUrls.last())
    }

    @Test
    fun `the Worker's errors are typed`() = runTest {
        suspend fun check(http: StubHttpClient, expected: MatchDayError) =
            assertEquals(expected, assertFailsWith<MatchDayFailure> { client(http).nextMatch("Q6601875") }.error)
        check(StubHttpClient(status = 400), MatchDayError.UNKNOWN_CLUB)
        check(StubHttpClient(status = 429), MatchDayError.NOT_READY)
        for (status in listOf(500, 502, 503, 522)) check(StubHttpClient(status = status), MatchDayError.NOT_READY)
        check(StubHttpClient(status = 404), MatchDayError.INVALID_RESPONSE)
        check(StubHttpClient("<html>"), MatchDayError.INVALID_RESPONSE)
        check(StubHttpClient(json.replace("Q6601875", "Q495299")), MatchDayError.INVALID_RESPONSE)
        check(StubHttpClient(error = networkError), MatchDayError.NETWORK)
        check(StubHttpClient(error = IOException("offline")), MatchDayError.NETWORK)
    }

    @Test
    fun `a cancelled request stays a cancellation`() = runTest {
        assertFailsWith<CancellationException> { client(StubHttpClient(error = CancellationException("cancelled"))).nextMatch("Q6601875") }
    }

    @Test
    fun `every error has its own Turkish sentence`() {
        assertEquals(MatchDayError.entries.size, MatchDayError.entries.map { it.turkishExplanation }.toSet().size)
    }
}
