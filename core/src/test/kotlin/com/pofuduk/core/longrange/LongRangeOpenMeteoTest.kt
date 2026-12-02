package com.pofuduk.core.longrange

import com.pofuduk.core.longrange.LongRangeFixtures as F
import com.pofuduk.core.longrange.OpenMeteoAnswers.ok
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.provider.HttpResponse
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.net.URI
import java.time.Instant
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** Open-Meteo's ensemble API as the main source: its answer read into our six-hour windows (iOS `OpenMeteoEnsembleTests`). */
class OpenMeteoEnsembleTest {
    private val run = ForecastRun(F.utc(2026, 12, 1))
    private val now = F.utc(2026, 12, 1, 2)

    private fun read(data: String, run: ForecastRun? = null, horizonHours: Int = 24): EnsembleForecast =
        OpenMeteoEnsemble.forecast(data, run ?: this.run, F.istanbul, horizonHours, now)

    private fun answer(
        members: Int = 31, hours: Int = 24, offset: Int = 0, units: Map<String, String> = emptyMap(), skipHour: Int? = null,
        values: (String, Int, Int) -> Double?,
    ): String = OpenMeteoAnswers.answer(members = members, hours = hours, offset = offset, units = units, skipHour = skipHour, values = values)

    /** Plain weather: 10 degrees, 50 % humidity, 1015 hPa, a light breeze, no rain. */
    private fun calm(name: String, member: Int, hour: Int): Double? = when (name) {
        "temperature_2m" -> 10.0
        "precipitation" -> 0.0
        "wind_speed_10m" -> 18.0
        "wind_direction_10m" -> 270.0
        "relative_humidity_2m" -> 50.0
        "pressure_msl" -> 1015.0
        else -> null
    }

    private fun EnsembleForecast.step(variable: ForecastVariable, index: Int): EnsembleStep = series.getValue(variable)[index]

    // A real answer

