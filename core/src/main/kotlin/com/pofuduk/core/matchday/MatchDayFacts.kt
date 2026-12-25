package com.pofuduk.core.matchday

import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.Place
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.provider.WeatherError
import com.pofuduk.core.util.localDate
import java.time.Instant
import kotlin.math.abs

/**
 * Everything known about the favourite club's next match and the weather at its ground; no words yet
 * ([MatchDayCommentary] finds those). The screen draws from the same facts, so card and voice cannot disagree.
 */
data class MatchDayFacts(
    val club: Club,
    /** null: the club has no match in the fixtures' window. */
    val fixture: MatchFixture?,
    /** As shown and said: the app's own name of a club it knows, otherwise as the source writes it. */
    val homeName: String,
    val awayName: String,
    /**
     * Which side the favourite club is; null when it cannot be told, or when the ground is not (surely) the home club's own:
     * a final on neutral ground is nobody's home match.
     */
    val side: Side?,
    val confidence: KickoffConfidence,
    val plan: MatchDayPlan,
    val venue: ResolvedVenue?,
    /**
     * The venue as a forecast place; null when the ground or its time zone is unknown. Then no weather is shown: a guessed
     * zone would give the weather of the wrong hour.
     */
    val ground: Place?,
    /** When the fixtures service last built its data. */
    val fixturesUpdatedAt: Instant,
    val snapshot: WeatherSnapshot? = null,
    /** Why there is no [snapshot] although there is a ground. */
    val forecastError: WeatherError? = null,
    val past: PastWeather? = null,
) {
    enum class Side { HOME, AWAY }

    /** The forecast hours around the kick-off for the card; empty when only the day is known. */
    val hours: List<HourlyForecast>
        get() {
            val hourly = plan as? MatchDayPlan.Hourly ?: return emptyList()
            if (ground == null || snapshot == null) return emptyList()
            return KickoffHours.slice(snapshot.hourly, hourly.kickoff, ground.timeZoneIdentifier)
        }

    /** The daily forecast of the match's day at the ground; null when the forecast does not reach it. */
    val day: DailyForecast?
        get() {
            if (fixture == null || ground == null || snapshot == null) return null
            val zone = ground.timeZone
            val date = when (plan) {
                is MatchDayPlan.Hourly -> plan.kickoff.localDate(zone)
                is MatchDayPlan.DayOnly -> plan.dayStart.localDate(zone)
                MatchDayPlan.Passed, MatchDayPlan.OutOfRange -> MatchDayHorizon.localDay(fixture, zone)
            }
            return snapshot.daily.firstOrNull { it.date.localDate(zone) == date }
        }

    /**
     * The forecast of the coming days at the ground, today first: [MatchDayHorizon.LISTED_DAYS] of them, or more to reach the
     * day of a match that is inside the forecast.
     */
    internal fun comingDays(now: Instant): List<DailyForecast> {
        if (ground == null || snapshot == null) return emptyList()
        val zone = ground.timeZone
        val today = now.localDate(zone)
        val match = if (plan == MatchDayPlan.OutOfRange) null else day?.date
        return snapshot.daily.filter { !it.date.localDate(zone).isBefore(today) }
            .filterIndexed { index, day -> index < MatchDayHorizon.LISTED_DAYS || (match != null && !day.date.isAfter(match)) }
    }

    companion object {
        fun of(club: Club, answer: NextMatchResponse, catalog: ClubCatalog, now: Instant): MatchDayFacts {
            val fixture = answer.match ?: return MatchDayFacts(
                club, null, "", "", null, KickoffConfidence.UNKNOWN, MatchDayPlan.OutOfRange, null, null, answer.generatedAt,
            )
            val home = catalog.lookup(fixture.home)
            val away = catalog.lookup(fixture.away)
            val venue = VenueResolver.resolve(fixture, catalog)
            val isHomeGround = when {
                venue == null || home == null -> venue == null
                venue.source != ResolvedVenue.Source.HOME_CLUB_STADIUM -> isSamePlace(venue, home.club.stadium)
                else -> home.approximate || !venue.approximate
            }
            val side = when {
                !isHomeGround -> null
                home?.club?.id == club.id -> Side.HOME
                away?.club?.id == club.id -> Side.AWAY
                else -> null
            }
            val zone = (venue?.timezone ?: home?.club?.stadium?.timezone?.takeIf { isHomeGround })?.takeIf { MatchDayZone.isKnown(it) }
            val homeName = shownName(home, fixture.home)
            val ground = if (venue != null && zone != null) {
                Place(
                    name = venue.name.ifEmpty { homeName }, coordinate = Coordinate(venue.lat, venue.lon),
                    timeZoneIdentifier = zone, source = LocationSource.MANUAL,
                )
            } else {
                null
            }
            val confidence = KickoffRule.classify(fixture, now)
            return MatchDayFacts(
                club, fixture, homeName, shownName(away, fixture.away), side, confidence,
                MatchDayHorizon.plan(fixture, confidence, now, zone), venue, ground, answer.generatedAt,
            )
        }

        /** A club found only by the start of its name keeps the source's spelling: it may be another club. */
        private fun shownName(match: ClubMatch?, written: String): String =
            if (match == null || match.approximate) written else match.club.name

        /** Within about a kilometre. */
        private fun isSamePlace(venue: ResolvedVenue, stadium: Stadium): Boolean =
            abs(venue.lat - stadium.lat) < 0.01 && abs(venue.lon - stadium.lon) < 0.01
    }
}
