package com.pofuduk.core.longrange

import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.provider.WeatherException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.util.Locale

/**
 * Reopening a report must not download everything again: one entry per grid cell, parameters, horizon and run
 * (iOS `CachedEnsembleForecastRepository`). Only the cheap run check goes to the network when the run hasn't changed.
 * [directory]: where JSON copies survive restarts; null keeps them in memory only.
 */
class CachedEnsembleForecastRepository(
    private val provider: EnsembleForecastProvider,
    private val directory: File? = null,
) {
    private val mutex = Mutex()
    private val memory = mutableMapOf<String, EnsembleForecast>()
    private val inFlight = mutableMapOf<String, CompletableDeferred<EnsembleForecast>>()

    suspend fun ensembleForecast(coordinate: Coordinate, horizonHours: Int, now: Instant): EnsembleForecast {
        val cell = provider.gridPoint(coordinate)
        val position = String.format(Locale.ROOT, "%.2f_%.2f", cell.latitude, cell.longitude)
        val prefix = "${prefixOf(provider)}${CONTENTS}_${position}_${horizonHours}_"
        return try {
            val selection = provider.latestRun(horizonHours, now)
            // A run that has grown since ([RunSelection.lastHour]) is another entry: the first copy ends too early.
            val key = prefix + selection.run.identifier + (selection.lastHour?.let { "-$it" } ?: "")
            mutex.withLock { load(key) }?.let { return it.copy(requested = coordinate, selection = selection) }
            // Requests for the same entry share one download.
            val (deferred, owner) = mutex.withLock {
                inFlight[key]?.let { it to false } ?: CompletableDeferred<EnsembleForecast>().also { inFlight[key] = it }.let { it to true }
            }
            val forecast = if (owner) {
                try {
                    provider.forecast(coordinate, selection, horizonHours, now).also { deferred.complete(it) }
                } catch (e: Throwable) {
                    deferred.completeExceptionally(e)
                    throw e
                } finally {
                    mutex.withLock { inFlight.remove(key) }
                }
            } else {
                deferred.await()
            }.copy(requested = coordinate)
            // A download with gaps isn't kept, so the next request tries again.
            if (forecast.failedRequests == 0) mutex.withLock { store(forecast, key, prefix) }
            forecast
        } catch (e: LongRangeError.Network) {
            fallback(prefix, coordinate, e)
        } catch (e: LongRangeError.RateLimited) {
            fallback(prefix, coordinate, e)
        } catch (e: WeatherException) {
            fallback(prefix, coordinate, LongRangeError.Network)
        }
    }

    /** "Delete my data": forgets every stored forecast. */
    suspend fun removeAll() = mutex.withLock {
        memory.clear()
        files(prefixOf(provider)).forEach { it.delete() }
    }

    /** Last successful data, flagged; the report also shows its run time and age. */
    private suspend fun fallback(prefix: String, coordinate: Coordinate, error: LongRangeError): EnsembleForecast {
        val cached = mutex.withLock { newest(prefix) } ?: throw error
        // What was true about newer runs when this copy was made may not be true now.
        return cached.copy(
            requested = coordinate, isCachedFallback = true, selection = cached.selection.copy(newerIncomplete = emptyList()),
        )
    }

    private fun load(key: String): EnsembleForecast? {
        memory[key]?.let { return it }
        val file = directory?.let { File(it, "$key.json") }?.takeIf { it.isFile } ?: return null
        val value = runCatching { json.decodeFromString(EnsembleForecast.serializer(), file.readText()) }.getOrNull() ?: return null
        memory[key] = value
        return value
    }

    private fun newest(prefix: String): EnsembleForecast? {
        val keys = memory.keys.filter { it.startsWith(prefix) }.toMutableSet()
        files(prefix).forEach { keys += it.nameWithoutExtension }
        // Keys end in the run identifier (yyyymmddhh), at most followed by its last hour, so they sort by run.
        return keys.sortedDescending().firstNotNullOfOrNull { load(it) }
    }

    private fun store(forecast: EnsembleForecast, key: String, prefix: String) {
        memory.keys.filter { it.startsWith(prefix) }.forEach { memory.remove(it) }
        memory[key] = forecast
        val directory = directory ?: return
        directory.mkdirs()
        // The older copies of this place, and those of any place from before [CONTENTS] last changed.
        val model = prefixOf(provider)
        files(model).filter { it.name.startsWith(prefix) || !it.name.startsWith("$model${CONTENTS}_") }.forEach { it.delete() }
        runCatching {
            val temporary = File(directory, "$key.json.tmp")
            temporary.writeText(json.encodeToString(EnsembleForecast.serializer(), forecast))
            temporary.renameTo(File(directory, "$key.json"))
        }
    }

    private fun files(prefix: String): List<File> =
        directory?.listFiles()?.filter { it.name.startsWith(prefix) && it.extension == "json" } ?: emptyList()

    private companion object {
        /** What a copy holds, as part of its name: a copy made before this last changed is not read any more. */
        const val CONTENTS = "t2m-tmax-tmin-t850-apcp-rh-wind-msl-snow-cloud"

        val json = Json { ignoreUnknownKeys = true; allowSpecialFloatingPointValues = true }

        /** iOS uses the raw value of the model id ("gfsEnsemble_"). */
        fun prefixOf(provider: EnsembleForecastProvider) = when (provider.descriptor.id) {
            ForecastModelID.GFS_ENSEMBLE -> "gfsEnsemble_"
            ForecastModelID.ECMWF_ENSEMBLE -> "ecmwfEnsemble_"
            ForecastModelID.ICON -> "icon_"
            ForecastModelID.GEM_ENSEMBLE -> "gemEnsemble_"
            ForecastModelID.WETTERZENTRALE -> "wetterzentrale_"
        }
    }
}
