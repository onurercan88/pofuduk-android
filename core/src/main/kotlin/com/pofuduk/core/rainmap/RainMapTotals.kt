package com.pofuduk.core.rainmap

import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.WeatherCondition
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt

/**
 * "Toplam yağış" under the rain map: the rain (millimetres) and snow (centimetres) that the hourly forecast of one
 * place adds up to over a window of hours.
 *
 * It is the place's own forecast (Apple Weather / Open-Meteo), not a reading of the map's picture: the map's images
 * carry colours only, no amounts, so the two can differ a little.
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
            val mm = hour.precipitationMm?.takeIf { it > 0 } ?: continue
            if (hour.condition == WeatherCondition.SNOW) snowMm += mm else rain += mm
        }
        return Amount(rainMm = rain, snowCm = snowMm * SNOW_CM_PER_MM)
    }

    /** One line per kind of precipitation, rain first: "Yaklaşık 4 mm yağmur", "Yaklaşık 3 cm kar"; one line when dry. */
    fun lines(amount: Amount): List<String> {
        if (amount.isDry) return listOf("Yağış beklenmiyor")
        return buildList {
            if (amount.hasRain) add(rainText(amount.rainMm))
            if (amount.hasSnow) add(snowText(amount.snowCm))
        }
    }

    /** The lines as one spoken sentence for the screen reader. */
    fun spoken(amount: Amount): String = lines(amount).joinToString(", ").lowercase(turkish)

    fun rainText(mm: Double): String =
        if (mm < 1) "1 mm'den az yağmur" else "Yaklaşık ${millimetres(mm)} mm yağmur"

    fun snowText(cm: Double): String =
        if (cm < 1) "1 cm'den az kar" else "Yaklaşık ${cm.roundToInt()} cm kar"

    /** Whole numbers from 10 mm on, one decimal below it with a comma and no needless ",0": "2,4", "3", "12". */
    private fun millimetres(mm: Double): String {
        if (mm >= 10) return mm.roundToInt().toString()
        val text = String.format(turkish, "%.1f", mm)
        return text.removeSuffix(",0")
    }
}
