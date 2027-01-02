package com.pofuduk.core

import com.pofuduk.core.engine.DayOutlook
import com.pofuduk.core.engine.DayOutlookEngine
import com.pofuduk.core.engine.RainExpectation
import com.pofuduk.core.engine.WindLevel
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.isDaylight
import com.pofuduk.core.util.localDate
import com.pofuduk.core.util.localInstant
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Port of the iOS `DayOutlookTests`. */
class DayOutlookTest {
    private val engine = DayOutlookEngine()
    private val zone = TestClock.istanbul

    private fun local(month: Int, day: Int, hour: Int = 0): Instant = localInstant(2026, month, day, hour, 0, zone)

    private fun daily(
        month: Int,
        day: Int,
        low: Double = 5.0,
        high: Double = 12.0,
        condition: WeatherCondition = WeatherCondition.CLOUDY,
        chance: Int? = null,
        mm: Double? = null,
        wind: Double? = null,
        sunrise: Instant? = null,
        sunset: Instant? = null,
    ) = DailyForecast(
        date = local(month, day), minTemperature = low, maxTemperature = high, condition = condition,
        precipitationProbability = chance, precipitationSumMm = mm, maxWindKmh = wind, sunrise = sunrise, sunset = sunset,
    )

    // Wind and rain

    @Test fun windLevelBands() {
        assertEquals(WindLevel.LIGHT, engine.windLevel(0.0))
        assertEquals(WindLevel.LIGHT, engine.windLevel(19.9))
        assertEquals(WindLevel.MODERATE, engine.windLevel(20.0))
        assertEquals(WindLevel.MODERATE, engine.windLevel(39.9))
        assertEquals(WindLevel.STRONG, engine.windLevel(40.0), "same boundary as the strong-wind warnings")
        assertEquals(WindLevel.VERY_STRONG, engine.windLevel(60.0))
        assertTrue(WindLevel.LIGHT < WindLevel.VERY_STRONG)
    }

    @Test fun outlookCarriesWindAndRain() {
        val day = engine.outlook(daily(12, 7, low = 4.4, high = 11.6, condition = WeatherCondition.RAIN, chance = 80, mm = 6.0, wind = 44.4), zone)
        assertEquals(WindLevel.STRONG, day.wind)
        assertEquals("44 km/sa", day.windValueText)
        assertEquals("kuvvetli", day.windLevelText)
        assertEquals(RainExpectation.LIKELY, day.rain)
        assertEquals(80, day.rainChance)
    }

    /** Phone screenshot: "Rüzgâr: hafif · 20 km/sa". */
    @Test fun windWordFollowsTheShownNumber() {
        val up = engine.outlook(daily(12, 7, wind = 19.6), zone)
        assertEquals(listOf("20 km/sa", "orta"), listOf(up.windValueText, up.windLevelText))
        val down = engine.outlook(daily(12, 7, wind = 19.4), zone)
        assertEquals(listOf("19 km/sa", "hafif"), listOf(down.windValueText, down.windLevelText))
    }

    @Test fun noWindDataMeansNoWindText() {
        val day = engine.outlook(daily(12, 7, wind = null), zone)
        assertNull(day.wind)
        assertNull(day.windValueText)
        assertFalse(day.accessibilityLabel("Yarın").contains("rüzgâr"), "never makes up wind")
    }

    @Test fun rainExpectationUsesTheSameRulesAsTheBriefing() {
        assertEquals(RainExpectation.POSSIBLE, engine.outlook(daily(12, 7, chance = 40, mm = 2.0), zone).rain)
        assertEquals(RainExpectation.NONE, engine.outlook(daily(12, 7, chance = 10), zone).rain)
        // A high chance with ~0 mm and no wet condition is not a wet day.
        assertEquals(RainExpectation.NONE, engine.outlook(daily(12, 7, chance = 70, mm = 0.0), zone).rain)
    }

