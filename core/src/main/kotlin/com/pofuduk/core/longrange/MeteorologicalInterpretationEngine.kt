package com.pofuduk.core.longrange

import com.pofuduk.core.engine.WeatherThresholds
import com.pofuduk.core.util.hour
import com.pofuduk.core.util.plusSeconds
import com.pofuduk.core.util.secondsSince
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

// Port of the iOS `MeteorologicalInterpretationEngine.swift`.

data class InterpretationSettings(
    /** Share (%) of members with ≥1 mm from which a day is "likely" wet, or at least "possible". */
    val likelyProbability: Int = WeatherThresholds.DEFAULT.likelyPrecipitationProbability,
    val possibleProbability: Int = WeatherThresholds.DEFAULT.possiblePrecipitationProbability,
    /** A 6-hour window is named as a wet time of day from this share (%) of members with ≥1 mm. */
    val windowProbability: Int = 50,
    /** Median daily total (mm) from which the amount is moderate / heavy. */
    val moderateAmountMm: Double = 5.0,
    val heavyAmountMm: Double = 20.0,
    /** Day-to-day change of the median daily maximum (°C) that counts as sharp. */
    val sharpChange: Double = 4.0,
    /** Difference between the start and the end of a period (°C) that counts as a trend. */
    val trendChange: Double = 2.0,
    /** 850 hPa change within two days (°C) that counts as a different air mass arriving. */
    val airMassChange: Double = 5.0,
    val largeDayNightDifference: Double = WeatherThresholds.DEFAULT.notableTemperatureSwing,
    /** Change of the mean ≥1 mm share (percentage points) between days 1–3 and 4–7. */
    val rainTrendChange: Double = 25.0,
    /** Median daily highest wind speed (km/h) from which the wind counts as moderate, strong, very strong. */
    val moderateWindKmh: Double = 20.0,
    val strongWindKmh: Double = WeatherThresholds.DEFAULT.strongWindKmh,
    val veryStrongWindKmh: Double = 60.0,
    /** Median snow depth on the ground (cm) from which it is told. */
    val notableSnowDepthCm: Double = 1.0,
    /** Change of the median daily mean sea level pressure (hPa) within three days that counts as notable. */
    val pressureChange: Double = 6.0,
    /** Mean relative humidity (%) from which the air counts as humid, and up to which it counts as dry. */
    val humidHumidity: Double = 85.0,
    val dryHumidity: Double = 40.0,
    /**
     * Median cloud cover of the daytime (%) below which a day counts as clear, and above which as cloudy. Observers
     * count the sky in eighths: up to two of them covered it is mostly clear, from six on mostly cloudy.
     */
    val clearCloudCover: Double = 30.0,
    val cloudyCloudCover: Double = 70.0,
)

enum class ForecastTrend { RISING, FALLING, STEADY, VARIABLE, UNKNOWN }

/** Rain (and snow) signal of a day. */
enum class RainSignal { LIKELY, POSSIBLE, UNLIKELY, UNKNOWN }

/** From the median daily total. Not an intensity: 6-hour data cannot tell how hard it rains. */
enum class RainAmount { NONE, LIGHT, MODERATE, HEAVY }

/** From the median of the members' mean cloud cover of the daytime; UNKNOWN when the source gave none. */
enum class SkySignal { CLEAR, PARTLY_CLOUDY, CLOUDY, UNKNOWN }

/** From the median of the members' daily highest 10 m wind speed. Six-hourly values: not a gust. */
enum class WindStrength { LIGHT, MODERATE, STRONG, VERY_STRONG }

/** Eight points of the compass, for the direction the wind comes from. */
enum class CompassPoint {
    NORTH, NORTH_EAST, EAST, SOUTH_EAST, SOUTH, SOUTH_WEST, WEST, NORTH_WEST;

    companion object {
        /** 0 = north, 90 = east; each point covers 45 degrees around its centre. */
        fun of(degrees: Double): CompassPoint = entries[floor((degrees % 360 + 360 + 22.5) / 45).toInt() % 8]
    }
}

/** Time of day of a 6-hour window (in Istanbul: 03–09, 09–15, 15–21, 21–03). */
enum class ForecastDayPart { MORNING, MIDDAY, EVENING, NIGHT }

