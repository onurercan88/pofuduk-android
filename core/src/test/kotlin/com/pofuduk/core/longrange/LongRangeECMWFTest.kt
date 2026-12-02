package com.pofuduk.core.longrange

import com.pofuduk.core.longrange.LongRangeFixtures as F
import com.pofuduk.core.longrange.OpenMeteoAnswers.ok
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.provider.HttpResponse
import kotlinx.coroutines.test.runTest
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** Snow from the ECMWF ensemble through Open-Meteo: its answer read into six-hour windows, and the provider (iOS `OpenMeteoECMWFTests`). */
class OpenMeteoECMWFTest {
    private val run = ForecastRun(F.utc(2026, 12, 2))
    private val now = F.utc(2026, 12, 2, 8)

    private fun read(data: String, horizonHours: Int = 24): EnsembleForecast =
        OpenMeteoECMWF.forecast(data, run, F.istanbul, horizonHours, now)

    private fun answer(
        members: Int = 51, hours: Int = 24, start: java.time.Instant = F.utc(2026, 12, 2), offset: Int = 0,
        units: Map<String, String> = emptyMap(), skipHour: Int? = null, values: (String, Int, Int) -> Double?,
    ): String = OpenMeteoAnswers.answer(
        members = members, hours = hours, start = start, offset = offset, units = units, skipHour = skipHour,
        names = OpenMeteoECMWF.units, latitude = 40.0, longitude = 41.25, elevation = 1924.0, values = values,
    )

    /** Cold and wet: -2 °C, 1 mm of precipitation an hour, all of it snow (0.7 cm of snow are 1 mm of water), 10 cm on the ground. */
    private fun snowy(name: String, member: Int, hour: Int): Double? = when (name) {
        "temperature_2m" -> -2.0
        "precipitation" -> 1.0
        "snowfall" -> 0.7
        "snow_depth" -> 0.1
        else -> null
    }

    private fun EnsembleForecast.step(variable: ForecastVariable, index: Int): EnsembleStep = series.getValue(variable)[index]

    // Reading the answer

    @Test fun testTheAnswerIsReadIntoSixHourWindowsWithTheShareThatIsSnow() {
        // 1 mm an hour, half of it snow: 0.35 cm of snow an hour are 0.5 mm of water. Snow depth grows 1 cm an hour.
        val forecast = read(answer { name, _, hour ->
            when (name) {
                "temperature_2m" -> hour.toDouble()
                "precipitation" -> 1.0
                "snowfall" -> 0.35
                "snow_depth" -> hour.toDouble() / 100
                else -> null
            }
        })

        assertEquals(ForecastModelID.ECMWF_ENSEMBLE, forecast.model)
        assertEquals(ForecastProvenance.OPEN_METEO, forecast.provenance)
        assertEquals(51, forecast.expectedMembers)
        assertEquals(0.25, forecast.gridSpacingDegrees)
        assertEquals(24, forecast.horizonHours)
        assertEquals(1924.0, forecast.modelElevation)
        for (variable in listOf(ForecastVariable.PRECIPITATION, ForecastVariable.SNOW_FRACTION, ForecastVariable.SNOW_DEPTH)) {
            assertEquals(4, forecast.series[variable]?.size, "$variable")
            assertEquals(51, forecast.series[variable]?.get(0)?.values?.size, "$variable")
        }
        val rain = forecast.step(ForecastVariable.PRECIPITATION, 1)
        assertEquals(6.0, assertNotNull(rain.values[3]), 1e-9)
        assertEquals(F.utc(2026, 12, 2, 6), rain.windowStart)
        assertEquals(F.utc(2026, 12, 2, 12), rain.validTime)
        assertEquals(0.5, assertNotNull(forecast.step(ForecastVariable.SNOW_FRACTION, 1).values[3]), 1e-9)
        val depth = forecast.step(ForecastVariable.SNOW_DEPTH, 1)
        assertEquals(0.12, assertNotNull(depth.values[3]), 1e-9, "the depth at 12.00, an instant")
        assertNull(depth.windowStart)
        // The extremes of a window take seven hours, to include its start (like the main model's): the window
        // ending at 12.00 has the hours 06 to 12.
        val temperatureWindow = forecast.step(ForecastVariable.TEMPERATURE_2M_MAX, 1)
        assertEquals(12.0, assertNotNull(temperatureWindow.values[3]), 1e-9)
        assertEquals(6.0, assertNotNull(forecast.step(ForecastVariable.TEMPERATURE_2M_MIN, 1).values[3]), 1e-9)
        assertEquals(F.utc(2026, 12, 2, 6), temperatureWindow.windowStart)
        // Nothing else is delivered, and nothing else is made up.
        val delivered = listOf(
            ForecastVariable.PRECIPITATION, ForecastVariable.SNOW_FRACTION, ForecastVariable.SNOW_DEPTH,
            ForecastVariable.TEMPERATURE_2M_MAX, ForecastVariable.TEMPERATURE_2M_MIN,
        )
        for (variable in ForecastVariable.entries.filter { it !in delivered }) {
            assertEquals(0, forecast.series[variable]?.size, "$variable")
        }
    }