    @Test fun accessibilityLabelIsOneCompleteSentence() {
        val day = engine.outlook(daily(12, 8, low = 5.0, high = 12.4, condition = WeatherCondition.PARTLY_CLOUDY, chance = 30, wind = 25.0), zone)
        assertEquals(
            "8 Aralık Salı, parçalı bulutlu, en yüksek 12 derece, en düşük 5 derece, yağış ihtimali yüzde 30, rüzgâr orta, saatte 25 kilometreye kadar",
            day.accessibilityLabel("8 Aralık Salı"),
        )
        val cold = engine.outlook(daily(12, 8, low = -4.0, high = 0.0, wind = 5.0), zone)
        assertTrue(cold.accessibilityLabel("Yarın").contains("en düşük eksi 4 derece"))
    }

    // Tomorrow's four parts

    /**
     * Today the 6th at 16:00. Tomorrow and the night after it are cloudy, except the hours given (counted from
     * tomorrow's midnight, so 24..29 are the night after). Each six hours are one degree warmer than the last.
     */
    private fun tomorrow(
        special: Map<Int, WeatherCondition>,
        day: WeatherCondition = WeatherCondition.SNOW,
        chance: Int = 70,
        sunrise: Instant? = null,
        sunset: Instant? = null,
        hours: IntRange = 0..29,
    ): DayOutlook {
        val now = local(12, 6, hour = 16)
        val hourly = hours.map { hour ->
            val condition = special[hour] ?: WeatherCondition.CLOUDY
            HourlyForecast(
                time = local(12, 7, hour = 0).plusSeconds(hour * 3600L), temperature = (hour / 6 + 1).toDouble(), condition = condition,
                precipitationProbability = if (condition.isPrecipitation) chance else 5,
            )
        }
        val forecast = daily(12, 7, low = 1.0, high = 5.0, condition = day, chance = 55, wind = 20.0, sunrise = sunrise, sunset = sunset)
        val s = TestClock.snapshot(hourly, now = now, daily = listOf(daily(12, 6), forecast))
        return engine.tomorrow(s, now)!!
    }

    /** Phone report: the card said "Karlı" for a day with snow only between 6 and 8. */
    @Test fun aShortMorningSnowIsSaidForTheMorningOnly() {
        val clear = WeatherCondition.CLEAR
        val snow = WeatherCondition.SNOW
        val day = tomorrow(mapOf(6 to snow, 7 to snow, 13 to clear, 14 to clear, 15 to clear, 16 to clear))
        assertEquals(listOf("Sabah", "Öğle", "Akşam", "Gece"), day.parts.map { it.slot.turkishName })
        assertEquals(listOf(snow, clear, WeatherCondition.CLOUDY, WeatherCondition.CLOUDY), day.parts.map { it.condition })
        assertEquals(listOf("Karlı", "Güneşli", "Bulutlu", "Bulutlu"), day.parts.map { it.shortName })
        assertEquals(listOf(2.0, 3.0, 4.0, 5.0), day.parts.map { it.temperature })
        assertEquals(listOf<Int?>(70, 5, 5, 5), day.parts.map { it.rainChance })
        assertEquals("Sabah kar", day.headline)
        assertEquals(
            "Yarın, Sabah kar, en yüksek 5 derece, en düşük 1 derece, " +
                "Sabah karlı, 2 derece, yağış ihtimali yüzde 70, Öğle güneşli, 3 derece, Akşam bulutlu, 4 derece, " +
                "Gece bulutlu, 5 derece, rüzgâr orta, saatte 20 kilometreye kadar",
            day.accessibilityLabel("Yarın"),
        )
    }

    @Test fun theNightIsTheOneAfterTheEvening() {
        val rain = WeatherCondition.RAIN
        val cloudy = WeatherCondition.CLOUDY
        // 02:00 tomorrow is tonight: not on the card, and not a reason to call tomorrow rainy.
        val tonight = tomorrow(mapOf(2 to rain), day = rain)
        assertEquals(listOf(cloudy, cloudy, cloudy, cloudy), tonight.parts.map { it.condition })
        assertEquals("Bulutlu", tonight.headline)
        // 02:00 the day after is tomorrow night.
        val after = tomorrow(mapOf(26 to rain), day = cloudy)
        assertEquals(listOf(cloudy, cloudy, cloudy, rain), after.parts.map { it.condition })
        assertEquals("Gece yağmur", after.headline)
    }

