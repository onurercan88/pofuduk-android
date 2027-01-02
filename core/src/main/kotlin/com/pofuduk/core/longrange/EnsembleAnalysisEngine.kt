package com.pofuduk.core.longrange

import com.pofuduk.core.engine.daytime
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.util.isSameDay
import com.pofuduk.core.util.localDate
import com.pofuduk.core.util.roundedInt
import com.pofuduk.core.util.secondsSince
import com.pofuduk.core.util.startOfDay
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

// Port of the iOS `EnsembleAnalysisEngine.swift` and `ElevationCorrection.swift` (the correction itself; Android
// has no height source, so it is only applied when a caller passes a place height).

data class EnsembleAnalysisSettings(
    /** A member is "wet" when its total reaches this amount. */
    val wetThresholdMm: Double = 0.1,
    val significantThresholdMm: Double = 1.0,
    /** Fewer valid members than this → no statistics at all. */
    val minimumMembers: Int = 10,
    /** Fewer valid members than this → no percentiles. */
    val minimumMembersForPercentiles: Int = 20,
    /** Scenarios "diverge" at this standard deviation of the daily maximum (°C) … */
    val divergentTemperatureStdDev: Double = 3.0,
    /** … or when the chance of precipitation falls in this range (%). */
    val divergentProbability: IntRange = 30..70,
    val staleRunAgeSeconds: Double = 18.0 * 3600,
    /** A member has snow on a day from this much snowfall, as water (mm). About two millimetres of snow. */
    val snowThresholdMm: Double = 0.2,
    /** The members' mean wind of a day counts as having a direction from this speed (m/s). */
    val steadyWindMetresPerSecond: Double = 1.0,
)

data class EnsembleStatistics(
    val count: Int,
    val mean: Double,
    val median: Double,
    /** Population standard deviation of the members ("spread"). Not an accuracy figure. */
    val standardDeviation: Double,
    val minimum: Double,
    val maximum: Double,
    val p10: Double? = null,
    val p25: Double? = null,
    val p50: Double? = null,
    val p75: Double? = null,
    val p90: Double? = null,
) {
    companion object {
        fun of(values: Collection<Double>, settings: EnsembleAnalysisSettings = EnsembleAnalysisSettings()): EnsembleStatistics? {
            val sorted = values.filter { it.isFinite() }.sorted()
            if (sorted.isEmpty() || sorted.size < settings.minimumMembers) return null
            val average = sorted.sum() / sorted.size
            val median = percentile(sorted, 0.5)
            val percentiles = sorted.size >= settings.minimumMembersForPercentiles
            return EnsembleStatistics(
                count = sorted.size, mean = average, median = median,
                standardDeviation = sqrt(sorted.fold(0.0) { sum, x -> sum + (x - average) * (x - average) } / sorted.size),
                minimum = sorted.first(), maximum = sorted.last(),
                p10 = if (percentiles) percentile(sorted, 0.10) else null,
                p25 = if (percentiles) percentile(sorted, 0.25) else null,
                p50 = if (percentiles) median else null,
                p75 = if (percentiles) percentile(sorted, 0.75) else null,
                p90 = if (percentiles) percentile(sorted, 0.90) else null,
            )
        }

        /** Linear interpolation between the two closest ranks. */
        internal fun percentile(sorted: List<Double>, fraction: Double): Double {
            val position = fraction * (sorted.size - 1)
            val low = floor(position).toInt()
            val high = ceil(position).toInt()
            return sorted[low] + (sorted[high] - sorted[low]) * (position - low)
        }
    }
}

