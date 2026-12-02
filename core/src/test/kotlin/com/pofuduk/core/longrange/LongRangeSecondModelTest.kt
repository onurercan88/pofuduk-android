package com.pofuduk.core.longrange

import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.longrange.LongRangeFixtures as F
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.model.Coordinate
import kotlinx.coroutines.test.runTest
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The main source of a report: GEFS without snow (as Open-Meteo gives it) or with it (as the published files do). */
private class MainProvider(private val run: Instant, private val rain: Double = 0.0, private val withSnow: Boolean = false) :
    EnsembleForecastProvider {
    override val descriptor = ForecastModelDescriptor.GFS_ENSEMBLE

    override fun gridPoint(coordinate: Coordinate) = GEFS.gridPoint(coordinate)

    override suspend fun latestRun(horizonHours: Int, now: Instant) = RunSelection(ForecastRun(run))

    override suspend fun forecast(coordinate: Coordinate, selection: RunSelection, horizonHours: Int, now: Instant): EnsembleForecast {
        val forecast = F.forecast(run = run, days = 6, members = 31) { variable, _, _ ->
            if (variable == ForecastVariable.PRECIPITATION) rain else 10.0
        }
        if (withSnow) return forecast
        return forecast.copy(
            series = forecast.series + mapOf(ForecastVariable.SNOW_FRACTION to emptyList(), ForecastVariable.SNOW_DEPTH to emptyList()),
            provenance = ForecastProvenance.OPEN_METEO,
        )
    }
}

/** The snow source: `precipitation` mm in every six-hour window, `share` of it snow, 5 cm on the ground. */
private class SecondProvider(
    private val run: Instant,
    private val days: Int = 6,
    private val precipitation: Double = 2.0,
    private val share: Double = 1.0,
    /** The highest and lowest temperature of every window (the main model has 10 °C). */
    private val high: Double = 10.0,
    var failure: LongRangeError? = null,
) : EnsembleForecastProvider {
    override val descriptor = ForecastModelDescriptor.ECMWF_ENSEMBLE
    var runChecks = 0
        private set
    var downloads = 0
        private set

    override fun gridPoint(coordinate: Coordinate) = OpenMeteoECMWF.gridPoint(coordinate)

    override suspend fun latestRun(horizonHours: Int, now: Instant): RunSelection {
        runChecks += 1
        failure?.let { throw it }
        return RunSelection(ForecastRun(run))
    }

    override suspend fun forecast(coordinate: Coordinate, selection: RunSelection, horizonHours: Int, now: Instant): EnsembleForecast {
        downloads += 1
        failure?.let { throw it }
        val forecast = F.forecast(run = run, days = days, members = 51) { variable, _, _ ->
            when (variable) {
                ForecastVariable.PRECIPITATION -> precipitation
                ForecastVariable.SNOW_FRACTION -> share
                ForecastVariable.SNOW_DEPTH -> 0.05
                ForecastVariable.TEMPERATURE_2M_MAX, ForecastVariable.TEMPERATURE_2M_MIN -> high
                else -> null
            }
        }
        return forecast.copy(
            model = ForecastModelID.ECMWF_ENSEMBLE, gridSpacingDegrees = OpenMeteoECMWF.GRID_SPACING,
            provenance = ForecastProvenance.OPEN_METEO,
        )
    }
}

/** The report takes the snow of another model over for the days where the model has it, and says so. */
class SecondModelTest {
    private val newer = F.utc(2026, 12, 1, 6)
    private val later = F.utc(2026, 12, 1, 9)

    private fun service(main: MainProvider, second: SecondProvider?): LongRangeForecastService =
        LongRangeForecastService(
            repository = CachedEnsembleForecastRepository(main), elevations = null,
            secondModel = second?.let { CachedEnsembleForecastRepository(it) }, now = { later },
        )

    private fun text(analysis: LongRangeAnalysis, kind: LongRangeSummary.Section.Kind): String =
        analysis.summary.section(kind)?.text ?: ""

