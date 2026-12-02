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
        println("LIVE: sections ${analysis.summary.sections.map { it.kind }}")

        assertEquals(ForecastProvenance.OPEN_METEO, analysis.report.provenance)
        assertEquals(31, analysis.memberNumbers.size)
        assertEquals(
            listOf("/data/ncep_gefs05/static/meta.json", "/v1/ensemble", "/data/ncep_gefs05/static/meta.json"),
            http.requests.map { it.first },
        )
        val full = analysis.days.filter { !it.isPartial }
        assertTrue(full.size >= 14, "the far days must have values too")
        for (day in full) {
            assertNotNull(day.high, "day ${day.dayNumber}")
            assertNotNull(day.low, "day ${day.dayNumber}")
            assertNotNull(day.rainChance, "day ${day.dayNumber}")
        }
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