data class EnsemblePrecipitation(
    /** Amount in mm across members. */
    val amount: EnsembleStatistics,
    /** Share (%) of valid members reaching the wet threshold. Counted per member, never derived from the mean. */
    val wetProbability: Int,
    val significantProbability: Int,
    val wetMembers: Int,
) {
    val validMembers: Int get() = amount.count

    companion object {
        fun of(totals: Collection<Double>, settings: EnsembleAnalysisSettings = EnsembleAnalysisSettings()): EnsemblePrecipitation? {
            val valid = totals.filter { it.isFinite() }
            val amount = EnsembleStatistics.of(valid, settings) ?: return null
            // A hair of tolerance: packed values such as 0.09999999 mean 0.1 mm.
            fun count(threshold: Double) = valid.count { it >= threshold - 1e-6 }
            val wet = count(settings.wetThresholdMm)
            return EnsemblePrecipitation(
                amount = amount,
                wetProbability = (wet.toDouble() / valid.size * 100).roundedInt(),
                significantProbability = (count(settings.significantThresholdMm).toDouble() / valid.size * 100).roundedInt(),
                wetMembers = wet,
            )
        }
    }
}

/**
 * Snow of one day: what falls and what lies on the ground at the end of the day. Nothing of this is an amount of
 * snow measured on a street: the model's grid is about 50 km wide.
 */
data class EnsembleSnow(
    /** Snowfall as water (mm) across members: each window's precipitation times the model's share of snow. */
    val fall: EnsembleStatistics,
    /** Share (%) of valid members whose snowfall reaches the threshold. Counted per member. */
    val probability: Int,
    val snowyMembers: Int,
    /** Snow depth on the ground at the last time of the day (m), if the model gave it for this place. */
    val depth: EnsembleStatistics?,
    /** Median precipitation (mm) of the model the snow comes from, for the same day. */
    val precipitationMedian: Double?,
) {
    val validMembers: Int get() = fall.count

    companion object {
        fun of(
            falls: Collection<Double>,
            depths: Collection<Double>,
            precipitationMedian: Double? = null,
            settings: EnsembleAnalysisSettings = EnsembleAnalysisSettings(),
        ): EnsembleSnow? {
            val valid = falls.filter { it.isFinite() }
            val fall = EnsembleStatistics.of(valid, settings) ?: return null
            // A hair of tolerance, as for rain.
            val snowy = valid.count { it >= settings.snowThresholdMm - 1e-6 }
            return EnsembleSnow(
                fall = fall, probability = (snowy.toDouble() / valid.size * 100).roundedInt(), snowyMembers = snowy,
                depth = EnsembleStatistics.of(depths, settings), precipitationMedian = precipitationMedian,
            )
        }
    }
}

/**
 * A second model next to the model of the rest of the report: it gave the snow of the days (when the main model has
 * none) and the other opinion the two are compared by ([ModelComparison]).
 */
data class EnsembleSecondModel(
    val model: ForecastModelID,
    /** Members that gave data. */
    val members: Int,
    val gridSpacingDegrees: Double,
    val run: ForecastRun,
    val attribution: String,
    /** The snow of the report's days comes from this model, not from the main one. */
    val providesSnow: Boolean,
)

data class EnsembleWindow(val start: Instant, val end: Instant, val precipitation: EnsemblePrecipitation?)

