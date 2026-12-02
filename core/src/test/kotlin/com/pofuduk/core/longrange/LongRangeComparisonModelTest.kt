package com.pofuduk.core.longrange

import com.pofuduk.core.longrange.LongRangeFixtures as F
import com.pofuduk.core.longrange.OpenMeteoAnswers.ok
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.provider.HttpResponse
import kotlinx.coroutines.test.runTest
import java.net.URI
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The models that only take part in the comparison (GEM of Canada, ICON of the Deutscher Wetterdienst) through
 * Open-Meteo: their answers read into six-hour windows of precipitation and temperature extremes, and the provider
 * (iOS `OpenMeteoComparisonModelTests`).
 */
class OpenMeteoComparisonModelTest {
    private val run = ForecastRun(F.utc(2026, 12, 2))
    private val now = F.utc(2026, 12, 2, 14)
    private val models = listOf(OpenMeteoComparisonModel.GEM, OpenMeteoComparisonModel.ICON)

    private fun read(model: OpenMeteoComparisonModel, data: String, horizonHours: Int = 24): EnsembleForecast =
        model.forecast(data, run, F.istanbul, horizonHours, now)

    /** An answer in the real format (checked against answers of 2026-12-02). `values(variable, member, hourIndex)`; null = null. */
    private fun answer(
        model: OpenMeteoComparisonModel, hours: Int = 24, start: Instant = F.utc(2026, 12, 2), offset: Int = 0,
        units: Map<String, String> = emptyMap(), skipHour: Int? = null, values: (String, Int, Int) -> Double?,
    ): String = OpenMeteoAnswers.answer(
        members = model.memberCount, hours = hours, start = start, offset = offset, units = units, skipHour = skipHour,
        names = OpenMeteoComparisonModel.units, values = values,
    )

    /** Mild and showery: 8 °C, 1 mm of precipitation an hour. */
    private fun showery(name: String, member: Int, hour: Int): Double? = when (name) {
        "temperature_2m" -> 8.0
        "precipitation" -> 1.0
        else -> null
    }

    // What each model is

    @Test fun testGemIsTheCanadianEnsembleOfTwentyOneMembersAtAQuarterDegree() {
        val gem = OpenMeteoComparisonModel.GEM
        assertEquals(ForecastModelID.GEM_ENSEMBLE, gem.id)
        assertEquals("cmc_gem_geps", gem.modelName)
        assertEquals(21, gem.memberCount)
        assertEquals(20, gem.members.last())
        assertEquals(0.25, gem.gridSpacing)
        assertEquals(384, gem.maxHorizonHours)
        assertEquals(ForecastModelID.GEM_ENSEMBLE, gem.descriptor.id)
        assertTrue(gem.attribution.contains("Data Source: Environment and Climate Change Canada"))
        assertTrue(gem.attribution.contains("onaylamaz"), "no endorsement")
        assertEquals(
            Coordinate(latitude = 41.0, longitude = 29.0), gem.gridPoint(F.istanbul),
            "the answer of 2026-12-02 for 41.01 N 28.98 E named the point 41.0 N 29.0 E",
        )
    }

    @Test fun testIconIsTheGlobalEnsembleOnItsOwnGridWithAStatusFile() {
        val icon = OpenMeteoComparisonModel.ICON
        assertEquals(ForecastModelID.ICON, icon.id)
        // The seamless and the regridded names have no status file: the run could not be checked.
        assertEquals("dwd_icon_global_eps_native", icon.modelName)
        assertEquals(40, icon.memberCount)
        assertEquals(39, icon.members.last())
        assertEquals(180, icon.maxHorizonHours, "7.5 days")
        assertEquals(ForecastModelID.ICON, icon.descriptor.id)
        assertTrue(icon.attribution.contains("Source: Deutscher Wetterdienst"))
        assertTrue(icon.attribution.contains("Based on data from Deutscher Wetterdienst"), "the values are processed")
        assertTrue(icon.attribution.contains("onaylamaz"), "no endorsement")
    }

