package com.pofuduk.core.matchday

import com.pofuduk.core.data.bundled
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.Place
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.provider.WeatherRepository
import com.pofuduk.core.util.localDate
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * Labelled sample data: the chosen club plays a made-up opponent at home tomorrow at 20.00. [weather] is the demo
 * repository; its source makes the words and the screen say that nothing here is real.
 */
fun demoMatchDayService(weather: WeatherRepository, catalog: () -> ClubCatalog = { ClubCatalog.bundled }, now: () -> Instant): MatchDayService =
    MatchDayService(DemoNextMatchProvider(catalog, now), weather, DemoPastWeather(now), catalog, now = now)

internal class DemoNextMatchProvider(private val catalog: () -> ClubCatalog, private val now: () -> Instant) : NextMatchProvider {
    override suspend fun nextMatch(clubId: String): NextMatchResponse {
        val club = catalog().club(clubId) ?: throw MatchDayFailure(MatchDayError.UNKNOWN_CLUB)
        val zone = ZoneId.of(club.stadium.timezone)
        val kickoff = now().localDate(zone).plusDays(1).atTime(LocalTime.of(20, 0)).atZone(zone).toInstant()
        return NextMatchResponse(
            clubId, now(), MatchFixture(id = "demo", competition = "Örnek maç", home = club.name, away = "Örnekspor", kickoffUtc = kickoff),
        )
    }
}

internal class DemoPastWeather(private val now: () -> Instant) : PastWeatherProvider {
    private class Sample(val condition: WeatherCondition, val low: Double, val high: Double, val mm: Double)

    private val samples = listOf(
        Sample(WeatherCondition.CLEAR, 5.0, 13.0, 0.0), Sample(WeatherCondition.PARTLY_CLOUDY, 6.0, 14.0, 0.0),
        Sample(WeatherCondition.RAIN, 8.0, 12.0, 6.0), Sample(WeatherCondition.DRIZZLE, 7.0, 11.0, 0.6),
        Sample(WeatherCondition.CLOUDY, 6.0, 12.0, 0.0),
    )

    override suspend fun pastDays(place: Place): PastWeather {
        val zone = place.timeZone
        val today = now().localDate(zone)
        val days = samples.mapIndexed { index, sample ->
            val date = today.minusDays((samples.size - index).toLong()).atStartOfDay(zone).toInstant()
            DailyForecast(date, sample.low, sample.high, sample.condition, precipitationSumMm = sample.mm)
        }
        return PastWeather(days, now())
    }
}
