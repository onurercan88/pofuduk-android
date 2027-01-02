package com.pofuduk.core.longrange

import com.pofuduk.core.TestClock
import com.pofuduk.core.engine.DayColumnFacts
import com.pofuduk.core.engine.DayOutlookEngine
import com.pofuduk.core.engine.DayTendency
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherSnapshot
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.pofuduk.core.longrange.LongRangeFixtures as F

/** "Yarından Sonraki Günler" beyond the regular forecast: the days of the long-range report, up to day 16 (iOS `DayTendencyTests`). */
class DayTendencyTest {
    private val engine = DayOutlookEngine()
    private val zone = TestClock.istanbul

    /** 6 December, 09:00 in Istanbul. */
    private val now = F.utc(2026, 12, 6, 6)

    private fun local(day: Int): Instant = F.utc(2026, 12, day).minusSeconds(3 * 3600L)

    /** A regular forecast from today (the 6th) to the given day. */
    private fun snapshot(to: Int, low: Double = 5.0, high: Double = 12.0): WeatherSnapshot = TestClock.snapshot(
        emptyList(), now = now,
        daily = (6..to).map {
            DailyForecast(
                date = local(it), minTemperature = low, maxTemperature = high, condition = WeatherCondition.CLEAR,
                precipitationProbability = null, precipitationSumMm = null, maxWindKmh = 10.0,
            )
        },
    )

    /**
     * 16 days from 6 December, 03:00 in Istanbul: the 21st is the 16th day and the last whole one. By default member `i`
     * has highs of 10 + i/10 and lows of 2 + i/10, wind of 8 m/s, and it is dry; there is no cloud cover.
     */
    private fun report(
        run: Instant = F.utc(2026, 12, 6), zone: ZoneId = this.zone, value: Values = { _, _, _ -> null },
    ): EnsembleReport {
        val forecast = F.forecast(run = run, days = 16) { variable, step, member ->
            value(variable, step, member) ?: when (variable) {
                ForecastVariable.TEMPERATURE_2M_MAX -> 10 + member / 10.0
                ForecastVariable.TEMPERATURE_2M_MIN -> 2 + member / 10.0
                ForecastVariable.PRECIPITATION, ForecastVariable.SNOW_FRACTION, ForecastVariable.SNOW_DEPTH, ForecastVariable.WIND_V_10M -> 0.0
                ForecastVariable.WIND_U_10M -> 8.0
                ForecastVariable.RELATIVE_HUMIDITY_2M -> 70.0
                ForecastVariable.SEA_LEVEL_PRESSURE -> 1015.0
                ForecastVariable.CLOUD_COVER -> null
                else -> 5.0
            }
        }
        return EnsembleAnalysisEngine().analyze(forecast, zone, now)
    }

    private fun dayMonths(days: List<DayColumnFacts>) = days.map { it.dayMonth }
    private fun row(snapshot: WeatherSnapshot?, report: EnsembleReport?) = engine.daysAfterTomorrow(snapshot, now, report = report)

    // Which days

    @Test fun theRowGoesOnToDaySixteenAndTheRegularDaysStay() {
        // Apple Weather: today and nine more.
        val s = snapshot(to = 15)
        val alone = row(s, null)!!
        val series = row(s, report())!!
        assertEquals(alone.days, series.days, "the regular days are untouched")
        assertEquals(8, series.days.size)
        assertEquals(
            listOf("16 Aralık", "17 Aralık", "18 Aralık", "19 Aralık", "20 Aralık", "21 Aralık"), dayMonths(series.tendencies),
            "no gap, no day twice",
        )
        assertEquals("8 – 21 Aralık", series.title)
        assertEquals("8 ile 21 Aralık arası", series.spokenTitle)
        assertTrue(alone.tendencies.isEmpty())
        assertEquals("8 – 15 Aralık", alone.title)
    }

