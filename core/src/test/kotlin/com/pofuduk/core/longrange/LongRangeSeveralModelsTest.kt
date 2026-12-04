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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The main source: GEFS without snow (as the backup source gives it). */
private class ReportMainProvider(private val run: Instant, private val rain: Double = 0.0) : EnsembleForecastProvider {
    override val descriptor = ForecastModelDescriptor.GFS_ENSEMBLE

    override fun gridPoint(coordinate: Coordinate) = GEFS.gridPoint(coordinate)

    override suspend fun latestRun(horizonHours: Int, now: Instant) = RunSelection(ForecastRun(run))

    override suspend fun forecast(coordinate: Coordinate, selection: RunSelection, horizonHours: Int, now: Instant): EnsembleForecast {
        val forecast = F.forecast(run = run, days = 6, members = 31) { variable, _, _ ->
            if (variable == ForecastVariable.PRECIPITATION) rain else 10.0
        }
        return forecast.copy(
            series = forecast.series + mapOf(ForecastVariable.SNOW_FRACTION to emptyList(), ForecastVariable.SNOW_DEPTH to emptyList()),
            provenance = ForecastProvenance.OPEN_METEO,
        )
    }
}

/** Another model: `precipitation` mm in every window, `high` as every window's highest and lowest temperature. */
private class OtherModelProvider(
    private val model: ForecastModelID,
    private val run: Instant,
    private val members: Int,
    private val days: Int = 6,
    private val precipitation: Double = 0.0,
    private val high: Double = 10.0,
    private val snow: Boolean = false,
    private val failure: LongRangeError? = null,
) : EnsembleForecastProvider {
    override val descriptor get() = checkNotNull(DefaultForecastModelRegistry.descriptor(model))

    override fun gridPoint(coordinate: Coordinate) = coordinate

    override suspend fun latestRun(horizonHours: Int, now: Instant): RunSelection {
        failure?.let { throw it }
        return RunSelection(ForecastRun(run))
    }

    override suspend fun forecast(coordinate: Coordinate, selection: RunSelection, horizonHours: Int, now: Instant): EnsembleForecast {
        failure?.let { throw it }
        val forecast = F.forecast(run = run, days = days, members = members) { variable, _, _ ->
            when (variable) {
                ForecastVariable.PRECIPITATION -> precipitation
                ForecastVariable.SNOW_FRACTION -> if (snow) 1.0 else null
                ForecastVariable.SNOW_DEPTH -> if (snow) 0.05 else null
                ForecastVariable.TEMPERATURE_2M_MAX, ForecastVariable.TEMPERATURE_2M_MIN -> high
                else -> null
            }
        }
        return forecast.copy(model = model, provenance = ForecastProvenance.OPEN_METEO)
    }
}

/** A report with several models next to the main one: each is compared with it and the text says what they found (iOS `SeveralModelsTests`). */
class SeveralModelsTest {
    private val run = F.utc(2026, 12, 1, 6)
    private val later = F.utc(2026, 12, 1, 9)

    private fun service(main: ReportMainProvider, second: OtherModelProvider? = null, others: List<OtherModelProvider>): LongRangeForecastService =
        LongRangeForecastService(
            repository = CachedEnsembleForecastRepository(main), elevations = null,
            secondModel = second?.let { CachedEnsembleForecastRepository(it) },
            comparisonModels = others.map { CachedEnsembleForecastRepository(it) }, now = { later },
        )

    private fun gem(run: Instant, high: Double = 10.0, rain: Double = 0.0, failure: LongRangeError? = null) =
        OtherModelProvider(ForecastModelID.GEM_ENSEMBLE, run, members = 21, precipitation = rain, high = high, failure = failure)

    private fun icon(run: Instant, high: Double = 10.0, rain: Double = 0.0) =
        OtherModelProvider(ForecastModelID.ICON, run, members = 40, precipitation = rain, high = high)

    private fun ecmwf(run: Instant, high: Double = 10.0, rain: Double = 0.0) =
        OtherModelProvider(ForecastModelID.ECMWF_ENSEMBLE, run, members = 51, precipitation = rain, high = high, snow = true)

    private fun text(analysis: LongRangeAnalysis, kind: LongRangeSummary.Section.Kind): String =
        analysis.summary.section(kind)?.text ?: ""

