package com.pofuduk.core.longrange

import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.util.InstantSerializer
import com.pofuduk.core.util.roundedHalfAway
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

// Port of the iOS `LongRangeModels.swift` (PofudukCore/LongRange). The published-GEFS pipeline of iOS (GRIB2
// decoding, NOMADS run resolver, published files, terrain height lookup) is not ported: the iOS app reads Open-Meteo
// since that job's schedule was cancelled (LONG_RANGE_FORECAST.md §2a, §4f), and so does Android.

/**
 * Normalised forecast variables. Units are fixed per variable: temperatures in °C, precipitation in mm,
 * wind in m/s, pressure in hPa, humidity and cloud cover in %, snow depth in m.
 */
@Serializable
enum class ForecastVariable {
    /** Instantaneous 2 m air temperature (°C): daily-life temperature. */
    TEMPERATURE_2M,
    /** Highest / lowest 2 m temperature inside a window (°C). */
    TEMPERATURE_2M_MAX, TEMPERATURE_2M_MIN,
    /** Instantaneous temperature at 850 hPa (°C). Describes the air mass only; never a surface or felt temperature. */
    TEMPERATURE_850HPA,
    /** Amount accumulated inside a window (mm). An amount, not a probability. */
    PRECIPITATION,
    /** Instantaneous 2 m relative humidity (%). */
    RELATIVE_HUMIDITY_2M,
    /** Instantaneous 10 m wind components (m/s): towards the east and towards the north. The model gives no gusts. */
    WIND_U_10M, WIND_V_10M,
    /** Instantaneous mean sea level pressure (hPa). */
    SEA_LEVEL_PRESSURE,
    /** Share of a window in which the model's precipitation type is snow (0...1), the model's window average. */
    SNOW_FRACTION,
    /** Instantaneous snow depth on the ground (m). A value of the model's land surface on a coarse grid. */
    SNOW_DEPTH,
    /** Mean cloud cover of the whole sky inside a window (%, 0...100). */
    CLOUD_COVER;

    /** Windowed variables cover a period; the others are values at one instant. */
    val isWindowed: Boolean
        get() = when (this) {
            TEMPERATURE_2M_MAX, TEMPERATURE_2M_MIN, PRECIPITATION, SNOW_FRACTION, CLOUD_COVER -> true
            else -> false
        }

    /** Added after the first published files: a file without them is still read, they are just missing. */
    val isOptional: Boolean
        get() = when (this) {
            TEMPERATURE_2M, TEMPERATURE_2M_MAX, TEMPERATURE_2M_MIN, TEMPERATURE_850HPA, PRECIPITATION -> false
            else -> true
        }

    /** A value outside this range means a wrong unit or field. */
    val plausibleRange: ClosedFloatingPointRange<Double>
        get() = when (this) {
            TEMPERATURE_2M, TEMPERATURE_2M_MAX, TEMPERATURE_2M_MIN, TEMPERATURE_850HPA -> -120.0..80.0
            PRECIPITATION -> 0.0..2000.0
            RELATIVE_HUMIDITY_2M, CLOUD_COVER -> 0.0..100.0
            WIND_U_10M, WIND_V_10M -> -150.0..150.0
            SEA_LEVEL_PRESSURE -> 850.0..1100.0
            SNOW_FRACTION -> 0.0..1.0
            SNOW_DEPTH -> 0.0..15.0
        }
}

@Serializable
enum class ForecastModelID {
    GFS_ENSEMBLE, ECMWF_ENSEMBLE, ICON, GEM_ENSEMBLE, WETTERZENTRALE;

    /** How the report's sentences name the model. */
    val turkishName: String
        get() = when (this) {
            GFS_ENSEMBLE -> "NOAA"
            ECMWF_ENSEMBLE -> "ECMWF"
            ICON -> "Alman ICON"
            GEM_ENSEMBLE -> "Kanada GEM"
            WETTERZENTRALE -> "Wetterzentrale"
        }
}

/** One model cycle, identified by its UTC reference time. */
@Serializable
data class ForecastRun(@Serializable(with = InstantSerializer::class) val referenceTime: Instant) {
    /** "2026113006" */
    val identifier: String get() = dayStamp + hourStamp
    val dayStamp: String get() = utc.format(DateTimeFormatter.ofPattern("yyyyMMdd", Locale.ROOT))
    val hourStamp: String get() = utc.format(DateTimeFormatter.ofPattern("HH", Locale.ROOT))
    private val utc get() = referenceTime.atOffset(ZoneOffset.UTC)

    companion object {
        /** From "2026113006"; null for anything that isn't a real date and hour. */
        fun fromIdentifier(identifier: String): ForecastRun? {
            if (identifier.length != 10 || !identifier.all { it in '0'..'9' }) return null
            return try {
                val time = LocalDateTime.parse(identifier, DateTimeFormatter.ofPattern("uuuuMMddHH", Locale.ROOT)
                    .withResolverStyle(java.time.format.ResolverStyle.STRICT))
                ForecastRun(time.toInstant(ZoneOffset.UTC))
            } catch (e: DateTimeParseException) {
                null
            }
        }
    }
}

