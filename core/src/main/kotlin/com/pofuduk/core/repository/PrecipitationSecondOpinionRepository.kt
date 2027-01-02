package com.pofuduk.core.repository

import com.pofuduk.core.engine.WeatherSummaryEngine
import com.pofuduk.core.engine.WeatherThresholds
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.LocationPreference
import com.pofuduk.core.model.Place
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.provider.CurrentConditionsObservation
import com.pofuduk.core.provider.CurrentConditionsReconciler
import com.pofuduk.core.provider.WeatherProvider
import com.pofuduk.core.provider.WeatherRepository
import com.pofuduk.core.util.localDate
import com.pofuduk.core.util.secondsSince
import com.pofuduk.core.util.startInstant
import com.pofuduk.core.util.startOfHour
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max

/**
 * Adds precipitation a second forecast model sees but the primary one misses (port of the iOS merger).
 * Rule: precipitation reported by either source wins; the second source never removes any, and
 * temperatures, wind and everything else stay from the primary forecast. Snow is the one difference of
 * type: where the second source says snow and the primary one has rain or drizzle, it is snow
 * (a thunderstorm stays a thunderstorm).
 */
object PrecipitationMerger {
    private data class Added(val mm: Double, val probability: Int, val condition: WeatherCondition)

    /**
     * Checked: the hours from the current one to the end of tomorrow, so that tomorrow's parts on the "Yarın" card and
     * the day as a whole say the same. The hour that has just ended gets missed precipitation too, so that a "now" from
     * the second source has its hour ([WeatherSummaryEngine.laterPrecipitationRelation]); it counts for nothing else.
     */
    fun merge(
        primary: WeatherSnapshot,
        second: WeatherSnapshot,
        now: Instant,
        thresholds: WeatherThresholds = WeatherThresholds.DEFAULT,
    ): WeatherSnapshot {
        val engine = WeatherSummaryEngine(thresholds)
        val zone = primary.place.timeZone
        val hourStart = now.startOfHour(zone)
        val today = now.localDate(zone)
        val tomorrow = today.plusDays(1)
        val checkedUntil = today.plusDays(2).startInstant(zone)
        var used = false

        val observation = CurrentConditionsObservation(condition = second.current.condition, observedAt = second.current.time)
        var current = CurrentConditionsReconciler.reconcile(primary.current, observation, now)
        if (second.current.condition == WeatherCondition.SNOW && current.condition != WeatherCondition.THUNDERSTORM &&
            current.condition != WeatherCondition.HAIL &&
            abs(now.secondsSince(second.current.time)) <= CurrentConditionsReconciler.MAX_OBSERVATION_AGE
        ) {
            current = current.copy(condition = WeatherCondition.SNOW)
        }
        if (current != primary.current) used = true

        val added = mutableMapOf<LocalDate, Added>()
        val hourly = primary.hourly.map { hour ->
            val hasEnded = hour.time.isBefore(hourStart)
            if (hour.time.isBefore(hourStart.minusSeconds(3600)) || !hour.time.isBefore(checkedUntil)) return@map hour
            val other = second.hourly.firstOrNull { abs(it.time.secondsSince(hour.time)) < 1 } ?: return@map hour
            // Snow: the second source says so, or it is snowing now and this is the current hour.
            val snow = other.condition == WeatherCondition.SNOW ||
                (current.condition == WeatherCondition.SNOW && hour.time == hourStart)
            fun nameSnow(value: HourlyForecast): HourlyForecast {
                if (!snow || value.condition == WeatherCondition.SNOW || value.condition == WeatherCondition.THUNDERSTORM ||
                    value.condition == WeatherCondition.HAIL ||
                    !(value.condition.isPrecipitation || engine.isWetCandidate(value))
                ) {
                    return value
                }
                used = true
                return value.copy(condition = WeatherCondition.SNOW)
            }
            val otherMm = other.precipitationMm ?: 0.0
            if (engine.isWetCandidate(hour) || !engine.isWetCandidate(other) ||
                !(other.condition.isPrecipitation || otherMm >= thresholds.minimumWetHourMm)
            ) {
                return@map if (hasEnded) hour else nameSnow(hour)
            }
            val extra = max(0.0, otherMm - (hour.precipitationMm ?: 0.0))
            val wet = hour.copy(
                precipitationProbability = max(hour.precipitationProbability ?: 0, engine.effectiveProbability(other)),
                precipitationMm = max(hour.precipitationMm ?: 0.0, otherMm),
                condition = when {
                    hour.condition.isPrecipitation -> hour.condition
                    other.condition.isPrecipitation -> other.condition
                    otherMm < 0.5 -> WeatherCondition.DRIZZLE
                    else -> WeatherCondition.RAIN
                },
            )
            if (hasEnded) return@map wet
            used = true
            val merged = nameSnow(wet)

            val day = merged.time.localDate(zone)
            val entry = added[day] ?: Added(0.0, 0, merged.condition)
            val heavier = CurrentConditionsReconciler.severity(merged.condition) > CurrentConditionsReconciler.severity(entry.condition)
            added[day] = Added(
                mm = entry.mm + extra,
                probability = max(entry.probability, merged.precipitationProbability ?: 0),
                condition = if (heavier) merged.condition else entry.condition,
            )
            merged
        }

        // Snow for the day as a whole, for the days the hourly check reaches (today and tomorrow).
        val checkedDays = setOf(today, tomorrow)
        val daily = primary.daily.map { original ->
            val date = original.date.localDate(zone)
            val day = added[date]?.let { extra ->
                original.copy(
                    precipitationProbability = max(original.precipitationProbability ?: 0, extra.probability),
                    precipitationSumMm = (original.precipitationSumMm ?: 0.0) + extra.mm,
                    condition = if (original.condition.isPrecipitation) original.condition else extra.condition,
                )
            } ?: original
            if (!day.condition.isPrecipitation || day.condition == WeatherCondition.SNOW ||
                day.condition == WeatherCondition.THUNDERSTORM || day.condition == WeatherCondition.HAIL ||
                date !in checkedDays ||
                second.daily.none { it.condition == WeatherCondition.SNOW && it.date.localDate(zone) == date }
            ) {
                return@map day
            }
            used = true
            day.copy(condition = WeatherCondition.SNOW)
        }

        // Only credited (and attributed in the UI) when its data is actually shown.
        if (!used) return primary
        return primary.copy(current = current, hourly = hourly, daily = daily, crossCheckSource = second.source)
    }
}

