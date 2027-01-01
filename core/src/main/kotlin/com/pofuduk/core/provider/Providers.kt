package com.pofuduk.core.provider

import com.pofuduk.core.model.Place
import com.pofuduk.core.model.WarningAvailability
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant

/** Spec: IWeatherProvider. Adapter for one external forecast service. */
interface WeatherProvider {
    val source: WeatherDataSource
    /** Maximum number of forecast days this provider/plan returns. */
    val maxForecastDays: Int
    suspend fun fetchSnapshot(place: Place): WeatherSnapshot
}

/** Spec: IWeatherRepository. Combines providers, cache and fallback. */
interface WeatherRepository {
    suspend fun snapshot(place: Place, forceRefresh: Boolean): WeatherSnapshot
}

/**
 * For opening the app: whoever reads the time on the widget and opens the app expects a newer forecast on both, so one from the
 * cache that [WeatherSnapshot.isWorthRenewing] is replaced if possible. Questions, matches and journeys keep using the cache.
 * [patienceMillis]: after that the one from the cache has to do, for a screen that is still empty.
 */
suspend fun WeatherRepository.renewedSnapshot(
    place: Place, forceRefresh: Boolean = false, now: Instant, patienceMillis: Long? = null,
): WeatherSnapshot {
    val found = snapshot(place, forceRefresh)
    // A stale one means that the providers were asked just now, without success.
    if (forceRefresh || found.isStale(now) || !found.isWorthRenewing(now)) return found
    // A job of its own: the request does not react to being cancelled, as a child it would hold up the end of the patience.
    val newer = CoroutineScope(currentCoroutineContext() + SupervisorJob()).async {
        try {
            snapshot(place, forceRefresh = true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
    return try {
        (if (patienceMillis == null) newer.await() else withTimeoutOrNull(patienceMillis) { newer.await() }) ?: found
    } finally {
        newer.cancel()
    }
}

/** Spec: ILocationProvider. */
interface LocationProvider {
    suspend fun currentPlace(): Place
}

/** Spec: IMGMWarningProvider. Only authorized official sources may implement this. */
interface MGMWarningProvider {
    suspend fun warnings(): WarningAvailability
}

/** Spec: IWeatherAlertRepository. */
interface WeatherAlertRepository {
    suspend fun warnings(place: Place, at: Instant): WarningAvailability
}

enum class WeatherError {
    NETWORK, INVALID_RESPONSE, RATE_LIMITED, MISSING_API_KEY, OUT_OF_FORECAST_RANGE, NO_DATA;

    /** Short Turkish explanation for the user. Never claims data that wasn't retrieved. */
    val turkishExplanation: String
        get() = when (this) {
            NETWORK -> "İnternet bağlantını kontrol edebilirsin."
            RATE_LIMITED -> "Hava durumu servisi şu an çok yoğun, biraz sonra tekrar deneyeceğim."
            MISSING_API_KEY -> "Hava durumu servisine bağlanmak için gerekli ayar eksik."
            INVALID_RESPONSE -> "Hava durumu servisinden anlaşılır bir yanıt alamadım."
            OUT_OF_FORECAST_RANGE -> "İstediğin tarih için tahmin henüz yayımlanmadı."
            NO_DATA -> "Bu konum için hava durumu bilgisi bulunamadı."
        }
}

class WeatherException(val error: WeatherError) : Exception(error.name)
