package com.pofuduk.core.matchday

import com.pofuduk.core.matchday.MatchDayTestData.fenerbahce
import com.pofuduk.core.matchday.MatchDayTestData.galatasaray
import com.pofuduk.core.matchday.MatchDayTestData.utc
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.model.Place
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.provider.WeatherError
import com.pofuduk.core.provider.WeatherException
import com.pofuduk.core.provider.WeatherRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** What the card and the screen show while a report is on its way; the cases of the iOS `MatchDayViewModelTests`. */
class MatchDayControllerTest {
    private val now = utc("2026-12-22T09:00:00Z")

    private class Setup(scope: TestScope, private val now: java.time.Instant) : NextMatchProvider {
        val asked = ArrayList<String>()
        var error: MatchDayError? = null

        /** A club in here waits until its gate is opened. */
        val gates = HashMap<String, CompletableDeferred<Unit>>()
        private val kickoff = now.plusSeconds(86_400L)
        private val weather = object : WeatherRepository {
            override suspend fun snapshot(place: Place, forceRefresh: Boolean): WeatherSnapshot =
                MockWeatherData.snapshot(MockWeatherData.Scenario.SUNNY, now, place)
        }
        private val past = object : PastWeatherProvider {
            override suspend fun pastDays(place: Place): PastWeather = throw WeatherException(WeatherError.NO_DATA)
        }
        /** Sample data on or off gives another service, with nothing cached. */
        fun newService() = MatchDayService(this, weather, past, { MatchDayTestData.catalog }, now = { now })
        var service = newService()
        var offered = true
        val controller = MatchDayController(scope, { service.takeIf { offered } }, EmptyCoroutineContext)
        val shown get() = (controller.state.value as? MatchDayState.Loaded)?.report

        override suspend fun nextMatch(clubId: String): NextMatchResponse {
            asked += clubId
            gates[clubId]?.await()
            error?.let { throw MatchDayFailure(it) }
            return NextMatchResponse(clubId, kickoff, MatchFixture(id = "t", home = MatchDayTestData.catalog.club(clubId)!!.name, away = "Rakip", kickoffUtc = kickoff))
        }
    }

    @Test
    fun `nothing is asked without a club or a service`() = runTest {
        val t = Setup(this, now)
        t.controller.load()
        runCurrent()
        assertEquals(MatchDayState.NoClub, t.controller.state.value)
        t.offered = false
        t.controller.show(fenerbahce)
        t.controller.load()
        runCurrent()
        assertEquals(emptyList(), t.asked)
    }

    @Test
    fun `a club's match is shown and told`() = runTest {
        val t = Setup(this, now)
        t.controller.show(fenerbahce)
        assertEquals(MatchDayState.Loading(fenerbahce), t.controller.state.value)
        assertNull(t.controller.briefing())
        t.controller.load()
        runCurrent()
        assertEquals("Fenerbahçe – Rakip", t.shown?.overview?.title)
        assertEquals(t.shown?.briefing, t.controller.briefing())
        t.controller.reset()
        assertEquals(MatchDayState.NoClub, t.controller.state.value)
    }

    @Test
    fun `a second load joins the running one`() = runTest {
        val t = Setup(this, now)
        val gate = CompletableDeferred<Unit>().also { t.gates[fenerbahce.id] = it }
        t.controller.show(fenerbahce)
        t.controller.load()
        runCurrent()
        t.controller.load()
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        assertEquals("Fenerbahçe – Rakip", t.shown?.overview?.title)
        assertEquals(listOf(fenerbahce.id), t.asked)
    }

    @Test
    fun `a late answer about the old club is not shown`() = runTest {
        val t = Setup(this, now)
        val gate = CompletableDeferred<Unit>().also { t.gates[fenerbahce.id] = it }
        t.controller.show(fenerbahce)
        t.controller.load()
        runCurrent()
        t.controller.show(galatasaray)
        t.controller.load()
        runCurrent()
        assertEquals(galatasaray, t.shown?.facts?.club)
        gate.complete(Unit)
        runCurrent()
        assertEquals(galatasaray, t.shown?.facts?.club)
    }

    @Test
    fun `a failure is explained and tried again`() = runTest {
        val t = Setup(this, now)
        t.error = MatchDayError.NOT_READY
        t.controller.show(fenerbahce)
        t.controller.load()
        runCurrent()
        assertEquals(MatchDayState.Failed(fenerbahce, MatchDayError.NOT_READY.turkishExplanation), t.controller.state.value)
        t.error = null
        t.controller.load()
        runCurrent()
        assertIs<MatchDayState.Loaded>(t.controller.state.value)
    }

    @Test
    fun `what is on screen stays while it is refreshed but not when the source changes`() = runTest {
        val t = Setup(this, now)
        t.controller.show(fenerbahce)
        t.controller.load()
        runCurrent()
        val shown = t.controller.state.value
        val gate = CompletableDeferred<Unit>().also { t.gates[fenerbahce.id] = it }
        val refresh = t.controller.load(forceRefresh = true)
        runCurrent()
        assertEquals(shown, t.controller.state.value)
        assertEquals(true, refresh?.isActive)
        t.service = t.newService()
        t.controller.restart()
        runCurrent()
        assertEquals(MatchDayState.Loading(fenerbahce), t.controller.state.value)
        gate.complete(Unit)
        runCurrent()
        assertIs<MatchDayState.Loaded>(t.controller.state.value)
    }
}