    @Test fun aShortForecastIsContinuedFromItsLastDay() {
        val one = row(snapshot(to = 8), report())!!
        assertEquals(listOf("8 Aralık"), dayMonths(one.days))
        assertEquals("9 Aralık", one.tendencies.first().dayMonth)
        // Only tomorrow: the row starts at the day after it.
        val none = row(snapshot(to = 7), report())!!
        assertTrue(none.days.isEmpty())
        assertEquals("8 Aralık", none.tendencies.first().dayMonth)
    }

    @Test fun withoutARegularForecastEveryDayIsATendency() {
        val series = row(null, report())!!
        assertTrue(series.days.isEmpty())
        assertEquals(14, series.tendencies.size)
        assertEquals("8 – 21 Aralık", series.title)
        assertNull(row(null, null), "nothing to show at all")
    }

    @Test fun aForecastThatReachesTheEndNeedsNoTendency() {
        val series = row(snapshot(to = 21), report())!!
        assertEquals(14, series.days.size)
        assertTrue(series.tendencies.isEmpty())
    }

    @Test fun aPartialLastDayIsLeftOut() {
        // The run of the evening before ends at 21:00 on the 21st: that day has no night.
        val series = row(snapshot(to = 15), report(run = F.utc(2026, 12, 5, 18)))!!
        assertEquals("20 Aralık", series.tendencies.last().dayMonth)
        assertEquals("8 – 20 Aralık", series.title)
    }

    @Test fun nothingStandsBehindAHole() {
        val full = report()
        val missing = full.copy(days = full.days.filter { it.dayNumber != 13 })
        assertEquals(listOf("16 Aralık", "17 Aralık"), dayMonths(row(snapshot(to = 15), missing)!!.tendencies))
        val cold = full.copy(days = full.days.map { if (it.dayNumber == 12) it.copy(minimumTemperature = null) else it })
        assertEquals(listOf("16 Aralık"), dayMonths(row(snapshot(to = 15), cold)!!.tendencies), "a day without temperatures ends the row")
        // Right behind the regular days: none at all rather than a jump.
        val series = row(snapshot(to = 15), full.copy(days = full.days.filter { it.dayNumber != 11 }))!!
        assertTrue(series.tendencies.isEmpty())
        assertEquals(8, series.days.size)
    }

    @Test fun twoPlacesNeverShareARow() {
        val series = row(snapshot(to = 15), report().copy(requested = Coordinate(latitude = 39.93, longitude = 32.86)))!!
        assertTrue(series.tendencies.isEmpty())
        assertEquals(8, series.days.size)
    }

    @Test fun theDaysAreThoseOfThePlace() {
        // 01:00 in Istanbul on the 7th is still the 6th in New York.
        val late = F.utc(2026, 12, 6, 22)
        val there = engine.daysAfterTomorrow(null, late, report = report(zone = ZoneId.of("America/New_York")))!!
        assertEquals("8 Aralık", there.tendencies.first().dayMonth)
        assertEquals("Salı", there.tendencies.first().weekday)
        val here = engine.daysAfterTomorrow(null, late, report = report())!!
        assertEquals("9 Aralık", here.tendencies.first().dayMonth)
    }

    /** In Denver the clocks go forward on 14 March 2027: a day of three windows, and nothing is missing on it. */
    @Test fun theRowGoesOnOverTheChangeOfTheClocks() {
        val now = F.utc(2027, 3, 4, 13)
        val forecast = F.forecast(run = F.utc(2027, 3, 4, 12), days = 16) { variable, _, _ ->
            if (variable == ForecastVariable.PRECIPITATION) 0.0 else 10.0
        }
        val report = EnsembleAnalysisEngine().analyze(forecast, ZoneId.of("America/Denver"), now)
        val series = engine.daysAfterTomorrow(null, now, report = report)!!
        assertEquals("6 – 19 Mart", series.title)
        assertEquals(14, series.tendencies.size)
    }

    // What a day says