    @Test fun testARealAnswerIsReadIntoSixHourWindows() {
        val forecast = read(OpenMeteoFixtures.realExcerpt)

        assertEquals(ForecastProvenance.OPEN_METEO, forecast.provenance)
        assertEquals(ForecastModelID.GFS_ENSEMBLE, forecast.model)
        assertEquals(Coordinate(latitude = 41.0, longitude = 29.0), forecast.gridPoint)
        assertEquals(36.0, forecast.modelElevation)
        assertEquals(31, forecast.expectedMembers)
        assertEquals(24, forecast.horizonHours)
        for (variable in ForecastVariable.entries.filter { it !in OpenMeteoEnsemble.unavailable }) {
            assertEquals(4, forecast.series[variable]?.size, "$variable")
            assertEquals(4, forecast.series[variable]?.get(0)?.values?.size, "control and three members: $variable")
        }
        // The window of the fourth step ends on 2 December 00.00, which the answer doesn't reach.
        assertEquals(0, forecast.series[ForecastVariable.PRECIPITATION]?.get(3)?.values?.size)
        assertEquals(0, forecast.series[ForecastVariable.TEMPERATURE_2M]?.get(3)?.values?.size)
        // What this source doesn't give stays empty.
        for (variable in OpenMeteoEnsemble.unavailable) assertEquals(0, forecast.series[variable]?.size, "$variable")

        // Expected values come straight from the answer's own arrays.
        val hourly = (Json.parseToJsonElement(OpenMeteoFixtures.realExcerpt) as JsonObject)["hourly"] as JsonObject
        fun array(key: String): List<Double> = (hourly[key] as JsonArray).mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }
        val rain = array("precipitation_member02")
        assertEquals(
            rain.subList(7, 13).sum(), assertNotNull(forecast.step(ForecastVariable.PRECIPITATION, 1).values[2]), 1e-9,
            "the hours 07 to 12 make the window ending at 12.00",
        )
        val temperature = array("temperature_2m")
        assertEquals(temperature.subList(6, 13).max(), assertNotNull(forecast.step(ForecastVariable.TEMPERATURE_2M_MAX, 1).values[0]), 1e-9)
        assertEquals(temperature.subList(6, 13).min(), assertNotNull(forecast.step(ForecastVariable.TEMPERATURE_2M_MIN, 1).values[0]), 1e-9)
        assertEquals(temperature[18], assertNotNull(forecast.step(ForecastVariable.TEMPERATURE_2M, 2).values[0]), 1e-9)
        assertEquals(array("pressure_msl_member03")[6], assertNotNull(forecast.step(ForecastVariable.SEA_LEVEL_PRESSURE, 0).values[3]), 1e-9)
        // Wind: 32 km/h from 36 degrees at 18.00 is 8.9 m/s towards the south-west.
        val speed = array("wind_speed_10m")[18] / 3.6
        val direction = array("wind_direction_10m")[18] * Math.PI / 180
        assertEquals(-speed * sin(direction), assertNotNull(forecast.step(ForecastVariable.WIND_U_10M, 2).values[0]), 1e-9)
        assertEquals(-speed * cos(direction), assertNotNull(forecast.step(ForecastVariable.WIND_V_10M, 2).values[0]), 1e-9)
    }

    // Conversions

    @Test fun testWindComesFromADirectionAndBlowsTheOtherWay() {
        // 36 km/h is 10 m/s.
        fun components(direction: Double): Pair<Double, Double> {
            val forecast = read(answer { name, member, hour ->
                when (name) {
                    "wind_speed_10m" -> 36.0
                    "wind_direction_10m" -> direction
                    else -> calm(name, member, hour)
                }
            })
            return assertNotNull(forecast.step(ForecastVariable.WIND_U_10M, 0).values[0]) to
                assertNotNull(forecast.step(ForecastVariable.WIND_V_10M, 0).values[0])
        }
        val north = components(0.0)
        assertEquals(0.0, north.first, 1e-9)
        assertEquals(-10.0, north.second, 1e-9, "from the north: towards the south")
        val east = components(90.0)
        assertEquals(-10.0, east.first, 1e-9)
        assertEquals(0.0, east.second, 1e-9)
        val southWest = components(225.0)
        assertEquals(10 / sqrt(2.0), southWest.first, 1e-9)
        assertEquals(10 / sqrt(2.0), southWest.second, 1e-9)
    }

    @Test fun testRainIsSummedAndTemperaturesTakeTheWindowExtremes() {
        val forecast = read(answer { name, _, hour ->
            when (name) {
                "precipitation" -> 0.5
                "temperature_2m" -> hour.toDouble()
                else -> calm(name, 0, hour)
            }
        })
        assertEquals(3.0, assertNotNull(forecast.step(ForecastVariable.PRECIPITATION, 0).values[4]), 1e-9)
        assertEquals(F.utc(2026, 12, 1), forecast.step(ForecastVariable.PRECIPITATION, 0).windowStart)
        assertEquals(F.utc(2026, 12, 1, 6), forecast.step(ForecastVariable.PRECIPITATION, 0).validTime)
        assertEquals(6.0, assertNotNull(forecast.step(ForecastVariable.TEMPERATURE_2M_MAX, 0).values[0]))
        assertEquals(0.0, assertNotNull(forecast.step(ForecastVariable.TEMPERATURE_2M_MIN, 0).values[0]))
        assertEquals(12.0, assertNotNull(forecast.step(ForecastVariable.TEMPERATURE_2M, 1).values[0]))
        assertNull(forecast.step(ForecastVariable.TEMPERATURE_2M, 1).windowStart)
    }

    @Test fun testHumidityIsCappedAtOneHundred() {
        val forecast = read(answer { name, _, hour -> if (name == "relative_humidity_2m") 100.4 else calm(name, 0, hour) })
        assertEquals(100.0, forecast.step(ForecastVariable.RELATIVE_HUMIDITY_2M, 0).values[0])
    }

    /** A missing hour makes a missing value for that member, never a zero or a shorter window. */
    @Test fun testAGapMakesAMissingValueForThatMemberOnly() {
        val forecast = read(answer { name, member, hour ->
            if (name == "precipitation" && member == 7 && hour == 3) null else calm(name, member, hour)
        })
        val rain = forecast.step(ForecastVariable.PRECIPITATION, 0)
        assertNull(rain.values[7])
        assertEquals(30, rain.values.size)
        assertEquals(31, forecast.step(ForecastVariable.PRECIPITATION, 1).values.size, "the next window is whole")
    }

    // Refusals

    @Test fun testAnAnswerInOtherUnitsOrTimesIsRefused() {
        assertFailsWith<LongRangeError> { read(answer(units = mapOf("wind_speed_10m" to "m/s"), values = ::calm)) }
        assertFailsWith<LongRangeError> { read(answer(units = mapOf("precipitation" to "inch"), values = ::calm)) }
        assertFailsWith<LongRangeError>("local times are not read as UTC") { read(answer(offset = 10_800, values = ::calm)) }
        assertFailsWith<LongRangeError>("hours must follow each other") { read(answer(skipHour = 5, values = ::calm)) }
        assertFailsWith<LongRangeError> { read("<html>too many requests</html>") }
        assertFailsWith<LongRangeError> { read("""{"error":true,"reason":"Cannot initialize"}""") }
    }

    @Test fun testImplausibleValuesAreRefused() {
        // Pascal instead of hectopascal.
        assertFailsWith<LongRangeError> { read(answer { name, member, hour -> if (name == "pressure_msl") 101_300.0 else calm(name, member, hour) }) }
        assertFailsWith<LongRangeError> { read(answer { name, member, hour -> if (name == "temperature_2m") 300.0 else calm(name, member, hour) }) }
        assertFailsWith<LongRangeError> { read(answer { name, member, hour -> if (name == "precipitation") -5.0 else calm(name, member, hour) }) }
    }

    @Test fun testAnAnswerWithoutTheHoursOfThisRunIsRefused() {
        val earlier = ForecastRun(F.utc(2026, 11, 20))
        assertFailsWith<LongRangeError> { read(answer(values = ::calm), run = earlier) }
    }

    /**
     * Real answers of 2026-12-02 had windows of -0.03 mm: the interpolation dips below zero next to a peak. That is
     * no wrong unit, and it used to make the whole report unreadable.
     */
    @Test fun testATinyNegativeSumFromInterpolationIsDryNotRefused() {
        val forecast = read(answer { name, member, hour ->
            if (name == "precipitation") (if (hour == 4) -0.03 else 0.0) else calm(name, member, hour)
        })
        assertEquals(0.0, forecast.step(ForecastVariable.PRECIPITATION, 0).values[0])
        assertEquals(31, forecast.step(ForecastVariable.PRECIPITATION, 0).values.size)
        // Six hours of -0.1 mm, as the other model's answer has them, are -0.6 mm: still noise.
        val stretch = read(answer { name, member, hour ->
            if (name == "precipitation") (if (hour in 1..6) -0.1 else 0.0) else calm(name, member, hour)
        })
        assertEquals(0.0, stretch.step(ForecastVariable.PRECIPITATION, 0).values[0])
    }

    // Request

    @Test fun testTheRequestAsksForTheNeededVariablesAndLeavesSnowOut() {
        val url = OpenMeteoEnsemble.url(F.istanbul, 17)
        assertTrue(url.startsWith("https://ensemble-api.open-meteo.com/v1/ensemble?"), url)
        assertTrue(url.contains("latitude=41.01&longitude=28.98"), "two decimals of a degree: about a kilometre")
        assertTrue(url.contains("models=ncep_gefs05"))
        assertTrue(url.contains("forecast_days=17"))
        for (name in listOf("temperature_2m", "precipitation", "wind_speed_10m", "wind_direction_10m", "relative_humidity_2m", "pressure_msl")) {
            assertTrue(url.contains(name), name)
        }
        assertFalse(url.contains("snow"))
        assertEquals(true, OpenMeteoEnsemble.url(F.istanbul, 99).contains("forecast_days=35"))

        val noon = ForecastRun(F.utc(2026, 12, 1, 12))
        assertEquals(17, OpenMeteoEnsemble.forecastDays(noon, 384, F.utc(2026, 12, 1, 19)))
        assertEquals(2, OpenMeteoEnsemble.forecastDays(noon, 24, F.utc(2026, 12, 1, 19)))
    }

    // The provider

    private fun server(statusFile: (Int) -> HttpResponse): RoutedHttpClient =
        OpenMeteoAnswers.server(answer(hours = 17 * 24, values = ::calm), statusFile)

    @Test fun testTheRunComesFromTheModelsStatusFile() = runTest {
        val http = server { ok(OpenMeteoFixtures.meta) }
        val selection = OpenMeteoEnsembleProvider(http).latestRun(384, now)
        assertEquals("2026120106", selection.run.identifier)
        assertTrue(http.requests.last().endsWith("/data/ncep_gefs05/static/meta.json"))
    }

    @Test fun testAnUnreadableOrOddStatusFileIsRefused() = runTest {
        suspend fun latest(response: HttpResponse): LongRangeError? = try {
            OpenMeteoEnsembleProvider(RoutedHttpClient { response }).latestRun(384, now)
            null
        } catch (e: LongRangeError) {
            e
        }
        assertEquals(LongRangeError.InvalidData("unreadable status file"), latest(ok("<html></html>")))
        // A run that doesn't start on a six-hour mark is not one of ours.
        assertEquals(LongRangeError.InvalidData("unreadable status file"), latest(ok(OpenMeteoAnswers.metaFile(1_796_104_801))))
        assertEquals(LongRangeError.RateLimited, latest(HttpResponse(ByteArray(0), 429)))
        assertEquals(LongRangeError.Network, latest(HttpResponse(ByteArray(0), 500)))
    }

    @Test fun testTheForecastIsFetchedForTheRunAndCheckedAgainstTheStatusFile() = runTest {
        val http = server { ok(OpenMeteoFixtures.meta) }
        val provider = OpenMeteoEnsembleProvider(http)
        val selection = provider.latestRun(384, F.utc(2026, 12, 1, 19))
        val forecast = provider.forecast(F.istanbul, selection, 384, F.utc(2026, 12, 1, 19))

        assertEquals(ForecastProvenance.OPEN_METEO, forecast.provenance)
        assertEquals("2026120106", forecast.run.identifier)
        assertEquals(64, forecast.series[ForecastVariable.PRECIPITATION]?.size)
        assertEquals(F.utc(2026, 12, 1, 12), forecast.series[ForecastVariable.PRECIPITATION]?.first()?.validTime, "six hours after the run")
        val paths = http.requests.map { URI(it).path }
        assertEquals(
            listOf("/data/ncep_gefs05/static/meta.json", "/v1/ensemble", "/data/ncep_gefs05/static/meta.json"), paths,
            "status (which run), answer, status again (still the same run?)",
        )
        assertTrue(http.requests[1].contains("forecast_days=17"))
    }

    @Test fun testARunThatChangesBetweenTheRequestsIsNotTrusted() = runTest {
        // The first status request says 06.00, the later one 12.00: the answer may belong to the newer run.
        val newer = OpenMeteoAnswers.metaFile(1_796_126_400)
        val http = server { call -> ok(if (call == 1) OpenMeteoFixtures.meta else newer) }
        val provider = OpenMeteoEnsembleProvider(http)
        val selection = provider.latestRun(384, F.utc(2026, 12, 1, 19))
        try {
            provider.forecast(F.istanbul, selection, 384, F.utc(2026, 12, 1, 19))
            fail("expected an error")
        } catch (e: LongRangeError) {
            assertEquals(LongRangeError.Network, e)
        }
    }

    // In the report

    /** Sixteen days of plain weather for the whole ensemble. */
    private fun sixteenDays(): EnsembleForecast = read(answer(hours = 17 * 24) { name, member, hour ->
        if (name == "precipitation") (if (hour % 24 < 6) 0.5 else 0.0) else calm(name, member, hour)
    }, horizonHours = 384)

    @Test fun testTheAnalysisTakesTheBackupDataWithoutInventingGaps() {
        val forecast = sixteenDays()
        val report = EnsembleAnalysisEngine().analyze(forecast, timeZone = F.istanbulZone, now = now)

        assertEquals(ForecastProvenance.OPEN_METEO, report.provenance)
        assertEquals(OpenMeteoEnsemble.ATTRIBUTION, report.attribution)
        assertTrue(report.incompleteMembers.isEmpty())
        assertTrue(report.missingMembers.isEmpty())
        assertTrue(report.days.size >= 15)
        assertTrue(report.days.all { it.missingMembers.isEmpty() })
        val day = report.days[1]
        assertEquals(5.0, assertNotNull(day.windSpeed).median, 1e-9, "18 km/h")
        assertEquals(270.0, assertNotNull(day.windFromDegrees), 0.01)
        assertNotNull(day.humidity)
        assertNotNull(day.pressure)
        assertNull(day.snow, "no snow from this source")
        assertNull(day.temperature850, "no air mass from this source")
    }

    @Test fun testTheReportSaysWhereTheNumbersCameFromAndWhatIsMissing() {
        val report = EnsembleAnalysisEngine().analyze(sixteenDays(), timeZone = F.istanbulZone, now = now)
        val summary = LongRangeWeatherSummaryEngine().summarize(report, placeName = "İstanbul")
        val reliability = assertNotNull(summary.section(LongRangeSummary.Section.Kind.RELIABILITY)).text
        val sources = assertNotNull(summary.section(LongRangeSummary.Section.Kind.SOURCES)).text

        assertFalse(reliability.contains("yedek"), "Open-Meteo is the source in use, not a stand-in: $reliability")
        assertTrue(reliability.contains("Bu raporda henüz kar bilgisi yok."), reliability)
        assertTrue(sources.contains("Open-Meteo.com (CC BY 4.0)"), sources)
        assertTrue(sources.contains("Open-Meteo'nun yükseklik düzeltmesiyle"), sources)
        assertFalse(sources.contains("Yükseklik düzeltmesi yapılamadı"), "it was made, by the source")
        assertFalse(summary.sections.flatMap { it.sentences }.any { it.contains("hava kütlesi") }, "no 850 hPa data")
        assertNotNull(summary.section(LongRangeSummary.Section.Kind.WIND))
    }
}
