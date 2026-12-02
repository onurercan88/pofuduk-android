package com.pofuduk.core.longrange

import com.pofuduk.core.engine.WeatherThresholds
import java.time.Instant

// Ports of the iOS `ForecastConfidenceEngine.swift` and `ModelComparisonEngine.swift`.

data class ConfidenceSettings(
    /** Mean spread (standard deviation, °C) of the daily maximum below which scenarios "agree" … */
    val agreeingSpread: Double = 1.5,
    /** … and from which they differ strongly. */
    val divergingSpread: Double = EnsembleAnalysisSettings().divergentTemperatureStdDev,
    /** A day is split on rain when the ≥1 mm share (%) falls in this range. */
    val splitProbability: IntRange = EnsembleAnalysisSettings().divergentProbability,
    /** With fewer members than this share of the expected ones, agreement is rated one step lower. */
    val minimumMemberShare: Double = 0.8,
    val minimumMembers: Int = EnsembleAnalysisSettings().minimumMembers,
)

/** How much the scenarios agree. Deliberately not a percentage: it isn't a measured accuracy. Ordered best first. */
enum class ForecastAgreement {
    HIGH, PARTIAL, LOW, INSUFFICIENT;

    /** About the scenarios of one model; it says nothing about being right. */
    val turkishName: String
        get() = when (this) {
            HIGH -> "Senaryolar büyük ölçüde uyumlu"
            PARTIAL -> "Senaryolar arasında kısmi farklılık var"
            LOW -> "Senaryolar arasında önemli farklılık var"
            INSUFFICIENT -> "Veri yetersiz"
        }
}

data class PeriodConfidence(
    val period: ForecastPeriod,
    val agreement: ForecastAgreement,
    val temperatureSpread: Double?,
    val splitRainDays: Int,
    val ratedDays: Int,
)

sealed class ConfidenceCaveat {
    object StaleData : ConfidenceCaveat()
    /** A newer fetch failed; the last successful copy is shown. */
    object CachedData : ConfidenceCaveat()
    /** Members that are missing or have gaps. */
    data class IncompleteMembers(val count: Int) : ConfidenceCaveat()
    /** A newer run is partly published and was passed over. */
    object NewerRunIncomplete : ConfidenceCaveat()
}

data class ForecastConfidence(
    val periods: List<PeriodConfidence>,
    val caveats: List<ConfidenceCaveat>,
    /** Agreement between different models: stays [ForecastAgreement.INSUFFICIENT] while there is only one. */
    val modelAgreement: ForecastAgreement,
) {
    fun agreement(period: ForecastPeriod): ForecastAgreement? = periods.firstOrNull { it.period == period }?.agreement
}

class ForecastConfidenceEngine(val settings: ConfidenceSettings = ConfidenceSettings()) {
    fun assess(report: EnsembleReport): ForecastConfidence {
        val caveats = mutableListOf<ConfidenceCaveat>()
        if (report.isStale) caveats += ConfidenceCaveat.StaleData
        if (report.isCachedFallback) caveats += ConfidenceCaveat.CachedData
        val gaps = report.missingMembers.size + report.incompleteMembers.size
        if (gaps > 0) caveats += ConfidenceCaveat.IncompleteMembers(gaps)
        if (report.newerIncomplete.any { it.availableFiles > 0 }) caveats += ConfidenceCaveat.NewerRunIncomplete

        val oldData = report.isStale || report.isCachedFallback
        val fewMembers = report.availableMembers.toDouble() < report.expectedMembers * settings.minimumMemberShare

        val periods = ForecastPeriod.entries.mapNotNull { period ->
            val days = report.days(period).filter { !it.isPartial || it.dayNumber == 1 }
            if (days.isEmpty()) return@mapNotNull null
            val rated = days.filter { it.maximumTemperature != null && it.precipitation != null }
            val spreads = rated.mapNotNull { it.maximumTemperature?.standardDeviation }
            val spread = if (spreads.isEmpty()) null else spreads.sum() / spreads.size
            val split = rated.count { it.precipitation!!.significantProbability in settings.splitProbability }

            var agreement = ForecastAgreement.INSUFFICIENT
            if (spread != null && report.availableMembers >= settings.minimumMembers) {
                val temperature = when {
                    spread < settings.agreeingSpread -> ForecastAgreement.HIGH
                    spread < settings.divergingSpread -> ForecastAgreement.PARTIAL
                    else -> ForecastAgreement.LOW
                }
                val share = split.toDouble() / rated.size
                val rain = when {
                    share <= 1.0 / 3 -> ForecastAgreement.HIGH
                    share <= 2.0 / 3 -> ForecastAgreement.PARTIAL
                    else -> ForecastAgreement.LOW
                }
                agreement = maxOf(temperature, rain)
                // Far ahead, close scenarios are still not a firm forecast.
                if (period == ForecastPeriod.LONG_RANGE) agreement = maxOf(agreement, ForecastAgreement.PARTIAL)
                if (oldData || fewMembers) agreement = minOf(ForecastAgreement.LOW, lower(agreement))
            }
            PeriodConfidence(period, agreement, spread, split, rated.size)
        }
        return ForecastConfidence(periods, caveats, ForecastAgreement.INSUFFICIENT)
    }

