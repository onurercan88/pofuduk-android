package com.pofuduk.core.longrange

import com.pofuduk.core.longrange.LongRangeFixtures as F
import java.time.Instant
import java.time.ZoneId
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue


/**
 * Port of the iOS `LongRangeAnalysisTests`. Not ported: the assertions through `EnsembleReportFormatter` (console
 * only), testMissingLongRangeRainIsNotCalledDry, testReportTextIsHonest and testReportRoundTripsAsJSON (the report is
 * not serialised on Android).
 */
class EnsembleAnalysisTest {
    /** Before the first window ends, so today is a whole day. */
    private val now = F.utc(2026, 11, 30, 2)

    private fun report(
        days: Int = 4, members: Int = 31, now: Instant? = null, zone: ZoneId = F.istanbulZone,
        settings: EnsembleAnalysisSettings = EnsembleAnalysisSettings(), value: Values,
    ): EnsembleReport = EnsembleAnalysisEngine(settings).analyze(
        F.forecast(days = days, members = members, value = value), timeZone = zone, now = now ?: this.now,
    )

    /** 10 °C everywhere, `rain` mm per 6-hour window. */
    private fun mild(rain: (Int) -> Double = { 0.0 }): Values = { variable, _, member ->
        if (variable == ForecastVariable.PRECIPITATION) rain(member) else 10.0
    }

    @Test fun testStatisticsAndPercentiles() {
        val statistics = assertNotNull(EnsembleStatistics.of((0..30).map { it.toDouble() }))
        assertEquals(31, statistics.count)
        assertEquals(15.0, statistics.mean)
        assertEquals(15.0, statistics.median)
        assertEquals(sqrt(80.0), statistics.standardDeviation, 1e-9)
        assertEquals(3.0, statistics.p10!!, 1e-9)
        assertEquals(7.5, statistics.p25!!, 1e-9)
        assertEquals(22.5, statistics.p75!!, 1e-9)
        assertEquals(27.0, statistics.p90!!, 1e-9)
        assertNull(EnsembleStatistics.of((1..15).map { it.toDouble() })?.p90, "too few members for percentiles")
        assertNull(EnsembleStatistics.of((1..9).map { it.toDouble() }), "too few members at all")
        assertNull(EnsembleStatistics.of(emptyList()))
    }

    @Test fun testAllMembersWet() {
        val rain = report(value = mild(rain = { 2.0 })).days[0].precipitation
        assertEquals(100, rain?.wetProbability)
        assertEquals(8.0, rain?.amount?.median)
    }

    @Test fun testNoMemberWet() {
        val day = report(value = mild()).days[0]
        assertEquals(0, day.precipitation?.wetProbability)
        assertFalse(day.scenariosDiverge)
    }

    /** 3 of 31 members with heavy rain: the mean is high, the chance is not. */
    @Test fun testProbabilityIsCountedPerMemberNotFromTheMean() {
        val rain = report(value = mild(rain = { if (it < 3) 10.0 else 0.0 })).days[0].precipitation
        assertEquals(10, rain?.wetProbability)
        assertTrue((rain?.amount?.mean ?: 0.0) > 3)
        assertEquals(0.0, rain?.amount?.median)
    }

    /** The day's total counts, and the threshold is configurable. */
    @Test fun testThresholdAppliesToTheDailyTotal() {
        assertEquals(100, report(value = mild(rain = { 0.04 })).days[0].precipitation?.wetProbability)
        assertEquals(100, report(value = mild(rain = { 0.025 })).days[0].precipitation?.wetProbability)
        assertEquals(0, report(value = mild(rain = { 0.02 })).days[0].precipitation?.wetProbability)
        assertEquals(0, report(value = mild(rain = { 0.04 })).days[0].windows[0].precipitation?.wetProbability)
        val strict = EnsembleAnalysisSettings(wetThresholdMm = 1.0)
        assertEquals(0, report(settings = strict, value = mild(rain = { 0.2 })).days[0].precipitation?.wetProbability)
    }

    @Test fun testDivergentScenariosAreFlagged() {
        val day = report(value = { variable, _, member ->
            if (variable == ForecastVariable.PRECIPITATION) 0.0 else (if (member % 2 == 0) 4 else 14).toDouble()
        }).days[0]
        assertTrue(day.maximumTemperature!!.standardDeviation > 4)
        assertTrue(day.scenariosDiverge)
        assertTrue(report(value = mild(rain = { if (it < 15) 1.0 else 0.0 })).days[0].scenariosDiverge)
    }

    @Test fun testSteadyCooling() {
        val days = report(value = { variable, index, _ ->
            if (variable == ForecastVariable.PRECIPITATION) 0.0 else 20 - (index / 4) * 3.0
        }).days
        assertEquals(listOf(20.0, 17.0, 14.0, 11.0), days.mapNotNull { it.maximumTemperature?.median })
    }