    @Test fun testTheSnowOfTheOtherModelFillsTheDaysAndTheReportSaysWhereItCameFrom() = runTest {
        val analysis = service(MainProvider(newer), SecondProvider(newer)).analysis(MockWeatherData.istanbul)

        val source = assertNotNull(analysis.report.secondModel)
        assertEquals(ForecastModelID.ECMWF_ENSEMBLE, source.model)
        assertEquals(51, source.members)
        assertEquals(newer, source.run.referenceTime)
        assertEquals(OpenMeteoECMWF.ATTRIBUTION, source.attribution)
        assertTrue(source.providesSnow)
        assertEquals(31, analysis.report.availableMembers, "the rest of the report is the main model's")
        val day = assertNotNull(analysis.days.firstOrNull { !it.isPartial })
        assertEquals(100, day.snowChance)
        assertEquals(5.0, assertNotNull(day.snowDepthCm), 1e-9)

        val reliability = text(analysis, LongRangeSummary.Section.Kind.RELIABILITY)
        assertTrue(reliability.contains("Bu değerlendirme iki modele dayanıyor"), reliability)
        assertTrue(reliability.contains("NOAA'nın 31 senaryoluk, kar ise ECMWF'nin 51 senaryoluk"), reliability)
        assertTrue(
            reliability.contains("Kar değerleri yaklaşık 28 kilometrelik, rüzgâr değerleri yaklaşık 56 kilometrelik bir ızgaraya dayanıyor"),
            reliability,
        )
        assertFalse(reliability.contains("Bu raporda henüz kar bilgisi yok"), reliability)
        val sources = text(analysis, LongRangeSummary.Section.Kind.SOURCES)
        assertTrue(sources.contains(OpenMeteoECMWF.ATTRIBUTION), sources)
        assertTrue(
            sources.contains("İkinci modelin çalıştırması: ${TurkishFormatting.longDate(newer, F.istanbulZone)}, yerel saatle 09.00."),
            sources,
        )
    }

    @Test fun testTheReportComparesTheTwoModelsAndSaysWhatItFound() = runTest {
        // Same weather but 5 degrees warmer in the second model, and no rain where the main model has plenty.
        val analysis = service(MainProvider(newer, rain = 5.0), SecondProvider(newer, precipitation = 0.0, high = 15.0))
            .analysis(MockWeatherData.istanbul)

        val comparison = assertNotNull(analysis.report.comparison)
        assertEquals(ForecastModelID.GFS_ENSEMBLE, comparison.main)
        assertEquals(ForecastModelID.ECMWF_ENSEMBLE, comparison.second)
        assertTrue(comparison.days.size >= 3)
        for (day in comparison.days) {
            assertEquals(5.0, assertNotNull(day.highDifference), 1e-9)
            assertEquals(100, day.mainRainChance)
            assertEquals(0, day.secondRainChance)
        }
        val reliability = text(analysis, LongRangeSummary.Section.Kind.RELIABILITY)
        assertTrue(reliability.contains("ikisini sıcaklık ve yağışta karşılaştırdım"), reliability)
        assertTrue(reliability.contains("iki model en yüksek sıcaklıkta belirgin biçimde ayrışıyor (ortalama fark 5,0 derece)"), reliability)
        assertTrue(reliability.contains("için iki model yağış konusunda ayrışıyor: biri yağış bekliyor, diğeri beklemiyor."), reliability)
        assertFalse(reliability.contains("karşılaştırmadım"), reliability)
    }

    @Test fun testTwoModelsThatAgreeSaySo() = runTest {
        val analysis = service(MainProvider(newer, rain = 5.0), SecondProvider(newer, precipitation = 5.0, high = 11.0))
            .analysis(MockWeatherData.istanbul)
        val reliability = text(analysis, LongRangeSummary.Section.Kind.RELIABILITY)
        assertTrue(reliability.contains("iki model en yüksek sıcaklıkta uyumlu (ortalama fark 1,0 derece)"), reliability)
        assertTrue(reliability.contains("Yağışlı ve kuru günlerde iki model genel olarak aynı yönde."), reliability)
        assertFalse(reliability.contains("ayrışıyor"), reliability)
    }

