package com.pofuduk.core.longrange

import com.pofuduk.core.longrange.LongRangeFixtures as F
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue


/** Daily snow, wind, humidity and pressure of the ensemble (iOS `ExtraVariableAnalysisTests`). */
class ExtraVariableAnalysisTest {
    /** Before the first window ends, so today is a whole day. Instants fall at 09, 15, 21 and 03 local time. */
    private val now = F.utc(2026, 11, 30, 2)

    private fun report(days: Int = 4, value: Values): EnsembleReport =
        EnsembleAnalysisEngine().analyze(F.forecast(days = days, members = 31, value = value), timeZone = F.istanbulZone, now = now)

    /** Cold, with `rain` mm per window and the extras given by `extra`. */
    private fun extras(rain: Double = 0.0, extra: Values): Values = { variable, index, member ->
        when (variable) {
            ForecastVariable.PRECIPITATION -> rain
            ForecastVariable.TEMPERATURE_2M_MAX, ForecastVariable.TEMPERATURE_2M -> 1.0
            ForecastVariable.TEMPERATURE_2M_MIN -> -3.0
            ForecastVariable.TEMPERATURE_850HPA -> -8.0
            else -> extra(variable, index, member)
        }
    }

    @Test fun testSnowIsCountedPerMemberFromRainTimesTheSnowShare() {
        // 2 mm per window; ten members have snow in every window, the others none.
        val day = assertNotNull(report(value = extras(rain = 2.0) { variable, _, member ->
            when (variable) {
                ForecastVariable.SNOW_FRACTION -> if (member < 10) 1.0 else 0.0
                ForecastVariable.SNOW_DEPTH -> 0.05
                else -> null
            }
        }).days.firstOrNull())
        val snow = assertNotNull(day.snow)

        assertEquals(10, snow.snowyMembers)
        assertEquals(31, snow.validMembers)
        assertEquals(32, snow.probability)
        assertEquals(8.0, snow.fall.maximum, 1e-9)
        assertEquals(0.0, snow.fall.minimum, 1e-9)
        assertEquals(0.05, assertNotNull(snow.depth).median, 1e-9)
    }

    @Test fun testTheThresholdIsWaterNotJustTheSnowShare() {
        fun probability(share: Double): Int {
            val day = assertNotNull(report(value = extras(rain = 0.3) { variable, _, _ ->
                if (variable == ForecastVariable.SNOW_FRACTION) share else null
            }).days.firstOrNull())
            return assertNotNull(day.snow).probability
        }
        assertEquals(0, probability(0.1), "1.2 mm of rain, a tenth of it snow: 0.12 mm of water")
        assertEquals(100, probability(0.2), "0.24 mm of water")
    }

    @Test fun testAMemberWithAGapIsNotCounted() {
        val day = assertNotNull(report(value = extras(rain = 2.0) { variable, index, member ->
            if (variable == ForecastVariable.SNOW_FRACTION) (if (member == 4 && index == 1) null else 1.0) else null
        }).days.firstOrNull())
        assertEquals(30, assertNotNull(day.snow).validMembers)
        assertNull(day.snow?.depth, "no depth given, none made up")
    }

    /** Files from before the new variables, or snow depth over the sea: nobody's data is "incomplete". */
    @Test fun testMissingExtrasAreNoMembersGap() {
        val result = report(value = { variable, _, _ ->
            if (variable.isOptional) null else (if (variable == ForecastVariable.PRECIPITATION) 0.0 else 10.0)
        })
        assertTrue(result.incompleteMembers.isEmpty())
        assertTrue(result.missingMembers.isEmpty())
        assertEquals(31, result.availableMembers)
        assertTrue(result.days.all { it.missingMembers.isEmpty() })
        assertTrue(result.days.all { it.snow == null && it.windSpeed == null && it.humidity == null && it.pressure == null })
        val caveats = ForecastConfidenceEngine().assess(result).caveats
        assertFalse(caveats.any { it is ConfidenceCaveat.IncompleteMembers })
    }