    @Test fun headlineSaysWhenEachThingFalls() {
        val snow = WeatherCondition.SNOW
        val rain = WeatherCondition.RAIN
        assertEquals("Sabah ve öğlen kar", tomorrow(mapOf(8 to snow, 13 to snow)).headline)
        assertEquals("Sabah kar, akşam ve gece yağmur", tomorrow(mapOf(8 to snow, 20 to rain, 26 to rain)).headline)
        assertEquals("Sabah, akşam ve gece yağmur", tomorrow(mapOf(8 to rain, 20 to rain, 26 to rain)).headline)
        assertEquals("Gün boyu kar", tomorrow(mapOf(8 to snow, 14 to snow, 20 to snow, 26 to snow)).headline)
        assertEquals("Bulutlu", tomorrow(emptyMap(), day = WeatherCondition.CLOUDY).headline)
        // The day is called wet but no hour is: a chance, without a time.
        assertEquals("Yağmur ihtimali var", tomorrow(emptyMap(), day = rain).headline)
    }

    /** Phone screenshot: "Sabah kar" with a 32 % chance. */
    @Test fun aPossibleSnowIsCalledAChance() {
        val snow = WeatherCondition.SNOW
        assertEquals("Sabah kar ihtimali", tomorrow(mapOf(6 to snow, 7 to snow), chance = 32).headline)
        assertEquals("Gün boyu kar ihtimali", tomorrow(mapOf(8 to snow, 14 to snow, 20 to snow, 26 to snow), chance = 59).headline)
        assertEquals("Sabah kar", tomorrow(mapOf(6 to snow), chance = 60).headline, "60 % is where the app says likely")
    }

    @Test fun sunIsUpBetweenSunriseAndSunset() {
        val day = daily(12, 7, sunrise = local(12, 7, hour = 8), sunset = local(12, 7, hour = 17).plusSeconds(40 * 60))
        fun isUp(days: List<DailyForecast>, hour: Int) = days.isDaylight(local(12, 7, hour = hour).plusSeconds(1800), zone)
        // Asked for the middle of each hour: 17.30 is still light, 18.30 is not.
        assertEquals(listOf(false, true, true, false, false), listOf(7, 8, 17, 18, 20).map { isUp(listOf(day), it) })
        assertEquals(listOf(false, true, true, false), listOf(5, 6, 17, 18).map { isUp(listOf(daily(12, 7)), it) }, "no sun times: 06–18")
    }

    @Test fun mostNotableFallingKindAndMostCommonSky() {
        val c = WeatherCondition.CLOUDY
        val clear = WeatherCondition.CLEAR
        val snow = WeatherCondition.SNOW
        assertEquals(snow, DayOutlookEngine.condition(listOf(WeatherCondition.RAIN, WeatherCondition.RAIN, snow, c)))
        assertEquals(WeatherCondition.THUNDERSTORM, DayOutlookEngine.condition(listOf(snow, WeatherCondition.THUNDERSTORM)))
        assertEquals(clear, DayOutlookEngine.condition(listOf(clear, clear, c)))
        assertEquals(c, DayOutlookEngine.condition(listOf(clear, c)), "a tie goes to the cloudier one")
    }

    @Test fun sunOrMoonFollowsTheSunTimesWhenKnown() {
        assertEquals(listOf(true, true, false, false), tomorrow(emptyMap()).parts.map { it.isDay })
        // A June evening: 21:00 is still light when the sun sets at 22:00.
        val late = tomorrow(emptyMap(), sunrise = local(12, 7, hour = 2), sunset = local(12, 7, hour = 22))
        assertEquals(listOf(true, true, true, false), late.parts.map { it.isDay })
    }