data class DayInterpretation(
    val date: Instant,
    val dayNumber: Int,
    val isPartial: Boolean,
    /** Median of the members' daily 2 m maximum / minimum (°C). */
    val high: Double?,
    val low: Double?,
    val rain: RainSignal,
    val amount: RainAmount?,
    val medianMm: Double?,
    /** Set when the median stays below "heavy" but the wettest tenth of members doesn't. */
    val heavyScenarioMm: Double?,
    /** Times of day with a clear signal. Empty on a likely day means the timing is unclear. */
    val wetParts: List<ForecastDayPart>,
    /** No ≥1 mm signal, but most members show a trace. */
    val traceOnly: Boolean,
    val temperatureDiverges: Boolean,
    /** UNKNOWN when the model gave no snow for this day. */
    val snow: RainSignal = RainSignal.UNKNOWN,
    /** The median snowfall is most of the median precipitation (as water): snow, not rain with some snow in it. */
    val snowMostly: Boolean = false,
    /** Median depth of the snow on the ground at the end of the day (cm). */
    val snowDepthCm: Double? = null,
    /** Median of the members' daily highest wind speed (km/h) and what that counts as. */
    val windKmh: Double? = null,
    val wind: WindStrength? = null,
    /** Where the wind mostly comes from, when it has a direction. */
    val windFrom: CompassPoint? = null,
    /** Median of the members' daily mean relative humidity (%) and sea level pressure (hPa). */
    val humidity: Double? = null,
    val pressure: Double? = null,
    val sky: SkySignal = SkySignal.UNKNOWN,
) {
    /** So cold that precipitation may well be snow; asked when the model gave no snow for the day. */
    internal val isFreezing: Boolean get() = (low ?: Double.POSITIVE_INFINITY) <= 2
}

data class PeriodInterpretation(
    val period: ForecastPeriod,
    /** Partial days are left out, except today. */
    val days: List<DayInterpretation>,
    val highs: ClosedFloatingPointRange<Double>?,
    val trend: ForecastTrend,
    /** Where 80 % of members put the daily maximum (lowest P10 … highest P90 of the period). */
    val scenarioHighs: ClosedFloatingPointRange<Double>?,
) {
    fun days(rain: RainSignal): List<DayInterpretation> = days.filter { it.rain == rain }
}

data class TemperatureChange(
    val from: Instant,
    val to: Instant,
    val toDayNumber: Int,
    /** Signed, °C (hPa for pressure changes). */
    val degrees: Double,
)

/** Things people expect that this data cannot answer. Texts must not make claims about them. */
enum class UnavailableTopic { WIND, HUMIDITY, PRESSURE, SNOW, CLIMATE_NORMALS }

/** Structured meaning of an [EnsembleReport]; no sentences. */
data class MeteorologicalInterpretation(
    val periods: List<PeriodInterpretation>,
    /** Over all complete days. */
    val temperatureTrend: ForecastTrend,
    /** Typical daily maximum at the start and at the end (°C). */
    val startHigh: Double?,
    val endHigh: Double?,
    /** Day-to-day jumps of the daily maximum, days 1–7 only. */
    val sharpChanges: List<TemperatureChange>,
    /** Changes at 850 hPa, days 1–7 only: about the air mass, never about what is felt. */
    val airMassChanges: List<TemperatureChange>,
    /** Rain signal of days 4–7 compared with days 1–3. */
    val rainTrend: ForecastTrend,
    /** Changes of the sea level pressure within three days, days 1–7 only (`degrees` in hPa). */
    val pressureChanges: List<TemperatureChange> = emptyList(),
    /** Only what the data really lacks (plus the climate normals, which this report never has). */
    val unavailable: List<UnavailableTopic>,
) {
    val days: List<DayInterpretation> get() = periods.flatMap { it.days }
    fun period(period: ForecastPeriod): PeriodInterpretation? = periods.firstOrNull { it.period == period }
    val hasData: Boolean get() = days.any { it.high != null || it.rain != RainSignal.UNKNOWN }
}

