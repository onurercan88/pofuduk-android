package com.pofuduk.core.engine

import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.model.CurrentWeather
import com.pofuduk.core.util.roundedInt

/**
 * The figures under the hours on the home screen: today's range, and humidity, wind and UV right now.
 * Rounded like everywhere else, so the card never differs from what Pofuduk says.
 */
class HourlyCardDetails(current: CurrentWeather, low: Double?, high: Double?) {
    /** "En düşük 8°" and "En yüksek 14°"; empty when the forecast does not say. */
    val range: List<String>
    /** "Nem %72", "Rüzgâr 14 km/sa" and, when the source gives it, "UV 2". */
    val air: List<String>
    /** The same in words for TalkBack. */
    val accessibilityLabel: String

    init {
        val wind = current.windSpeedKmh.roundedInt()
        val uv = current.uvIndex?.roundedInt()
        air = listOfNotNull("Nem %${current.humidity}", "Rüzgâr $wind km/sa", uv?.let { "UV $it" })
        val said = "Nem yüzde ${current.humidity}, rüzgâr saatte $wind kilometre" + (uv?.let { ", UV indeksi $it" } ?: "")
        if (low != null && high != null) {
            range = listOf("En düşük ${TurkishFormatting.shortTemperature(low)}", "En yüksek ${TurkishFormatting.shortTemperature(high)}")
            accessibilityLabel = "En düşük ${TurkishFormatting.temperature(low)}, en yüksek ${TurkishFormatting.temperature(high)}. $said."
        } else {
            range = emptyList()
            accessibilityLabel = "$said."
        }
    }
}