    @Test fun noPartsUnlessTheHoursCoverTheWholeDay() {
        val day = tomorrow(mapOf(8 to WeatherCondition.SNOW), hours = 0..17)
        assertTrue(day.parts.isEmpty(), "the evening is not guessed")
        assertEquals("Karlı", day.headline)
        assertTrue(day.accessibilityLabel("Yarın").contains("yağış ihtimali yüzde 55"))
        assertTrue(tomorrow(emptyMap(), hours = 0..23).parts.isEmpty(), "nor is the night after")
    }

    // Which day

    @Test fun tomorrowIsCountedInThePlacesTimeZone() {
        val s = TestClock.snapshot(emptyList(), now = local(12, 6, hour = 9), daily = (6..10).map { daily(12, it) })
        // 23:30 on the 6th in Istanbul is still the 6th.
        val late = local(12, 6, hour = 23).plusSeconds(1800)
        assertEquals(LocalDate.of(2026, 12, 7), engine.tomorrow(s, late)?.date?.localDate(zone))
        val short = TestClock.snapshot(emptyList(), now = local(12, 6, hour = 9), daily = listOf(daily(12, 6)))
        assertNull(engine.tomorrow(short, local(12, 6, hour = 9)))
    }

    // The days after tomorrow

    private fun snapshot(days: List<DailyForecast>, now: Instant) = TestClock.snapshot(emptyList(), now = now, daily = days)

    @Test fun daysAfterTomorrowAreThe8th9thAnd10thOnThe6th() {
        val now = local(12, 6, hour = 9)
        val s = snapshot((6..10).map { daily(12, it) }, now)
        val series = engine.daysAfterTomorrow(s, now)!!
        assertEquals(listOf("8 Aralık", "9 Aralık", "10 Aralık"), series.days.map { it.dayMonth })
        assertEquals(listOf("Salı", "Çarşamba", "Perşembe"), series.days.map { it.weekday })
        assertEquals("8 – 9 – 10 Aralık", series.title)
        assertEquals("8, 9 ve 10 Aralık", series.spokenTitle)
        assertEquals("7 Aralık", engine.tomorrow(s, now)?.dayMonth)
    }

    @Test fun allTheDaysTheForecastHasAreShownAndTheTitleNamesTheEnds() {
        // Apple Weather: today and nine more.
        val now = local(12, 6, hour = 9)
        val series = engine.daysAfterTomorrow(snapshot((6..15).map { daily(12, it) }, now), now)!!
        assertEquals(8, series.days.size)
        assertEquals("8 – 15 Aralık", series.title)
        assertEquals("8 ile 15 Aralık arası", series.spokenTitle)

        val turn = local(11, 28, hour = 9)
        val days = listOf(11 to 28, 11 to 29, 11 to 30, 12 to 1, 12 to 2, 12 to 3).map { daily(it.first, it.second) }
        val across = engine.daysAfterTomorrow(snapshot(days, turn), turn)!!
        assertEquals("30 Kasım – 3 Aralık", across.title)
        assertEquals("30 Kasım ile 3 Aralık arası", across.spokenTitle)
    }

    // Fog and words

    /** 8 December, called foggy by the source, with fog in the given hours and [sky] in the others. */
    private fun column(
        fog: Set<Int>, hours: IntRange = 0..23, day: WeatherCondition = WeatherCondition.FOG,
        sky: (Int) -> WeatherCondition = { WeatherCondition.CLEAR },
    ): DayOutlook {
        val now = local(12, 6, hour = 9)
        val hourly = hours.map { HourlyForecast(time = local(12, 8, hour = it), temperature = 8.0, condition = if (it in fog) WeatherCondition.FOG else sky(it)) }
        val s = TestClock.snapshot(hourly, now = now, daily = (6..9).map { daily(12, it, condition = if (it == 8) day else WeatherCondition.CLOUDY) })
        return engine.daysAfterTomorrow(s, now)!!.days.first()
    }

