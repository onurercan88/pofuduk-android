package com.pofuduk.core.matchday

import com.pofuduk.core.datetime.LocalTimeParser
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.Place
import com.pofuduk.core.provider.HttpClient
import com.pofuduk.core.provider.OpenMeteoProvider
import com.pofuduk.core.provider.OpenMeteoResponse
import com.pofuduk.core.provider.WeatherError
import com.pofuduk.core.provider.WeatherException
import com.pofuduk.core.util.localDate
import kotlinx.serialization.json.Json
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * The weather of the last days at a ground, oldest first. It comes from a weather model's analysis, not from a station at
 * the stadium. [days] are only days before today (in the ground's zone), at most [OpenMeteoPastWeather.DAY_COUNT]. A day the
 * source left out is missing here, never filled in. `precipitationProbability` is always null: these days are over.
 */
data class PastWeather(val days: List<DailyForecast>, val retrievedAt: Instant)

interface PastWeatherProvider {
    /** Throws [WeatherException]; an answer without a single usable day is `NO_DATA`. */
    suspend fun pastDays(place: Place): PastWeather
}

/** Open-Meteo's `past_days`. Same terms as [OpenMeteoProvider]: free for non-commercial use, attribution CC BY 4.0. */
class OpenMeteoPastWeather(
    private val http: HttpClient,
    private val now: () -> Instant = { Instant.now() },
    private val baseUrl: String = "https://api.open-meteo.com/v1/forecast",
) : PastWeatherProvider {
    internal fun url(place: Place): String {
        val params = listOf(
            "latitude" to String.format(Locale.ROOT, "%.2f", place.coordinate.latitude),
            "longitude" to String.format(Locale.ROOT, "%.2f", place.coordinate.longitude),
            "daily" to "weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum,wind_speed_10m_max",
            "timezone" to place.timeZoneIdentifier,
            "past_days" to DAY_COUNT.toString(),
            // Today comes along and is dropped below: the server's "today" and ours may differ around midnight.
            "forecast_days" to "1",
            "wind_speed_unit" to "kmh",
        )
        return baseUrl + "?" + params.joinToString("&") { (k, v) ->
            "$k=" + URLEncoder.encode(v, "UTF-8").replace("%2C", ",").replace("%2F", "/")
        }
    }

    override suspend fun pastDays(place: Place): PastWeather {
        val response = http.get(url(place))
        when (response.statusCode) {
            200 -> Unit
            429 -> throw WeatherException(WeatherError.RATE_LIMITED)
            else -> throw WeatherException(WeatherError.INVALID_RESPONSE)
        }
        val dto = try {
            json.decodeFromString(OpenMeteoResponse.serializer(), response.text)
        } catch (e: Exception) {
            throw WeatherException(WeatherError.INVALID_RESPONSE)
        }
        return map(dto, place.timeZone, now())
    }

    companion object {
        const val DAY_COUNT = 5
        private val json = Json { ignoreUnknownKeys = true }

        internal fun map(dto: OpenMeteoResponse, zone: ZoneId, now: Instant): PastWeather {
            val today = now.localDate(zone).atStartOfDay(zone).toInstant()
            val first = now.localDate(zone).minusDays(DAY_COUNT.toLong()).atStartOfDay(zone).toInstant()
            val days = ArrayList<DailyForecast>()
            dto.daily?.let { d ->
                for ((i, text) in d.time.withIndex()) {
                    val date = LocalTimeParser.day(text, zone) ?: continue
                    if (date.isBefore(first) || !date.isBefore(today) || days.any { it.date == date }) continue
                    val low = d.temperature_2m_min?.getOrNull(i) ?: continue
                    val high = d.temperature_2m_max?.getOrNull(i) ?: continue
                    days += DailyForecast(
                        date = date, minTemperature = low, maxTemperature = high,
                        condition = OpenMeteoProvider.condition(d.weather_code?.getOrNull(i)),
                        precipitationSumMm = d.precipitation_sum?.getOrNull(i),
                        maxWindKmh = d.wind_speed_10m_max?.getOrNull(i),
                    )
                }
            }
            if (days.isEmpty()) throw WeatherException(WeatherError.NO_DATA)
            return PastWeather(days.sortedBy { it.date }, now)
        }
    }
}