    @Test fun testEveryFurtherModelIsComparedWithTheMainOne() = runTest {
        val analysis = service(ReportMainProvider(run), ecmwf(run), listOf(gem(run), icon(run))).analysis(MockWeatherData.istanbul)
        val report = analysis.report

        assertEquals(listOf(ForecastModelID.GEM_ENSEMBLE, ForecastModelID.ICON), report.otherModels.map { it.model })
        assertEquals(listOf(21, 40), report.otherModels.map { it.members })
        assertEquals(listOf(ForecastModelID.GEM_ENSEMBLE, ForecastModelID.ICON), report.otherComparisons.map { it.second })
        assertTrue(report.otherComparisons.all { it.main == ForecastModelID.GFS_ENSEMBLE && it.days.size >= 3 })
        assertEquals(
            listOf(ForecastModelID.ECMWF_ENSEMBLE, ForecastModelID.GEM_ENSEMBLE, ForecastModelID.ICON),
            report.allComparisons.map { it.second }, "the second model's first",
        )
        assertTrue(report.otherModels.all { !it.providesSnow && it.attribution.isNotEmpty() })
        assertEquals(31, report.availableMembers, "the rest of the report is the main model's")
    }

    @Test fun testTheTextSaysHowManyModelsItRestsOnAndWhichWereCompared() = runTest {
        val analysis = service(ReportMainProvider(run), ecmwf(run), listOf(gem(run), icon(run))).analysis(MockWeatherData.istanbul)
        val reliability = text(analysis, LongRangeSummary.Section.Kind.RELIABILITY)

        assertTrue(reliability.contains("Bu değerlendirme dört modele dayanıyor: sıcaklık, yağış, rüzgâr ve basınç NOAA'nın 31 senaryoluk, kar ise ECMWF'nin 51 senaryoluk topluluk tahminine."), reliability)
        assertTrue(reliability.contains("Sıcaklık ve yağışı ayrıca ECMWF, Kanada GEM ve Alman ICON ile karşılaştırdım."), reliability)
        assertFalse(reliability.contains("iki model"), reliability)
    }

    @Test fun testModelsThatAgreeAreSaidToAgree() = runTest {
        val analysis = service(ReportMainProvider(run), ecmwf(run, high = 11.0), listOf(gem(run, high = 11.0), icon(run, high = 9.0)))
            .analysis(MockWeatherData.istanbul)
        val reliability = text(analysis, LongRangeSummary.Section.Kind.RELIABILITY)

        assertTrue(reliability.contains("en yüksek sıcaklıkta tüm modeller NOAA ile uyumlu (ortalama fark en çok 1,0 derece)."), reliability)
        assertTrue(reliability.contains("Yağışlı ve kuru günlerde modeller genel olarak aynı yönde."), reliability)
        assertTrue(reliability.contains("Dört model birbirine yakın tahminler veriyor."), reliability)
        assertFalse(reliability.contains("temkinli"), reliability)
    }

    @Test fun testTheModelThatDisagreesIsNamedAndTheTextAsksForCare() = runTest {
        // GEM is 5 degrees warmer and sees no rain where the main model has plenty.
        val analysis = service(ReportMainProvider(run, rain = 5.0), ecmwf(run, rain = 5.0), listOf(gem(run, high = 15.0, rain = 0.0), icon(run, rain = 5.0)))
            .analysis(MockWeatherData.istanbul)
        val reliability = text(analysis, LongRangeSummary.Section.Kind.RELIABILITY)

        assertTrue(reliability.contains("NOAA'ya göre Kanada GEM belirgin biçimde ayrışıyor (ortalama fark 5,0 derece), diğerleri uyumlu."), reliability)
        assertFalse(reliability.contains("ECMWF uyumlu") || reliability.contains("ECMWF belirgin"), "only the one that differs is named: $reliability")
        assertTrue(reliability.contains("Yağışta NOAA'dan ayrışanlar: Kanada GEM ("), reliability)
        assertTrue(reliability.contains("biri yağış beklerken öteki beklemiyor."), reliability)
        assertFalse(reliability.contains("ECMWF ("), reliability)
        assertTrue(reliability.contains("Modellerin ayrıştığı günlerde tahmine daha temkinli yaklaşmak iyi olur."), reliability)
        assertFalse(reliability.contains("birbirine yakın tahminler veriyor"), reliability)
    }

    @Test fun testAModelThatFailsOrIsOldIsLeftOutAndTheRestStays() = runTest {
        val old = run.minusSeconds(48 * 3600L)
        val failing = service(ReportMainProvider(run), null, listOf(gem(run, failure = LongRangeError.Network), icon(run)))
            .analysis(MockWeatherData.istanbul)
        assertEquals(listOf(ForecastModelID.ICON), failing.report.otherModels.map { it.model })
        val outdated = service(ReportMainProvider(run), null, listOf(gem(old), icon(run))).analysis(MockWeatherData.istanbul)
        assertEquals(listOf(ForecastModelID.ICON), outdated.report.otherModels.map { it.model }, "a two-day-old run isn't put next to a new report")

        val none = service(ReportMainProvider(run), null, listOf(gem(run, failure = LongRangeError.Network))).analysis(MockWeatherData.istanbul)
        assertTrue(none.report.otherModels.isEmpty())
        assertTrue(none.report.otherComparisons.isEmpty())
        assertTrue(text(none, LongRangeSummary.Section.Kind.RELIABILITY).contains("tek modele"), text(none, LongRangeSummary.Section.Kind.RELIABILITY))
    }

