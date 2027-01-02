package com.pofuduk.core.longrange

import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.provider.HttpClient
import com.pofuduk.core.provider.HttpResponse
import com.pofuduk.core.provider.UrlConnectionHttpClient
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.net.URI
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Opt-in check of the sources against the real service: run with POFUDUK_LIVE_TESTS=1. Skipped in normal runs.
 * Nothing is stored (iOS `OpenMeteoLiveTests`).
 */
class OpenMeteoLiveTest {
    private class CountingClient(private val base: HttpClient) : HttpClient {
        val requests = mutableListOf<Pair<String, Int>>()

        override suspend fun get(url: String, headers: Map<String, String>): HttpResponse {
            val response = base.get(url, headers)
            requests += URI(url).path to response.body.size
            return response
        }
    }

    private fun live() = assumeTrue(System.getenv("POFUDUK_LIVE_TESTS") == "1", "Live network tests are opt-in (POFUDUK_LIVE_TESTS=1).")

    private fun one(value: Double?, format: String = "%.1f") = value?.let { String.format(Locale.ROOT, format, it) } ?: "-"

    @Test fun testLiveOpenMeteoEnsemble() = runTest {
        live()
        val http = CountingClient(UrlConnectionHttpClient(timeoutMillis = 60_000))
        val service = LongRangeForecastService(repository = CachedEnsembleForecastRepository(OpenMeteoEnsembleProvider(http)), elevations = null)
        val analysis = service.analysis(MockWeatherData.istanbul)

        println("LIVE: requests ${http.requests.map { "${it.first} ${it.second} B" }}")
        println("LIVE: run ${analysis.report.run.identifier}, provenance ${analysis.report.provenance}, members ${analysis.memberNumbers.size}, days ${analysis.days.size}")
        for (day in analysis.days) {
            println("LIVE: day ${day.dayNumber} partial=${day.isPartial} high=${one(day.high)} low=${one(day.low)} rain=${day.rainChance ?: "-"}%")
        }
        for (day in analysis.report.days) {
            println("LIVE: day ${day.dayNumber} clouds=${one(day.cloudCover?.median, "%.0f")}% of ${day.cloudCover?.count ?: 0} members")
        }
        println("LIVE: sections ${analysis.summary.sections.map { it.kind }}")

        assertEquals(ForecastProvenance.OPEN_METEO, analysis.report.provenance)
        assertEquals(31, analysis.memberNumbers.size)
        assertEquals(
            listOf("/data/ncep_gefs05/static/meta.json", "/v1/ensemble", "/data/ncep_gefs05/static/meta.json"),
            http.requests.map { it.first },
        )
        val full = analysis.days.filter { !it.isPartial }
        assertTrue(full.size >= 14, "the far days must have values too")
        for (day in analysis.report.days.filter { !it.isPartial }) assertEquals(31, day.cloudCover?.count, "day ${day.dayNumber}")
        for (day in full) {
            assertNotNull(day.high, "day ${day.dayNumber}")
            assertNotNull(day.low, "day ${day.dayNumber}")
            assertNotNull(day.rainChance, "day ${day.dayNumber}")
        }
    }

