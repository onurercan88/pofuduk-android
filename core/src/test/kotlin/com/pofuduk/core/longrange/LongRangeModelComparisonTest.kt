package com.pofuduk.core.longrange

import com.pofuduk.core.longrange.LongRangeFixtures as F
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The comparison of two models' reports: which days, which differences, when they clash on rain (iOS `ModelComparisonEngineTests`). */
class ModelComparisonEngineTest {
    private val run = F.utc(2026, 12, 1, 6)
    private val now = F.utc(2026, 12, 1, 9)

    /**
     * A model's report: every window has `high` as its highest and `high - 2` as its lowest temperature, and
     * `rain(member)` mm of precipitation.
     */
    private fun report(
        model: ForecastModelID, members: Int, days: Int = 6, high: Double = 10.0, rain: (Int) -> Double = { 0.0 },
    ): EnsembleReport {
        val forecast = F.forecast(run = run, days = days, members = members) { variable, _, member ->
            when (variable) {
                ForecastVariable.TEMPERATURE_2M_MAX -> high
                ForecastVariable.TEMPERATURE_2M_MIN -> high - 2
                ForecastVariable.PRECIPITATION -> rain(member)
                else -> null
            }
        }
        return EnsembleAnalysisEngine().analyze(forecast.copy(model = model), timeZone = F.istanbulZone, now = now)
    }

    private val main: EnsembleReport get() = report(ForecastModelID.GFS_ENSEMBLE, members = 31, high = 10.0)

    @Test fun testWholeCommonDaysAreComparedWithBothModelsMedians() {
        val comparison = assertNotNull(ModelComparisonEngine().compare(main, report(ForecastModelID.ECMWF_ENSEMBLE, members = 51, high = 13.0)))

        assertEquals(ForecastModelID.GFS_ENSEMBLE, comparison.main)
        assertEquals(ForecastModelID.ECMWF_ENSEMBLE, comparison.second)
        assertTrue(comparison.days.size >= 3)
        assertEquals(comparison.days.map { it.dayNumber }, comparison.days.map { it.dayNumber }.sorted())
        for (day in comparison.days) {
            assertEquals(10.0, day.mainHigh)
            assertEquals(13.0, day.secondHigh)
            assertEquals(8.0, day.mainLow)
            assertEquals(11.0, day.secondLow)
            assertEquals(3.0, assertNotNull(day.highDifference), 1e-9, "second minus main")
            assertEquals(3.0, assertNotNull(day.lowDifference), 1e-9)
        }
        // Today is only partly ahead of the report, so it isn't compared.
        assertFalse(comparison.days.any { it.dayNumber == 1 })
    }

    @Test fun testAModelThatIsColderGivesANegativeDifference() {
        val comparison = assertNotNull(ModelComparisonEngine().compare(main, report(ForecastModelID.ECMWF_ENSEMBLE, members = 51, high = 7.0)))
        assertEquals(-3.0, assertNotNull(comparison.days.firstOrNull()?.highDifference), 1e-9)
    }

    @Test fun testOnlyDaysBothModelsHaveWholeAreCompared() {
        val long = report(ForecastModelID.GFS_ENSEMBLE, members = 31, days = 6)
        val short = report(ForecastModelID.ECMWF_ENSEMBLE, members = 51, days = 4)
        val comparison = assertNotNull(ModelComparisonEngine().compare(long, short))
        val longest = assertNotNull(comparison.days.maxOfOrNull { it.dayNumber })
        assertTrue(longest < assertNotNull(long.days.lastOrNull()?.dayNumber))
        // Every compared day has the same number of windows in both reports.
        for (day in comparison.days) {
            val a = assertNotNull(long.days.firstOrNull { it.dayNumber == day.dayNumber })
            val b = assertNotNull(short.days.firstOrNull { it.date == day.date })
            assertEquals(a.windowCount, b.windowCount)
            assertFalse(a.isPartial || b.isPartial)
        }
    }

