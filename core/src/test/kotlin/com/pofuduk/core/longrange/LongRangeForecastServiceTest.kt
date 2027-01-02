package com.pofuduk.core.longrange

import com.pofuduk.core.longrange.LongRangeFixtures as F
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.Place
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FixtureProvider : EnsembleForecastProvider {
    override val descriptor = ForecastModelDescriptor.GFS_ENSEMBLE
    var modelElevation: Double? = null
    var downloads = 0
        private set

    override fun gridPoint(coordinate: Coordinate) = GEFS.gridPoint(coordinate)

    override suspend fun latestRun(horizonHours: Int, now: Instant) = RunSelection(ForecastRun(F.utc(2026, 11, 30)))

    override suspend fun forecast(coordinate: Coordinate, selection: RunSelection, horizonHours: Int, now: Instant): EnsembleForecast {
        downloads += 1
        val forecast = F.forecast(days = 4, members = 31) { variable, _, _ -> if (variable == ForecastVariable.PRECIPITATION) 0.0 else 10.0 }
        return forecast.copy(modelElevation = modelElevation)
    }
}

private class FixedElevation(private val metres: Double?) : ElevationProvider {
    override suspend fun elevation(coordinate: Coordinate): PlaceElevation {
        if (metres == null) throw LongRangeError.Network
        return PlaceElevation(metres = metres, attribution = "test")
    }
}

/** No connection at all: whatever is stored on the device is the only data there is. */
private class OfflineProvider : EnsembleForecastProvider {
    override val descriptor = ForecastModelDescriptor.GFS_ENSEMBLE
    override fun gridPoint(coordinate: Coordinate) = GEFS.gridPoint(coordinate)
    override suspend fun latestRun(horizonHours: Int, now: Instant): RunSelection = throw LongRangeError.Network
    override suspend fun forecast(coordinate: Coordinate, selection: RunSelection, horizonHours: Int, now: Instant): EnsembleForecast =
        throw LongRangeError.Network
}

/** A source of one run at a time that can be made to fail; counts what was asked of it. */
private class RunProvider(
    val run: Instant, val provenance: ForecastProvenance? = null, var failure: LongRangeError? = null,
) : EnsembleForecastProvider {
    override val descriptor = ForecastModelDescriptor.GFS_ENSEMBLE
    var runChecks = 0
        private set
    var downloads = 0
        private set

    override fun gridPoint(coordinate: Coordinate) = GEFS.gridPoint(coordinate)

    override suspend fun latestRun(horizonHours: Int, now: Instant): RunSelection {
        runChecks += 1
        failure?.let { throw it }
        return RunSelection(ForecastRun(run))
    }

    override suspend fun forecast(coordinate: Coordinate, selection: RunSelection, horizonHours: Int, now: Instant): EnsembleForecast {
        downloads += 1
        failure?.let { throw it }
        val forecast = F.forecast(run = run, days = 4, members = 31) { variable, _, _ -> if (variable == ForecastVariable.PRECIPITATION) 0.0 else 10.0 }
        return forecast.copy(provenance = provenance)
    }
}

private class CountedElevation : ElevationProvider {
    var requests = 0
        private set

    override suspend fun elevation(coordinate: Coordinate): PlaceElevation {
        requests += 1
        return PlaceElevation(metres = 100.0, attribution = "test")
    }
}

/**
 * Port of the iOS `LongRangeForecastServiceTests`. The "published data" of iOS is the main source here; the backup
 * logic is the same. The elevation provider is used directly (the cached provider of iOS is not ported).
 */
class LongRangeForecastServiceTest {
    private val now = F.utc(2026, 11, 30, 2)

    private fun service(provider: FixtureProvider, metres: Double?, directory: File? = null): LongRangeForecastService {
        val now = this.now
        return LongRangeForecastService(
            repository = CachedEnsembleForecastRepository(provider, directory),
            elevations = FixedElevation(metres), now = { now },
        )
    }

    private fun tempDirectory(): File = Files.createTempDirectory("lr-").toFile().also { it.deleteOnExit() }