    /** The same day keeps its word when it moves from the columns to tomorrow's card. */
    @Test fun tomorrowIsNotFoggyForItsDawn() {
        val now = local(12, 7, hour = 9)
        fun tomorrow(fog: IntRange): DayOutlook {
            val hourly = (0..23).map { HourlyForecast(time = local(12, 8, hour = it), temperature = 8.0, condition = if (it in fog) WeatherCondition.FOG else WeatherCondition.CLEAR) }
            val s = TestClock.snapshot(hourly, now = now, daily = (7..9).map { daily(12, it, condition = if (it == 8) WeatherCondition.FOG else WeatherCondition.CLOUDY) })
            return engine.tomorrow(s, now)!!
        }
        val dawn = tomorrow(4..7)
        assertEquals("Güneşli", dawn.headline)
        assertTrue(dawn.parts.none { it.condition == WeatherCondition.FOG })
        assertEquals("Sisli", tomorrow(6..12).headline)
    }

    @Test fun aFoggyDawnDoesNotMakeAFoggyDay() {
        val dawn = column(fog = setOf(4, 5, 6, 7, 8))
        assertEquals(WeatherCondition.CLEAR, dawn.condition)
        assertEquals("Güneşli", dawn.shortName)
        assertTrue("güneşli" in dawn.accessibilityLabel(""), dawn.accessibilityLabel(""))
        val most = column(fog = setOf(6, 7)) { if (it < 12) WeatherCondition.PARTLY_CLOUDY else WeatherCondition.CLOUDY }
        assertEquals(WeatherCondition.CLOUDY, most.condition, "what most hours have")
        val mixed = column(fog = (6..10).toSet()) { if (it < 15) WeatherCondition.PARTLY_CLOUDY else WeatherCondition.CLEAR }
        assertEquals(WeatherCondition.PARTLY_CLOUDY, mixed.condition, "five hours of fog are the most of any sky, but not half of the daytime")
        val wet = column(fog = setOf(6, 7)) { if (it == 16) WeatherCondition.DRIZZLE else WeatherCondition.CLEAR }
        assertEquals(WeatherCondition.DRIZZLE, wet.condition, "what falls goes first")
        assertEquals(WeatherCondition.CLEAR, column(fog = ((0..5) + (18..23)).toSet()).condition, "the night has no part in it")
    }

    @Test fun aRealFogStays() {
        assertEquals(WeatherCondition.FOG, column(fog = (6..11).toSet()).condition, "half of the daytime")
        assertEquals(WeatherCondition.FOG, column(fog = (0..23).toSet()).condition)
        assertEquals("Sisli", column(fog = (6..11).toSet()).shortName)
        // No hours, or not all of them: the source's word.
        assertEquals(WeatherCondition.FOG, column(fog = emptySet(), hours = IntRange.EMPTY).condition)
        assertEquals(WeatherCondition.FOG, column(fog = setOf(6), hours = 0..9).condition)
    }

    @Test fun onlyAFoggyDayIsLookedAtByItsHours() {
        assertEquals(WeatherCondition.RAIN, column(fog = emptySet(), day = WeatherCondition.RAIN).condition)
        assertEquals(WeatherCondition.CLEAR, column(fog = (0..23).toSet(), day = WeatherCondition.CLEAR).condition)
    }

    @Test fun everyRegularDayHasItsWord() {
        val words = mapOf(
            WeatherCondition.CLEAR to "Güneşli", WeatherCondition.PARTLY_CLOUDY to "Parçalı", WeatherCondition.CLOUDY to "Bulutlu",
            WeatherCondition.FOG to "Sisli", WeatherCondition.RAIN to "Yağmurlu", WeatherCondition.SNOW to "Karlı",
            WeatherCondition.THUNDERSTORM to "Gök gürültülü",
        )
        for ((condition, word) in words) assertEquals(word, engine.outlook(daily(12, 8, condition = condition), zone).shortName)
    }

    @Test fun shortForecastGivesOnlyTheDaysItHas() {
        val now = local(12, 6, hour = 9)
        val series = engine.daysAfterTomorrow(snapshot((6..8).map { daily(12, it) }, now), now)!!
        assertEquals(listOf("8 Aralık"), series.days.map { it.dayMonth })
        assertEquals("8 Aralık", series.title)
        assertEquals("8 Aralık", series.spokenTitle)
        // Nothing beyond tomorrow: no card at all.
        assertNull(engine.daysAfterTomorrow(snapshot((6..7).map { daily(12, it) }, now), now))
    }

