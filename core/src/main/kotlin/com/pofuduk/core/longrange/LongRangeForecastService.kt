package com.pofuduk.core.longrange

import com.pofuduk.core.alert.OfficialWarningSource
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.Place
import com.pofuduk.core.provider.HttpClient
import com.pofuduk.core.util.plusSeconds
import com.pofuduk.core.util.secondsSince
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.io.File
import java.time.Instant
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// Everything the long-range screen shows, built here so it can be tested without the app (iOS
// `LongRangeForecastService.swift`).

/** One chart column. Temperatures are missing for partial days: a few remaining hours aren't a day's high. */
data class LongRangeChartDay(
    val dayNumber: Int,
    val date: Instant,
    val isPartial: Boolean,
    /** Median of the members' daily highest / lowest 2 m temperature. */
    val high: Double?,
    val low: Double?,
    /** P10–P90 of the daily highest temperature. */
    val highRange: ClosedFloatingPointRange<Double>?,
    val highMean: Double?,
    /** Standard deviation of the daily highest temperature (SPR). */
    val highSpread: Double?,
    val upperAir: Double?,
    /** Share (%) of members with at least 1 mm: the figure the report talks about. */
    val rainChance: Int?,
    val rainMedianMm: Double?,
    /** Median and P10–P90 of the members' strongest 10 m wind of the day, in km/h. Missing for partial days. */
    val wind: Double?,
    val windRange: ClosedFloatingPointRange<Double>?,
    /** Median and P10–P90 of the members' daily mean sea level pressure (hPa). */
    val pressure: Double?,
    val pressureRange: ClosedFloatingPointRange<Double>?,
    /** Median and P10–P90 of the members' daily mean 2 m relative humidity (%). Missing for partial days. */
    val humidity: Double?,
    val humidityRange: ClosedFloatingPointRange<Double>?,
    /** Share (%) of members with snowfall that day; null when the source gave no snow information at all. */
    val snowChance: Int?,
    /** Median and P10–P90 of the snow depth on the ground at the end of the day (cm), when the model gave a depth. */
    val snowDepthCm: Double?,
    val snowDepthRange: ClosedFloatingPointRange<Double>?,
    val memberHighs: Map<Int, Double>,
) {
    companion object {
        fun of(day: EnsembleDay): LongRangeChartDay {
            val highs = if (day.isPartial) null else day.maximumTemperature
            val winds = if (day.isPartial) null else day.windSpeed
            val humidities = if (day.isPartial) null else day.humidity
            val bottom = highs?.p10
            val top = highs?.p90
            return LongRangeChartDay(
                dayNumber = day.dayNumber, date = day.date, isPartial = day.isPartial,
                high = highs?.median, low = if (day.isPartial) null else day.minimumTemperature?.median,
                highRange = if (bottom != null && top != null && bottom <= top) bottom..top else null,
                highMean = highs?.mean, highSpread = highs?.standardDeviation,
                upperAir = day.temperature850?.median,
                rainChance = day.precipitation?.significantProbability, rainMedianMm = day.precipitation?.amount?.median,
                wind = winds?.let { it.median * METRES_PER_SECOND_TO_KMH }, windRange = range(winds, METRES_PER_SECOND_TO_KMH),
                pressure = day.pressure?.median, pressureRange = range(day.pressure),
                humidity = humidities?.median, humidityRange = range(humidities),
                snowChance = day.snow?.probability,
                snowDepthCm = day.snow?.depth?.let { it.median * CENTIMETRES_PER_METRE },
                snowDepthRange = range(day.snow?.depth, CENTIMETRES_PER_METRE),
                memberHighs = if (day.isPartial) emptyMap() else day.maximumByMember,
            )
        }

        private const val METRES_PER_SECOND_TO_KMH = 3.6
        private const val CENTIMETRES_PER_METRE = 100.0

        /** P10–P90 of the members, scaled; null with too few members for percentiles. */
        private fun range(statistics: EnsembleStatistics?, factor: Double = 1.0): ClosedFloatingPointRange<Double>? {
            val bottom = statistics?.p10 ?: return null
            val top = statistics.p90 ?: return null
            return if (bottom <= top) (bottom * factor)..(top * factor) else null
        }
    }
}