    @Test fun testDemoIsCompleteAndNeverCreditsARealSource() = runTest {
        val now = this@LongRangeForecastServiceTest.now
        val analysis = LongRangeForecastService.demo(now = { now }).analysis(MockWeatherData.istanbul)

        assertTrue(analysis.isDemo)
        assertEquals(MockWeatherData.istanbul.displayName, analysis.placeName)
        assertEquals(16, analysis.days.map { it.dayNumber }.lastOrNull())
        assertEquals((0 until 31).toList(), analysis.memberNumbers)
        assertEquals(listOf(LongRangeForecastService.DEMO_NOTICE), analysis.summary.section(LongRangeSummary.Section.Kind.SOURCES)?.sentences)
        assertFalse(analysis.summary.sections.flatMap { it.sentences }.any { it.contains("NOAA") })
        for (kind in listOf(
            LongRangeSummary.Section.Kind.OVERVIEW, LongRangeSummary.Section.Kind.FIRST_DAYS, LongRangeSummary.Section.Kind.MID_RANGE,
            LongRangeSummary.Section.Kind.LONG_RANGE, LongRangeSummary.Section.Kind.ADVICE, LongRangeSummary.Section.Kind.RELIABILITY,
        )) {
            assertNotNull(analysis.summary.section(kind), kind.name)
        }
        assertFalse(analysis.report.isStale)
    }

    /** MGM warns for Turkey only. */
    @Test fun testTheSourcesPointToTheOfficialWarningsOfThePlace() = runTest {
        val service = service(FixtureProvider(), metres = null)
        suspend fun analysis(place: Place) = service.analysis(place)
        fun lastSource(analysis: LongRangeAnalysis) = analysis.summary.section(LongRangeSummary.Section.Kind.SOURCES)?.sentences?.last()

        assertEquals(
            "Bu bir model tahminidir, resmî uyarı değildir. Resmî uyarılar için MGM'yi takip et.",
            lastSource(analysis(MockWeatherData.istanbul)),
        )
        val berlin = analysis(Place("Berlin", null, "Berlin", Coordinate(52.52, 13.40), "Europe/Berlin", LocationSource.MANUAL))
        assertEquals(
            "Bu bir model tahminidir, resmî uyarı değildir. Resmî uyarılar için bu ülkenin meteoroloji kurumunu takip et.",
            lastSource(berlin),
        )
        assertFalse(berlin.summary.sections.any { "MGM" in it.text })
        assertFalse(LongRangeNarration(berlin).parts.flatMap { it.sentences }.any { "MGM" in it })
    }

    @Test fun testPartialDaysHaveNoTemperatures() = runTest {
        val now = this@LongRangeForecastServiceTest.now
        val analysis = LongRangeForecastService.demo(now = { now }).analysis(MockWeatherData.istanbul)
        val partial = analysis.days.filter { it.isPartial }

        assertFalse(partial.isEmpty())
        for (day in partial) {
            assertNull(day.high)
            assertNull(day.highRange)
            assertTrue(day.memberHighs.isEmpty())
        }
        val full = assertNotNull(analysis.days.firstOrNull { !it.isPartial })
        val range = assertNotNull(full.highRange)
        assertTrue(assertNotNull(full.high) in range)
    }

    @Test fun testChartDaysCarryWindInKilometresPerHourAndPressure() {
        // 10 m/s of wind from the west on every step, and a member i that is i hPa above 1000.
        val forecast = F.forecast(days = 4, members = 31) { variable, _, member ->
            when (variable) {
                ForecastVariable.WIND_U_10M -> 10.0
                ForecastVariable.WIND_V_10M -> 0.0
                ForecastVariable.SEA_LEVEL_PRESSURE -> 1000 + member.toDouble()
                ForecastVariable.PRECIPITATION -> 0.0
                else -> 10.0
            }
        }
        val report = EnsembleAnalysisEngine().analyze(forecast, timeZone = F.istanbulZone, now = now)
        val day = assertNotNull(report.days.map { LongRangeChartDay.of(it) }.firstOrNull { !it.isPartial })

        assertEquals(36.0, assertNotNull(day.wind), 1e-9, "10 m/s")
        assertEquals(36.0, assertNotNull(day.windRange).start, 1e-9)
        assertEquals(1015.0, assertNotNull(day.pressure), 1e-9)
        val range = assertNotNull(day.pressureRange)
        assertEquals(1003.0, range.start, 1e-9, "P10 of 1000...1030")
        assertEquals(1027.0, range.endInclusive, 1e-9, "P90")
    }