    @Test fun missingMiddleDayIsSkippedNotInvented() {
        val now = local(12, 6, hour = 9)
        val series = engine.daysAfterTomorrow(snapshot(listOf(6, 7, 8, 10).map { daily(12, it) }, now), now)!!
        assertEquals(listOf("8 Aralık", "10 Aralık"), series.days.map { it.dayMonth })
        assertEquals("8 – 10 Aralık", series.title)
    }

    @Test fun titleAcrossAMonthChange() {
        val now = local(11, 28, hour = 9)
        val days = listOf(11 to 28, 11 to 29, 11 to 30, 12 to 1, 12 to 2).map { daily(it.first, it.second) }
        val series = engine.daysAfterTomorrow(snapshot(days, now), now)!!
        assertEquals("30 Kasım – 1 – 2 Aralık", series.title)
        assertEquals("30 Kasım, 1 ve 2 Aralık", series.spokenTitle)
    }

    @Test fun countParameterAndThePlacesDay() {
        val now = local(12, 6, hour = 9)
        val s = snapshot((6..10).map { daily(12, it) }, now)
        assertEquals(2, engine.daysAfterTomorrow(s, now, count = 2)?.days?.size)
        assertNull(engine.daysAfterTomorrow(s, now, count = 0))
        // 23:30 on the 6th in Istanbul is still the 6th.
        val late = local(12, 6, hour = 23).plusSeconds(1800)
        assertEquals("8 Aralık", engine.daysAfterTomorrow(s, late)?.days?.first()?.dayMonth)
    }

    @Test fun scaleIsSharedAndNeverTooTight() {
        val now = local(12, 6, hour = 9)
        val days = listOf(
            daily(12, 6), daily(12, 7),
            daily(12, 8, low = 4.2, high = 9.7), daily(12, 9, low = 6.0, high = 14.1), daily(12, 10, low = 2.0, high = 8.0),
        )
        val series = engine.daysAfterTomorrow(snapshot(days, now), now)!!
        assertEquals(2.0..15.0, series.scale)
        val coldest = series.bar(series.days[2])
        assertEquals(0.0, coldest.start, 1e-9)
        val warmest = series.bar(series.days[1])
        assertEquals((14.1 - 2) / 13, warmest.endInclusive, 1e-9)
        assertTrue(warmest.endInclusive > coldest.endInclusive, "a warmer day is drawn higher")

        // A mild stretch: the scale widens to at least 6 degrees instead of stretching 1 degree over the whole bar.
        val mild = snapshot(listOf(daily(12, 6), daily(12, 7), daily(12, 8, low = 9.0, high = 11.0)), now)
        val narrow = engine.daysAfterTomorrow(mild, now)!!
        assertTrue(narrow.scale.endInclusive - narrow.scale.start >= DayOutlookEngine.MINIMUM_SCALE_SPAN)
    }

    @Test fun barIsNeverThinnerThanASliverAndStaysInsideTheScale() {
        val now = local(12, 6, hour = 9)
        val days = listOf(daily(12, 6), daily(12, 7), daily(12, 8, low = 10.0, high = 10.0), daily(12, 9, low = 0.0, high = 20.0))
        val series = engine.daysAfterTomorrow(snapshot(days, now), now)!!
        for (day in series.days) {
            val bar = series.bar(day)
            assertTrue(bar.endInclusive - bar.start >= DayOutlookEngine.MINIMUM_BAR_FRACTION - 1e-9)
            assertTrue(bar.start >= 0 && bar.endInclusive <= 1 + 1e-9)
        }
    }

    @Test fun belowZeroScale() {
        val now = local(12, 6, hour = 9)
        val days = listOf(daily(12, 6), daily(12, 7), daily(12, 8, low = -7.5, high = -1.2))
        val series = engine.daysAfterTomorrow(snapshot(days, now), now)!!
        assertEquals(-8.0, series.scale.start)
        assertTrue(series.scale.endInclusive - series.scale.start >= DayOutlookEngine.MINIMUM_SCALE_SPAN)
    }
}
