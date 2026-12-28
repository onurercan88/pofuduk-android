package com.pofuduk.core

import com.pofuduk.core.engine.HourlyCardDetails
import com.pofuduk.core.model.CurrentWeather
import com.pofuduk.core.model.WeatherCondition
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class HourlyCardDetailsTest {
    private fun current(wind: Double = 14.6, uv: Double? = 2.4) = CurrentWeather(
        Instant.EPOCH, temperature = 10.0, feelsLike = 9.0, condition = WeatherCondition.CLOUDY, humidity = 72, windSpeedKmh = wind, uvIndex = uv,
    )

    @Test fun bothLines() {
        val details = HourlyCardDetails(current(), low = -2.6, high = 14.2)
        assertEquals("En düşük -3° · En yüksek 14°", details.range.joinToString(" · "))
        assertEquals("Nem %72 · Rüzgâr 15 km/sa · UV 2", details.air.joinToString(" · "))
        assertEquals(
            "En düşük eksi 3 derece, en yüksek 14 derece. Nem yüzde 72, rüzgâr saatte 15 kilometre, UV indeksi 2.",
            details.accessibilityLabel,
        )
    }

    @Test fun whatTheSourceDoesNotGiveIsLeftOut() {
        val details = HourlyCardDetails(current(uv = null), low = null, high = 14.0)
        assertEquals(emptyList(), details.range, "half a range says nothing")
        assertEquals(listOf("Nem %72", "Rüzgâr 15 km/sa"), details.air)
        assertEquals("Nem yüzde 72, rüzgâr saatte 15 kilometre.", details.accessibilityLabel)
    }
}