    @Test fun testTheNoteUnderTheScenarioAgreementSaysWhereTheModelsAreCompared() = runTest {
        val compared = service(MainProvider(newer), SecondProvider(newer)).analysis(MockWeatherData.istanbul)
        assertNotNull(compared.report.comparison)
        assertTrue(compared.agreementNote.contains("İki modelin karşılaştırması aşağıdaki ayrıntılarda"), compared.agreementNote)
        assertFalse(compared.agreementNote.contains("henüz karşılaştırılmıyor"), compared.agreementNote)

        val alone = service(MainProvider(newer), null).analysis(MockWeatherData.istanbul)
        assertNull(alone.report.comparison)
        assertEquals("Tek bir modelin senaryoları karşılaştırılıyor; farklı modeller henüz karşılaştırılmıyor.", alone.agreementNote)
    }

    @Test fun testThePeriodsNameTheDaysThatWereReallyCompared() = runTest {
        // The first day is only partly ahead of the model, so "the first three days" would claim a day not compared.
        val analysis = service(MainProvider(newer), SecondProvider(newer, high = 11.0)).analysis(MockWeatherData.istanbul)
        val reliability = text(analysis, LongRangeSummary.Section.Kind.RELIABILITY)
        assertTrue(reliability.contains("2–3. gün: iki model en yüksek sıcaklıkta"), reliability)
        assertTrue(reliability.contains("4–6. gün: iki model en yüksek sıcaklıkta"), reliability)
        assertFalse(reliability.contains("İlk üç gün: iki model"), reliability)
    }

    @Test fun testAPeriodWithAllItsDaysKeepsItsUsualName() = runTest {
        // A run at local midnight: the first day is whole, so the first three days were compared.
        val midnight = F.utc(2026, 11, 30, 21)
        val date = F.utc(2026, 11, 30, 23)
        val analysis = LongRangeForecastService(
            repository = CachedEnsembleForecastRepository(MainProvider(midnight)), elevations = null,
            secondModel = CachedEnsembleForecastRepository(SecondProvider(midnight, high = 11.0)), now = { date },
        ).analysis(MockWeatherData.istanbul)
        val reliability = text(analysis, LongRangeSummary.Section.Kind.RELIABILITY)
        assertTrue(reliability.contains("İlk üç gün: iki model en yüksek sıcaklıkta"), reliability)
        assertTrue(reliability.contains("4–6. gün: iki model en yüksek sıcaklıkta"), reliability)
    }

    @Test fun testTooFewCommonDaysAreNoComparison() = runTest {
        // Three days of the second model leave two whole days in common with the report: not enough to compare.
        val analysis = service(MainProvider(newer), SecondProvider(newer, days = 3)).analysis(MockWeatherData.istanbul)
        assertNull(analysis.report.comparison)
        assertTrue(assertNotNull(analysis.report.secondModel).providesSnow, "its snow is still used")
        val reliability = text(analysis, LongRangeSummary.Section.Kind.RELIABILITY)
        assertTrue(reliability.contains("ikisini birbiriyle karşılaştıramadım"), reliability)
        assertFalse(reliability.contains("iki model en yüksek sıcaklıkta"), reliability)
    }

    @Test fun testSnowOnlyReachesAsFarAsTheOtherModelsDaysMatch() = runTest {
        val analysis = service(MainProvider(newer), SecondProvider(newer, days = 3)).analysis(MockWeatherData.istanbul)

        val withSnow = analysis.days.filter { it.snowChance != null }.map { it.dayNumber }
        val last = assertNotNull(withSnow.maxOrNull())
        assertTrue(last >= 2)
        assertTrue(last < assertNotNull(analysis.days.lastOrNull()?.dayNumber))
        assertEquals((1..last).toList(), withSnow, "no gaps: a day the model covers only in part has none")
        assertTrue(text(analysis, LongRangeSummary.Section.Kind.RELIABILITY).contains("Kar bilgisi yalnızca $last. güne kadar var."),
            text(analysis, LongRangeSummary.Section.Kind.RELIABILITY))
    }