    @Test fun testTheShareIsNeverMoreThanAllOfItAndADryWindowHasNone() {
        // More snow than precipitation (the model's rounding): all of it. Then a dry window with a hair of noise.
        val forecast = read(answer { name, _, hour ->
            when (name) {
                "precipitation" -> if (hour <= 6) 1.0 else (if (hour == 8) -0.03 else 0.0)
                "snowfall" -> if (hour <= 6) 2.0 else (if (hour == 8) -0.02 else 0.0)
                "snow_depth" -> 0.1
                else -> null
            }
        })
        assertEquals(1.0, forecast.step(ForecastVariable.SNOW_FRACTION, 0).values[0])
        assertEquals(0.0, forecast.step(ForecastVariable.PRECIPITATION, 1).values[0], "-0.03 mm is interpolation noise, not rain")
        assertEquals(0.0, forecast.step(ForecastVariable.SNOW_FRACTION, 1).values[0])

        // Six hours of -0.1 mm, as the real answer of 2026-12-02 has them (member 19, 13 December): -0.6 mm.
        val stretch = read(answer { name, member, hour ->
            when (name) {
                "precipitation" -> if (hour in 1..6) -0.1 else 0.0
                "snowfall" -> 0.0
                else -> snowy(name, member, hour)
            }
        })
        assertEquals(0.0, stretch.step(ForecastVariable.PRECIPITATION, 0).values[0])
        assertEquals(0.0, stretch.step(ForecastVariable.SNOW_FRACTION, 0).values[0])
    }

    @Test fun testTinyNegativeDepthIsZeroButARealNegativeIsRefused() {
        val tiny = read(answer { name, member, hour -> if (name == "snow_depth") -0.004 else snowy(name, member, hour) })
        assertEquals(0.0, tiny.step(ForecastVariable.SNOW_DEPTH, 0).values[0])
        assertFailsWith<LongRangeError> { read(answer { name, member, hour -> if (name == "snow_depth") -0.5 else snowy(name, member, hour) }) }
    }

    /** A missing hour makes a missing window for that member, never a zero or a shorter window. */
    @Test fun testAGapMakesAMissingWindowForThatMemberOnly() {
        val forecast = read(answer { name, member, hour ->
            if (name == "precipitation" && member == 7 && hour == 3) null else snowy(name, member, hour)
        })
        for (variable in listOf(ForecastVariable.PRECIPITATION, ForecastVariable.SNOW_FRACTION, ForecastVariable.SNOW_DEPTH)) {
            assertNull(forecast.step(variable, 0).values[7], "$variable")
            assertEquals(50, forecast.step(variable, 0).values.size, "$variable")
            assertEquals(51, forecast.step(variable, 1).values.size, "the next window is whole: $variable")
        }
        // The temperature of that member is its own: a gap in the rain doesn't take it away.
        assertEquals(-2.0, forecast.step(ForecastVariable.TEMPERATURE_2M_MAX, 0).values[7])
    }