    @Test fun testChartDaysCarryTheDailyMeanHumidityAndPartialDaysHaveNone() {
        // A member i has 50 + i per cent relative humidity all the time. The run starts at 09.00 local time, so
        // the first day has only three windows.
        val run = F.utc(2026, 12, 1, 6)
        val forecast = F.forecast(run = run, days = 4, members = 31) { variable, _, member ->
            when (variable) {
                ForecastVariable.RELATIVE_HUMIDITY_2M -> 50 + member.toDouble()
                ForecastVariable.PRECIPITATION -> 0.0
                else -> 10.0
            }
        }
        val report = EnsembleAnalysisEngine().analyze(forecast, timeZone = F.istanbulZone, now = F.utc(2026, 12, 1, 9))
        val days = report.days.map { LongRangeChartDay.of(it) }

        val partial = assertNotNull(days.firstOrNull { it.isPartial })
        assertNull(partial.humidity, "the damp rest of the night is not the day's mean")
        assertNull(partial.humidityRange)
        val day = assertNotNull(days.firstOrNull { !it.isPartial })
        assertEquals(65.0, assertNotNull(day.humidity), 1e-9)
        val range = assertNotNull(day.humidityRange)
        assertEquals(53.0, range.start, 1e-9, "P10 of 50...80")
        assertEquals(77.0, range.endInclusive, 1e-9, "P90")
    }

    @Test fun testPartialDaysHaveNoWindButKeepPressure() = runTest {
        val now = this@LongRangeForecastServiceTest.now
        val analysis = LongRangeForecastService.demo(now = { now }).analysis(MockWeatherData.istanbul)
        val partial = assertNotNull(analysis.days.firstOrNull { it.isPartial })
        assertNull(partial.wind)
        assertNull(partial.windRange)
        assertNotNull(partial.pressure)
        assertNull(partial.humidity)

        val full = analysis.days.filter { !it.isPartial }
        assertTrue(full.all { it.wind != null && it.pressure != null && it.humidity != null })
        for (day in full) {
            val wind = day.wind
            val windRange = day.windRange
            if (wind != null && windRange != null) assertTrue(wind in windRange, "day ${day.dayNumber}")
            val pressure = day.pressure
            val pressureRange = day.pressureRange
            if (pressure != null && pressureRange != null) assertTrue(pressure in pressureRange, "day ${day.dayNumber}")
            val humidity = day.humidity
            val humidityRange = day.humidityRange
            if (humidity != null && humidityRange != null) assertTrue(humidity in humidityRange, "day ${day.dayNumber}")
        }
        val first = assertNotNull(full.firstOrNull()?.pressure)
        val last = assertNotNull(full.lastOrNull()?.pressure)
        assertTrue(last < first, "the sample pressure falls over the sixteen days")
    }