    @Test fun testWindSpeedIsTheHighestOfTheDayAndComesFromTheMeanDirection() {
        // Eastward 3, 6, 3, 3 m/s in turn, northward -4: towards the south-east, so it comes from the north-west.
        val day = report(value = extras { variable, index, _ ->
            when (variable) {
                ForecastVariable.WIND_U_10M -> listOf(3.0, 6.0, 3.0, 3.0)[index % 4]
                ForecastVariable.WIND_V_10M -> -4.0
                else -> null
            }
        }).days[1]
        val speed = assertNotNull(day.windSpeed)
        assertEquals(sqrt(36.0 + 16), speed.median, 1e-9, "the highest of the four: 6 east, 4 south")
        val from = assertNotNull(day.windFromDegrees)
        assertEquals(CompassPoint.NORTH_WEST, CompassPoint.of(from))
        // Day 2 has the steps 3...6 (u = 3, 3, 6, 3 (indices 3 4 5 6 mod 4 = 3 0 1 2)): mean u = 3.75, v = -4.
        assertEquals(Math.atan2(-3.75, 4.0) * 180 / Math.PI + 360, from, 0.01)
    }

    @Test fun testAnAlmostCalmDayHasNoDirection() {
        val day = assertNotNull(report(value = extras { variable, _, _ ->
            if (variable == ForecastVariable.WIND_U_10M || variable == ForecastVariable.WIND_V_10M) 0.2 else null
        }).days.firstOrNull())
        assertNotNull(day.windSpeed)
        assertNull(day.windFromDegrees)
    }

    @Test fun testHumidityAndPressureAreDailyMeans() {
        val days = report(value = extras { variable, index, _ ->
            when (variable) {
                ForecastVariable.RELATIVE_HUMIDITY_2M -> 50.0
                ForecastVariable.SEA_LEVEL_PRESSURE -> 1000 + index.toDouble()
                else -> null
            }
        }).days
        assertEquals(50.0, days[0].humidity?.median)
        assertEquals(1001.0, assertNotNull(days[0].pressure).median, 1e-9, "steps 0, 1, 2")
        assertEquals(1004.5, assertNotNull(days[1].pressure).median, 1e-9, "steps 3 to 6")
    }

    @Test fun testCompassPoints() {
        val expected = listOf(
            0.0 to CompassPoint.NORTH, 22.4 to CompassPoint.NORTH, 22.5 to CompassPoint.NORTH_EAST, 90.0 to CompassPoint.EAST,
            135.0 to CompassPoint.SOUTH_EAST, 180.0 to CompassPoint.SOUTH, 225.0 to CompassPoint.SOUTH_WEST,
            270.0 to CompassPoint.WEST, 315.0 to CompassPoint.NORTH_WEST, 359.0 to CompassPoint.NORTH,
            -90.0 to CompassPoint.WEST, 720.0 to CompassPoint.NORTH,
        )
        for ((degrees, point) in expected) assertEquals(point, CompassPoint.of(degrees), "$degrees")
    }
}

/** The Turkish text, section by section (iOS `ExtraVariableSummaryTests`). */
class ExtraVariableSummaryTest {
    private val now = F.utc(2026, 11, 30, 2)   // Monday 30 November 2026, 05.00 in Istanbul

    private fun report(days: Int = 4, value: Values): EnsembleReport =
        EnsembleAnalysisEngine().analyze(F.forecast(days = days, members = 31, value = value), timeZone = F.istanbulZone, now = now)

    private fun summary(report: EnsembleReport): LongRangeSummary =
        LongRangeWeatherSummaryEngine().summarize(report, placeName = "Erzurum")

    private fun text(summary: LongRangeSummary, kind: LongRangeSummary.Section.Kind? = null): String {
        if (kind == null) return summary.sections.flatMap { it.sentences }.joinToString(" ")
        return summary.section(kind)?.text ?: ""
    }

    /** 1 degree by day, -3 by night, `rain` mm per window; extras from `extra`. */
    private fun weather(
        rain: Double = 0.0, high: Double = 1.0, low: Double = -3.0, extra: Values = { _, _, _ -> null },
    ): Values = { variable, index, member ->
        when (variable) {
            ForecastVariable.PRECIPITATION -> rain
            ForecastVariable.TEMPERATURE_2M_MAX, ForecastVariable.TEMPERATURE_2M -> high
            ForecastVariable.TEMPERATURE_2M_MIN -> low
            ForecastVariable.TEMPERATURE_850HPA -> -8.0
            else -> extra(variable, index, member)
        }
    }

    private val overview = LongRangeSummary.Section.Kind.OVERVIEW
    private val firstDays = LongRangeSummary.Section.Kind.FIRST_DAYS
    private val advice = LongRangeSummary.Section.Kind.ADVICE
    private val reliability = LongRangeSummary.Section.Kind.RELIABILITY
    private val wind = LongRangeSummary.Section.Kind.WIND
    private val atmosphere = LongRangeSummary.Section.Kind.ATMOSPHERE

