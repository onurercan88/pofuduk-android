package com.pofuduk.core.provider

import com.pofuduk.core.datetime.LocalTimeParser
import com.pofuduk.core.model.CurrentWeather
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.Place
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.util.endOfDay
import com.pofuduk.core.util.plusSeconds
import com.pofuduk.core.util.roundedInt
import com.pofuduk.core.util.startOfHour
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URLEncoder
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

/** Open-Meteo adapter. Free API is NON-COMMERCIAL only (see API_INTEGRATIONS.md); attribution CC BY 4.0. */
class OpenMeteoProvider(
    private val http: HttpClient,
    private val now: () -> Instant = { Instant.now() },
    private val baseUrl: String = "https://api.open-meteo.com/v1/forecast",
    val cacheLifetimeSeconds: Double = 30.0 * 60,
) : WeatherProvider {
    override val source = WeatherDataSource.OPEN_METEO
    override val maxForecastDays = FORECAST_DAYS

    internal fun url(place: Place): String {
        val params = listOf(
            // Two decimals of a degree (about a kilometre): all the forecast needs, and not a precise location.
            "latitude" to String.format(Locale.ROOT, "%.2f", place.coordinate.latitude),
            "longitude" to String.format(Locale.ROOT, "%.2f", place.coordinate.longitude),
            "current" to "temperature_2m,apparent_temperature,relative_humidity_2m,is_day,weather_code,precipitation,wind_speed_10m,wind_gusts_10m,wind_direction_10m",
            "hourly" to "temperature_2m,apparent_temperature,precipitation_probability,precipitation,weather_code,wind_speed_10m,wind_gusts_10m,uv_index",
            "daily" to "weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum,precipitation_probability_max,wind_speed_10m_max,uv_index_max,sunrise,sunset",
            "timezone" to place.timeZoneIdentifier,
            // One day more than is shown: the rain of the last hour is stamped with the midnight after it.
            "forecast_days" to (maxForecastDays + 1).toString(),
            "wind_speed_unit" to "kmh",
        )
        // Commas and slashes are kept readable (same request shape as iOS).
        return baseUrl + "?" + params.joinToString("&") { (k, v) ->
            "$k=" + URLEncoder.encode(v, "UTF-8").replace("%2C", ",").replace("%2F", "/")
        }
    }

    override suspend fun fetchSnapshot(place: Place): WeatherSnapshot {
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
        return map(dto, place, now(), cacheLifetimeSeconds)
    }

    companion object {
        private const val FORECAST_DAYS = 10

        private val json = Json { ignoreUnknownKeys = true }

        internal fun map(dto: OpenMeteoResponse, place: Place, retrievedAt: Instant, lifetimeSeconds: Double): WeatherSnapshot {
            val zone = place.timeZone
            // Every stamp of an answer is written with one offset, the one in force now, also beyond a clock change.
            val stamps = dto.utc_offset_seconds?.takeIf { it in -64_800..64_800 }?.let(ZoneOffset::ofTotalSeconds) ?: zone
            val cur = dto.current ?: throw WeatherException(WeatherError.NO_DATA)
            val curTime = LocalTimeParser.dateTime(cur.time, stamps) ?: throw WeatherException(WeatherError.NO_DATA)
            val temp = cur.temperature_2m ?: throw WeatherException(WeatherError.NO_DATA)

            var hours = dto.hourly?.let { hours(it, stamps) } ?: emptyList()

            val daily = mutableListOf<DailyForecast>()
            dto.daily?.let { d ->
                for ((i, t) in d.time.withIndex()) {
                    val date = LocalTimeParser.day(t, zone) ?: continue
                    if (i >= FORECAST_DAYS) {
                        hours = hours.filter { it.forecast.time.isBefore(date) }
                        break
                    }
                    val lo = d.temperature_2m_min?.getOrNull(i) ?: continue
                    val hi = d.temperature_2m_max?.getOrNull(i) ?: continue
                    val own = wholeDay(date, hours, zone)
                    daily += DailyForecast(
                        date = date, minTemperature = lo, maxTemperature = hi,
                        condition = condition(own?.wmo ?: d.weather_code?.getOrNull(i)),
                        precipitationProbability = own?.probability ?: d.precipitation_probability_max?.getOrNull(i)?.roundedInt(),
                        precipitationSumMm = own?.mm ?: d.precipitation_sum?.getOrNull(i), maxWindKmh = d.wind_speed_10m_max?.getOrNull(i),
                        uvIndexMax = d.uv_index_max?.getOrNull(i),
                        sunrise = d.sunrise?.getOrNull(i)?.let { LocalTimeParser.dateTime(it, stamps) },
                        sunset = d.sunset?.getOrNull(i)?.let { LocalTimeParser.dateTime(it, stamps) },
                    )
                }
            }

            // `current` has no UV index → use the current hour's hourly value.
            val hourly = hours.map { it.forecast }
            val hourStart = curTime.startOfHour(zone)
            val currentUV = hourly.firstOrNull { it.time == hourStart }?.uvIndex

            val current = CurrentWeather(
                time = curTime, temperature = temp, feelsLike = cur.apparent_temperature ?: temp,
                condition = currentCondition(cur.weather_code, cur.precipitation),
                humidity = (cur.relative_humidity_2m ?: 0.0).roundedInt(),
                windSpeedKmh = cur.wind_speed_10m ?: 0.0, windGustKmh = cur.wind_gusts_10m,
                windDirectionDegrees = cur.wind_direction_10m?.roundedInt(),
                uvIndex = currentUV, isDay = (cur.is_day ?: 1) == 1,
            )

            return WeatherSnapshot(
                place, current, hourly, daily, WeatherDataSource.OPEN_METEO,
                retrievedAt = retrievedAt, expiresAt = retrievedAt.plusSeconds(lifetimeSeconds),
            ).sorted()
        }

        private class Hour(val forecast: HourlyForecast, val wmo: Int?)

        /**
         * The answer's hours, each stamped with its START like everywhere else in the app. Open-Meteo stamps temperature and
         * wind speed with their instant, but the amount, the chance, the gusts and the UV index with the END of the hour they
         * belong to: those come from the next stamp. An hour without a next stamp is left out, its rain is not known.
         */
        private fun hours(h: OpenMeteoResponse.Hourly, stamps: ZoneId): List<Hour> {
            val times = h.time.map { LocalTimeParser.dateTime(it, stamps) }
            return times.indices.toList().dropLast(1).mapNotNull { i ->
                val next = i + 1
                val time = times[i]?.takeIf { times[next] == it.plusSeconds(3600L) } ?: return@mapNotNull null
                val temperature = h.temperature_2m.getOrNull(i) ?: return@mapNotNull null
                val wmo = hourCode(start = h.weather_code?.getOrNull(i), end = h.weather_code?.getOrNull(next))
                val forecast = HourlyForecast(
                    time = time, temperature = temperature, feelsLike = h.apparent_temperature?.getOrNull(i), condition = condition(wmo),
                    precipitationProbability = h.precipitation_probability?.getOrNull(next)?.roundedInt(),
                    precipitationMm = h.precipitation?.getOrNull(next),
                    windSpeedKmh = h.wind_speed_10m?.getOrNull(i), windGustKmh = h.wind_gusts_10m?.getOrNull(next),
                    uvIndex = h.uv_index?.getOrNull(next),
                )
                Hour(forecast, wmo)
            }
        }

        /**
         * The weather code of the hour between two stamps. A code from 51 names what fell in the hour BEFORE its stamp; the
         * others are the sky or the fog at the stamp itself. So rain at the end is this hour's, and rain at the start was the
         * hour before's: then the sky at the end is all that is known.
         */
        internal fun hourCode(start: Int?, end: Int?): Int? {
            val falls = 51
            if ((end ?: 0) >= falls || (start ?: 0) >= falls) return end
            return start ?: end
        }

        private class DayTotals(val mm: Double?, val probability: Int?, val wmo: Int?)

        /**
         * Amount, highest chance and worst code of the day's own hours. The source's daily values add up the stamps 00:00 to
         * 23:00, which is the rain from 23:00 the evening before to 23:00. null unless every hour of the day is there.
         */
        private fun wholeDay(date: Instant, hours: List<Hour>, zone: ZoneId): DayTotals? {
            val end = date.endOfDay(zone)
            val day = hours.filter { !it.forecast.time.isBefore(date) && it.forecast.time.isBefore(end) }
            if (day.size * 3600L != Duration.between(date, end).seconds) return null
            fun <T : Any> all(values: List<T?>): List<T>? = values.filterNotNull().takeIf { it.size == values.size }
            return DayTotals(
                mm = all(day.map { it.forecast.precipitationMm })?.let { Math.round(it.sum() * 100) / 100.0 },
                probability = all(day.map { it.forecast.precipitationProbability })?.max(),
                wmo = all(day.map { it.wmo })?.max(),
            )
        }

        /**
         * The current weather code can say "cloudy" while the model's current precipitation amount
         * (sum of the preceding 15 minutes) shows it is raining. Measured amount wins over the code, in both
         * directions: a "rain" code with under 0.1 mm measured is shown as drizzle at most (seen 2026-12-04: code 61
         * with 0.03 mm, nothing fell outside). Heavy rain, storm and snow codes are never downgraded.
         */
        fun currentCondition(wmo: Int?, precipitationMm: Double?): WeatherCondition {
            val fromCode = condition(wmo)
            val mm = precipitationMm ?: return fromCode
            val measurable = 0.1
            if (fromCode == WeatherCondition.RAIN && mm < measurable) return WeatherCondition.DRIZZLE
            if (fromCode.isPrecipitation || mm < measurable) return fromCode
            return if (mm < 0.5) WeatherCondition.DRIZZLE else WeatherCondition.RAIN
        }

        /** WMO weather interpretation codes. */
        fun condition(wmo: Int?): WeatherCondition = when (wmo ?: -1) {
            0, 1 -> WeatherCondition.CLEAR
            2 -> WeatherCondition.PARTLY_CLOUDY
            3 -> WeatherCondition.CLOUDY
            45, 48 -> WeatherCondition.FOG
            51, 53, 55 -> WeatherCondition.DRIZZLE
            56, 57, 66, 67 -> WeatherCondition.SLEET
            61, 63, 80, 81 -> WeatherCondition.RAIN
            65, 82 -> WeatherCondition.HEAVY_RAIN
            71, 73, 75, 77, 85, 86 -> WeatherCondition.SNOW
            95, 96, 99 -> WeatherCondition.THUNDERSTORM
            else -> WeatherCondition.CLOUDY
        }
    }
}

