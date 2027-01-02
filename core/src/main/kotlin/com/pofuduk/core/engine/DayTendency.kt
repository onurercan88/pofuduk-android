package com.pofuduk.core.engine

import com.pofuduk.core.data.TurkishProvinces
import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.longrange.DayInterpretation
import com.pofuduk.core.longrange.EnsembleDay
import com.pofuduk.core.longrange.EnsembleReport
import com.pofuduk.core.longrange.MeteorologicalInterpretationEngine
import com.pofuduk.core.longrange.RainSignal
import com.pofuduk.core.longrange.SkySignal
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.util.localDate
import com.pofuduk.core.util.roundedHalfAway
import com.pofuduk.core.util.roundedInt
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// Port of the iOS `DayTendency.swift`.

/**
 * A day the regular forecast doesn't reach, read from the scenarios of the long-range report: a tendency, never a
 * daily forecast, and always named so. A type of its own, so that it cannot be taken for a [DayOutlook]: what most
 * scenarios have is no condition the day will have.
 */
data class DayTendency(
    override val date: Instant,
    override val zone: ZoneId,
    /** Median of the scenarios' daily lowest and highest temperature. */
    override val low: Double,
    override val high: Double,
    val symbol: Symbol,
    /**
     * Share (%) of the scenarios that have what the symbol shows: snow under a snow symbol, otherwise at least 1 mm of
     * precipitation. The figures of the snow and the rain chart. null when the report has none for the day.
     */
    val chance: Int?,
    /** Median of the scenarios' strongest wind of the day; null when the report has none. */
    override val windKmh: Double?,
    override val wind: WindLevel?,
) : DayColumnFacts {
    /**
     * What is likely to fall, by the rule the report's sentences use: at least 60 % of the scenarios have it
     * (`InterpretationSettings.likelyProbability`; rain from 1 mm, snow from about 2 mm of snow). Below that it is the
     * sky of the daytime, by the median of the scenarios (`InterpretationSettings.clearCloudCover`): at this distance
     * most days have some scenario with rain.
     */
    enum class Symbol {
        RAIN, SNOW,

        /**
         * Precipitation is likely, its kind is not clear: the scenarios have both, or the model gave no snow for a day
         * cold enough for it.
         */
        RAIN_OR_SNOW,
        CLEAR, PARTLY_CLOUDY, CLOUDY,

        /** Nothing is likely to fall and the source gave no cloud cover: only the temperature is known. */
        NEUTRAL,
    }

    override val shortName: String
        get() = when (symbol) {
            Symbol.RAIN -> "Yağmurlu"
            Symbol.SNOW -> "Karlı"
            Symbol.RAIN_OR_SNOW -> "Yağmur/kar"
            Symbol.CLEAR -> "Güneşli"
            Symbol.PARTLY_CLOUDY -> "Parçalı"
            Symbol.CLOUDY -> "Bulutlu"
            Symbol.NEUTRAL -> "Sıcaklık"
        }

    /** One combined label for the screen reader, e.g. "16 Aralık Çarşamba, eğilim, en yüksek yaklaşık 9 derece, …". */
    fun accessibilityLabel(title: String): String {
        val said = mutableListOf(
            title, WORD, "en yüksek yaklaşık ${TurkishFormatting.temperature(high)}",
            "en düşük yaklaşık ${TurkishFormatting.temperature(low)}",
        )
        when (symbol) {
            Symbol.RAIN -> said += "yağmur ihtimali yüksek"
            Symbol.SNOW -> said += "kar ihtimali yüksek"
            Symbol.RAIN_OR_SNOW -> said += "yağmur ya da kar ihtimali yüksek"
            Symbol.CLEAR -> said += "çoğunlukla güneşli"
            Symbol.PARTLY_CLOUDY -> said += "parçalı bulutlu"
            Symbol.CLOUDY -> said += "çoğunlukla bulutlu"
            Symbol.NEUTRAL -> Unit
        }
        if (chance != null) said += spokenShare(chance, if (symbol == Symbol.SNOW) "karlı" else "yağışlı")
        if (windKmh != null && wind != null) {
            said += "rüzgâr ${wind.turkishName}, saatte yaklaşık ${windKmh.roundedInt()} kilometre"
        }
        return said.joinToString(", ")
    }

    companion object {
        /** The word every such day carries, on the screen and spoken. */
        const val WORD = "eğilim"

        /**
         * A share (%) of the scenarios as it is spoken, here and in the rain and snow charts: "senaryoların yüzde 29
         * kadarı yağışlı". None at all has its own words: "yüzde 0 kadarı" is no way to say it.
         */
        fun spokenShare(percent: Int, state: String): String =
            if (percent == 0) "senaryoların hiçbiri $state değil" else "senaryoların yüzde $percent kadarı $state"
    }
}

/** Farther apart than this, forecast and report are about two places and never share a row: half a cell of the model. */
private const val SAME_PLACE_KM = 25.0

internal fun isSamePlace(snapshot: WeatherSnapshot?, report: EnsembleReport): Boolean =
    snapshot == null || TurkishProvinces.distanceKm(snapshot.place.coordinate, report.requested) <= SAME_PLACE_KM

/**
 * The report's days on [targets] (consecutive days) up to the first one it doesn't have whole: a day with hours missing
 * or without temperatures ends the row, so nothing stands behind a hole.
 */
internal fun DayOutlookEngine.tendencies(report: EnsembleReport, targets: List<LocalDate>, zone: ZoneId): List<DayTendency> {
    val found = mutableListOf<DayTendency>()
    for (target in targets) {
        val day = report.days.firstOrNull { it.date.localDate(zone) == target } ?: break
        found += tendency(day, zone) ?: break
    }
    return found
}

/** Read by the engine behind the report's sentences, so that symbol and sentence never disagree. */
private fun DayOutlookEngine.tendency(day: EnsembleDay, zone: ZoneId): DayTendency? {
    if (day.isPartial) return null
    val meaning = MeteorologicalInterpretationEngine().day(day, zone)
    val symbol = symbol(meaning)
    return DayTendency(
        date = day.date, zone = zone, low = meaning.low ?: return null, high = meaning.high ?: return null, symbol = symbol,
        chance = if (symbol == DayTendency.Symbol.SNOW) day.snow?.probability else day.precipitation?.significantProbability,
        // As on the regular days: the word follows the number the column shows.
        windKmh = meaning.windKmh, wind = meaning.windKmh?.let { windLevel(it.roundedHalfAway()) },
    )
}

private fun symbol(day: DayInterpretation): DayTendency.Symbol = when {
    // Light snow stays below the 1 mm of the rain figure, so snow can be likely on its own.
    day.snow == RainSignal.LIKELY && (day.snowMostly || day.rain != RainSignal.LIKELY) -> DayTendency.Symbol.SNOW
    day.rain != RainSignal.LIKELY -> when (day.sky) {
        SkySignal.CLEAR -> DayTendency.Symbol.CLEAR
        SkySignal.PARTLY_CLOUDY -> DayTendency.Symbol.PARTLY_CLOUDY
        SkySignal.CLOUDY -> DayTendency.Symbol.CLOUDY
        SkySignal.UNKNOWN -> DayTendency.Symbol.NEUTRAL
    }
    day.snow == RainSignal.LIKELY || day.snow == RainSignal.POSSIBLE -> DayTendency.Symbol.RAIN_OR_SNOW
    day.snow == RainSignal.UNKNOWN && day.isFreezing -> DayTendency.Symbol.RAIN_OR_SNOW
    else -> DayTendency.Symbol.RAIN
}