    @Test fun testSnowDaysAreNamedAndTheColdRainGuessIsGone() {
        val result = summary(report(value = weather(rain = 3.0) { variable, _, _ ->
            when (variable) {
                ForecastVariable.SNOW_FRACTION -> 1.0
                ForecastVariable.SNOW_DEPTH -> 0.08
                else -> null
            }
        }))
        val all = text(result)
        assertTrue(text(result, overview).contains("Kar yağışı beklenen günler: bugün, yarın, 2 Aralık Çarşamba ve 3 Aralık Perşembe."), text(result, overview))
        assertTrue(text(result, firstDays).contains("kar yağışı bekleniyor, gün boyunca sürebilir."), text(result, firstDays))
        assertFalse(text(result, firstDays).contains("milimetre"), "water would read as an amount of snow")
        assertTrue(text(result, firstDays).contains("O günün sonunda model yerde yaklaşık 8 santimetre kar gösteriyor."))
        assertFalse(all.contains("yağmur mu kar mı"), "the model told, so nothing is left to guess")
        assertTrue(text(result, advice).contains("Kar beklenen günlerde su geçirmeyen bot, eldiven ve bere iyi olur; yollar kayganlaşabilir."))
        assertFalse(text(result, advice).contains("şemsiye"))
        assertTrue(text(result, reliability).contains("Kar ve rüzgâr değerleri yaklaşık 56 kilometrelik bir ızgaraya dayanıyor"))
        assertFalse(all.contains("%") || all.contains("°"))
    }

    /** Half of the water falls as snow: rain with snow in it, not a snowfall. */
    @Test fun testMixedPrecipitationKeepsItsAmountAndSaysPartIsSnow() {
        val result = summary(report(value = weather(rain = 3.0, high = 3.0, low = 0.0) { variable, _, _ ->
            if (variable == ForecastVariable.SNOW_FRACTION) 0.5 else null
        }))
        val days = text(result, firstDays)
        assertTrue(days.contains("yağış bekleniyor (yaklaşık 12 milimetre)"), days)
        assertTrue(days.contains("Yağışın bir kısmı kar olarak görünüyor."), days)
        assertFalse(days.contains("kar yağışı bekleniyor"), days)
    }

    @Test fun testLightSnowOnADayThatIsDryByTheRainRule() {
        // 0.15 mm per window: 0.6 mm in a day, below the 1 mm of "rain", but all of it snow.
        val result = summary(report(value = weather(rain = 0.15) { variable, _, _ ->
            if (variable == ForecastVariable.SNOW_FRACTION) 1.0 else null
        }))
        assertTrue(text(result, firstDays).contains("hafif kar yağışı bekleniyor"), text(result, firstDays))
        assertFalse(text(result, firstDays).contains("yağış beklenmiyor"))
    }

    @Test fun testRainThatIsNotSnowIsStillRain() {
        val result = summary(report(value = weather(rain = 3.0, high = 12.0, low = 8.0) { variable, _, _ ->
            if (variable == ForecastVariable.SNOW_FRACTION) 0.0 else null
        }))
        val all = text(result)
        assertFalse(all.contains("kar yağışı"), all)
        assertFalse(all.contains("kar olarak"), all)
        assertTrue(text(result, advice).contains("Yağış beklenen günlerde şemsiyen yanında olsun."))
        assertFalse(text(result, reliability).contains("Bu raporda henüz kar"))
    }

    @Test fun testWithoutSnowDataNothingIsClaimedAboutSnow() {
        val result = summary(report(value = weather(rain = 3.0)))
        assertTrue(text(result, overview).contains("yağmur mu kar mı olacağını bu veriyle söyleyemiyorum"))
        assertTrue(text(result, reliability).contains("Bu raporda henüz rüzgâr, nem, basınç ve kar bilgisi yok."))
        assertFalse(text(result, reliability).contains("ızgaraya dayanıyor; dağlık"), "no snow or wind values to caveat")
        assertNull(result.section(wind))
        assertNull(result.section(atmosphere))
    }