    @Test fun testTheSnowySampleHasSnowChancesAndDepthAndThePlainSampleHasNone() = runTest {
        val now = this@LongRangeForecastServiceTest.now
        val snowy = LongRangeForecastService.demo(now = { now }, snowy = true).analysis(MockWeatherData.istanbul)
        val plain = LongRangeForecastService.demo(now = { now }).analysis(MockWeatherData.istanbul)

        assertTrue(snowy.isDemo)
        assertTrue(snowy.days.any { (it.snowChance ?: 0) >= 30 }, "a snowy spell in the first week")
        assertTrue(snowy.days.any { (it.snowDepthCm ?: 0.0) >= 5 }, "snow lies on the ground later")
        for (day in snowy.days) {
            val depth = day.snowDepthCm
            val range = day.snowDepthRange
            if (depth != null && range != null) assertTrue(depth in range, "day ${day.dayNumber}")
        }
        assertTrue(snowy.summary.sections.flatMap { it.sentences }.any { it.contains("kar") })
        assertEquals(listOf(LongRangeForecastService.DEMO_NOTICE), snowy.summary.section(LongRangeSummary.Section.Kind.SOURCES)?.sentences)

        assertTrue(plain.days.all { (it.snowChance ?: 0) == 0 && (it.snowDepthCm ?: 0.0) == 0.0 }, "the plain sample has no snow, so no snow chart is drawn")
    }

    @Test fun testHeightCorrectionIsAppliedWhenAvailable() = runTest {
        val provider = FixtureProvider()
        provider.modelElevation = 1000.0
        val analysis = service(provider, metres = 0.0).analysis(MockWeatherData.istanbul)

        assertEquals(6.5, assertNotNull(analysis.report.elevationCorrection).temperatureOffset, 0.001)
        assertEquals(16.5, assertNotNull(analysis.days.firstOrNull { !it.isPartial }?.high), 0.001)
        assertFalse(analysis.isDemo)
    }

    @Test fun testReportStillComesWithoutAHeight() = runTest {
        val provider = FixtureProvider()
        provider.modelElevation = 1000.0
        val analysis = service(provider, metres = null).analysis(MockWeatherData.istanbul)

        assertNull(analysis.report.elevationCorrection)
        assertNotNull(analysis.summary.section(LongRangeSummary.Section.Kind.OVERVIEW))
    }

    @Test fun testRemoveAllDeletesStoredDataAndDownloadsAgain() = runTest {
        val directory = tempDirectory()
        try {
            val provider = FixtureProvider()
            val service = service(provider, metres = 10.0, directory = directory)

            service.analysis(MockWeatherData.istanbul)
            service.analysis(MockWeatherData.istanbul)
            assertEquals(1, provider.downloads)
            assertFalse(directory.list().orEmpty().isEmpty())

            service.removeAll()
            assertEquals(emptyList(), directory.list().orEmpty().toList())
            service.analysis(MockWeatherData.istanbul)
            assertEquals(2, provider.downloads)
        } finally {
            directory.deleteRecursively()
        }
    }