    @Test fun testWithoutASourceOrWithAFailingOrOldOneTheReportSaysItHasNoSnow() = runTest {
        val none = service(MainProvider(newer), null).analysis(MockWeatherData.istanbul)
        val failing = service(MainProvider(newer), SecondProvider(newer, failure = LongRangeError.Network)).analysis(MockWeatherData.istanbul)
        // 39 hours old: older than a day and a half, so it isn't put next to a report that is three hours old.
        val old = service(MainProvider(newer), SecondProvider(F.utc(2026, 11, 29, 18))).analysis(MockWeatherData.istanbul)

        for ((name, analysis) in listOf("no source" to none, "failing" to failing, "old" to old)) {
            assertNull(analysis.report.secondModel, name)
            assertTrue(analysis.days.all { it.snowChance == null }, name)
            assertTrue(text(analysis, LongRangeSummary.Section.Kind.RELIABILITY).contains("Bu raporda henüz kar bilgisi yok."), name)
            assertFalse(text(analysis, LongRangeSummary.Section.Kind.RELIABILITY).contains("iki modele"), name)
            assertFalse(text(analysis, LongRangeSummary.Section.Kind.SOURCES).contains("ECMWF"), name)
        }
    }

    /** The main model's own snow stays; the second model is then only compared with it. */
    @Test fun testAReportWithSnowOfItsOwnKeepsItAndOnlyComparesTheSecondModel() = runTest {
        val second = SecondProvider(newer)
        val analysis = service(MainProvider(newer, withSnow = true), second).analysis(MockWeatherData.istanbul)

        val source = assertNotNull(analysis.report.secondModel)
        assertFalse(source.providesSnow)
        assertNotNull(analysis.report.comparison)
        val day = assertNotNull(analysis.days.firstOrNull { !it.isPartial })
        assertNotEquals(5.0, day.snowDepthCm, "the main model's depth, not the second model's 5 cm")
        val reliability = text(analysis, LongRangeSummary.Section.Kind.RELIABILITY)
        assertTrue(
            reliability.contains("Bu değerlendirme NOAA'nın 31 senaryoluk topluluk tahminine dayanıyor; ECMWF'nin 51 senaryoluk tahminiyle sıcaklık ve yağışta karşılaştırdım."),
            reliability,
        )
        assertFalse(reliability.contains("Kar bilgisi yalnızca"), reliability)
        assertFalse(reliability.contains("Kar değerleri yaklaşık 28"), "the snow is not the second model's")
        assertTrue(text(analysis, LongRangeSummary.Section.Kind.SOURCES).contains(OpenMeteoECMWF.ATTRIBUTION), "the comparison still credits it")
    }

    /**
     * Snow is a share of the precipitation of the model it comes from. Against the main model's 20 mm a day, the
     * other model's 4 mm of snow would look like a little snow in much rain; it is all of that model's precipitation.
     */
    @Test fun testSnowIsComparedWithThePrecipitationOfItsOwnModel() = runTest {
        val analysis = service(MainProvider(newer, rain = 5.0), SecondProvider(newer, precipitation = 1.0)).analysis(MockWeatherData.istanbul)

        val meaning = MeteorologicalInterpretationEngine().interpret(analysis.report)
        val day = assertNotNull(meaning.periods.flatMap { it.days }.firstOrNull { !it.isPartial })
        assertEquals(RainSignal.LIKELY, day.rain)
        assertEquals(RainSignal.LIKELY, day.snow)
        assertTrue(day.snowMostly)
        assertTrue(text(analysis, LongRangeSummary.Section.Kind.FIRST_DAYS).contains("kar yağışı bekleniyor"), text(analysis, LongRangeSummary.Section.Kind.FIRST_DAYS))
    }

    @Test fun testTheSnowSourceKeepsACopyAndDeleteMyDataRemovesIt() = runTest {
        val second = SecondProvider(newer)
        val service = service(MainProvider(newer), second)
        service.analysis(MockWeatherData.istanbul)
        service.analysis(MockWeatherData.istanbul)
        assertEquals(1, second.downloads, "the second opening uses the copy")

        service.removeAll()
        service.analysis(MockWeatherData.istanbul)
        assertEquals(2, second.downloads)
    }
}