/** How much of a run was published when it was checked. */
@Serializable
data class RunCompleteness(val run: ForecastRun, val availableFiles: Int, val expectedFiles: Int) {
    val isComplete: Boolean get() = expectedFiles > 0 && availableFiles == expectedFiles
}

/** The newest complete run, plus the newer ones that were passed over. */
@Serializable
data class RunSelection(
    val run: ForecastRun,
    val newerIncomplete: List<RunCompleteness> = emptyList(),
    /**
     * The last hour after the start of the run that a report can use, when the source has the run beyond the regular
     * horizon ([OpenMeteoEnsemble.lastHour]); null everywhere else.
     */
    val lastHour: Int? = null,
)

@Serializable
data class EnsembleStep(
    /** The instant of the value, or the end of its window. */
    @Serializable(with = InstantSerializer::class) val validTime: Instant,
    /** Set for windowed variables only. */
    @Serializable(with = InstantSerializer::class) val windowStart: Instant? = null,
    /** Member number (0 = control) → value. A member without data is absent, never zero. */
    val values: Map<Int, Double>,
)

/** Where the numbers of a forecast came from, beyond the model. null = the files the iOS data job publishes. */
@Serializable
enum class ForecastProvenance {
    /** Open-Meteo's ensemble API (derived hourly values, its own height correction). */
    OPEN_METEO,
}

/** Normalised ensemble data for one grid point of one run. */
@Serializable
data class EnsembleForecast(
    val model: ForecastModelID,
    val selection: RunSelection,
    val requested: Coordinate,
    /** The model grid point the values belong to (not the user's exact position). */
    val gridPoint: Coordinate,
    val gridSpacingDegrees: Double,
    val expectedMembers: Int,
    val horizonHours: Int,
    /** Every requested step is listed, even when no member delivered it. */
    val series: Map<ForecastVariable, List<EnsembleStep>>,
    @Serializable(with = InstantSerializer::class) val retrievedAt: Instant,
    val failedRequests: Int = 0,
    /** Height (m) of the model's smoothed surface at the grid point; null when it couldn't be read. */
    val modelElevation: Double? = null,
    /** True when a newer fetch failed and this is the last successful copy. */
    val isCachedFallback: Boolean = false,
    val provenance: ForecastProvenance? = null,
) {
    val run: ForecastRun get() = selection.run
}

/** Errors of the long-range module (iOS `LongRangeError`). */
sealed class LongRangeError(message: String) : Exception(message) {
    data class NoCompleteRun(val runs: List<RunCompleteness>) : LongRangeError("no complete run")
    object RateLimited : LongRangeError("rate limited")
    object Network : LongRangeError("network")
    data class InvalidData(val detail: String) : LongRangeError("invalid data: $detail")
    object OutOfForecastRange : LongRangeError("out of forecast range")
    /** No data for this location. */
    object OutOfCoverage : LongRangeError("out of coverage")
    /** The newest data there is has passed `LongRangeForecastService.MAXIMUM_RUN_AGE_SECONDS`. */
    object TooOld : LongRangeError("too old")

    val turkishMessage: String
        get() = when (this) {
            OutOfCoverage -> "Bu konum için uzun vadeli veri yok. Şimdilik yalnız Türkiye ve yakın çevresi kapsanıyor."
            Network -> "Tahmin verisine ulaşamadım. İnternet bağlantını kontrol edip tekrar dene."
            RateLimited -> "Veri kaynağı geçici olarak sınırlama uyguluyor. Biraz sonra tekrar dene."
            is NoCompleteRun -> "Henüz tamamlanmış bir tahmin yok. Biraz sonra tekrar dene."
            is InvalidData -> "Tahmin verisini okuyamadım. Daha sonra tekrar dene."
            OutOfForecastRange -> "Bu tarih tahmin süresinin dışında."
            TooOld -> "Elimdeki tahmin verisi çok eski olduğu için göstermiyorum. İnternete bağlanıp tekrar dene."
        }
}

/** NOAA GEFS constants (iOS `GEFS`); the Open-Meteo source serves the same members and windows. */
object GEFS {
    /** Control (0) + 30 perturbed members. */
    val members: List<Int> = (0..30).toList()
    const val GRID_SPACING = 0.5
    const val MAX_HORIZON_HOURS = 384
    /** Windowed fields reset every 6 hours, so 6-hourly steps give clean, non-overlapping windows. */
    const val STEP_HOURS = 6

    fun forecastHours(horizonHours: Int): List<Int> =
        (STEP_HOURS..minOf(horizonHours, MAX_HORIZON_HOURS) step STEP_HOURS).toList()

    fun gridPoint(coordinate: Coordinate): Coordinate = Coordinate(
        latitude = (coordinate.latitude / GRID_SPACING).roundedHalfAway() * GRID_SPACING,
        longitude = (coordinate.longitude / GRID_SPACING).roundedHalfAway() * GRID_SPACING,
    )
}