    /** Copies made before the cloud cover was asked for: never read again, and gone with the next download. */
    @Test fun testCopiesWithoutTheCloudCoverAreNotReused() = runTest {
        val directory = tempDirectory()
        val now = F.utc(2026, 11, 30, 13)
        fun files(): List<String> = directory.list().orEmpty().sorted()
        suspend fun ask(provider: EnsembleForecastProvider, place: Coordinate = F.istanbul): EnsembleForecast =
            CachedEnsembleForecastRepository(provider, directory).ensembleForecast(place, 24, now)
        try {
            ask(DemoEnsembleProvider())
            val name = files().single()
            assertTrue(name.startsWith("gfsEnsemble_t2m-tmax-tmin-t850-apcp-rh-wind-msl-snow-cloud_41.00_29.00_24_"), name)
            // The same copy under the name of before, for this place and for another one.
            fun old(position: String) = File(directory, name.replace("-cloud_", "_").replace("41.00_29.00", position))
            assertTrue(File(directory, name).renameTo(old("41.00_29.00")))
            old("41.00_29.00").copyTo(old("40.00_33.00"))
            File(directory, "elevations.json").writeText("{}")
            assertEquals(LongRangeError.Network, assertFailsWith<LongRangeError>("an old copy was read") { ask(OfflineProvider()) })

            ask(DemoEnsembleProvider(), Coordinate(latitude = 36.9, longitude = 30.7))
            ask(DemoEnsembleProvider())
            val left = files()
            assertEquals(3, left.size, "two places and the other file: $left")
            assertTrue(name in left)
            assertTrue("elevations.json" in left)
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun service(provider: EnsembleForecastProvider, directory: File? = null, hoursAfterRun: Double): LongRangeForecastService {
        val later = F.utc(2026, 11, 30).plusSeconds((hoursAfterRun * 3600).toLong())
        return LongRangeForecastService(repository = CachedEnsembleForecastRepository(provider, directory), elevations = null, now = { later })
    }

    /** A warning from 18 hours, no report from three days: by then its first days are over. */
    @Test fun testDataOlderThanThreeDaysIsNotShown() = runTest {
        val limit = LongRangeForecastService.MAXIMUM_RUN_AGE_SECONDS / 3600
        assertEquals(72.0, limit)

        val almost = service(FixtureProvider(), hoursAfterRun = limit - 1).analysis(MockWeatherData.istanbul)
        assertTrue(almost.report.isStale, "told to be old long before the limit")
        val error = assertFailsWith<LongRangeError>("data past the limit must not be shown") {
            service(FixtureProvider(), hoursAfterRun = limit + 1).analysis(MockWeatherData.istanbul)
        }
        assertEquals(LongRangeError.TooOld, error)
    }

    /** Offline, the stored copy is shown while it is fresh enough and refused after the limit. */
    @Test fun testAStoredCopyIsRefusedAfterTheLimitToo() = runTest {
        val directory = tempDirectory()
        try {
            service(FixtureProvider(), directory = directory, hoursAfterRun = 2.0).analysis(MockWeatherData.istanbul)

            val offline = service(OfflineProvider(), directory = directory, hoursAfterRun = 40.0).analysis(MockWeatherData.istanbul)
            assertTrue(offline.report.isCachedFallback)
            val error = assertFailsWith<LongRangeError>("a stored copy past the limit must not be shown") {
                service(OfflineProvider(), directory = directory, hoursAfterRun = 73.0).analysis(MockWeatherData.istanbul)
            }
            assertEquals(LongRangeError.TooOld, error)
        } finally {
            directory.deleteRecursively()
        }
    }

    // The backup source

    private val published = F.utc(2026, 12, 1)       // 00.00
    private val newer = F.utc(2026, 12, 1, 6)        // 06.00, a run later on the same day
    private val later = F.utc(2026, 12, 1, 9)

    private fun service(primary: RunProvider, backup: RunProvider?, elevation: CountedElevation? = null, at: Instant): LongRangeForecastService =
        LongRangeForecastService(
            repository = CachedEnsembleForecastRepository(primary), elevations = elevation,
            backup = backup?.let { CachedEnsembleForecastRepository(it) }, now = { at },
        )

    @Test fun testTheBackupTakesOverWhenThePublishedDataCannotBeHadAtAll() = runTest {
        val primary = RunProvider(published, failure = LongRangeError.Network)
        val backup = RunProvider(newer, provenance = ForecastProvenance.OPEN_METEO)
        val elevation = CountedElevation()
        val analysis = service(primary, backup, elevation, at = later).analysis(MockWeatherData.istanbul)

        assertEquals(ForecastProvenance.OPEN_METEO, analysis.report.provenance)
        assertEquals(newer, analysis.report.run.referenceTime)
        assertEquals(0, elevation.requests, "its temperatures are already moved to the place's height")
        assertTrue(analysis.summary.sections.flatMap { it.sentences }.any { it.contains("Open-Meteo") })
    }

    @Test fun testTheBackupIsLeftAloneWhilePublishedDataIsFresh() = runTest {
        val primary = RunProvider(newer)
        val backup = RunProvider(newer, provenance = ForecastProvenance.OPEN_METEO)
        val elevation = CountedElevation()
        val analysis = service(primary, backup, elevation, at = later).analysis(MockWeatherData.istanbul)

        assertNull(analysis.report.provenance)
        assertEquals(0, backup.runChecks)
        assertEquals(1, elevation.requests)
        assertFalse(analysis.summary.sections.flatMap { it.sentences }.any { it.contains("Open-Meteo") })
    }

    @Test fun testOldPublishedDataGivesWayToANewerBackupRunOnly() = runTest {
        // The published run is 33 hours old at this time: older than the 18 hours after which a report warns.
        val at = F.utc(2026, 12, 1, 9)
        val old = F.utc(2026, 11, 30)
        val replaced = service(RunProvider(old), RunProvider(newer, provenance = ForecastProvenance.OPEN_METEO), at = at)
            .analysis(MockWeatherData.istanbul)
        assertEquals(ForecastProvenance.OPEN_METEO, replaced.report.provenance)

        // A backup that is no newer changes nothing, and neither does one that can't be reached.
        val same = service(RunProvider(old), RunProvider(old, provenance = ForecastProvenance.OPEN_METEO), at = at)
            .analysis(MockWeatherData.istanbul)
        assertNull(same.report.provenance)
        val unreachable = service(
            RunProvider(old), RunProvider(newer, provenance = ForecastProvenance.OPEN_METEO, failure = LongRangeError.Network), at = at,
        ).analysis(MockWeatherData.istanbul)
        assertNull(unreachable.report.provenance)
    }

    @Test fun testAStoredCopyOfThePublishedDataGivesWayToANewerBackupRun() = runTest {
        val primary = RunProvider(published)
        val backup = RunProvider(newer, provenance = ForecastProvenance.OPEN_METEO)
        val service = service(primary, backup, at = later)
        val first = service.analysis(MockWeatherData.istanbul)
        assertNull(first.report.provenance, "the published data is nine hours old: fresh enough")

        primary.failure = LongRangeError.Network
        val second = service.analysis(MockWeatherData.istanbul)
        assertEquals(ForecastProvenance.OPEN_METEO, second.report.provenance, "only a stored copy is left, and the backup has a newer run")
        assertFalse(second.report.isCachedFallback)
    }

    @Test fun testWhenNothingWorksTheErrorIsThePublishedSources() = runTest {
        val first = assertFailsWith<LongRangeError>("expected an error") {
            service(
                RunProvider(published, failure = LongRangeError.RateLimited),
                RunProvider(newer, provenance = ForecastProvenance.OPEN_METEO, failure = LongRangeError.Network), at = later,
            ).analysis(MockWeatherData.istanbul)
        }
        assertEquals(LongRangeError.RateLimited, first)
        val second = assertFailsWith<LongRangeError>("expected an error") {
            service(RunProvider(published, failure = LongRangeError.Network), null, at = later).analysis(MockWeatherData.istanbul)
        }
        assertEquals(LongRangeError.Network, second)
    }

    @Test fun testThePlaceOutsideTheCoverageIsNotRescuedByTheBackup() = runTest {
        val backup = RunProvider(newer, provenance = ForecastProvenance.OPEN_METEO)
        val error = assertFailsWith<LongRangeError>("expected an error") {
            service(RunProvider(published, failure = LongRangeError.OutOfCoverage), backup, at = later).analysis(MockWeatherData.istanbul)
        }
        assertEquals(LongRangeError.OutOfCoverage, error)
        assertEquals(0, backup.runChecks)
    }

    @Test fun testEveryErrorAndAgreementHasATurkishText() {
        val errors = listOf(
            LongRangeError.NoCompleteRun(emptyList()), LongRangeError.RateLimited, LongRangeError.Network,
            LongRangeError.InvalidData("x"), LongRangeError.OutOfForecastRange, LongRangeError.OutOfCoverage, LongRangeError.TooOld,
        )
        assertEquals(errors.size, errors.map { it.turkishMessage }.toSet().size)
        val agreements = listOf(ForecastAgreement.HIGH, ForecastAgreement.PARTIAL, ForecastAgreement.LOW, ForecastAgreement.INSUFFICIENT)
        assertEquals(agreements.size, agreements.map { it.turkishName }.toSet().size)
        assertEquals("P00 (kontrol)", LongRangeAnalysis.memberName(0))
        assertEquals("P07", LongRangeAnalysis.memberName(7))
    }
}