    @Test fun testDailyExtremesUseTheWindowExtremes() {
        val day = report(value = { variable, index, _ ->
            when (variable) {
                ForecastVariable.TEMPERATURE_2M_MAX -> listOf(5.0, 12.0, 9.0, 7.0)[index % 4]
                ForecastVariable.TEMPERATURE_2M_MIN -> listOf(1.0, 6.0, 4.0, 3.0)[index % 4]
                ForecastVariable.TEMPERATURE_850HPA -> -5.0
                ForecastVariable.PRECIPITATION -> 0.0
                ForecastVariable.TEMPERATURE_2M -> 8.0
                else -> null
            }
        }).days[0]
        assertEquals(12.0, day.maximumTemperature?.median)
        assertEquals(1.0, day.minimumTemperature?.median)
        // 850 hPa stays its own figure.
        assertEquals(-5.0, day.temperature850?.median)
    }

    /** In Istanbul the windows of a day are 03–09, 09–15, 15–21 and 21–03: half, all, half and nothing of 06 to 18. */
    @Test fun testCloudCoverIsTheMeanOfTheDaytime() {
        fun clouds(zone: ZoneId = F.istanbulZone, now: Instant? = null, value: (Int, Int) -> Double?): List<EnsembleDay> =
            report(now = now, zone = zone, value = { variable, index, member ->
                when (variable) {
                    ForecastVariable.CLOUD_COVER -> value(index, member)
                    ForecastVariable.PRECIPITATION -> 0.0
                    else -> 10.0
                }
            }).days
        fun windows(index: Int, member: Int): Double? = listOf(100.0, 40.0, 0.0, 90.0)[index % 4]
        assertEquals(45.0, assertNotNull(clouds(value = ::windows)[1].cloudCover).median, 1e-9, "(3 x 100 + 6 x 40 + 3 x 0) / 12")
        // In New York they are 01–07, 07–13, 13–19 and 19–01: one hour, six and five.
        val newYork = clouds(zone = ZoneId.of("America/New_York"), value = ::windows)
        assertEquals((40 * 1 + 0 * 6 + 90 * 5) / 12.0, assertNotNull(newYork[2].cloudCover).median, 1e-9)

        // A member without one of these windows is left out; without the night it stays.
        val gaps = clouds { index, member -> if ((member == 3 && index == 5) || (member == 4 && index == 7)) null else member.toDouble() }
        assertEquals(30, gaps[1].cloudCover?.count)
        assertEquals(30.0, gaps[1].cloudCover?.maximum)
        assertEquals(31, gaps[0].cloudCover?.count)
        assertEquals(emptyList(), gaps[1].missingMembers, "clouds are no member's gap")

        // The morning is over: what is left is not the sky of the day. The last day ends with the run.
        val late = clouds(now = F.utc(2026, 11, 30, 7), value = ::windows)
        assertNull(late[0].cloudCover)
        assertNotNull(late[1].cloudCover)
        assertTrue(clouds { _, _ -> null }.all { it.cloudCover == null })
    }

    @Test fun testMissingPrecipitationAndMembersAreStated() {
        val result = report(value = { variable, index, member ->
            if (variable == ForecastVariable.PRECIPITATION && index / 4 == 1) null
            else if (member == 4 && index == 0) null
            else if (variable == ForecastVariable.PRECIPITATION) 0.0 else 10.0
        })
        assertNull(result.days[1].precipitation)
        assertNotNull(result.days[1].maximumTemperature)
        assertEquals(30, result.days[0].precipitation?.validMembers)
        assertEquals(listOf(4), result.days[0].missingMembers)
        assertEquals(emptyList(), result.missingMembers)
        assertEquals(31, result.incompleteMembers.size)
    }

    @Test fun testOnlyWhatIsStillToComeCountsAsAGap() {
        // At 14:00 UTC the windows that ended at 06:00 and 12:00 are over, the one until 18:00 is running.
        fun result(gap: (Int, Int) -> Boolean): EnsembleReport = report(now = F.utc(2026, 11, 30, 14), value = { variable, index, member ->
            if (gap(index, member)) null else if (variable == ForecastVariable.PRECIPITATION) 0.0 else 10.0
        })
        val over = result { index, _ -> index < 2 }
        assertEquals(emptyList(), over.incompleteMembers)
        assertEquals(emptyList(), over.missingMembers)
        assertEquals(emptyList(), ForecastConfidenceEngine().assess(over).caveats)
        // A real gap is told next to them: in the running window, at the very end, or in everything still to come.
        assertEquals(listOf(4), result { index, member -> index < 2 || (index == 2 && member == 4) }.incompleteMembers)
        assertEquals(listOf(7), result { index, member -> index < 2 || (index == 15 && member == 7) }.incompleteMembers)
        assertEquals(listOf(9), result { index, member -> index >= 2 && member == 9 }.incompleteMembers)
        assertEquals(listOf(3), result { index, member -> index < 2 || member == 3 }.missingMembers)
        assertEquals(
            listOf<ConfidenceCaveat>(ConfidenceCaveat.IncompleteMembers(2)),
            ForecastConfidenceEngine().assess(result { index, member -> index < 2 || (index == 5 && member < 2) }).caveats,
        )
    }