/**
 * Checks an Apple Weather forecast against a second provider for missed precipitation (port of the iOS repository).
 * Best effort: failures, timeouts, demo, stale and fallback forecasts leave the snapshot unchanged.
 * The second forecast is reused for [ttlSeconds] per ~1 km cell to limit calls. When a new one cannot be had, the last
 * one counts for up to [maxReuseSeconds]: rain that only it saw is not gone because it did not answer. In memory only, so
 * not after the process was ended.
 * Give [second] an HTTP client with a short timeout of its own: that one ends the wait. Blocking I/O is not interrupted by
 * [timeoutMillis], which would only throw away an answer that was waited for anyway, so it is far above what the client needs
 * (its 5 s count per address and per read).
 */
class PrecipitationSecondOpinionRepository(
    private val base: WeatherRepository,
    private val second: WeatherProvider,
    private val timeoutMillis: Long = 30_000,
    private val ttlSeconds: Double = 15.0 * 60,
    private val maxReuseSeconds: Double = 3.0 * 3600,
    private val now: () -> Instant = { Instant.now() },
) : WeatherRepository {
    private val mutex = Mutex()
    private val cache = mutableMapOf<String, Pair<WeatherSnapshot, Instant>>()

    override suspend fun snapshot(place: Place, forceRefresh: Boolean): WeatherSnapshot {
        val snapshot = base.snapshot(place, forceRefresh)
        val date = now()
        if (snapshot.source != WeatherDataSource.APPLE_WEATHER || snapshot.isStale(date)) {
            // A newer forecast of the second source came in as the main one: its older answer must not bring rain back.
            if (snapshot.source == second.source) {
                val key = CachedWeatherRepository.key(place)
                mutex.withLock { if (cache[key]?.second?.isBefore(snapshot.retrievedAt) == true) cache.remove(key) }
            }
            return snapshot
        }
        val other = secondForecast(place, date) ?: return snapshot
        return PrecipitationMerger.merge(snapshot, other, date)
    }

    private suspend fun secondForecast(place: Place, at: Instant): WeatherSnapshot? {
        val key = CachedWeatherRepository.key(place)
        cached(key, at, ttlSeconds)?.let { return it }
        // ~1 km is enough for a forecast and shares less location.
        val coarse = LocationPreference.coarsened(place)
        val fetched = try {
            withTimeoutOrNull(timeoutMillis) { second.fetchSnapshot(coarse) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (fetched == null) return cached(key, at, maxReuseSeconds)
        mutex.withLock { cache[key] = fetched to at }
        return fetched
    }

    private suspend fun cached(key: String, at: Instant, maxAge: Double): WeatherSnapshot? =
        mutex.withLock { cache[key] }?.takeIf { (_, storedAt) -> at.secondsSince(storedAt) < maxAge }?.first
}