// DTOs (field names match the API).

@Suppress("PropertyName")
@Serializable
internal data class OpenMeteoResponse(
    val utc_offset_seconds: Int? = null,
    val current: Current? = null,
    val hourly: Hourly? = null,
    val daily: Daily? = null,
) {
    @Serializable
    data class Current(
        val time: String,
        val temperature_2m: Double? = null,
        val apparent_temperature: Double? = null,
        val relative_humidity_2m: Double? = null,
        val is_day: Int? = null,
        val weather_code: Int? = null,
        val precipitation: Double? = null,
        val wind_speed_10m: Double? = null,
        val wind_gusts_10m: Double? = null,
        val wind_direction_10m: Double? = null,
    )

    @Serializable
    data class Hourly(
        val time: List<String>,
        val temperature_2m: List<Double?>,
        val apparent_temperature: List<Double?>? = null,
        val precipitation_probability: List<Double?>? = null,
        val precipitation: List<Double?>? = null,
        val weather_code: List<Int?>? = null,
        val wind_speed_10m: List<Double?>? = null,
        val wind_gusts_10m: List<Double?>? = null,
        val uv_index: List<Double?>? = null,
    )

    @Serializable
    data class Daily(
        val time: List<String>,
        val weather_code: List<Int?>? = null,
        val temperature_2m_max: List<Double?>? = null,
        val temperature_2m_min: List<Double?>? = null,
        val precipitation_sum: List<Double?>? = null,
        val precipitation_probability_max: List<Double?>? = null,
        val wind_speed_10m_max: List<Double?>? = null,
        val uv_index_max: List<Double?>? = null,
        val sunrise: List<String?>? = null,
        val sunset: List<String?>? = null,
    )
}
