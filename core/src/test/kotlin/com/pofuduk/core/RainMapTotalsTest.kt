package com.pofuduk.core

import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.rainmap.RainMapFrame
import com.pofuduk.core.rainmap.RainMapTotals
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RainMapTotalsTest {
    /** 2026-12-10 20:00 UTC = 23.00 in İstanbul. */
    private val start: Instant = Instant.parse("2026-12-10T20:00:00Z")

    private fun hour(index: Int, mm: Double?, condition: WeatherCondition = WeatherCondition.RAIN) = HourlyForecast(
        time = start.plusSeconds(index * 3600L), temperature = 3.0, condition = condition, precipitationMm = mm,
    )

    private fun total(hours: List<HourlyForecast>, fromIndex: Int = 0, untilIndex: Int = 24) =
        RainMapTotals.total(hours, start.plusSeconds(fromIndex * 3600L), start.plusSeconds(untilIndex * 3600L))

    @Test
    fun `adds the hours that begin inside the window and leaves the end out`() {
        val hours = (0 until 6).map { hour(it, 1.0) }
        assertEquals(6.0, total(hours).rainMm, 1e-9)
        // hours 1, 2 and 3: the window ends where hour 4 begins
        assertEquals(3.0, total(hours, fromIndex = 1, untilIndex = 4).rainMm, 1e-9)
        assertEquals(0.0, total(hours, fromIndex = 6, untilIndex = 9).rainMm, 1e-9)
    }

    @Test
    fun `an hour before the window does not count`() {
        val hours = listOf(hour(-1, 5.0), hour(0, 2.0))
        assertEquals(2.0, total(hours).rainMm, 1e-9)
    }

    @Test
    fun `snow hours count in centimetres at 7 cm for 10 mm of water`() {
        val hours = listOf(hour(0, 10.0, WeatherCondition.SNOW), hour(1, 5.0, WeatherCondition.SNOW))
        val amount = total(hours)
        assertEquals(10.5, amount.snowCm, 1e-9)
        assertEquals(0.0, amount.rainMm, 1e-9)
    }

    @Test
    fun `sleet and an unclassified wet hour are rain`() {
        val hours = listOf(
            hour(0, 2.0, WeatherCondition.SLEET),
            hour(1, 1.5, WeatherCondition.CLOUDY),
            hour(2, 1.0, WeatherCondition.HAIL),
            hour(3, 0.5, WeatherCondition.THUNDERSTORM),
        )
        val amount = total(hours)
        assertEquals(5.0, amount.rainMm, 1e-9)
        assertEquals(0.0, amount.snowCm, 1e-9)
    }

    @Test
    fun `hours without an amount or with zero add nothing`() {
        val hours = listOf(hour(0, null), hour(1, 0.0), hour(2, -1.0), hour(3, 1.0), hour(4, Double.NaN), hour(5, Double.POSITIVE_INFINITY))
        assertEquals(1.0, total(hours).rainMm, 1e-9)
    }

    @Test
    fun `rain and snow in one window are told apart`() {
        val hours = listOf(hour(0, 4.0), hour(1, 3.0, WeatherCondition.SNOW))
        val amount = total(hours)
        assertEquals(4.0, amount.rainMm, 1e-9)
        assertEquals(2.1, amount.snowCm, 1e-9)
        assertEquals(listOf("Yaklaşık 4 mm yağmur", "Yaklaşık 2 cm kar"), RainMapTotals.lines(amount))
    }

    @Test
    fun `a dry window says so`() {
        val amount = total(listOf(hour(0, 0.04), hour(1, null)))
        assertTrue(amount.isDry)
        assertEquals(listOf("Yağış beklenmiyor"), RainMapTotals.lines(amount))
        assertEquals("yağış beklenmiyor", RainMapTotals.spoken(amount))
    }

    @Test
    fun `an empty forecast is dry`() {
        assertTrue(total(emptyList()).isDry)
    }

    @Test
    fun `millimetres are written with a comma below 10 and whole from 10`() {
        fun rain(mm: Double) = RainMapTotals.lines(RainMapTotals.Amount(mm, 0.0)).single()
        assertEquals("1 mm'den az yağmur", rain(0.5))
        assertEquals("1 mm'den az yağmur", rain(0.99))
        assertEquals("Yaklaşık 1 mm yağmur", rain(1.0))
        assertEquals("Yaklaşık 2,4 mm yağmur", rain(2.44))
        assertEquals("Yaklaşık 3 mm yağmur", rain(3.0))
        assertEquals("Yaklaşık 3 mm yağmur", rain(2.96))
        assertEquals("Yaklaşık 10 mm yağmur", rain(9.96))
        assertEquals("Yaklaşık 10 mm yağmur", rain(10.0))
        assertEquals("Yaklaşık 12 mm yağmur", rain(12.4))
        assertEquals("Yaklaşık 130 mm yağmur", rain(129.7))
    }

    @Test
    fun `snow is told in whole centimetres and under one centimetre as less than one`() {
        fun snow(cm: Double) = RainMapTotals.lines(RainMapTotals.Amount(0.0, cm)).single()
        assertEquals("1 cm'den az kar", snow(0.35))
        assertEquals("Yaklaşık 1 cm kar", snow(1.0))
        assertEquals("Yaklaşık 3 cm kar", snow(2.6))
        assertEquals("Yaklaşık 15 cm kar", snow(14.7))
    }

    @Test
    fun `the thresholds match the wet hour of the rest of the app`() {
        assertFalse(RainMapTotals.Amount(0.09, 0.0).hasRain)
        assertTrue(RainMapTotals.Amount(0.1, 0.0).hasRain)
        // 0.1 mm of snow water is 0.07 cm
        assertFalse(RainMapTotals.Amount(0.0, 0.06).hasSnow)
        assertTrue(RainMapTotals.Amount(0.0, 0.07).hasSnow)
    }

    @Test
    fun `the spoken sentence spells the units out`() {
        assertEquals(
            "yaklaşık 4 milimetre yağmur, yaklaşık 2 santimetre kar",
            RainMapTotals.spoken(RainMapTotals.Amount(4.0, 2.1)),
        )
        assertEquals("yaklaşık 2,4 milimetre yağmur", RainMapTotals.spoken(RainMapTotals.Amount(2.44, 0.0)))
        assertEquals(
            "1 milimetreden az yağmur, 1 santimetreden az kar",
            RainMapTotals.spoken(RainMapTotals.Amount(0.5, 0.35)),
        )
    }

    @Test
    fun `a made up huge amount neither crashes nor shows as a giant integer`() {
        val amount = total(listOf(hour(0, 1e300), hour(1, 1e300, WeatherCondition.SNOW)))
        assertTrue(RainMapTotals.lines(amount).isNotEmpty())
        assertEquals("Yaklaşık 1000000 mm yağmur", RainMapTotals.rainText(Double.MAX_VALUE))
    }

    @Test
    fun `the window runs from the first image to the end of the shown one`() {
        val starts = (0 until 24).map { start.plusSeconds(it * 3600L) }
        assertEquals(start to start.plusSeconds(4 * 3600L), RainMapTotals.window(starts, 3, wholeMap = false))
        assertEquals(start to start.plusSeconds(24 * 3600L), RainMapTotals.window(starts, 3, wholeMap = true))
    }

    @Test
    fun `the window stays inside the images and is null without them`() {
        val starts = (0 until 3).map { start.plusSeconds(it * 3600L) }
        assertEquals(start.plusSeconds(3 * 3600L), RainMapTotals.window(starts, 99, wholeMap = false)?.second)
        assertEquals(start.plusSeconds(1 * 3600L), RainMapTotals.window(starts, -5, wholeMap = false)?.second)
        assertEquals(null, RainMapTotals.window(emptyList(), 0, wholeMap = false))
    }

    @Test
    fun `a period counts from the running hour`() {
        val now = start.plusSeconds(3600 + 1500)
        fun hours(count: Int) = start.plusSeconds(count * 3600L)
        assertEquals(hours(1) to hours(4), RainMapTotals.window(RainMapFrame(hours(-2), 6), now))
        assertEquals(hours(4) to hours(10), RainMapTotals.window(RainMapFrame(hours(4), 6), now))
        assertEquals(hours(3) to hours(4), RainMapTotals.window(RainMapFrame(hours(-2), 6), hours(4).minusSeconds(1)))
        assertEquals(null, RainMapTotals.window(RainMapFrame(hours(-2), 6), hours(4)), "it is over")
    }
}