data class LongRangeAnalysis(
    val placeName: String,
    val report: EnsembleReport,
    val confidence: ForecastConfidence,
    val summary: LongRangeSummary,
    val days: List<LongRangeChartDay>,
    /** Sample data: the screen must say so and must not credit a real source. */
    val isDemo: Boolean,
) {
    val memberNumbers: List<Int> get() = days.flatMap { it.memberHighs.keys }.toSortedSet().toList()

    /**
     * The line under the scenario agreement. The agreement is that of the main model's own scenarios; once the two
     * models are compared the line says where.
     */
    val agreementNote: String
        get() = if (report.allComparisons.isEmpty()) {
            "Tek bir modelin senaryoları karşılaştırılıyor; farklı modeller henüz karşılaştırılmıyor."
        } else {
            "Burada yalnız NOAA'nın kendi senaryolarının birbirine uyumu gösteriliyor. İki modelin karşılaştırması aşağıdaki ayrıntılarda."
        }

    /** The main model first, then the second one and the others as they were compared (iOS 40278e8). */
    val modelRuns: List<LongRangeModelRun>
        get() {
            val warnAge = EnsembleAnalysisSettings().staleRunAgeSeconds
            fun entry(model: ForecastModelID, members: Int, run: ForecastRun) = LongRangeModelRun(
                model, members, run.referenceTime, isOld = report.generatedAt.secondsSince(run.referenceTime) > warnAge,
            )
            return buildList {
                add(entry(report.model, report.availableMembers, report.run))
                report.secondModel?.let { add(entry(it.model, it.members, it.run)) }
                report.otherModels.forEach { add(entry(it.model, it.members, it.run)) }
            }
        }

    companion object {
        /** "P00 (kontrol)", "P07". */
        fun memberName(number: Int): String = if (number == 0) "P00 (kontrol)" else String.format(Locale.ROOT, "P%02d", number)
    }
}

/**
 * A model the report rests on or was compared with, and the start of the model run its numbers belong to: the models
 * run at different hours and one may be a day behind another.
 */
data class LongRangeModelRun(
    val model: ForecastModelID,
    val members: Int,
    val run: Instant,
    /** Older than the age from which the report warns about old data (18 hours). */
    val isOld: Boolean,
) {
    /** The name on the screen. */
    val name: String
        get() = when (model) {
            ForecastModelID.GFS_ENSEMBLE -> "NOAA GEFS"
            ForecastModelID.ECMWF_ENSEMBLE -> "ECMWF"
            ForecastModelID.GEM_ENSEMBLE -> "Kanada GEM"
            ForecastModelID.ICON -> "Alman ICON"
            ForecastModelID.WETTERZENTRALE -> "Wetterzentrale"
        }
}

fun interface LongRangeForecasting {
    suspend fun analysis(place: Place): LongRangeAnalysis
}

/**
 * The long-range report of a place. [repository] is the main source; [backup] replaces it only when it can't be had,
 * or is old and the backup has a newer run (as on iOS, where the main source is the published GEFS files). Android
 * reads Open-Meteo as the main source ([openMeteo]), like the iOS app does in practice.
 */