    // Reading the answer

    @Test fun testTheAnswerIsReadIntoSixHourWindowsOfRainAndTemperatureExtremes() {
        for (model in models) {
            // The temperature rises one degree an hour; 1 mm of rain an hour.
            val forecast = read(model, answer(model) { name, _, hour -> if (name == "temperature_2m") hour.toDouble() else 1.0 })

            assertEquals(model.id, forecast.model, model.modelName)
            assertEquals(ForecastProvenance.OPEN_METEO, forecast.provenance)
            assertEquals(model.memberCount, forecast.expectedMembers)
            assertEquals(model.gridSpacing, forecast.gridSpacingDegrees)
            assertEquals(24, forecast.horizonHours)
            assertEquals(36.0, forecast.modelElevation)
            for (variable in listOf(ForecastVariable.PRECIPITATION, ForecastVariable.TEMPERATURE_2M_MAX, ForecastVariable.TEMPERATURE_2M_MIN)) {
                assertEquals(4, forecast.series[variable]?.size, "$variable")
                assertEquals(model.memberCount, forecast.series[variable]?.get(0)?.values?.size, "$variable")
            }
            val rain = assertNotNull(forecast.series[ForecastVariable.PRECIPITATION]?.get(1))
            assertEquals(6.0, assertNotNull(rain.values[3]), 1e-9)
            assertEquals(F.utc(2026, 12, 2, 6), rain.windowStart)
            assertEquals(F.utc(2026, 12, 2, 12), rain.validTime)
            // The extremes of a window take seven hours, to include its start (like the main model's): the window
            // ending at 12.00 has the hours 06 to 12.
            val high = assertNotNull(forecast.series[ForecastVariable.TEMPERATURE_2M_MAX]?.get(1))
            assertEquals(12.0, assertNotNull(high.values[3]), 1e-9)
            assertEquals(6.0, assertNotNull(forecast.series[ForecastVariable.TEMPERATURE_2M_MIN]?.get(1)?.values?.get(3)), 1e-9)
            assertEquals(F.utc(2026, 12, 2, 6), high.windowStart)
            // Nothing else is delivered, and nothing else is made up (no snow, wind, pressure, humidity).
            val delivered = listOf(ForecastVariable.PRECIPITATION, ForecastVariable.TEMPERATURE_2M_MAX, ForecastVariable.TEMPERATURE_2M_MIN)
            for (variable in ForecastVariable.entries.filter { it !in delivered }) {
                assertEquals(0, forecast.series[variable]?.size, "$variable")
            }
        }
    }

    @Test fun testTinyNegativeSumsFromInterpolationAreDryButARealNegativeIsRefused() {
        for (model in models) {
            // Interpolating 3-hourly totals may leave a hair below zero (as in the ECMWF answers).
            val hair = read(model, answer(model) { name, member, hour ->
                if (name == "precipitation") (if (hour in 1..6) -0.1 else 0.0) else showery(name, member, hour)
            })
            assertEquals(0.0, hair.series[ForecastVariable.PRECIPITATION]?.get(0)?.values?.get(0), "-0.6 mm is noise, not rain")
            assertFailsWith<LongRangeError> {
                read(model, answer(model) { name, member, hour -> if (name == "precipitation") -5.0 else showery(name, member, hour) })
            }
        }
    }

    /** A missing hour makes a missing window for that member, never a zero or a shorter window. */
    @Test fun testAGapMakesAMissingWindowForThatMemberOnly() {
        for (model in models) {
            val forecast = read(model, answer(model) { name, member, hour ->
                if (name == "precipitation" && member == 7 && hour == 3) null else showery(name, member, hour)
            })
            assertNull(forecast.series[ForecastVariable.PRECIPITATION]?.get(0)?.values?.get(7))
            assertEquals(model.memberCount - 1, forecast.series[ForecastVariable.PRECIPITATION]?.get(0)?.values?.size)
            assertEquals(model.memberCount, forecast.series[ForecastVariable.PRECIPITATION]?.get(1)?.values?.size, "the next window is whole")
            // The temperature of that member is its own: a gap in the rain doesn't take it away.
            assertEquals(8.0, forecast.series[ForecastVariable.TEMPERATURE_2M_MAX]?.get(0)?.values?.get(7))
        }
    }