    @Test fun mediansChanceAndWind() {
        // 9 of 31 scenarios have 4 mm a day: 29 %.
        val wet = report { variable, _, member -> if (variable == ForecastVariable.PRECIPITATION) (if (member < 9) 1.0 else 0.0) else null }
        val day = row(snapshot(to = 15), wet)!!.tendencies.first()
        assertEquals(11.5, day.high, 1e-9)
        assertEquals(3.5, day.low, 1e-9)
        assertEquals(29, day.chance)
        assertEquals(LongRangeChartDay.of(wet.days.first { it.date == day.date }).rainChance, day.chance, "the rain chart's figure")
        assertEquals(DayTendency.Symbol.NEUTRAL, day.symbol, "29 % is not likely")
        assertEquals("29 km/sa", day.windValueText)
        assertEquals("orta", day.windLevelText)
        assertEquals(
            "16 Aralık Çarşamba, eğilim, en yüksek yaklaşık 12 derece, en düşük yaklaşık 4 derece, " +
                "senaryoların yüzde 29 kadarı yağışlı, rüzgâr orta, saatte yaklaşık 29 kilometre",
            day.accessibilityLabel("${day.dayMonth} ${day.weekday}"),
        )
    }

    @Test fun noScenarioWithRainIsSaidInWords() {
        val dry = row(null, report())!!.tendencies.first()
        assertEquals(0, dry.chance)
        assertTrue("derece, senaryoların hiçbiri yağışlı değil, rüzgâr" in dry.accessibilityLabel(""), dry.accessibilityLabel(""))
        // One of 31 is not none.
        assertTrue("senaryoların yüzde 3 kadarı yağışlı" in day(wet = 1).accessibilityLabel(""))
        // The bars of the rain and the snow chart are read out with the same words.
        assertEquals("senaryoların hiçbiri yağışlı değil", DayTendency.spokenShare(0, "yağışlı"))
        assertEquals("senaryoların hiçbiri karlı değil", DayTendency.spokenShare(0, "karlı"))
        assertEquals("senaryoların yüzde 29 kadarı karlı", DayTendency.spokenShare(29, "karlı"))
    }

    @Test fun missingWindAndRainAreNotMadeUp() {
        val full = report()
        val day = row(null, full.copy(days = full.days.map { it.copy(windSpeed = null, precipitation = null) }))!!.tendencies.first()
        assertNull(day.chance)
        assertNull(day.windValueText)
        assertNull(day.windLevelText)
        assertEquals(DayTendency.Symbol.NEUTRAL, day.symbol)
        assertEquals(
            "8 Aralık Salı, eğilim, en yüksek yaklaşık 12 derece, en düşük yaklaşık 4 derece", day.accessibilityLabel("8 Aralık Salı"),
        )
    }

    /** The first day of a report in which [wet] of 31 scenarios have [mm] in every window, [snowy] of them as snow. */
    private fun day(
        wet: Int, mm: Double = 1.0, snowy: Int? = 0, share: Double = 1.0, low: Double = 4.0, clouds: (Int) -> Double? = { null },
    ): DayTendency {
        val made = report { variable, _, member ->
            when (variable) {
                ForecastVariable.CLOUD_COVER -> clouds(member)
                ForecastVariable.PRECIPITATION -> if (member < wet) mm else 0.0
                ForecastVariable.SNOW_FRACTION -> if (member < (snowy ?: 0)) share else 0.0
                ForecastVariable.TEMPERATURE_2M_MIN -> low
                else -> null
            }
        }
        val shown = if (snowy == null) made.copy(days = made.days.map { it.copy(snow = null) }) else made
        return row(null, shown)!!.tendencies.first()
    }

    @Test fun aSymbolOnlyForWhatMostScenariosHave() {
        assertEquals(DayTendency.Symbol.NEUTRAL, day(wet = 18).symbol, "58 %")
        val rain = day(wet = 19)
        assertEquals(DayTendency.Symbol.RAIN, rain.symbol, "61 %: likely starts at 60, as in the report's sentences")
        assertEquals(61, rain.chance)
        assertTrue("yağmur ihtimali yüksek, senaryoların yüzde 61 kadarı yağışlı" in rain.accessibilityLabel(""))

        val snow = day(wet = 25, snowy = 22)
        assertEquals(DayTendency.Symbol.SNOW, snow.symbol)
        assertEquals(71, snow.chance, "the figure under a snow symbol is the snow chart's")
        assertTrue("kar ihtimali yüksek, senaryoların yüzde 71 kadarı karlı" in snow.accessibilityLabel(""))
    }