    /**
     * Twelve requests: the six below and the same three for the GEM and the ICON ensemble. They run at the same time,
     * so the order of the requests is not checked.
     */
    @Test fun testLiveSeveralModelsAreComparedWithTheMainOne() = runTest {
        live()
        val http = CountingClient(UrlConnectionHttpClient(timeoutMillis = 60_000))
        val service = LongRangeForecastService(
            repository = CachedEnsembleForecastRepository(OpenMeteoEnsembleProvider(http)), elevations = null,
            secondModel = CachedEnsembleForecastRepository(OpenMeteoECMWFProvider(http)),
            comparisonModels = OpenMeteoComparisonModel.all.map { CachedEnsembleForecastRepository(OpenMeteoComparisonProvider(it, http)) },
        )
        val analysis = service.analysis(MockWeatherData.istanbul)

        println("LIVE: requests ${http.requests.map { "${it.first} ${it.second} B" }.sorted()}")
        for ((model, comparison) in analysis.report.otherModels.zip(analysis.report.otherComparisons)) {
            println("LIVE: ${model.model} run ${model.run.identifier}, members ${model.members}, days ${comparison.days.map { it.dayNumber }}")
            for (day in comparison.days) {
                println("LIVE: ${model.model} day ${day.dayNumber} high diff ${one(day.highDifference, "%+.1f")} rain ${day.mainRainChance ?: "-"}% / ${day.secondRainChance ?: "-"}%")
            }
        }
        val reliability = analysis.summary.section(LongRangeSummary.Section.Kind.RELIABILITY)?.text ?: ""
        println("LIVE: reliability $reliability")
        println("LIVE: sources ${analysis.summary.section(LongRangeSummary.Section.Kind.SOURCES)?.text ?: ""}")

        assertEquals(listOf(ForecastModelID.GEM_ENSEMBLE, ForecastModelID.ICON), analysis.report.otherModels.map { it.model })
        assertEquals(listOf(21, 40), analysis.report.otherModels.map { it.members })
        assertTrue(analysis.report.otherComparisons[0].days.size >= 10, "GEM reaches about 15 days")
        assertTrue(analysis.report.otherComparisons[1].days.size >= 4, "ICON reaches 7.5 days")
        assertEquals(
            listOf(
                "/data/cmc_gem_geps/static/meta.json", "/data/cmc_gem_geps/static/meta.json",
                "/data/dwd_icon_global_eps_native/static/meta.json", "/data/dwd_icon_global_eps_native/static/meta.json",
                "/data/ecmwf_ifs025/static/meta.json", "/data/ecmwf_ifs025/static/meta.json",
                "/data/ncep_gefs05/static/meta.json", "/data/ncep_gefs05/static/meta.json",
                "/v1/ensemble", "/v1/ensemble", "/v1/ensemble", "/v1/ensemble",
            ),
            http.requests.map { it.first }.sorted(),
        )
        assertTrue(reliability.contains("dört modele dayanıyor"), reliability)
    }

    /** Six requests: the three above, then status, the 16-day answer and status of the ECMWF snow source. */
    @Test fun testLiveSnowFromTheEcmwfEnsemble() = runTest {
        live()
        val http = CountingClient(UrlConnectionHttpClient(timeoutMillis = 60_000))
        val service = LongRangeForecastService(
            repository = CachedEnsembleForecastRepository(OpenMeteoEnsembleProvider(http)), elevations = null,
            secondModel = CachedEnsembleForecastRepository(OpenMeteoECMWFProvider(http)),
        )
        val analysis = service.analysis(MockWeatherData.istanbul)

        println("LIVE: requests ${http.requests.map { "${it.first} ${it.second} B" }}")
        val source = analysis.report.secondModel
        println("LIVE: snow run ${source?.run?.identifier ?: "-"}, members ${source?.members ?: 0}")
        for (day in analysis.days) {
            println("LIVE: day ${day.dayNumber} snow=${day.snowChance ?: "-"}% depth=${one(day.snowDepthCm, "%.0f")} cm")
        }
        for (day in analysis.report.comparison?.days ?: emptyList()) {
            println("LIVE: compare day ${day.dayNumber} high GEFS ${one(day.mainHigh)} ECMWF ${one(day.secondHigh)} diff ${one(day.highDifference, "%+.1f")} " +
                "rain ${day.mainRainChance ?: "-"}% / ${day.secondRainChance ?: "-"}%")
        }
        val reliability = analysis.summary.section(LongRangeSummary.Section.Kind.RELIABILITY)?.text ?: ""
        println("LIVE: reliability $reliability")

        assertNotNull(analysis.report.comparison, "the two models share whole days")
        assertTrue((analysis.report.comparison?.days?.size ?: 0) >= 10)
        assertEquals(ForecastModelID.ECMWF_ENSEMBLE, source?.model)
        assertEquals(51, source?.members)
        assertEquals(
            listOf(
                "/data/ncep_gefs05/static/meta.json", "/v1/ensemble", "/data/ncep_gefs05/static/meta.json",
                "/data/ecmwf_ifs025/static/meta.json", "/v1/ensemble", "/data/ecmwf_ifs025/static/meta.json",
            ),
            http.requests.map { it.first },
        )
        val withSnow = analysis.days.filter { it.snowChance != null }
        assertTrue(withSnow.size >= 13, "the model reaches about 14.5 days")
        assertTrue(reliability.contains("iki modele dayanıyor"), reliability)
    }
}
