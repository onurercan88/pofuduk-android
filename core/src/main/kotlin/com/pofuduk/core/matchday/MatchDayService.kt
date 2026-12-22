package com.pofuduk.core.matchday

import com.pofuduk.core.data.bundled
import com.pofuduk.core.model.Briefing
import com.pofuduk.core.model.Place
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.provider.WeatherError
import com.pofuduk.core.provider.WeatherException
import com.pofuduk.core.provider.WeatherRepository
import com.pofuduk.core.util.localDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

data class MatchDayReport(
    val facts: MatchDayFacts,
    val briefing: Briefing,
    /** The same for the card and the screen. */
    val overview: MatchDayOverview,
) {
    /**
     * The forecast behind the weather on the home card, when the home screen does not name its sources anyway ([home]: the
     * forecast that screen credits). Both licences want the credit wherever the data is shown.
     */
    fun uncreditedSnapshot(home: WeatherSnapshot?): WeatherSnapshot? {
        val shown = facts.snapshot ?: return null
        if (overview.condition == null) return null
        val named = setOfNotNull(home?.source, home?.crossCheckSource)
        return shown.takeUnless { named.containsAll(setOfNotNull(it.source, it.crossCheckSource)) }
    }
}

/** Puts "Maç günü" together: the next match, the forecast at its ground, the last five days there, and the words. */
class MatchDayService(
    private val matches: NextMatchProvider,
    private val weather: WeatherRepository,
    private val pastWeather: PastWeatherProvider,
    /** Read with the first report, not when the app starts: the bundled table is large. */
    private val catalog: () -> ClubCatalog = { ClubCatalog.bundled },
    private val commentary: MatchDayCommentary = MatchDayCommentary(),
    private val now: () -> Instant = { Instant.now() },
) {
    private class CachedMatch(val answer: NextMatchResponse, val fetchedAt: Instant)
    private class CachedPast(val ground: Place, val past: PastWeather)

    /** Guards the fields below; never held while waiting for an answer. */
    private val lock = Any()

    // Only the last club and the last ground: there is one favourite at a time.
    private var cachedMatch: CachedMatch? = null
    private var cachedPast: CachedPast? = null

    /** The club asked for last; null after [clear]. A late answer about any other club is neither kept nor shown. */
    private var wantedClub: String? = null

    /**
     * Throws [MatchDayFailure] when the next match is unknown. Weather that cannot be had does not throw: the report then
     * says so, and still names the match. [CancellationException]: the job was cancelled, or the answer came after another
     * club was asked for or [clear] was called.
     */
    suspend fun report(club: Club, userZone: ZoneId = ZoneId.systemDefault(), forceRefresh: Boolean = false): MatchDayReport {
        synchronized(lock) { wantedClub = club.id }
        val answer = try {
            nextMatch(club, forceRefresh)
        } catch (e: Exception) {
            checkStillWanted(club)
            throw e
        }
        checkStillWanted(club)
        val match = MatchDayFacts.of(club, answer, catalog(), now())
        val ground = match.ground
        val facts = if (match.fixture == null || match.plan == MatchDayPlan.Passed || ground == null) {
            match
        } else {
            coroutineScope {
                val past = async { pastDays(ground, club) }
                val told = if (match.plan == MatchDayPlan.OutOfRange) match else withForecast(match, ground, forceRefresh)
                told.copy(past = past.await())
            }
        }
        checkStillWanted(club)
        val told = now()
        return MatchDayReport(facts, commentary.briefing(facts, told, userZone), commentary.overview(facts, told, userZone))
    }

    /** Forgets the club and its match ("Verilerimi sil"). */
    fun clear() = synchronized(lock) {
        wantedClub = null
        cachedMatch = null
        cachedPast = null
    }

    private suspend fun checkStillWanted(club: Club) {
        currentCoroutineContext().ensureActive()
        if (synchronized(lock) { wantedClub } != club.id) throw CancellationException("not wanted any more")
    }

    private suspend fun nextMatch(club: Club, forceRefresh: Boolean): NextMatchResponse {
        val cached = synchronized(lock) { cachedMatch }?.takeIf { it.answer.club == club.id }
        val age = cached?.let { Duration.between(it.fetchedAt, now()) }
        if (!forceRefresh && cached != null && age != null && !age.isNegative && age < matchLifetime && !isOver(cached.answer, club)) {
            return cached.answer
        }
        return try {
            val answer = matches.nextMatch(club.id)
            synchronized(lock) { if (wantedClub == club.id) cachedMatch = CachedMatch(answer, now()) }
            answer
        } catch (e: MatchDayFailure) {
            // A club the service does not know, or an answer it cannot read, is not cured by an old answer.
            // (A negative age, after the clock was set back, is no reason to hide the match.)
            val isPassing = e.error == MatchDayError.NETWORK || e.error == MatchDayError.NOT_READY
            if (isPassing && cached != null && age != null && age < maxStaleMatchAge) cached.answer else throw e
        }
    }

    private fun isOver(answer: NextMatchResponse, club: Club): Boolean =
        answer.match != null && MatchDayFacts.of(club, answer, catalog(), now()).plan == MatchDayPlan.Passed

    private suspend fun withForecast(facts: MatchDayFacts, ground: Place, forceRefresh: Boolean): MatchDayFacts = try {
        facts.copy(snapshot = weather.snapshot(ground, forceRefresh))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        facts.copy(forecastError = (e as? WeatherException)?.error ?: WeatherError.NETWORK)
    }

    /** The days that are over do not change: asked once per ground and day. null when they cannot be had. */
    private suspend fun pastDays(ground: Place, club: Club): PastWeather? {
        val zone = ground.timeZone
        synchronized(lock) { cachedPast }?.let {
            if (it.ground == ground && it.past.days.size == OpenMeteoPastWeather.DAY_COUNT &&
                it.past.retrievedAt.localDate(zone) == now().localDate(zone)
            ) {
                return it.past
            }
        }
        val past = try {
            pastWeather.pastDays(ground)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        synchronized(lock) { if (wantedClub == club.id) cachedPast = CachedPast(ground, past) }
        return past
    }

    companion object {
        /** The Worker's data changes twice a day; asking it again within the hour gives nothing new. */
        val matchLifetime: Duration = Duration.ofHours(1)

        /** Without a connection the last answer is still shown up to this age; the briefing says when the data is old. */
        val maxStaleMatchAge: Duration = Duration.ofHours(24)
    }
}