    private fun lower(agreement: ForecastAgreement): ForecastAgreement =
        ForecastAgreement.entries.getOrNull(agreement.ordinal + 1) ?: ForecastAgreement.INSUFFICIENT
}

/**
 * One day as two models see it. Temperatures are the medians of the members' daily highest and lowest 2 m
 * temperature (°C); rain is the share (%) of members with 1 mm or more. A value is null where a model has none.
 */
data class ModelComparisonDay(
    val dayNumber: Int,
    val date: Instant,
    val mainHigh: Double?,
    val secondHigh: Double?,
    val mainLow: Double?,
    val secondLow: Double?,
    val mainRainChance: Int?,
    val secondRainChance: Int?,
) {
    /** Second model minus main model (°C). */
    val highDifference: Double? get() = if (mainHigh != null && secondHigh != null) secondHigh - mainHigh else null
    val lowDifference: Double? get() = if (mainLow != null && secondLow != null) secondLow - mainLow else null
}

data class ModelComparison(
    val main: ForecastModelID,
    val second: ForecastModelID,
    /** Whole days both models cover with the same windows, in order. */
    val days: List<ModelComparisonDay>,
)

enum class ModelAgreement { AGREE, DIFFER, DISAGREE }

data class ModelComparisonSettings(
    /** Highs this close (°C, the mean over a period) count as the same forecast … */
    val agreeingDifference: Double = 2.0,
    /** … this far apart, as a different one; in between the models differ a little. */
    val differingDifference: Double = 4.0,
    /** A model sees rain as likely from this chance (%), as unlikely below the next one: as in the interpretation. */
    val likelyRain: Int = WeatherThresholds.DEFAULT.likelyPrecipitationProbability,
    val unlikelyRain: Int = WeatherThresholds.DEFAULT.possiblePrecipitationProbability,
    /** Fewer common days than this are no comparison. */
    val minimumDays: Int = 3,
)

/** Compares the reports of two models of the same place and time. It says nothing about which one is right. */
class ModelComparisonEngine(val settings: ModelComparisonSettings = ModelComparisonSettings()) {
    /**
     * The days both reports have as whole days with the same windows: a day one model only half covers would make the
     * two look different for no reason. null when fewer than `minimumDays` are left or the models are the same.
     */
    fun compare(main: EnsembleReport, second: EnsembleReport): ModelComparison? {
        if (main.model == second.model) return null
        val others = mutableMapOf<Instant, EnsembleDay>()
        for (day in second.days) others.putIfAbsent(day.date, day)
        val days = mutableListOf<ModelComparisonDay>()
        for (day in main.days) {
            if (day.isPartial) continue
            val other = others[day.date] ?: continue
            if (other.isPartial || other.windowCount != day.windowCount) continue
            val entry = ModelComparisonDay(
                dayNumber = day.dayNumber, date = day.date,
                mainHigh = day.maximumTemperature?.median, secondHigh = other.maximumTemperature?.median,
                mainLow = day.minimumTemperature?.median, secondLow = other.minimumTemperature?.median,
                mainRainChance = day.precipitation?.significantProbability,
                secondRainChance = other.precipitation?.significantProbability,
            )
            if (entry.highDifference != null || entry.lowDifference != null ||
                (entry.mainRainChance != null && entry.secondRainChance != null)
            ) {
                days += entry
            }
        }
        if (days.size < settings.minimumDays) return null
        return ModelComparison(main.model, second.model, days)
    }

    /** From the mean absolute difference of the highs (°C) over some days. */
    fun agreement(meanDifference: Double): ModelAgreement = when {
        meanDifference <= settings.agreeingDifference -> ModelAgreement.AGREE
        meanDifference <= settings.differingDifference -> ModelAgreement.DIFFER
        else -> ModelAgreement.DISAGREE
    }

    /** One model sees rain as likely and the other as unlikely. */
    fun rainClash(day: ModelComparisonDay): Boolean {
        val main = day.mainRainChance ?: return false
        val second = day.secondRainChance ?: return false
        return (main >= settings.likelyRain && second < settings.unlikelyRain) ||
            (second >= settings.likelyRain && main < settings.unlikelyRain)
    }
}