    @Test fun testStrongWindIsToldWithItsDirectionAndTheMissingGusts() {
        // 14 m/s from the west is about 50 km/h.
        val result = summary(report(value = weather(low = 4.0) { variable, _, _ ->
            when (variable) {
                ForecastVariable.WIND_U_10M -> 14.0
                ForecastVariable.WIND_V_10M -> 0.0
                else -> null
            }
        }))
        val windText = text(result, wind)
        assertTrue(windText.contains("Rüzgâr bugün kuvvetli: saatte yaklaşık 50 kilometre hıza çıkabilir."), windText)
        assertTrue(windText.contains("Rüzgârın kuvvetli olduğu günler: bugün, yarın, 2 Aralık Çarşamba ve 3 Aralık Perşembe."), windText)
        assertTrue(windText.contains("Rüzgâr ağırlıklı olarak batıdan esiyor."), windText)
        assertTrue(windText.contains("Rüzgâr hamlesi bilgisi yok"), windText)
        assertTrue(text(result, advice).contains("Rüzgârlı günlerde hissedilen sıcaklık daha düşük olabilir."), text(result, advice))
        assertFalse(text(result, advice).contains("Rüzgâr verisi olmadığı için"))
        assertTrue(text(result, reliability).contains("Bu raporda henüz nem, basınç ve kar bilgisi yok."), text(result, reliability))
    }

    @Test fun testVeryStrongWindIsCalledVeryStrong() {
        // 20 m/s is 72 km/h.
        val result = summary(report(value = weather(extra = { variable, _, _ ->
            if (variable == ForecastVariable.WIND_U_10M) 20.0 else if (variable == ForecastVariable.WIND_V_10M) 0.0 else null
        })))
        assertTrue(text(result, wind).contains("Rüzgâr bugün çok kuvvetli: saatte yaklaşık 70 kilometre hıza çıkabilir."), text(result, wind))
    }

    @Test fun testLightWindIsCalledLight() {
        val result = summary(report(value = weather(extra = { variable, _, _ ->
            when (variable) {
                ForecastVariable.WIND_U_10M -> 2.0
                ForecastVariable.WIND_V_10M -> 1.0
                else -> null
            }
        })))
        val windText = text(result, wind)
        assertTrue(windText.startsWith("Rüzgâr hafif görünüyor; en kuvvetli "), windText)
        assertFalse(windText.contains("Rüzgârın kuvvetli olduğu günler"))
    }

    @Test fun testAFallingPressureIsToldWithoutPredictingRain() {
        val result = summary(report(value = weather(extra = { variable, index, _ ->
            if (variable == ForecastVariable.SEA_LEVEL_PRESSURE) 1020 - 3 * index.toDouble() / 4 else null
        })))
        val atmosphereText = text(result, atmosphere)
        assertTrue(atmosphereText.contains("hektopaskal düşüyor."), atmosphereText)
        assertTrue(atmosphereText.contains("Bu değişim tek başına yağış ya da rüzgâr anlamına gelmez."), atmosphereText)
        assertFalse(atmosphereText.contains("yağmur gelecek"))
    }

    @Test fun testASteadyPressureSaysNothing() {
        val result = summary(report(value = weather(extra = { variable, _, _ ->
            if (variable == ForecastVariable.SEA_LEVEL_PRESSURE) 1015.0 else null
        })))
        assertNull(result.section(atmosphere))
        assertFalse(text(result, reliability).contains("Bu raporda henüz basınç"))
    }

    @Test fun testHumidAndDryAir() {
        val humid = summary(report(value = weather(extra = { variable, _, _ -> if (variable == ForecastVariable.RELATIVE_HUMIDITY_2M) 90.0 else null })))
        assertTrue(text(humid, atmosphere).contains("İlk günlerde hava nemli, bağıl nem yüzde 90 civarında."), text(humid, atmosphere))
        val dry = summary(report(value = weather(extra = { variable, _, _ -> if (variable == ForecastVariable.RELATIVE_HUMIDITY_2M) 30.0 else null })))
        assertTrue(text(dry, atmosphere).contains("İlk günlerde hava kuru, bağıl nem yüzde 30 civarında."), text(dry, atmosphere))
        val ordinary = summary(report(value = weather(extra = { variable, _, _ -> if (variable == ForecastVariable.RELATIVE_HUMIDITY_2M) 60.0 else null })))
        assertNull(ordinary.section(atmosphere))
    }

    @Test fun testEverythingPresentLeavesNothingToAdmit() {
        val result = summary(report(value = weather(extra = { variable, _, _ ->
            when (variable) {
                ForecastVariable.WIND_U_10M, ForecastVariable.WIND_V_10M -> 3.0
                ForecastVariable.RELATIVE_HUMIDITY_2M -> 60.0
                ForecastVariable.SEA_LEVEL_PRESSURE -> 1015.0
                ForecastVariable.SNOW_FRACTION, ForecastVariable.SNOW_DEPTH -> 0.0
                else -> null
            }
        })))
        assertFalse(text(result, reliability).contains("Bu raporda henüz"), text(result, reliability))
        assertTrue(text(result, reliability).contains("mevsim normalleriyle de karşılaştıramıyorum"))
    }
}