    @Test fun testTooFewMembersGivesNoFigures() {
        val result = report(members = 6, value = mild(rain = { 3.0 }))
        assertNull(result.days[0].precipitation)
        assertNull(result.days[0].maximumTemperature)
    }

    @Test fun testPeriodsAndForecastRange() {
        val result = report(days = 16, value = mild())
        assertEquals(listOf(1, 2, 3), result.days(ForecastPeriod.DETAILED).map { it.dayNumber })
        assertEquals(listOf(4, 5, 6, 7), result.days(ForecastPeriod.MID_RANGE).map { it.dayNumber })
        assertEquals(9, result.days(ForecastPeriod.LONG_RANGE).size)
        assertEquals(3, result.day(F.utc(2026, 12, 2, 12)).dayNumber)
        val error = assertFailsWith<LongRangeError> { result.day(F.utc(2026, 12, 20)) }
        assertEquals(LongRangeError.OutOfForecastRange, error)
        assertFailsWith<LongRangeError> { result.day(F.utc(2026, 11, 29)) }
    }

    /** Days are cut in the selected place's time zone, and unfinished days are marked. */
    @Test fun testTimeZoneDecidesTheDays() {
        val istanbul = report(value = mild())
        assertEquals(F.utc(2026, 11, 29, 21), istanbul.days[0].date)
        assertEquals(4, istanbul.days[0].windowCount)
        val newYork = report(now = F.utc(2026, 11, 30, 8), zone = ZoneId.of("America/New_York"), value = mild())
        // The run's first window starts at 19.00 on 29 November there, which is already past.
        assertEquals(F.utc(2026, 11, 30, 5), newYork.days[0].date)
        assertEquals(3, newYork.days.last().windowCount)
        assertEquals(true, newYork.days.last().isPartial)
    }

    /**
     * Denver's midnight is a window's start in summer and an hour after it in winter, so the day the clocks go forward
     * there has three windows and the day they go back has five.
     */
    @Test fun testADayOfTheClockChangeIsWholeWithTheWindowsItHas() {
        fun days(run: Instant, now: Instant, days: Int = 16): List<EnsembleDay> = EnsembleAnalysisEngine()
            .analyze(F.forecast(run = run, days = days, value = mild()), timeZone = ZoneId.of("America/Denver"), now = now).days
        // 14 March 2027, 07:00 to 06:00 UTC: windows from 12:00, 18:00 and 00:00.
        val spring = days(run = F.utc(2027, 3, 10), now = F.utc(2027, 3, 10, 8))
        assertEquals(List(4) { 4 } + 3 + List(10) { 4 } + 3, spring.map { it.windowCount })
        assertEquals(List(15) { false } + true, spring.map { it.isPartial })
        assertEquals(F.utc(2027, 3, 14, 7), spring[4].date)
        // Only what is left of that day is still partial.
        val thatDay = days(run = F.utc(2027, 3, 14), now = F.utc(2027, 3, 14, 19), days = 3)[0]
        assertEquals(2, thatDay.windowCount)
        assertTrue(thatDay.isPartial)
        // 1 November 2026, 06:00 to 07:00 UTC: windows from 06:00 to 06:00.
        val autumn = days(run = F.utc(2026, 10, 31), now = F.utc(2026, 10, 31, 7), days = 4)
        assertEquals(5, autumn[1].windowCount)
        assertFalse(autumn[1].isPartial)
        val cut = days(run = F.utc(2026, 10, 31, 6), now = F.utc(2026, 10, 31, 7), days = 2)
        assertEquals(4, cut[1].windowCount)
        assertTrue(cut[1].isPartial, "four of its five windows are not the whole day")
    }

    @Test fun testOldRunIsMarkedStale() {
        assertFalse(report(value = mild()).isStale)
        val late = report(now = F.utc(2026, 12, 1, 8), value = mild())
        assertTrue(late.isStale)
        assertEquals(1, late.days.firstOrNull()?.dayNumber)
        assertEquals(3, late.days.size, "past days are dropped")
    }
}

class ForecastSourceTest {
    @Test fun testOnlyImplementedAndLicensedModelsAreUsable() {
        val registry = DefaultForecastModelRegistry
        assertEquals(listOf(ForecastModelID.GFS_ENSEMBLE), registry.usableModels().map { it.id })
        assertEquals(ForecastModelID.entries.size, registry.models.size)
        // Sources that aren't implemented claim no variables.
        for (model in registry.models.filter { it.status != ForecastAccessStatus.AVAILABLE }) {
            assertTrue(model.variables.isEmpty(), model.name)
        }
    }

    @Test fun testUnverifiedPermissionIsRefused() {
        val validator = DefaultDataLicenseValidator
        val registry = DefaultForecastModelRegistry
        assertFalse(validator.mayUse(assertNotNull(registry.descriptor(ForecastModelID.WETTERZENTRALE))))
        assertFalse(validator.mayUse(assertNotNull(registry.descriptor(ForecastModelID.GEM_ENSEMBLE))))
        assertTrue(validator.mayUse(assertNotNull(registry.descriptor(ForecastModelID.ECMWF_ENSEMBLE))))
    }
}
