@file:UseSerializers(InstantSerializer::class)

package com.pofuduk.core.widget

import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.model.LocationPreference
import com.pofuduk.core.model.Place
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.util.InstantSerializer
import com.pofuduk.core.util.localDate
import com.pofuduk.core.util.secondsSince
import com.pofuduk.core.util.startOfDay
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.Instant

/**
 * The one forecast the home screen widget shows from: everything on it is worked out from this value and the clock.
 * Demo data never becomes one (only [sample], which is never stored).
 */
@Serializable
@ConsistentCopyVisibility
data class WidgetForecast internal constructor(
    val snapshot: WeatherSnapshot,
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
) {
    /** From here on there is nothing to show: too old, or no stored hour left. */
    val expiredFrom: Instant
        get() {
            val last = snapshot.hourly.lastOrNull() ?: return snapshot.retrievedAt
            return minOf(snapshot.retrievedAt.plusSeconds(MAX_AGE_SECONDS), last.time.plusSeconds(3600))
        }

    /** More than 10 minutes ahead of the clock: the clock was set back. A few minutes are ordinary drift. */
    internal fun isFromFuture(at: Instant): Boolean = at.secondsSince(snapshot.retrievedAt) < -600

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1

        /**
         * Older than this → Pofuduk sleeps. Longer than the 6 hours of `CachedWeatherRepository`, which judge an old
         * reading: the widget shows the forecast made for this very hour, with the day and time it is from.
         */
        const val MAX_AGE_SECONDS = 12 * 3600L

        /** Keeps what the widget can show within [MAX_AGE_SECONDS], and the place only to ~1 km. null for demo data and without hours. */
        fun of(snapshot: WeatherSnapshot): WidgetForecast? {
            if (snapshot.source == WeatherDataSource.DEMO) return null
            val from = snapshot.retrievedAt.minusSeconds(3600)
            val to = snapshot.retrievedAt.plusSeconds(40 * 3600)
            val today = snapshot.retrievedAt.startOfDay(snapshot.place.timeZone)
            val sorted = snapshot.sorted()
            val kept = sorted.copy(
                place = LocationPreference.coarsened(snapshot.place),
                hourly = sorted.hourly.filter { it.time >= from && it.time < to },
                daily = sorted.daily.filter { it.date >= today }.take(3),
            )
            return if (kept.hourly.isEmpty()) null else WidgetForecast(kept)
        }

        // Sample

        /** Labelled sample for the widget list and for pictures. Show it only at [sampleMoment]; never store it. */
        fun sample(now: Instant): WidgetForecast =
            WidgetForecast(MockWeatherData.snapshot(MockWeatherData.Scenario.RAINY_AFTERNOON, sampleMoment(now)))

        /** 11.00 today in Istanbul. */
        fun sampleMoment(now: Instant): Instant {
            val zone = MockWeatherData.istanbul.timeZone
            return now.localDate(zone).atTime(11, 0).atZone(zone).toInstant()
        }

        // Replacing

        /**
         * Another place always replaces; the same place only with a newer forecast: an offline copy from the cache lacks
         * the rain that `PrecipitationSecondOpinionRepository` added. The same forecast replaces when it has that second
         * opinion and the stored one has none. The same place = the same ~1 km square, whatever its name and source (without
         * a connection the district can be missing). A stored one from the future (the clock was set back) shows nothing and
         * must not block the real one.
         */
        fun shouldReplace(stored: WidgetForecast?, new: WidgetForecast, now: Instant = Instant.now()): Boolean {
            if (stored == null || stored.snapshot.place.coordinate != new.snapshot.place.coordinate) return true
            if (new.snapshot.retrievedAt > stored.snapshot.retrievedAt || stored.isFromFuture(now)) return true
            return new.snapshot.retrievedAt == stored.snapshot.retrievedAt &&
                new.snapshot.crossCheckSource != null && stored.snapshot.crossCheckSource == null
        }

        /**
         * What to store when the app shows [new]; null = nothing changes. Where the stored weather stays, it still takes over
         * how the app names the place now (name, district, "Son bilinen konum").
         */
        fun toStore(stored: WidgetForecast?, new: WidgetForecast, now: Instant = Instant.now()): WidgetForecast? = when {
            stored == null || shouldReplace(stored, new, now) -> new
            stored.snapshot.place == new.snapshot.place -> null
            else -> WidgetForecast(stored.snapshot.copy(place = new.snapshot.place))
        }

        /**
         * For a fetch the widget made by itself for [asked]: it may come back after the app stored another place, or after
         * "Verilerimi sil", and must undo neither.
         */
        fun ownFetchMayReplace(asked: Place, stored: WidgetForecast?, new: WidgetForecast, now: Instant = Instant.now()): Boolean {
            if (stored == null || stored.snapshot.place != LocationPreference.coarsened(asked)) return false
            return shouldReplace(stored, new, now)
        }
    }
}

/** When the widget asks for a new forecast. */
object WidgetRefresh {
    /** "About every 2 hours": a little less, because Android's hourly worker drifts. */
    const val INTERVAL_SECONDS = 110 * 60L
    /** After a failed fetch. */
    const val RETRY_INTERVAL_SECONDS = 30 * 60L
    /** Never sooner than this, whatever the stored forecast says. */
    const val MINIMUM_GAP_SECONDS = 15 * 60L

    fun isDue(stored: WidgetForecast?, place: Place, now: Instant): Boolean {
        if (stored == null || stored.snapshot.place.coordinate != LocationPreference.coarsened(place).coordinate) return true
        val age = now.secondsSince(stored.snapshot.retrievedAt)
        return age >= INTERVAL_SECONDS || age < 0
    }

    /** When the iPhone should ask the widget for a new timeline; null = not before the app stores a forecast. */
    fun nextReload(stored: WidgetForecast?, now: Instant, fetchFailed: Boolean): Instant? {
        if (stored == null) return null
        if (fetchFailed) return now.plusSeconds(RETRY_INTERVAL_SECONDS)
        return maxOf(stored.snapshot.retrievedAt.plusSeconds(INTERVAL_SECONDS), now.plusSeconds(MINIMUM_GAP_SECONDS))
    }
}
