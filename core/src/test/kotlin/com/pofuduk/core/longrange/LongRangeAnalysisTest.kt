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