    @Test fun testHoursTheModelDoesNotReachAreNoDataAndAreNotZero() {
        for (model in models) {
            // The answer ends after 16 hours.
            val forecast = read(model, answer(model, hours = 16, values = ::showery))
            assertEquals(model.memberCount, forecast.series[ForecastVariable.PRECIPITATION]?.get(1)?.values?.size)
            assertEquals(0, forecast.series[ForecastVariable.PRECIPITATION]?.get(2)?.values?.size, "the window ending at 18.00 is not in the answer")
        }
    }

    // Refusals

    @Test fun testAnAnswerInOtherUnitsOrTimesIsRefused() {
        for (model in models) {
            assertFailsWith<LongRangeError> { read(model, answer(model, units = mapOf("precipitation" to "inch"), values = ::showery)) }
            assertFailsWith<LongRangeError> { read(model, answer(model, units = mapOf("temperature_2m" to "°F"), values = ::showery)) }
            assertFailsWith<LongRangeError>("local times are not read as UTC") { read(model, answer(model, offset = 10_800, values = ::showery)) }
            assertFailsWith<LongRangeError>("hours must follow each other") { read(model, answer(model, skipHour = 5, values = ::showery)) }
            assertFailsWith<LongRangeError> { read(model, "<html>too many requests</html>") }
            assertFailsWith<LongRangeError> { read(model, """{"error":true,"reason":"Cannot initialize"}""") }
        }
    }

    @Test fun testImplausibleTemperaturesAreRefused() {
        for (model in models) {
            assertFailsWith<LongRangeError>("kelvin read as degrees") {
                read(model, answer(model) { name, member, hour -> if (name == "temperature_2m") 300.0 else showery(name, member, hour) })
            }
        }
    }

    @Test fun testAnAnswerWithoutTheHoursOfThisRunIsRefused() {
        val earlier = ForecastRun(F.utc(2026, 11, 20))
        for (model in models) {
            assertFailsWith<LongRangeError> { model.forecast(answer(model, values = ::showery), earlier, F.istanbul, 24, now) }
        }
    }

    // Request

    @Test fun testTheRequestAsksForTheModelsMembersTemperatureAndPrecipitationOnly() {
        for (model in models) {
            val url = model.url(F.istanbul, 16)
            assertTrue(url.startsWith("https://ensemble-api.open-meteo.com/v1/ensemble?"), url)
            assertTrue(url.contains("latitude=41.01&longitude=28.98"), url)
            assertTrue(url.contains("models=${model.modelName}"), url)
            assertTrue(url.contains("temperature_2m") && url.contains("precipitation"))
            assertFalse(url.contains("snow") || url.contains("wind") || url.contains("pressure"), "two variables keep it one request")
            assertTrue(url.contains("forecast_days=${model.maxForecastDays}"), "never longer than the model: $url")
            assertTrue(model.url(F.istanbul, 0).contains("forecast_days=1"))
        }
        assertEquals(16, OpenMeteoComparisonModel.GEM.maxForecastDays)
        assertEquals(8, OpenMeteoComparisonModel.ICON.maxForecastDays, "7.5 days")
    }

    // The provider

    /** Serves the status file and the model's whole answer from 2 December; `statusFile` may change between the two status requests. */
    private fun server(model: OpenMeteoComparisonModel, days: Int, statusFile: (Int) -> HttpResponse): RoutedHttpClient =
        OpenMeteoAnswers.server(answer(model, hours = days * 24, start = F.utc(2026, 12, 2), values = ::showery), statusFile)