    @Test fun testHoursTheModelDoesNotReachAreNoDataAndAreNotZero() {
        // The answer ends after 16 hours (the real one ends after about 14.5 days).
        val forecast = read(answer(hours = 16, values = ::snowy))
        assertEquals(51, forecast.step(ForecastVariable.PRECIPITATION, 1).values.size)
        assertEquals(0, forecast.step(ForecastVariable.PRECIPITATION, 2).values.size, "the window ending at 18.00 is not in the answer")
        assertEquals(0, forecast.step(ForecastVariable.SNOW_DEPTH, 2).values.size)
    }

    // Refusals

    @Test fun testAnAnswerInOtherUnitsOrTimesIsRefused() {
        assertFailsWith<LongRangeError>("snow in water would be 1.4 times too little") { read(answer(units = mapOf("snowfall" to "mm"), values = ::snowy)) }
        assertFailsWith<LongRangeError> { read(answer(units = mapOf("snow_depth" to "cm"), values = ::snowy)) }
        assertFailsWith<LongRangeError> { read(answer(units = mapOf("precipitation" to "inch"), values = ::snowy)) }
        assertFailsWith<LongRangeError> { read(answer(units = mapOf("temperature_2m" to "°F"), values = ::snowy)) }
        assertFailsWith<LongRangeError>("local times are not read as UTC") { read(answer(offset = 10_800, values = ::snowy)) }
        assertFailsWith<LongRangeError>("hours must follow each other") { read(answer(skipHour = 5, values = ::snowy)) }
        assertFailsWith<LongRangeError> { read("<html>too many requests</html>") }
        assertFailsWith<LongRangeError> { read("""{"error":true,"reason":"Cannot initialize"}""") }
    }

    @Test fun testImplausibleValuesAreRefused() {
        assertFailsWith<LongRangeError> { read(answer { name, member, hour -> if (name == "precipitation") -5.0 else snowy(name, member, hour) }) }
        assertFailsWith<LongRangeError>("20 m of snow is a wrong unit") {
            read(answer { name, member, hour -> if (name == "snow_depth") 20.0 else snowy(name, member, hour) })
        }
    }

    @Test fun testAnAnswerWithoutTheHoursOfThisRunIsRefused() {
        val earlier = ForecastRun(F.utc(2026, 11, 20))
        assertFailsWith<LongRangeError> { OpenMeteoECMWF.forecast(answer(values = ::snowy), earlier, F.istanbul, 24, now) }
    }

    // Request

    @Test fun testTheRequestAsksForTheIfsMembersPrecipitationSnowfallAndDepth() {
        val url = OpenMeteoECMWF.url(F.istanbul, 16)
        assertTrue(url.startsWith("https://ensemble-api.open-meteo.com/v1/ensemble?"), url)
        assertTrue(url.contains("latitude=41.01&longitude=28.98"), url)
        assertTrue(url.contains("models=ecmwf_ifs025"))
        assertTrue(url.contains("forecast_days=16"))
        for (name in listOf("precipitation", "snowfall", "snow_depth")) assertTrue(url.contains(name), name)
        assertTrue(url.contains("temperature_2m"), "for the comparison with the main model")
        assertFalse(url.contains("wind") || url.contains("pressure"), "four variables keep it one request, not several")
        assertTrue(OpenMeteoECMWF.url(F.istanbul, 99).contains("forecast_days=16"))
        assertTrue(OpenMeteoECMWF.url(F.istanbul, 0).contains("forecast_days=1"))
    }

    @Test fun testPlacesShareTheCellsOfTheQuarterDegreeGrid() {
        // The answer of 2026-12-02 for 39.90 N 41.27 E named the point 40.00 N 41.25 E.
        assertEquals(Coordinate(40.0, 41.25), OpenMeteoECMWF.gridPoint(Coordinate(39.90, 41.27)))
        assertEquals(Coordinate(41.0, 29.0), OpenMeteoECMWFProvider(RoutedHttpClient { ok("") }).gridPoint(F.istanbul))
    }

    // The provider

    /** Serves the status file and a 16-day answer from 1 December; `statusFile` may change between the two status requests. */
    private fun server(statusFile: (Int) -> HttpResponse): RoutedHttpClient =
        OpenMeteoAnswers.server(answer(hours = 16 * 24, start = F.utc(2026, 12, 1), values = ::snowy), statusFile)