class LongRangeForecastService(
    private val repository: CachedEnsembleForecastRepository,
    private val elevations: ElevationProvider? = null,
    private val isDemo: Boolean = false,
    private val backup: CachedEnsembleForecastRepository? = null,
    /** A second model for the snow of reports whose own data has none, and for the comparison. */
    private val secondModel: CachedEnsembleForecastRepository? = null,
    /** Further models for the comparison only (see [addingComparisonModels]). */
    private val comparisonModels: List<CachedEnsembleForecastRepository> = emptyList(),
    private val now: () -> Instant = { Instant.now() },
) : LongRangeForecasting {

    override suspend fun analysis(place: Place): LongRangeAnalysis {
        val date = now()
        val forecast = newestForecast(place, date)
        if (date.secondsSince(forecast.run.referenceTime) > MAXIMUM_RUN_AGE_SECONDS) throw LongRangeError.TooOld
        // Best effort: without a height the report says the temperatures are uncorrected. Open-Meteo has moved its
        // temperatures to the place's height itself, so no second correction is made for it.
        val elevation = if (forecast.provenance == null) bestEffort { elevations?.elevation(place.coordinate) } else null
        // The further models are asked for while the second one is (each is up to three requests).
        val report = coroutineScope {
            val others = async { comparisonForecasts(place, date) }
            val withSecond = addingSecondModel(EnsembleAnalysisEngine().analyze(forecast, place.timeZone, date, elevation), place, date)
            addingComparisonModels(others.await(), withSecond, place, date)
        }
        val engine = LongRangeWeatherSummaryEngine()
        var summary = engine.summarize(report, place.displayName, OfficialWarningSource.of(place))
        if (isDemo) {
            summary = summary.copy(sections = summary.sections.map { section ->
                when (section.kind) {
                    LongRangeSummary.Section.Kind.SOURCES -> section.copy(sentences = listOf(DEMO_NOTICE))
                    LongRangeSummary.Section.Kind.RELIABILITY -> section.copy(sentences = section.sentences.filter { "NOAA" !in it })
                    else -> section
                }
            })
        }
        return LongRangeAnalysis(
            placeName = place.displayName, report = report, confidence = engine.confidenceEngine.assess(report),
            summary = summary, days = report.days.map { LongRangeChartDay.of(it) }, isDemo = isDemo,
        )
    }

    /**
     * The main data. The backup takes over when that can't be had at all, and replaces it when it is old (or only an
     * old copy on the device) and the backup has a newer run; otherwise the main data stays, even when it is old. The
     * backup never widens the coverage: a place the main data doesn't cover stays outside.
     */
    private suspend fun newestForecast(place: Place, date: Instant): EnsembleForecast {
        val horizon = GEFS.MAX_HORIZON_HOURS
        val main = try {
            repository.ensembleForecast(place.coordinate, horizon, date)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (backup != null && e != LongRangeError.OutOfCoverage) {
                bestEffort { backup.ensembleForecast(place.coordinate, horizon, date) }?.let { return it }
            }
            throw e
        }
        val isOld = date.secondsSince(main.run.referenceTime) > EnsembleAnalysisSettings().staleRunAgeSeconds
        if (backup != null && (isOld || main.isCachedFallback)) {
            val other = bestEffort { backup.ensembleForecast(place.coordinate, horizon, date) }
            if (other != null && other.run.referenceTime.isAfter(main.run.referenceTime)) return other
        }
        return main
    }

    /**
     * What the second model adds to a report: its snow for the days where the report has none (only where the windows
     * are the same), and the comparison of its temperatures and rain with the report's. Best effort: without the model,
     * with an old run or with nothing in common the report stays as it was.
     */
    private suspend fun addingSecondModel(report: EnsembleReport, place: Place, date: Instant): EnsembleReport {
        val secondModel = secondModel ?: return report
        val forecast = bestEffort { secondModel.ensembleForecast(place.coordinate, GEFS.MAX_HORIZON_HOURS, date) } ?: return report
        if (date.secondsSince(forecast.run.referenceTime) > MAXIMUM_SECOND_MODEL_RUN_AGE_SECONDS) return report
        val other = EnsembleAnalysisEngine().analyze(forecast, place.timeZone, date)
        var result = report
        var providesSnow = false
        if (result.days.none { it.snow != null }) {
            result = result.copy(days = result.days.map { day ->
                val match = other.days.firstOrNull { it.date == day.date }
                val snow = match?.snow
                if (match == null || match.windowCount != day.windowCount || snow == null) day else day.copy(snow = snow)
            })
            providesSnow = result.days.any { it.snow != null }
        }
        result = result.copy(comparison = ModelComparisonEngine().compare(result, other))
        if (!providesSnow && result.comparison == null) return result
        return result.copy(
            secondModel = EnsembleSecondModel(
                model = forecast.model, members = other.availableMembers, gridSpacingDegrees = forecast.gridSpacingDegrees,
                run = forecast.run, attribution = OpenMeteoECMWF.ATTRIBUTION, providesSnow = providesSnow,
            ),
        )
    }

    /**
     * The newest forecast of each further model, in the order they were given; a model that fails, or whose run is too
     * old, is left out (best effort: the report simply has no comparison with it).
     */
    private suspend fun comparisonForecasts(place: Place, date: Instant): List<EnsembleForecast> {
        if (comparisonModels.isEmpty()) return emptyList()
        return coroutineScope {
            comparisonModels.map { repository ->
                async { bestEffort { repository.ensembleForecast(place.coordinate, GEFS.MAX_HORIZON_HOURS, date) } }
            }.awaitAll().filterNotNull().filter {
                date.secondsSince(it.run.referenceTime) <= MAXIMUM_SECOND_MODEL_RUN_AGE_SECONDS
            }
        }
    }

    /**
     * The comparison of each further model's temperatures and rain with the report's. A model with too few whole days
     * in common is not mentioned at all.
     */
    private fun addingComparisonModels(forecasts: List<EnsembleForecast>, report: EnsembleReport, place: Place, date: Instant): EnsembleReport {
        var result = report
        for (forecast in forecasts) {
            val other = EnsembleAnalysisEngine().analyze(forecast, place.timeZone, date)
            val comparison = ModelComparisonEngine().compare(result, other) ?: continue
            result = result.copy(
                otherModels = result.otherModels + EnsembleSecondModel(
                    model = forecast.model, members = other.availableMembers, gridSpacingDegrees = forecast.gridSpacingDegrees,
                    run = forecast.run, attribution = OpenMeteoComparisonModel.model(forecast.model)?.attribution ?: "",
                    providesSnow = false,
                ),
                otherComparisons = result.otherComparisons + comparison,
            )
        }
        return result
    }

    /** "Delete my data". */
    suspend fun removeAll() {
        repository.removeAll()
        backup?.removeAll()
        secondModel?.removeAll()
        comparisonModels.forEach { it.removeAll() }
    }

    private suspend fun <T> bestEffort(block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    companion object {
        const val DEMO_NOTICE = "Örnek veri — gerçek tahmin değil."
        /**
         * Data of a run older than this isn't shown, however it was obtained. A report carries a warning from 18 hours
         * (`EnsembleAnalysisSettings.staleRunAgeSeconds`); after three days its first days are over.
         */
        const val MAXIMUM_RUN_AGE_SECONDS = 72.0 * 3600
        /** A second model older than this isn't put next to a newer report. */
        const val MAXIMUM_SECOND_MODEL_RUN_AGE_SECONDS = 36.0 * 3600

        /**
         * Open-Meteo's GEFS ensemble as the main source and its ECMWF ensemble as the second model (the sources the iOS
         * app uses with `usesOpenMeteoBackup` and `usesOpenMeteoECMWF`). [directory] keeps copies for the next opening
         * and offline; each source has its own folder.
         */
        fun openMeteo(
            http: HttpClient,
            directory: File?,
            comparisonModels: List<OpenMeteoComparisonModel> = emptyList(),
            now: () -> Instant = { Instant.now() },
        ) = LongRangeForecastService(
            repository = CachedEnsembleForecastRepository(OpenMeteoEnsembleProvider(http), directory?.let { File(it, "open-meteo") }),
            secondModel = CachedEnsembleForecastRepository(OpenMeteoECMWFProvider(http), directory?.let { File(it, "open-meteo-ecmwf") }),
            // Each model has its own folder: the same run number must not meet another model's copy.
            comparisonModels = comparisonModels.map { model ->
                CachedEnsembleForecastRepository(
                    OpenMeteoComparisonProvider(model, http), directory?.let { File(it, "open-meteo-${model.modelName}") },
                )
            },
            now = now,
        )

        /** Demo mode, previews and screenshots: synthetic data, no network. [snowy]: a cold sample with two snowy spells. */
        fun demo(now: () -> Instant, snowy: Boolean = false) = LongRangeForecastService(
            repository = CachedEnsembleForecastRepository(DemoEnsembleProvider(snowy)), isDemo = true, now = now,
        )
    }
}

/** Real height of a place (iOS `ElevationProvider`); Android has no implementation yet. */
fun interface ElevationProvider {
    suspend fun elevation(coordinate: Coordinate): PlaceElevation
}

/** Synthetic ensemble for demo mode. Never real weather. */
class DemoEnsembleProvider(private val snowy: Boolean = false) : EnsembleForecastProvider {
    override val descriptor = ForecastModelDescriptor.GFS_ENSEMBLE

    override fun gridPoint(coordinate: Coordinate) = GEFS.gridPoint(coordinate)

    override suspend fun latestRun(horizonHours: Int, now: Instant): RunSelection {
        val cycle = 6.0 * 3600
        val start = floor((now.epochSecond - cycle) / cycle) * cycle
        return RunSelection(ForecastRun(Instant.ofEpochSecond(start.toLong())))
    }

    override suspend fun forecast(coordinate: Coordinate, selection: RunSelection, horizonHours: Int, now: Instant): EnsembleForecast {
        val members = 31
        val series = ForecastVariable.entries.associateWith { variable ->
            GEFS.forecastHours(horizonHours).map { hour ->
                val valid = selection.run.referenceTime.plusSeconds(hour * 3600.0)
                val start = if (variable.isWindowed) valid.plusSeconds(-GEFS.STEP_HOURS * 3600.0) else null
                EnsembleStep(valid, start, (0 until members).associateWith { value(variable, hour / 24.0, it, snowy) })
            }
        }
        return EnsembleForecast(
            model = ForecastModelID.GFS_ENSEMBLE, selection = selection, requested = coordinate, gridPoint = gridPoint(coordinate),
            gridSpacingDegrees = 0.5, expectedMembers = members, horizonHours = horizonHours, series = series, retrievedAt = now,
        )
    }

    private companion object {
        /**
         * Slowly cooling days whose members drift apart, with a wet spell on the third and fourth day. The snowy sample
         * is near freezing and gets colder, with a second wet spell on days 8 and 9; members at or below 0.5 °C have
         * snow, and the depth on the ground grows from the third day.
         */
        fun value(variable: ForecastVariable, day: Double, member: Int, snowy: Boolean): Double {
            val spread = sin(member * 1.7) * min(4.0, 0.35 * day)
            val temperature = if (snowy) 1 - 0.25 * day + spread else 14 - 0.3 * day + spread
            val hasSnow = snowy && temperature <= 0.5
            return when (variable) {
                ForecastVariable.TEMPERATURE_2M -> temperature
                ForecastVariable.TEMPERATURE_2M_MAX -> temperature + 2
                ForecastVariable.TEMPERATURE_2M_MIN -> temperature - 4
                ForecastVariable.TEMPERATURE_850HPA -> temperature - 10
                ForecastVariable.PRECIPITATION -> when {
                    day > 2 && day <= 4 -> if (member % 6 == 0) 0.0 else 1.6
                    snowy && day > 7 && day <= 9 -> if (member % 5 == 0) 0.0 else 2.2
                    else -> if (day > 8 && member % 3 == 0) 0.8 else 0.0
                }
                // The other variables are plain and mild; only the snowy sample has snow. Nothing here is a forecast.
                ForecastVariable.RELATIVE_HUMIDITY_2M -> 70 + sin(member * 1.3) * 8
                ForecastVariable.WIND_U_10M -> 2 + sin(member * 0.9) * min(3.0, 0.3 * day)
                ForecastVariable.WIND_V_10M -> -1.5
                ForecastVariable.SEA_LEVEL_PRESSURE -> 1015 - 0.4 * day
                ForecastVariable.SNOW_FRACTION -> if (hasSnow) 1.0 else 0.0
                ForecastVariable.SNOW_DEPTH -> if (hasSnow) min(0.3, 0.03 * max(0.0, day - 2)) else 0.0
                // From clear to overcast and back in about five days, so that the far days show every kind of sky.
                ForecastVariable.CLOUD_COVER -> min(100.0, max(0.0, 50 + 60 * sin(1.2 * day) + 8 * sin(member * 1.1)))
            }
        }
    }
}