    @Test fun testTheRunComesFromTheModelsOwnStatusFile() = runTest {
        // The run of 2 December 00.00 UTC.
        val meta = OpenMeteoAnswers.metaFile(1_796_169_600)
        for (model in models) {
            val http = server(model, 8) { ok(meta) }
            val selection = OpenMeteoComparisonProvider(model, http).latestRun(384, now)
            assertEquals("2026120200", selection.run.identifier)
            assertEquals("/data/${model.modelName}/static/meta.json", URI(http.requests.last()).path)
        }
    }

    @Test fun testTheForecastIsFetchedForTheRunAndCheckedAgainstTheStatusFile() = runTest {
        val meta = OpenMeteoAnswers.metaFile(1_796_169_600)
        // GEM: 16 days, the last window (hour 384) is not in the answer. ICON: 8 days, 180 hours = 30 windows.
        for ((model, expected) in listOf(OpenMeteoComparisonModel.GEM to Triple(64, 16, 62), OpenMeteoComparisonModel.ICON to Triple(30, 8, 29))) {
            val (steps, days, full) = expected
            val http = server(model, days) { ok(meta) }
            val provider = OpenMeteoComparisonProvider(model, http)
            val selection = provider.latestRun(384, now)
            val forecast = provider.forecast(F.istanbul, selection, 384, now)

            assertEquals(model.id, forecast.model)
            assertEquals(steps * 6, forecast.horizonHours, model.modelName)
            assertEquals(steps, forecast.series[ForecastVariable.PRECIPITATION]?.size, model.modelName)
            assertEquals(F.utc(2026, 12, 2, 6), forecast.series[ForecastVariable.PRECIPITATION]?.first()?.validTime)
            assertEquals(model.memberCount, forecast.series[ForecastVariable.PRECIPITATION]?.get(full)?.values?.size, model.modelName)
            assertEquals(
                listOf("/data/${model.modelName}/static/meta.json", "/v1/ensemble", "/data/${model.modelName}/static/meta.json"),
                http.requests.map { URI(it).path },
            )
            assertTrue(http.requests[1].contains("forecast_days=$days"), http.requests[1])
        }
    }

    @Test fun testARunThatChangesBetweenTheRequestsIsNotTrusted() = runTest {
        val first = OpenMeteoAnswers.metaFile(1_796_169_600)
        val newer = OpenMeteoAnswers.metaFile(1_796_212_800)
        for (model in models) {
            val http = server(model, 8) { call -> ok(if (call == 1) first else newer) }
            val provider = OpenMeteoComparisonProvider(model, http)
            val selection = provider.latestRun(384, now)
            try {
                provider.forecast(F.istanbul, selection, 384, now)
                fail("expected an error: ${model.modelName}")
            } catch (e: LongRangeError) {
                assertEquals(LongRangeError.Network, e)
            }
        }
    }

    @Test fun testRefusalsOfTheServiceAreTold() = runTest {
        suspend fun fetch(response: HttpResponse): LongRangeError? = try {
            OpenMeteoComparisonProvider(OpenMeteoComparisonModel.ICON, RoutedHttpClient { response }).latestRun(384, now)
            null
        } catch (e: LongRangeError) {
            e
        }
        assertEquals(LongRangeError.RateLimited, fetch(HttpResponse(ByteArray(0), 429)))
        assertEquals(LongRangeError.Network, fetch(HttpResponse(ByteArray(0), 500)))
    }

    // In the analysis

    @Test fun testTheEngineReadsTheirHighsLowsAndRain() {
        for (model in models) {
            // 48 hours of answer: the last window of the day needs the hours up to midnight.
            val report = EnsembleAnalysisEngine().analyze(read(model, answer(model, hours = 48, values = ::showery)), timeZone = F.istanbulZone, now = now)
            val day = assertNotNull(report.days.firstOrNull())
            assertEquals(8.0, assertNotNull(day.maximumTemperature).median, 1e-9)
            assertEquals(8.0, assertNotNull(day.minimumTemperature).median, 1e-9)
            assertEquals(100, day.precipitation?.significantProbability)
            assertNull(day.snow, "they bring no snow information")
        }
    }
}