    @Test fun lightSnowIsSnowEvenBelowOneMillimetre() {
        // 0.4 mm of water a day in most scenarios: no wet day by the 1 mm rule, but snow on the ground.
        val day = day(wet = 28, mm = 0.1, snowy = 28)
        assertEquals(DayTendency.Symbol.SNOW, day.symbol)
        assertEquals(90, day.chance)
    }

    @Test fun anUnclearKindIsNotCalledRain() {
        assertEquals(DayTendency.Symbol.RAIN_OR_SNOW, day(wet = 25, snowy = 12).symbol, "39 % of the scenarios have snow")
        assertEquals(DayTendency.Symbol.RAIN_OR_SNOW, day(wet = 25, snowy = 25, share = 0.3).symbol, "a little snow in the rain")
        // The model gave no snow for the day (the second model ends a day earlier).
        assertEquals(DayTendency.Symbol.RAIN_OR_SNOW, day(wet = 25, snowy = null, low = 1.0).symbol)
        assertEquals(DayTendency.Symbol.RAIN, day(wet = 25, snowy = null, low = 8.0).symbol)
        assertTrue("yağmur ya da kar ihtimali yüksek" in day(wet = 25, snowy = 12).accessibilityLabel(""))
    }

    // The sky

    @Test fun whenNothingIsLikelyToFallTheMedianScenarioGivesTheSky() {
        fun symbol(percent: Double) = day(wet = 0, clouds = { percent }).symbol
        assertEquals(DayTendency.Symbol.CLEAR, symbol(0.0))
        assertEquals(DayTendency.Symbol.CLEAR, symbol(29.0))
        assertEquals(DayTendency.Symbol.PARTLY_CLOUDY, symbol(30.0))
        assertEquals(DayTendency.Symbol.PARTLY_CLOUDY, symbol(70.0))
        assertEquals(DayTendency.Symbol.CLOUDY, symbol(71.0))
        assertEquals(DayTendency.Symbol.CLOUDY, symbol(100.0))
        // The scenario in the middle, not the mean: 16 of 31 have next to no clouds, the others are overcast.
        assertEquals(DayTendency.Symbol.CLEAR, day(wet = 0, clouds = { if (it < 16) 5.0 else 100.0 }).symbol)
        assertEquals(DayTendency.Symbol.NEUTRAL, day(wet = 0).symbol, "no cloud cover: no sky is made up")
        assertEquals(DayTendency.Symbol.NEUTRAL, day(wet = 0, clouds = { if (it < 9) 10.0 else null }).symbol, "nine scenarios are too few")
    }

    @Test fun whatIsLikelyToFallGoesBeforeTheSky() {
        assertEquals(DayTendency.Symbol.RAIN, day(wet = 19, clouds = { 10.0 }).symbol)
        assertEquals(DayTendency.Symbol.SNOW, day(wet = 25, snowy = 22, clouds = { 100.0 }).symbol)
        assertEquals(DayTendency.Symbol.RAIN_OR_SNOW, day(wet = 25, snowy = 12, clouds = { 100.0 }).symbol)
        val possible = day(wet = 18, clouds = { 90.0 })
        assertEquals(DayTendency.Symbol.CLOUDY, possible.symbol, "58 % is not likely")
        assertEquals(58, possible.chance, "the chance of rain stays under the cloud")
    }