    @Test fun testTheRunComesFromTheIfsStatusFile() = runTest {
        val http = server { ok(OpenMeteoFixtures.meta) }
        val selection = OpenMeteoECMWFProvider(http).latestRun(384, now)
        assertEquals("2026120106", selection.run.identifier)
        assertTrue(http.requests.last().endsWith("/data/ecmwf_ifs025/static/meta.json"))
    }

    @Test fun testTheForecastIsFetchedForTheRunAndCheckedAgainstTheStatusFile() = runTest {
        val http = server { ok(OpenMeteoFixtures.meta) }
        val provider = OpenMeteoECMWFProvider(http)
        val at = F.utc(2026, 12, 1, 19)
        val selection = provider.latestRun(384, at)
        val forecast = provider.forecast(F.istanbul, selection, 384, at)

        assertEquals(ForecastModelID.ECMWF_ENSEMBLE, forecast.model)
        assertEquals(360, forecast.horizonHours, "the model reaches 15 days, not 16")
        assertEquals(60, forecast.series[ForecastVariable.PRECIPITATION]?.size)
        assertEquals(F.utc(2026, 12, 1, 12), forecast.series[ForecastVariable.PRECIPITATION]?.first()?.validTime)
        assertEquals(
            listOf("/data/ecmwf_ifs025/static/meta.json", "/v1/ensemble", "/data/ecmwf_ifs025/static/meta.json"),
            http.requests.map { URI(it).path },
        )
        assertTrue(http.requests[1].contains("forecast_days=16"))
    }

    @Test fun testARunThatChangesBetweenTheRequestsIsNotTrusted() = runTest {
        val newer = OpenMeteoAnswers.metaFile(1_796_126_400)
        val http = server { call -> ok(if (call == 1) OpenMeteoFixtures.meta else newer) }
        val provider = OpenMeteoECMWFProvider(http)
        val at = F.utc(2026, 12, 1, 19)
        val selection = provider.latestRun(384, at)
        try {
            provider.forecast(F.istanbul, selection, 384, at)
            fail("expected an error")
        } catch (e: LongRangeError) {
            assertEquals(LongRangeError.Network, e)
        }
    }

    @Test fun testRefusalsOfTheServiceAreTold() = runTest {
        suspend fun fetch(response: HttpResponse): LongRangeError? = try {
            OpenMeteoECMWFProvider(RoutedHttpClient { response }).latestRun(384, now)
            null
        } catch (e: LongRangeError) {
            e
        }
        assertEquals(LongRangeError.RateLimited, fetch(HttpResponse(ByteArray(0), 429)))
        assertEquals(LongRangeError.Network, fetch(HttpResponse(ByteArray(0), 500)))
    }

    // In the analysis

    @Test fun testTheEngineCountsSnowyMembersFromTheirOwnPrecipitation() {
        // 48 hours of answer: the last window of the day needs the hours up to midnight.
        val cold = EnsembleAnalysisEngine().analyze(read(answer(hours = 48, values = ::snowy)), timeZone = F.istanbulZone, now = now)
        val day = assertNotNull(cold.days.firstOrNull())
        val snow = assertNotNull(day.snow)
        assertEquals(100, snow.probability)
        assertEquals(51, snow.validMembers)
        assertEquals(0.1, assertNotNull(snow.depth).median, 1e-9)
        assertEquals(assertNotNull(snow.precipitationMedian), snow.fall.median, 1e-9, "all of it is snow")
        assertEquals(-2.0, assertNotNull(day.maximumTemperature).median, 1e-9)
        assertEquals(-2.0, assertNotNull(day.minimumTemperature).median, 1e-9)

        // The same precipitation as rain: no snow, and the report still has the day.
        val mild = EnsembleAnalysisEngine().analyze(
            read(answer(hours = 48) { name, member, hour -> if (name == "snowfall") 0.0 else snowy(name, member, hour) }),
            timeZone = F.istanbulZone, now = now,
        )
        assertEquals(0, assertNotNull(mild.days.firstOrNull()?.snow).probability)
        assertEquals(100, assertNotNull(mild.days.firstOrNull()?.precipitation).wetProbability)
    }
}