/** Statistics of one local day. A day holds the 6-hour windows that start on it (in Istanbul 03:00 → 03:00 next day). */
data class EnsembleDay(
    /** Start of the day in the place's time zone. */
    val date: Instant,
    /** 1 = the day the report was made. */
    val dayNumber: Int,
    val windowCount: Int,
    /**
     * Some of the windows that start on the day are missing: today's earlier hours or those after the end of the run.
     * A whole day has four; the days the clocks change have three to five.
     */
    val isPartial: Boolean,
    /** Daily highest / lowest 2 m temperature per member (°C). */
    val maximumTemperature: EnsembleStatistics?,
    val minimumTemperature: EnsembleStatistics?,
    /** Daily mean 850 hPa temperature per member (°C): the air mass, not what is felt. */
    val temperature850: EnsembleStatistics?,
    val precipitation: EnsemblePrecipitation?,
    val windows: List<EnsembleWindow>,
    /** Members without complete data for this day. */
    val missingMembers: List<Int>,
    val scenariosDiverge: Boolean,
    /** Each member's daily highest 2 m temperature (°C), for the member lines. */
    val maximumByMember: Map<Int, Double> = emptyMap(),
    /** Each member's daily highest 10 m wind speed (m/s) of the 6-hourly values. null when the model gave no wind. */
    val windSpeed: EnsembleStatistics? = null,
    /** Where the wind comes from (degrees, 0 = north, 90 = east), when the members' mean wind is steady. */
    val windFromDegrees: Double? = null,
    /** Daily mean 2 m relative humidity per member (%). */
    val humidity: EnsembleStatistics? = null,
    /** Daily mean sea level pressure per member (hPa). */
    val pressure: EnsembleStatistics? = null,
    val snow: EnsembleSnow? = null,
    /** Mean cloud cover of the daytime (06 to 18 local time) per member (%). null when the source gave none for all of it. */
    val cloudCover: EnsembleStatistics? = null,
)

enum class ForecastPeriod(val dayNumbers: IntRange, val title: String) {
    DETAILED(1..3, "1–3. gün: ayrıntılı görünüm"),
    MID_RANGE(4..7, "4–7. gün: eğilim"),
    LONG_RANGE(8..16, "Uzun Vadeli Hava Eğilimi (8–16. gün)"),
}

/** Real height of a place, with the attribution its source requires. */
data class PlaceElevation(val metres: Double, val attribution: String)

/**
 * Moves 2 m temperatures to the place's height with the standard lapse rate. An estimate: inversions and sea or
 * valley effects are not captured. 850 hPa and precipitation are never changed.
 */
data class ElevationCorrection(val modelElevation: Double, val place: PlaceElevation) {
    /** °C added to every member: positive when the model's surface is higher than the place. */
    val temperatureOffset: Double get() = (modelElevation - place.metres) / 1000 * DEGREES_PER_KILOMETRE

    internal fun applied(forecast: EnsembleForecast): EnsembleForecast {
        val offset = temperatureOffset
        val corrected = listOf(ForecastVariable.TEMPERATURE_2M, ForecastVariable.TEMPERATURE_2M_MAX, ForecastVariable.TEMPERATURE_2M_MIN)
        return forecast.copy(series = forecast.series.mapValues { (variable, steps) ->
            if (variable in corrected) steps.map { step -> step.copy(values = step.values.mapValues { it.value + offset }) } else steps
        })
    }

    companion object {
        const val DEGREES_PER_KILOMETRE = 6.5
        internal val plausibleMetres = -500.0..9000.0

        fun of(modelElevation: Double?, place: PlaceElevation?): ElevationCorrection? {
            if (modelElevation == null || place == null || modelElevation !in plausibleMetres || place.metres !in plausibleMetres) return null
            return ElevationCorrection(modelElevation, place)
        }
    }
}