class MeteorologicalInterpretationEngine(val settings: InterpretationSettings = InterpretationSettings()) {
    fun interpret(report: EnsembleReport): MeteorologicalInterpretation {
        val zone = report.timeZone
        val usable = report.days.filter { !it.isPartial || it.dayNumber == 1 }
        // Today may only have its last hours left, so it never takes part in comparisons.
        val complete = usable.filter { !it.isPartial }

        val periods = ForecastPeriod.entries.mapNotNull { period ->
            val days = usable.filter { it.dayNumber in period.dayNumbers }
            if (days.isEmpty()) return@mapNotNull null
            val full = days.filter { !it.isPartial }
            val highs = full.mapNotNull { it.maximumTemperature?.median }
            val low = full.mapNotNull { it.maximumTemperature?.p10 }.minOrNull()
            val high = full.mapNotNull { it.maximumTemperature?.p90 }.maxOrNull()
            PeriodInterpretation(
                period = period, days = days.map { day(it, zone) }, highs = range(highs), trend = trend(highs),
                scenarioHighs = if (low != null && high != null) low..max(low, high) else null,
            )
        }

        val highs = complete.mapNotNull { it.maximumTemperature?.median }
        val ends = endpoints(highs)
        return MeteorologicalInterpretation(
            periods = periods, temperatureTrend = trend(highs), startHigh = ends?.first, endHigh = ends?.second,
            sharpChanges = changes(complete, 1, settings.sharpChange) { it.maximumTemperature?.median },
            airMassChanges = changes(complete, 2, settings.airMassChange) { it.temperature850?.median },
            rainTrend = rainTrend(complete),
            pressureChanges = changes(complete, 3, settings.pressureChange) { it.pressure?.median },
            unavailable = unavailable(usable),
        )
    }

    /** A topic is unavailable when no day has it. Without any day at all everything is. */
    private fun unavailable(days: List<EnsembleDay>): List<UnavailableTopic> {
        val topics = mutableListOf<UnavailableTopic>()
        if (days.none { it.windSpeed != null }) topics += UnavailableTopic.WIND
        if (days.none { it.humidity != null }) topics += UnavailableTopic.HUMIDITY
        if (days.none { it.pressure != null }) topics += UnavailableTopic.PRESSURE
        if (days.none { it.snow != null }) topics += UnavailableTopic.SNOW
        return topics + UnavailableTopic.CLIMATE_NORMALS
    }

    private fun snowSignal(snow: EnsembleSnow?): RainSignal = when {
        snow == null -> RainSignal.UNKNOWN
        snow.probability >= settings.likelyProbability -> RainSignal.LIKELY
        snow.probability >= settings.possibleProbability -> RainSignal.POSSIBLE
        else -> RainSignal.UNLIKELY
    }

    /** Most of the precipitation of a typical member is snow (70 % or more, as water). */
    private fun snowMostly(day: EnsembleDay): Boolean {
        // The precipitation of the model the snow comes from: the report's own may be another model's.
        val fall = day.snow?.fall?.median ?: return false
        val total = day.snow.precipitationMedian ?: day.precipitation?.amount?.median ?: return false
        if (total <= 0) return false
        return fall >= 0.7 * total
    }

    private fun sky(cloudCover: EnsembleStatistics?): SkySignal {
        val median = cloudCover?.median ?: return SkySignal.UNKNOWN
        return when {
            median < settings.clearCloudCover -> SkySignal.CLEAR
            median > settings.cloudyCloudCover -> SkySignal.CLOUDY
            else -> SkySignal.PARTLY_CLOUDY
        }
    }

    private fun windStrength(kmh: Double): WindStrength = when {
        kmh >= settings.veryStrongWindKmh -> WindStrength.VERY_STRONG
        kmh >= settings.strongWindKmh -> WindStrength.STRONG
        kmh >= settings.moderateWindKmh -> WindStrength.MODERATE
        else -> WindStrength.LIGHT
    }

    internal fun day(day: EnsembleDay, zone: ZoneId): DayInterpretation {
        val rain = day.precipitation
        val p = rain?.significantProbability
        val signal = when {
            p == null -> RainSignal.UNKNOWN
            p >= settings.likelyProbability -> RainSignal.LIKELY
            p >= settings.possibleProbability -> RainSignal.POSSIBLE
            else -> RainSignal.UNLIKELY
        }
        val median = rain?.amount?.median
        val amount = median?.let {
            when {
                it >= settings.heavyAmountMm -> RainAmount.HEAVY
                it >= settings.moderateAmountMm -> RainAmount.MODERATE
                it >= 1 -> RainAmount.LIGHT
                else -> RainAmount.NONE
            }
        }
        val windKmh = day.windSpeed?.let { it.median * 3.6 }
        val parts = day.windows
            .filter { (it.precipitation?.significantProbability ?: 0) >= settings.windowProbability }
            .map { part(it, zone) }
        val heavy = rain?.amount?.p90?.takeIf { it >= settings.heavyAmountMm && amount != RainAmount.HEAVY }
        return DayInterpretation(
            date = day.date, dayNumber = day.dayNumber, isPartial = day.isPartial,
            high = day.maximumTemperature?.median, low = day.minimumTemperature?.median,
            rain = signal, amount = amount, medianMm = median, heavyScenarioMm = heavy, wetParts = parts,
            traceOnly = signal == RainSignal.UNLIKELY && (rain?.wetProbability ?: 0) >= settings.likelyProbability,
            temperatureDiverges = (day.maximumTemperature?.standardDeviation ?: 0.0) >=
                EnsembleAnalysisSettings().divergentTemperatureStdDev,
            snow = snowSignal(day.snow),
            snowMostly = snowMostly(day),
            snowDepthCm = day.snow?.depth?.let { it.median * 100 },
            windKmh = windKmh,
            wind = windKmh?.let { windStrength(it) },
            windFrom = day.windFromDegrees?.let { CompassPoint.of(it) },
            humidity = day.humidity?.median,
            pressure = day.pressure?.median,
            sky = sky(day.cloudCover),
        )
    }

