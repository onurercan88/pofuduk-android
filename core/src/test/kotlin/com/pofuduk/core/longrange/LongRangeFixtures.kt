package com.pofuduk.core.longrange

import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.provider.HttpClient
import com.pofuduk.core.provider.HttpResponse
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Port of the iOS `LongRangeFixtures`: the synthetic normalised forecast builder. The GRIB2 builders and the real
 * NOMADS responses of iOS are not needed (the published-GEFS pipeline is not ported).
 */
object LongRangeFixtures {
    val istanbul = Coordinate(latitude = 41.01, longitude = 28.98)
    val istanbulZone: ZoneId = ZoneId.of("Europe/Istanbul")

    fun utc(year: Int, month: Int, day: Int, hour: Int = 0): Instant =
        LocalDateTime.of(year, month, day, hour, 0).toInstant(ZoneOffset.UTC)

    /** A forecast whose values come from `value(variable, stepIndex, member)`; null = missing. */
    fun forecast(
        run: Instant = utc(2026, 11, 30), days: Int = 4, members: Int = 31,
        value: (ForecastVariable, Int, Int) -> Double?,
    ): EnsembleForecast {
        val series = mutableMapOf<ForecastVariable, List<EnsembleStep>>()
        for (variable in ForecastVariable.entries) {
            series[variable] = (0 until days * 4).map { index ->
                val end = run.plusSeconds((index + 1) * 6 * 3600L)
                val values = mutableMapOf<Int, Double>()
                for (member in 0 until members) value(variable, index, member)?.let { values[member] = it }
                EnsembleStep(
                    validTime = end, windowStart = if (variable.isWindowed) end.minusSeconds(6 * 3600L) else null, values = values,
                )
            }
        }
        return EnsembleForecast(
            model = ForecastModelID.GFS_ENSEMBLE, selection = RunSelection(ForecastRun(run)),
            requested = istanbul, gridPoint = Coordinate(latitude = 41.0, longitude = 29.0),
            gridSpacingDegrees = 0.5, expectedMembers = members, horizonHours = days * 24,
            series = series, retrievedAt = run.plusSeconds(6 * 3600L),
        )
    }
}

/** `value(variable, stepIndex, member)` of a synthetic forecast; null = missing. */
internal typealias Values = (ForecastVariable, Int, Int) -> Double?

/** Answers by URL and remembers what was asked. */
class RoutedHttpClient(var route: (String) -> HttpResponse) : HttpClient {
    val requests = mutableListOf<String>()

    override suspend fun get(url: String, headers: Map<String, String>): HttpResponse {
        requests += url
        return route(url)
    }
}
