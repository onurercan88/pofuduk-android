package com.pofuduk.core.rainmap

import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.WeatherCondition
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

/**
 * "Toplam yağış" under the rain map: the rain (millimetres) and snow (centimetres) that the hourly forecast of one
 * place adds up to over a window of hours.
 *
 * It is the place's own forecast (Apple Weather / Open-Meteo), not a reading of the map, which comes from another model:
 * the two can differ a little.
 */
object RainMapTotals {
    /** Open-Meteo's own ratio: 7 cm of fresh snow hold 10 mm of water. Real snow varies a lot, so the text says "yaklaşık". */
    const val SNOW_CM_PER_MM: Double = 0.7

    /** Below this a window counts as dry (the same 0.1 mm that makes an hour wet everywhere else). */
    const val MIN_MM: Double = 0.1

    private val turkish: Locale = Locale.forLanguageTag("tr-TR")

    /** [rainMm] of rain (sleet and mixed hours included), [snowCm] of snow. */
    data class Amount(val rainMm: Double, val snowCm: Double) {
        val hasRain: Boolean get() = rainMm >= MIN_MM
        val hasSnow: Boolean get() = snowCm >= MIN_MM * SNOW_CM_PER_MM
        val isDry: Boolean get() = !hasRain && !hasSnow
    }

    /**
     * What falls in the hours that begin in [from] up to, not including, [until]. A SNOW hour counts as snow (its
     * water times [SNOW_CM_PER_MM] is its depth in cm); every other hour with an amount counts as rain, sleet too.
     * Hours without an amount add nothing.
     */
    fun total(hours: List<HourlyForecast>, from: Instant, until: Instant): Amount {
        var rain = 0.0
        var snowMm = 0.0
        for (hour in hours) {
            if (hour.time.isBefore(from) || !hour.time.isBefore(until)) continue
            val mm = hour.precipitationMm?.takeIf { it.isFinite() && it > 0 } ?: continue
            if (hour.condition == WeatherCondition.SNOW) snowMm += mm else rain += mm
        }
        return Amount(rainMm = rain, snowCm = snowMm * SNOW_CM_PER_MM)
    }

    /**
     * The hours the totals add up, from the running hour (the first frame) to the end of the shown one: "up to the hour on
     * the slider" ([wholeMap] false) or all the hours of the map. Null without frames.
     */
    fun window(frameStarts: List<Instant>, shownIndex: Int, wholeMap: Boolean): Pair<Instant, Instant>? {
        val first = frameStarts.firstOrNull() ?: return null
        val last = if (wholeMap) frameStarts.size - 1 else shownIndex.coerceIn(0, frameStarts.size - 1)
        return first to frameStarts[last].plusSeconds(3600)
    }

    /**
     * What is left of a period: a place's forecast has no hours before the running one. Null when it is over (the
     * screen stayed open): "no rain expected" would be wrong.
     */
    fun window(period: RainMapFrame, now: Instant): Pair<Instant, Instant>? {
        val running = now.truncatedTo(ChronoUnit.HOURS)
        return if (running < period.end) maxOf(period.start, running) to period.end else null
    }

    /** One line per kind of precipitation, rain first: "Yaklaşık 4 mm yağmur", "Yaklaşık 3 cm kar"; one line when dry. */
    fun lines(amount: Amount): List<String> {
        if (amount.isDry) return listOf("Yağış beklenmiyor")
        return buildList {
            if (amount.hasRain) add(rainText(amount.rainMm))
            if (amount.hasSnow) add(snowText(amount.snowCm))
        }
    }

    /** The lines as one sentence for the screen reader, units spelled out (a voice reads "mm" and "cm" badly). */
    fun spoken(amount: Amount): String {
        if (amount.isDry) return "yağış beklenmiyor"
        return buildList {
            if (amount.hasRain) add(if (amount.rainMm < 1) "1 milimetreden az yağmur" else "yaklaşık ${millimetres(amount.rainMm)} milimetre yağmur")
            if (amount.hasSnow) add(if (amount.snowCm < 1) "1 santimetreden az kar" else "yaklaşık ${whole(amount.snowCm)} santimetre kar")
        }.joinToString(", ")
    }

    fun rainText(mm: Double): String =
        if (mm < 1) "1 mm'den az yağmur" else "Yaklaşık ${millimetres(mm)} mm yağmur"

    fun snowText(cm: Double): String =
        if (cm < 1) "1 cm'den az kar" else "Yaklaşık ${whole(cm)} cm kar"

    /** Rounded to a whole number; a made-up huge value from the network must not show as 2147483647. */
    private fun whole(value: Double): Int = minOf(value, 1_000_000.0).roundToInt()

    /** Whole numbers from 10 mm on, one decimal below it with a comma and no needless ",0": "2,4", "3", "12". */
    private fun millimetres(mm: Double): String {
        if (mm >= 10) return whole(mm).toString()
        val text = String.format(turkish, "%.1f", mm)
        return text.removeSuffix(",0")
    }
}