/** Structured result of the analysis; every text is generated from this. */
data class EnsembleReport(
    val model: ForecastModelID,
    val run: ForecastRun,
    val newerIncomplete: List<RunCompleteness>,
    val generatedAt: Instant,
    val timeZoneIdentifier: String,
    val requested: Coordinate,
    val gridPoint: Coordinate,
    val gridSpacingDegrees: Double,
    val expectedMembers: Int,
    val availableMembers: Int,
    /** Members with no data at all, and members with gaps. */
    val missingMembers: List<Int>,
    val incompleteMembers: List<Int>,
    val failedRequests: Int,
    val isStale: Boolean,
    val isCachedFallback: Boolean,
    val days: List<EnsembleDay>,
    val attribution: String,
    /** Set when the 2 m temperatures were moved to the place's height. */
    val elevationCorrection: ElevationCorrection? = null,
    /** null = the files the iOS data job publishes; otherwise the source the numbers came from. */
    val provenance: ForecastProvenance? = null,
    /** Set when a second model was used: for the snow of the days and/or for the comparison. */
    val secondModel: EnsembleSecondModel? = null,
    /** How far the second model agrees with the main one; null without a second model or with too few common days. */
    val comparison: ModelComparison? = null,
    /**
     * Further models that were only compared with the main one (no snow): the ones that had data and enough days in
     * common, each with its comparison in [otherComparisons] (same order).
     */
    val otherModels: List<EnsembleSecondModel> = emptyList(),
    val otherComparisons: List<ModelComparison> = emptyList(),
) {
    /** Every comparison of the report: the second model's first, then the others'. */
    val allComparisons: List<ModelComparison> get() = listOfNotNull(comparison) + otherComparisons

    val timeZone: ZoneId get() = runCatching { ZoneId.of(timeZoneIdentifier) }.getOrDefault(ZoneOffset.UTC)

    fun days(period: ForecastPeriod): List<EnsembleDay> = days.filter { it.dayNumber in period.dayNumbers }

    /** The day containing [date], or [LongRangeError.OutOfForecastRange]: nothing is extrapolated. */
    fun day(containing: Instant): EnsembleDay =
        days.firstOrNull { it.date.isSameDay(containing, timeZone) } ?: throw LongRangeError.OutOfForecastRange
}