    private fun part(window: EnsembleWindow, zone: ZoneId): ForecastDayPart {
        val middle = window.start.plusSeconds(window.end.secondsSince(window.start) / 2)
        return when (middle.hour(zone)) {
            in 3 until 9 -> ForecastDayPart.MORNING
            in 9 until 15 -> ForecastDayPart.MIDDAY
            in 15 until 21 -> ForecastDayPart.EVENING
            else -> ForecastDayPart.NIGHT
        }
    }

    private fun range(values: List<Double>): ClosedFloatingPointRange<Double>? {
        val low = values.minOrNull() ?: return null
        val high = values.maxOrNull() ?: return null
        return low..high
    }

    /** Average of the first and of the last values (two each when there are enough). */
    private fun endpoints(values: List<Double>): Pair<Double, Double>? {
        if (values.size < 2) return null
        val count = if (values.size >= 4) 2 else 1
        return values.take(count).sum() / count to values.takeLast(count).sum() / count
    }

    private fun trend(values: List<Double>): ForecastTrend {
        val ends = endpoints(values) ?: return ForecastTrend.UNKNOWN
        val range = range(values) ?: return ForecastTrend.UNKNOWN
        if (ends.second - ends.first >= settings.trendChange) return ForecastTrend.RISING
        if (ends.first - ends.second >= settings.trendChange) return ForecastTrend.FALLING
        // Start and end agree but the middle doesn't.
        return if (range.endInclusive - range.start >= settings.trendChange * 2) ForecastTrend.VARIABLE else ForecastTrend.STEADY
    }

    /** Non-overlapping changes of at least [threshold] between days at most [span] apart, in days 1–7. */
    private fun changes(
        all: List<EnsembleDay>,
        span: Int,
        threshold: Double,
        value: (EnsembleDay) -> Double?,
    ): List<TemperatureChange> {
        val days = all.filter { it.dayNumber <= ForecastPeriod.MID_RANGE.dayNumbers.last }
        val result = mutableListOf<TemperatureChange>()
        var index = 0
        while (index < days.size) {
            var best: Pair<Int, Double>? = null
            for (next in (index + 1) until max(index + 1, days.size)) {
                if (days[next].dayNumber - days[index].dayNumber > span) continue
                val a = value(days[index]) ?: continue
                val b = value(days[next]) ?: continue
                if (abs(b - a) >= threshold && abs(b - a) > abs(best?.second ?: 0.0)) best = next to (b - a)
            }
            if (best != null) {
                result += TemperatureChange(days[index].date, days[best.first].date, days[best.first].dayNumber, best.second)
                index = best.first
            } else {
                index += 1
            }
        }
        return result
    }

    private fun rainTrend(days: List<EnsembleDay>): ForecastTrend {
        fun share(period: ForecastPeriod): Double? {
            val values = days.filter { it.dayNumber in period.dayNumbers }
                .mapNotNull { day -> day.precipitation?.significantProbability?.toDouble() }
            return if (values.size >= 2) values.sum() / values.size else null
        }
        val early = share(ForecastPeriod.DETAILED) ?: return ForecastTrend.UNKNOWN
        val later = share(ForecastPeriod.MID_RANGE) ?: return ForecastTrend.UNKNOWN
        // A drop that still leaves rain likely (or the reverse) would read as a contradiction.
        val likely = settings.likelyProbability.toDouble()
        if (later - early >= settings.rainTrendChange && early < likely) return ForecastTrend.RISING
        if (early - later >= settings.rainTrendChange && later < likely) return ForecastTrend.FALLING
        return ForecastTrend.STEADY
    }
}