    @Test fun everySymbolHasItsWordOnTheScreenAndForTalkBack() {
        val clear = day(wet = 0, clouds = { 10.0 })
        assertEquals(
            "8 Aralık Salı, eğilim, en yüksek yaklaşık 12 derece, en düşük yaklaşık 4 derece, çoğunlukla güneşli, " +
                "senaryoların hiçbiri yağışlı değil, rüzgâr orta, saatte yaklaşık 29 kilometre",
            clear.accessibilityLabel("8 Aralık Salı"),
        )
        val words = mapOf(
            DayTendency.Symbol.RAIN to ("Yağmurlu" to "yağmur ihtimali yüksek"),
            DayTendency.Symbol.SNOW to ("Karlı" to "kar ihtimali yüksek"),
            DayTendency.Symbol.RAIN_OR_SNOW to ("Yağmur/kar" to "yağmur ya da kar ihtimali yüksek"),
            DayTendency.Symbol.CLEAR to ("Güneşli" to "çoğunlukla güneşli"),
            DayTendency.Symbol.PARTLY_CLOUDY to ("Parçalı" to ", parçalı bulutlu"),
            DayTendency.Symbol.CLOUDY to ("Bulutlu" to "çoğunlukla bulutlu"),
            DayTendency.Symbol.NEUTRAL to ("Sıcaklık" to null),
        )
        assertEquals(DayTendency.Symbol.entries.toSet(), words.keys)
        for ((symbol, said) in words) {
            val day = clear.copy(symbol = symbol)
            assertEquals(said.first, day.shortName)
            said.second?.let { assertTrue(it in day.accessibilityLabel(""), said.first) }
        }
    }

    // Together

    @Test fun oneScaleForAllColumns() {
        val series = row(snapshot(to = 15, low = 8.0, high = 15.0), report())!!
        assertEquals(3.0..15.0, series.scale, "from the tendencies' 3.5 to the regular 15")
        val tendency = series.bar(series.tendencies[0])
        val regular = series.bar(series.days[0])
        assertEquals(0.5 / 12, tendency.start, 1e-9)
        assertEquals(8.5 / 12, tendency.endInclusive, 1e-9)
        assertTrue(regular.endInclusive > tendency.endInclusive)
    }

    @Test fun theLineUnderTheRowNamesBothKinds() {
        val s = snapshot(to = 15)
        assertEquals("Günlük tahmin; ilerleyen günlerde değişebilir. Diğer günler için yana kaydır.", row(s, null)?.note)
        assertEquals("Günlük tahmin; ilerleyen günlerde değişebilir.", row(snapshot(to = 10), null)?.note)
        assertEquals(
            "İlk günler günlük tahmin; “eğilim” yazan günler kesin tahmin değil, senaryoların orta değeri. " +
                "Tarih uzaklaştıkça belirsizlik artar. Diğer günler için yana kaydır.",
            row(s, report())?.note,
        )
        assertEquals(
            "Bu günler kesin tahmin değil, eğilim: senaryoların orta değeri. " +
                "Tarih uzaklaştıkça belirsizlik artar. Diğer günler için yana kaydır.",
            row(null, report())?.note,
        )
    }

    @Test fun theSampleDataHasBothKinds() = runBlocking {
        val now = TestClock.date(hour = 15)
        val analysis = LongRangeForecastService.demo({ now }).analysis(MockWeatherData.istanbul)
        val s = MockWeatherData.snapshot(MockWeatherData.Scenario.RAINY_AFTERNOON, now)
        val series = assertNotNull(engine.daysAfterTomorrow(s, now, report = analysis.report))
        assertEquals(8, series.days.size)
        assertTrue(series.tendencies.size >= 5)
        assertTrue(series.days.size + series.tendencies.size <= 14)
        // The screenshots show every kind of sky, whatever the hour they are made at.
        for (hour in listOf(0, 5, 9, 15, 21)) {
            val at = TestClock.date(hour = hour)
            val report = LongRangeForecastService.demo({ at }).analysis(MockWeatherData.istanbul).report
            val row = assertNotNull(engine.daysAfterTomorrow(MockWeatherData.snapshot(MockWeatherData.Scenario.SUNNY, at), at, report = report))
            assertEquals(
                setOf(DayTendency.Symbol.CLEAR, DayTendency.Symbol.PARTLY_CLOUDY, DayTendency.Symbol.CLOUDY),
                row.tendencies.map { it.symbol }.toSet(), "$hour:00",
            )
        }
    }
}