    @Test fun testTooFewDaysOrTheSameModelAreNoComparison() {
        assertNull(ModelComparisonEngine().compare(main, report(ForecastModelID.ECMWF_ENSEMBLE, members = 51, days = 3)), "two whole days in common")
        assertNull(ModelComparisonEngine().compare(main, report(ForecastModelID.GFS_ENSEMBLE, members = 31)))
        val settings = ModelComparisonSettings(minimumDays = 1)
        assertNotNull(ModelComparisonEngine(settings).compare(main, report(ForecastModelID.ECMWF_ENSEMBLE, members = 51, days = 3)))
    }

    @Test fun testAgreementFollowsTheMeanDifferenceOfTheHighs() {
        val engine = ModelComparisonEngine()
        assertEquals(ModelAgreement.AGREE, engine.agreement(0.0))
        assertEquals(ModelAgreement.AGREE, engine.agreement(2.0), "up to two degrees")
        assertEquals(ModelAgreement.DIFFER, engine.agreement(2.1))
        assertEquals(ModelAgreement.DIFFER, engine.agreement(4.0), "up to four degrees")
        assertEquals(ModelAgreement.DISAGREE, engine.agreement(4.1))
    }

    // Rain

    private fun rainDay(main: Int?, second: Int?) = ModelComparisonDay(
        dayNumber = 3, date = F.utc(2026, 12, 3), mainHigh = null, secondHigh = null, mainLow = null, secondLow = null,
        mainRainChance = main, secondRainChance = second,
    )

    @Test fun testRainClashesWhenOneModelSeesItLikelyAndTheOtherUnlikely() {
        val engine = ModelComparisonEngine()
        assertTrue(engine.rainClash(rainDay(100, 0)))
        assertTrue(engine.rainClash(rainDay(0, 100)), "either way round")
        assertTrue(engine.rainClash(rainDay(60, 29)), "likely from 60 %, unlikely below 30 %")
        assertFalse(engine.rainClash(rainDay(60, 30)), "30 % is a possibility, not none")
        assertFalse(engine.rainClash(rainDay(59, 0)), "59 % is not likely yet")
        assertFalse(engine.rainClash(rainDay(100, 100)))
        assertFalse(engine.rainClash(rainDay(0, 0)))
        assertFalse(engine.rainClash(rainDay(null, 0)), "no chance from one model: no clash")
        assertFalse(engine.rainClash(rainDay(100, null)))
    }

    @Test fun testRainChancesComeFromTheMembersWithAtLeastOneMillimetre() {
        // 31 members, the first 10 with 5 mm in every window: 10 of 31 are 32 %. Ten of 51 are 20 %.
        val first = report(ForecastModelID.GFS_ENSEMBLE, members = 31, rain = { if (it < 10) 5.0 else 0.0 })
        val second = report(ForecastModelID.ECMWF_ENSEMBLE, members = 51, rain = { if (it < 10) 5.0 else 0.0 })
        val day = assertNotNull(ModelComparisonEngine().compare(first, second)?.days?.firstOrNull())
        assertEquals(32, day.mainRainChance)
        assertEquals(20, day.secondRainChance)
        assertFalse(ModelComparisonEngine().rainClash(day), "32 % against 20 %: neither is likely")
    }

    @Test fun testADayWithOnlyARainOpinionOfBothModelsStillCounts() {
        // No temperatures at all from the second model: the days stay for the rain.
        val forecast = F.forecast(run = run, days = 6, members = 51) { variable, _, _ ->
            if (variable == ForecastVariable.PRECIPITATION) 5.0 else null
        }
        val second = EnsembleAnalysisEngine().analyze(forecast.copy(model = ForecastModelID.ECMWF_ENSEMBLE), timeZone = F.istanbulZone, now = now)
        val comparison = assertNotNull(ModelComparisonEngine().compare(main, second))
        assertTrue(comparison.days.all { it.highDifference == null && it.secondRainChance == 100 })
    }
}
