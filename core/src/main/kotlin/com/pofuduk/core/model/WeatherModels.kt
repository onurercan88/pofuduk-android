@file:UseSerializers(InstantSerializer::class)

package com.pofuduk.core.model

import com.pofuduk.core.data.TurkishProvinces
import com.pofuduk.core.util.InstantSerializer
import com.pofuduk.core.util.secondsSince
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.Instant
import java.time.ZoneId

@Serializable
data class Coordinate(val latitude: Double, val longitude: Double)

/**
 * How a place was determined. IP-based locations are always approximate.
 * LAST_KNOWN: the device couldn't get a fix right now, so the last GPS place (≤ 12 h old, ~1 km) is used
 * and labelled as such.
 */
@Serializable
enum class LocationSource { GPS, IP_APPROXIMATE, MANUAL, DEMO, LAST_KNOWN }

@Serializable
data class Place(
    val name: String,
    val district: String? = null,
    val province: String? = null,
    val coordinate: Coordinate,
    val timeZoneIdentifier: String,
    val source: LocationSource,
) {
    val timeZone: ZoneId
        get() = runCatching { ZoneId.of(timeZoneIdentifier) }.getOrDefault(ZoneId.systemDefault())

    val displayName: String
        get() = if (district != null && district != name) "$district, $name" else name

    /**
     * No country is stored with a place: in Turkey is what lies in the box around it and has the name of a province or the
     * Turkish time zone. So Lesbos, Batumi and Aleppo are abroad. The time zone may still be empty.
     */
    val isInTurkey: Boolean
        get() = coordinate.latitude in 35.7..42.3 && coordinate.longitude in 25.5..45.0 &&
            (listOfNotNull(province, name).any(TurkishProvinces::isProvince) || timeZoneIdentifier == "Europe/Istanbul")

    /**
     * Abroad the city is the name; the geocoders' district is a county there ("Augsburg, Schwaben"). It stays when no city is
     * known, or the city is a state of its own ("Berlin"): the name is the province then.
     */
    val withoutCountyAbroad: Place
        get() = if (isInTurkey || name == province) this else copy(district = null)
}

/** Provider-independent weather condition. */
@Serializable
enum class WeatherCondition {
    CLEAR, PARTLY_CLOUDY, CLOUDY, FOG,
    DRIZZLE, RAIN, HEAVY_RAIN, THUNDERSTORM,
    SNOW, SLEET,
    /** Hail ("dolu"): only Apple Weather reports it on its own; the other sources count it as a thunderstorm or not at all. */
    HAIL,
    WINDY;

    val isPrecipitation: Boolean
        get() = when (this) {
            DRIZZLE, RAIN, HEAVY_RAIN, THUNDERSTORM, SNOW, SLEET, HAIL -> true
            else -> false
        }
}

@Serializable
data class CurrentWeather(
    val time: Instant,
    val temperature: Double,
    val feelsLike: Double,
    val condition: WeatherCondition,
    val humidity: Int,
    val windSpeedKmh: Double,
    val windGustKmh: Double? = null,
    val windDirectionDegrees: Int? = null,
    val uvIndex: Double? = null,
    val isDay: Boolean = true,
)

@Serializable
data class HourlyForecast(
    val time: Instant,
    val temperature: Double,
    val feelsLike: Double? = null,
    val condition: WeatherCondition,
    /** 0...100 */
    val precipitationProbability: Int? = null,
    /** Millimetres expected within this hour. */
    val precipitationMm: Double? = null,
    val windSpeedKmh: Double? = null,
    val windGustKmh: Double? = null,
    val uvIndex: Double? = null,
)

@Serializable
data class DailyForecast(
    /** Start of the day in the place's time zone. */
    val date: Instant,
    val minTemperature: Double,
    val maxTemperature: Double,
    val condition: WeatherCondition,
    val precipitationProbability: Int? = null,
    val precipitationSumMm: Double? = null,
    val maxWindKmh: Double? = null,
    val uvIndexMax: Double? = null,
    val sunrise: Instant? = null,
    val sunset: Instant? = null,
)

/**
 * Whether the sun is up at [at] (sun or moon in the picture): between that day's sunrise and sunset, 06–18 when the
 * source gives none.
 */
fun List<DailyForecast>.isDaylight(at: Instant, zone: ZoneId): Boolean {
    val local = at.atZone(zone)
    val day = firstOrNull { it.date.atZone(zone).toLocalDate() == local.toLocalDate() }
    val sunrise = day?.sunrise
    val sunset = day?.sunset
    if (sunrise != null && sunset != null) return !at.isBefore(sunrise) && at.isBefore(sunset)
    return local.hour in 6 until 18
}

@Serializable
enum class WeatherDataSource {
    WEATHER_API, OPEN_METEO,
    /** Apple Weather (WeatherKit, later via a backend proxy). */
    APPLE_WEATHER,
    /** Built-in sample data. Must always be labelled as such in the UI. */
    DEMO;

    val attribution: String
        get() = when (this) {
            WEATHER_API -> "WeatherAPI.com"
            OPEN_METEO -> "Open-Meteo.com"
            APPLE_WEATHER -> "Apple Weather"
            DEMO -> "Örnek veri"
        }
}

/**
 * A forecast plus provenance. Never present an expired snapshot as live.
 * `hourly` and `daily` are kept sorted by time ([sorted] is applied by every factory in core).
 */
@Serializable
data class WeatherSnapshot(
    val place: Place,
    val current: CurrentWeather,
    val hourly: List<HourlyForecast>,
    val daily: List<DailyForecast>,
    val source: WeatherDataSource,
    val retrievedAt: Instant,
    val expiresAt: Instant,
    /** Set when `current` was cross-checked against a second source (needs its own attribution). */
    val crossCheckSource: WeatherDataSource? = null,
) {
    fun isStale(at: Instant): Boolean = !at.isBefore(expiresAt)

    /** Opening the app looks for a newer forecast, although this one may still be current for a while. */
    fun isWorthRenewing(at: Instant): Boolean = isStale(at) || at.secondsSince(retrievedAt) >= RENEWAL_AGE_SECONDS

    /**
     * A renewal that failed brings the saved copy of this forecast, without the rain that a second forecast added to it: then this
     * one stays, at the place just found (a fix that failed this time does not count). Null if [loaded] is newer or for another place.
     */
    fun keptInsteadOf(loaded: WeatherSnapshot): WeatherSnapshot? {
        val isSamePlace = LocationPreference.coarsened(loaded.place).coordinate == LocationPreference.coarsened(place).coordinate
        if (loaded.retrievedAt.isAfter(retrievedAt) || !isSamePlace) return null
        return if (loaded.place.source == LocationSource.LAST_KNOWN) this else copy(place = loaded.place)
    }

    /** The hour that holds [now], then the ones after it (iOS `upcomingHours`). Not every zone starts its hours where the source does. */
    fun upcomingHours(now: Instant, count: Int = 12): List<HourlyForecast> =
        hourly.filter { it.time.isAfter(now.minusSeconds(3600)) }.take(count)

    fun sorted(): WeatherSnapshot = copy(hourly = hourly.sortedBy { it.time }, daily = daily.sortedBy { it.date })

    companion object {
        /** From this age on a forecast [isWorthRenewing]. */
        const val RENEWAL_AGE_SECONDS = 10 * 60L
    }
}