class EnsembleAnalysisEngine(val settings: EnsembleAnalysisSettings = EnsembleAnalysisSettings()) {
    /** [placeElevation]: the requested place's height; without it temperatures stay at model height. */
    fun analyze(input: EnsembleForecast, timeZone: ZoneId, now: Instant, placeElevation: PlaceElevation? = null): EnsembleReport {
        val correction = ElevationCorrection.of(input.modelElevation, placeElevation)
        val forecast = correction?.applied(input) ?: input
        val today = now.startOfDay(timeZone)
        val members = (0 until forecast.expectedMembers).toList()

        // Windowed values belong to the day their window starts; instantaneous ones to their own day.
        // What has already ended isn't a forecast any more, so today then counts as a partial day.
        val byDay: Map<ForecastVariable, Map<Instant, List<EnsembleStep>>> = forecast.series.mapValues { (_, steps) ->
            steps.filter { it.validTime.isAfter(now) }.groupBy { (it.windowStart ?: it.validTime).startOfDay(timeZone) }
        }
        fun steps(variable: ForecastVariable, day: Instant): List<EnsembleStep> =
            (byDay[variable]?.get(day) ?: emptyList()).sortedBy { it.validTime }

        /** How many windows start on a local day: between its midnight and the next one. */
        fun windowsStarting(day: Instant): Int {
            val next = day.localDate(timeZone).plusDays(1).atStartOfDay(timeZone).toInstant()
            fun windowsBefore(time: Instant) = ceil(time.secondsSince(forecast.run.referenceTime) / (GEFS.STEP_HOURS * 3600.0)).toInt()
            return windowsBefore(next) - windowsBefore(day)
        }

        /** One number per member, only for members that have every step of the day. */
        fun perMember(steps: List<EnsembleStep>, combine: (List<Double>) -> Double): Map<Int, Double> {
            if (steps.isEmpty()) return emptyMap()
            val result = mutableMapOf<Int, Double>()
            for (member in members) {
                val values = steps.mapNotNull { it.values[member] }
                if (values.size == steps.size) result[member] = combine(values)
            }
            return result
        }

        /** Snowfall per member: only members with the precipitation and the snow share of every window. */
        fun snowfall(rain: List<EnsembleStep>, share: List<EnsembleStep>): Map<Int, Double> {
            if (rain.isEmpty() || rain.size != share.size) return emptyMap()
            val result = mutableMapOf<Int, Double>()
            for (member in members) {
                var total = 0.0
                var complete = true
                for ((amount, fraction) in rain.zip(share)) {
                    val mm = amount.values[member]
                    val part = fraction.values[member]
                    if (amount.validTime != fraction.validTime || mm == null || part == null) {
                        complete = false
                        break
                    }
                    total += mm * part
                }
                if (complete) result[member] = total
            }
            return result
        }

        /** Wind speed (m/s) from the two components, where a member has both. */
        fun windSpeeds(date: Instant): List<EnsembleStep> {
            val east = steps(ForecastVariable.WIND_U_10M, date)
            val north = steps(ForecastVariable.WIND_V_10M, date)
            if (east.isEmpty() || east.size != north.size) return emptyList()
            return east.zip(north).map { (u, v) ->
                val speeds = mutableMapOf<Int, Double>()
                for ((member, eastward) in u.values) {
                    v.values[member]?.let { northward -> speeds[member] = sqrt(eastward * eastward + northward * northward) }
                }
                EnsembleStep(u.validTime, null, speeds)
            }
        }

        /** Direction the mean wind of all members and times of the day comes from; null when it is nearly calm. */
        fun windFrom(date: Instant): Double? {
            var eastward = 0.0
            var northward = 0.0
            var count = 0
            for ((u, v) in steps(ForecastVariable.WIND_U_10M, date).zip(steps(ForecastVariable.WIND_V_10M, date))) {
                for ((member, east) in u.values) {
                    val north = v.values[member] ?: continue
                    eastward += east
                    northward += north
                    count += 1
                }
            }
            if (count == 0) return null
            eastward /= count
            northward /= count
            if (sqrt(eastward * eastward + northward * northward) < settings.steadyWindMetresPerSecond) return null
            // Meteorological convention: the direction the wind blows from.
            val degrees = atan2(-eastward, -northward) * 180 / Math.PI
            return (degrees + 360) % 360
        }

        /**
         * Cloud cover of the daytime per member, each window weighted by the time it shares with it: in Istanbul 03 to 09
         * half, 09 to 15 whole, 15 to 21 half. Only members with every window, and only when these fill the daytime.
         */
        fun daytimeClouds(date: Instant): Map<Int, Double> {
            val (from, to) = date.localDate(timeZone).daytime(timeZone)
            val shares = (forecast.series[ForecastVariable.CLOUD_COVER] ?: emptyList()).mapNotNull { step ->
                val start = step.windowStart?.takeIf { step.validTime.isAfter(now) } ?: return@mapNotNull null
                val seconds = minOf(step.validTime, to).secondsSince(maxOf(start, from))
                if (seconds > 0) step.values to seconds else null
            }
            val length = to.secondsSince(from)
            if (shares.isEmpty() || shares.sumOf { it.second } < length) return emptyMap()
            val result = mutableMapOf<Int, Double>()
            for (member in members) {
                val parts = shares.mapNotNull { (values, seconds) -> values[member]?.let { it * seconds } }
                if (parts.size == shares.size) result[member] = parts.sum() / length
            }
            return result
        }

        val dayKeys = byDay[ForecastVariable.PRECIPITATION]?.keys?.sorted() ?: emptyList()
        val days = dayKeys.mapNotNull { date ->
            if (date.isBefore(today)) return@mapNotNull null
            val offset = ChronoUnit.DAYS.between(today.localDate(timeZone), date.localDate(timeZone)).toInt()
            if (offset >= ForecastPeriod.LONG_RANGE.dayNumbers.last) return@mapNotNull null
            val rain = steps(ForecastVariable.PRECIPITATION, date)
            val totals = perMember(rain) { it.sum() }
            val highs = perMember(steps(ForecastVariable.TEMPERATURE_2M_MAX, date)) { it.max() }
            val lows = perMember(steps(ForecastVariable.TEMPERATURE_2M_MIN, date)) { it.min() }
            val upperSteps = steps(ForecastVariable.TEMPERATURE_850HPA, date)
            val upper = perMember(upperSteps) { it.sum() / it.size }

            val precipitation = EnsemblePrecipitation.of(totals.values, settings)
            val maximum = EnsembleStatistics.of(highs.values, settings)
            val fall = snowfall(rain, steps(ForecastVariable.SNOW_FRACTION, date))
            val depths = steps(ForecastVariable.SNOW_DEPTH, date).lastOrNull()?.values?.values?.toList() ?: emptyList()
            val gustiest = perMember(windSpeeds(date)) { it.max() }
            val humidityMeans = perMember(steps(ForecastVariable.RELATIVE_HUMIDITY_2M, date)) { it.sum() / it.size }
            val pressureMeans = perMember(steps(ForecastVariable.SEA_LEVEL_PRESSURE, date)) { it.sum() / it.size }
            val diverges = (maximum?.let { it.standardDeviation >= settings.divergentTemperatureStdDev } ?: false) ||
                (precipitation?.let { it.wetProbability in settings.divergentProbability } ?: false)

            EnsembleDay(
                date = date, dayNumber = offset + 1, windowCount = rain.size, isPartial = rain.size < windowsStarting(date),
                maximumTemperature = maximum,
                minimumTemperature = EnsembleStatistics.of(lows.values, settings),
                temperature850 = EnsembleStatistics.of(upper.values, settings),
                precipitation = precipitation,
                windows = rain.map {
                    EnsembleWindow(it.windowStart ?: it.validTime, it.validTime, EnsemblePrecipitation.of(it.values.values, settings))
                },
                // Late in the day no 850 hPa instant may be left; that is not a member's gap.
                missingMembers = members.filter {
                    totals[it] == null || highs[it] == null || lows[it] == null || (upper[it] == null && upperSteps.isNotEmpty())
                },
                scenariosDiverge = diverges, maximumByMember = highs,
                windSpeed = EnsembleStatistics.of(gustiest.values, settings),
                windFromDegrees = windFrom(date),
                humidity = EnsembleStatistics.of(humidityMeans.values, settings),
                pressure = EnsembleStatistics.of(pressureMeans.values, settings),
                snow = EnsembleSnow.of(fall.values, depths, precipitation?.amount?.median, settings),
                cloudCover = EnsembleStatistics.of(daytimeClouds(date).values, settings),
            )
        }

        // Gaps are judged on the variables every report needs. The newer ones may be missing altogether or at some
        // places only (snow depth over the sea): that is no member's gap. Nor is what was over when the report was made:
        // an answer fetched the day after its run doesn't go back to its start.
        val allSteps = forecast.series.filterKeys { !it.isOptional }.values.flatten()
        val missing = members.filter { member -> allSteps.none { it.values[member] != null } }
        val incomplete = members.filter { member ->
            member !in missing && allSteps.any { it.validTime.isAfter(now) && it.values[member] == null }
        }
        return EnsembleReport(
            model = forecast.model, run = forecast.run, newerIncomplete = forecast.selection.newerIncomplete,
            generatedAt = now, timeZoneIdentifier = timeZone.id, requested = forecast.requested,
            gridPoint = forecast.gridPoint, gridSpacingDegrees = forecast.gridSpacingDegrees,
            expectedMembers = forecast.expectedMembers, availableMembers = members.size - missing.size,
            missingMembers = missing, incompleteMembers = incomplete, failedRequests = forecast.failedRequests,
            isStale = now.secondsSince(forecast.run.referenceTime) > settings.staleRunAgeSeconds,
            isCachedFallback = forecast.isCachedFallback, days = days,
            attribution = if (forecast.provenance == ForecastProvenance.OPEN_METEO) OpenMeteoEnsemble.ATTRIBUTION
            else DefaultForecastModelRegistry.descriptor(forecast.model)?.license?.attribution ?: "",
            elevationCorrection = correction, provenance = forecast.provenance,
        )
    }
}
