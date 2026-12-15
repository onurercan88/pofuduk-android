package com.pofuduk.core.provider

import com.pofuduk.core.model.Coordinate
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.ZoneId
import java.util.Locale

/**
 * The time zone of a coordinate, from Open-Meteo (`timezone=auto`): needed for a place abroad that the platform
 * geocoder found, which tells none. Only the coordinate is sent, rounded as for a forecast.
 */
class OpenMeteoTimeZone(
    private val http: HttpClient,
    private val baseUrl: String = "https://api.open-meteo.com/v1/forecast",
) {
    @Serializable
    private data class Response(val timezone: String? = null)

    internal fun url(coordinate: Coordinate): String = String.format(
        Locale.ROOT, "%s?latitude=%.2f&longitude=%.2f&timezone=auto&forecast_days=1&daily=weather_code",
        baseUrl, coordinate.latitude, coordinate.longitude,
    )

    /** An IANA identifier ("Europe/Berlin"), or null when it could not be had. */
    suspend fun zoneAt(coordinate: Coordinate): String? = try {
        val response = http.get(url(coordinate))
        if (response.statusCode != 200) {
            null
        } else {
            json.decodeFromString(Response.serializer(), response.text).timezone?.also { ZoneId.of(it) }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