    @Test fun testAFurtherModelAloneIsComparedLikeASecondOne() = runTest {
        val analysis = service(ReportMainProvider(run), null, listOf(icon(run, high = 12.0))).analysis(MockWeatherData.istanbul)
        val reliability = text(analysis, LongRangeSummary.Section.Kind.RELIABILITY)

        assertNull(analysis.report.secondModel)
        assertNull(analysis.report.comparison)
        assertEquals(1, analysis.report.otherModels.size)
        assertTrue(reliability.contains("Bu değerlendirme NOAA'nın 31 senaryoluk topluluk tahminine dayanıyor."), reliability)
        assertTrue(reliability.contains("Sıcaklık ve yağışı ayrıca Alman ICON ile karşılaştırdım."), reliability)
        assertTrue(reliability.contains("iki model en yüksek sıcaklıkta uyumlu (ortalama fark 2,0 derece)"), reliability)
        assertTrue(analysis.agreementNote.contains("İki modelin karşılaştırması aşağıdaki ayrıntılarda"), analysis.agreementNote)
    }

    @Test fun testEachModelHasItsOwnCreditAndRunInTheSources() = runTest {
        val analysis = service(ReportMainProvider(run), ecmwf(run), listOf(gem(run), icon(run))).analysis(MockWeatherData.istanbul)
        val sources = text(analysis, LongRangeSummary.Section.Kind.SOURCES)

        assertTrue(sources.contains(OpenMeteoComparisonModel.GEM.attribution), sources)
        assertTrue(sources.contains(OpenMeteoComparisonModel.ICON.attribution), sources)
        assertTrue(sources.contains("Kanada GEM çalıştırması: ${TurkishFormatting.longDate(run, F.istanbulZone)}, yerel saatle 09.00."), sources)
        assertTrue(sources.contains("Alman ICON çalıştırması:"), sources)
        assertTrue(sources.contains("Source: Deutscher Wetterdienst"), sources)
        assertTrue(sources.contains("Data Source: Environment and Climate Change Canada"), sources)
    }

    @Test fun testEachModelsRunAndAgeAreListedSeparately() = runTest {
        // The GEM run is a day older than the others: 27 hours at the time of the report.
        val dayBefore = run.minusSeconds(24 * 3600)
        val analysis = service(ReportMainProvider(run), ecmwf(run), listOf(gem(dayBefore), icon(run))).analysis(MockWeatherData.istanbul)
        val runs = analysis.modelRuns

        assertEquals(listOf(ForecastModelID.GFS_ENSEMBLE, ForecastModelID.ECMWF_ENSEMBLE, ForecastModelID.GEM_ENSEMBLE, ForecastModelID.ICON), runs.map { it.model })
        assertEquals(listOf("NOAA GEFS", "ECMWF", "Kanada GEM", "Alman ICON"), runs.map { it.name })
        assertEquals(listOf(31, 51, 21, 40), runs.map { it.members })
        assertEquals(listOf(run, run, dayBefore, run), runs.map { it.run })
        assertEquals(listOf(false, false, true, false), runs.map { it.isOld }, "only the model more than 18 hours old")
    }

    @Test fun testAReportWithOnlyTheMainModelListsOneRun() = runTest {
        val analysis = service(ReportMainProvider(run), others = emptyList()).analysis(MockWeatherData.istanbul)
        assertEquals(listOf(ForecastModelID.GFS_ENSEMBLE), analysis.modelRuns.map { it.model })
        assertEquals(run, analysis.modelRuns.first().run)
    }

    @Test fun testTheComparisonOfTheDetailsCardUsesTheSameLines() = runTest {
        val analysis = service(ReportMainProvider(run), ecmwf(run), listOf(gem(run, high = 14.0))).analysis(MockWeatherData.istanbul)
        val lines = LongRangeWeatherSummaryEngine().comparison(analysis.report)
        assertFalse(lines.isEmpty())
        assertTrue(lines.any { it.contains("Kanada GEM") && it.contains("diğerleri uyumlu") }, "$lines")
        assertTrue(text(analysis, LongRangeSummary.Section.Kind.RELIABILITY).contains(lines.joinToString(" ")), "the report says the same")
    }
}
