package com.pofuduk.core.longrange

import com.pofuduk.core.longrange.LongRangeFixtures as F
import com.pofuduk.core.longrange.OpenMeteoAnswers.ok
import com.pofuduk.core.engine.DayOutlookEngine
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
import java.time.ZoneId
import kotlin.io.path.createTempDirectory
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
        start: Instant = F.utc(2026, 12, 1), clouds: Boolean = false, values: (String, Int, Int) -> Double?,
    ): String = OpenMeteoAnswers.answer(
        members = members, hours = hours, start = start, offset = offset, units = units, skipHour = skipHour,
        // The cloud cover is only in it when asked for.
        names = OpenMeteoEnsemble.units + if (clouds) OpenMeteoEnsemble.extraUnits else emptyList(), values = values,
    )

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
            assertEquals(
                if (variable == ForecastVariable.CLOUD_COVER) 0 else 4, forecast.series[variable]?.get(0)?.values?.size,
                "control and three members, and an answer from before the clouds: $variable",
            )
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

    // Cloud cover, an extra

    @Test fun testCloudCoverIsTheMeanOfTheSixHours() {
        val forecast = read(answer(clouds = true) { name, member, hour ->
            when {
                name != "cloud_cover" -> calm(name, member, hour)
                member == 1 -> 101.0
                member == 2 -> -0.5
                member == 3 && hour == 9 -> null
                else -> hour.toDouble()
            }
        })
        val clouds = forecast.series.getValue(ForecastVariable.CLOUD_COVER)
        assertEquals(4, clouds.size)
        assertEquals(F.utc(2026, 12, 1), clouds[0].windowStart)
        assertEquals(F.utc(2026, 12, 1, 6), clouds[0].validTime)
        assertEquals(3.5, assertNotNull(clouds[0].values[0]), 1e-9, "the hours 01 to 06")
        assertEquals(9.5, assertNotNull(clouds[1].values[0]), 1e-9)
        assertEquals(100.0, clouds[0].values[1])
        assertEquals(0.0, clouds[0].values[2])
        assertNotNull(clouds[0].values[3])
        assertNull(clouds[1].values[3], "an hour is missing")
        // From Open-Meteo only: it is not read from the model's own files.
        assertFalse(ForecastVariable.CLOUD_COVER in ForecastModelDescriptor.GFS_ENSEMBLE.variables)
    }

    /** Without clouds, in another unit or with holes: the same report as ever, whole and of the same length. */
    @Test fun testAnAnswerWithoutUsableCloudsIsReadAsBefore() {
        fun cloudy(units: Map<String, String> = emptyMap(), clouds: Boolean = true, cover: (Int, Int) -> Double?): String =
            answer(hours = 19 * 24, start = F.utc(2026, 12, 30), units = units, clouds = clouds) { name, member, hour ->
                if (name == "cloud_cover") cover(member, hour) else calm(name, member, hour)
            }
        fun report(forecast: EnsembleForecast): EnsembleReport =
            EnsembleAnalysisEngine().analyze(forecast, timeZone = F.istanbulZone, now = morning)
        val without = readOn(cloudy(clouds = false) { _, _ -> null })
        assertEquals(462, without.horizonHours)
        assertTrue(report(without).days.all { it.cloudCover == null })
        assertEquals(without, readOn(cloudy(mapOf("cloud_cover" to "okta")) { _, _ -> 4.0 }), "another unit is no reason to refuse the rest")
        assertEquals(without, readOn(cloudy { _, _ -> null }))

        // Nothing after 400 h, and one member with a hole before it.
        val end = position(400)
        val hole = position(100)
        val holes = readOn(cloudy { member, hour -> if (hour > end || (member == 5 && hour == hole)) null else 80.0 })
        assertEquals(462, holes.horizonHours)
        assertEquals(holes.series[ForecastVariable.PRECIPITATION]?.size, holes.series[ForecastVariable.CLOUD_COVER]?.size)
        assertEquals(without.series - ForecastVariable.CLOUD_COVER, holes.series - ForecastVariable.CLOUD_COVER)
        val made = report(holes)
        assertEquals(80.0, made.days.first { it.dayNumber == 2 }.cloudCover?.median)
        assertTrue(made.days.any { it.cloudCover?.count == 30 })
        assertNull(made.days.last().cloudCover)
        assertTrue(made.incompleteMembers.isEmpty() && made.missingMembers.isEmpty())
        assertEquals(report(without), made.copy(days = made.days.map { it.copy(cloudCover = null) }))
    }

    /** At the join the cloud cover of another run stays at the same hours as its temperature. */
    @Test fun testTheCloudCoverOfTheJoinIsThatOfTheDeliveredHours() {
        val foreign = ((385..389) + (391..395)).map(::position).toSet()
        val forecast = readOn(answer(hours = 19 * 24, start = F.utc(2026, 12, 30), clouds = true) { name, member, hour ->
            if (name == "cloud_cover") (if (hour in foreign) 100.0 else 10.0) else calm(name, member, hour)
        })
        val day = EnsembleAnalysisEngine().analyze(forecast, timeZone = F.istanbulZone, now = morning).days.last()
        assertEquals(16, day.dayNumber)
        assertEquals(10.0, assertNotNull(day.cloudCover).maximum, 1e-9)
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
        for (name in listOf(
            "temperature_2m", "precipitation", "wind_speed_10m", "wind_direction_10m", "relative_humidity_2m", "pressure_msl", "cloud_cover",
        )) {
            assertTrue(url.contains(name), name)
        }
        assertFalse(url.contains("snow"))
        assertEquals(true, OpenMeteoEnsemble.url(F.istanbul, 99).contains("forecast_days=35"))

        val noon = ForecastRun(F.utc(2026, 12, 1, 12))
        assertEquals(17, OpenMeteoEnsemble.forecastDays(noon, 384, F.utc(2026, 12, 1, 19)))
        assertEquals(2, OpenMeteoEnsemble.forecastDays(noon, 24, F.utc(2026, 12, 1, 19)))
        // The last window of a run of 00:00 ends at 00:00: that hour belongs to one more day.
        val midnight = ForecastRun(F.utc(2026, 12, 1))
        assertEquals(17, OpenMeteoEnsemble.forecastDays(midnight, 384, F.utc(2026, 12, 1, 8)))
        assertEquals(8, OpenMeteoEnsemble.forecastDays(midnight, 180, F.utc(2026, 12, 1, 8)))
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

    // The run of 00:00 beyond 384 hours

    /** The morning of 2026-12-30: the status file names the 00:00 run of the 29th again, with its data up to 35 days. */
    private val yesterday = ForecastRun(F.utc(2026, 12, 29))
    private val morning = F.utc(2026, 12, 30, 6)

    /** Requests of that morning. The answer starts today at 00:00 UTC and has as many days as were asked for. */
    private fun morningServer(status: (Int) -> String, values: (String, Int, Int) -> Double?): RoutedHttpClient {
        var calls = 0
        return RoutedHttpClient { url ->
            if (URI(url).path.endsWith("meta.json")) {
                calls += 1
                ok(status(calls))
            } else {
                ok(answer(hours = url.substringAfter("forecast_days=").toInt() * 24, start = F.utc(2026, 12, 30), values = values))
            }
        }
    }

    /** Hour of yesterday's run → position in an answer that starts today. */
    private fun position(hour: Int): Int = hour - 24

    private fun readOn(data: String): EnsembleForecast =
        OpenMeteoEnsemble.forecast(data, yesterday, F.istanbul, 384, morning, lastHour = 462)

    @Test fun testOnlyAMidnightRunWithLaterDataGoesOn() {
        fun last(run: Instant, hours: Int?): Int? =
            OpenMeteoEnsemble.lastHour(ForecastRun(run), hours?.let { run.plusSeconds(it * 3600L) })
        val midnight = F.utc(2026, 12, 29)
        assertEquals(462, last(midnight, 843), "three days of age and one more window, not all 35 days")
        assertNull(last(midnight, 387), "the first delivery ends at 384 hours: what follows is an older run's")
        assertEquals(390, last(midnight, 391))
        assertEquals(390, last(midnight, 396), "the end itself is not covered")
        assertNull(last(midnight, null))
        for (hour in listOf(6, 12, 18)) {
            assertNull(last(F.utc(2026, 12, 29, hour), 387))
            assertNull(last(F.utc(2026, 12, 29, hour), 843), "these runs end at 384 hours, whatever the file says")
        }
    }

    @Test fun testYesterdaysMidnightRunGivesTheSixteenthDayInTheMorning() = runTest {
        val status = OpenMeteoAnswers.metaFile(1_798_502_400, dataEndAfter = 843)
        val http = morningServer({ status }, ::calm)
        val provider = OpenMeteoEnsembleProvider(http)
        val selection = provider.latestRun(384, morning)
        assertEquals(yesterday, selection.run)
        assertEquals(462, selection.lastHour)
        val forecast = provider.forecast(F.istanbul, selection, 384, morning)
        assertTrue(http.requests[1].contains("forecast_days=19"), http.requests[1])
        assertEquals(462, forecast.horizonHours)
        assertEquals(selection, forecast.selection)

        val report = EnsembleAnalysisEngine().analyze(forecast, timeZone = F.istanbulZone, now = morning)
        val last = report.days.last()
        assertEquals(16, last.dayNumber, "never a 17th day, although the data go on")
        assertEquals(F.utc(2027, 1, 13, 21), last.date, "14 January in Istanbul")
        assertFalse(last.isPartial)
        assertEquals(4, last.windowCount)
        assertEquals(31, last.maximumTemperature?.count)
        assertEquals(31, last.precipitation?.validMembers)
        val row = assertNotNull(DayOutlookEngine().daysAfterTomorrow(null, morning, report = report))
        assertEquals("1 – 14 Ocak", row.title)
        // The answer starts today: yesterday's windows aren't in it, and nobody misses them.
        assertEquals(0, forecast.step(ForecastVariable.PRECIPITATION, 0).values.size)
        assertEquals(emptyList(), report.incompleteMembers)
        assertEquals(emptyList(), report.missingMembers)

        // A shorter question stays short.
        assertNull(provider.latestRun(240, morning).lastHour)
    }

    /** Whatever the place and however old the run (three days at most): day 16 is whole and the last one. */
    @Test fun testTheSixteenthDayIsWholeInEveryTimeZone() {
        val forecast = readOn(answer(hours = 19 * 24, start = F.utc(2026, 12, 30), values = ::calm))
        for (name in listOf(
            "Pacific/Honolulu", "America/Los_Angeles", "America/New_York", "Europe/Istanbul", "Asia/Kolkata", "Asia/Tokyo",
            "Pacific/Auckland",
        )) {
            for (age in listOf(28, 33, 41, 52, 63, 72)) {
                val now = yesterday.referenceTime.plusSeconds(age * 3600L)
                val last = EnsembleAnalysisEngine().analyze(forecast, timeZone = ZoneId.of(name), now = now).days.last()
                assertEquals(16, last.dayNumber, "$name, $age h")
                assertFalse(last.isPartial, "$name, $age h")
            }
        }
    }

    @Test fun testTheOtherRunsKeepTheirLimit() = runTest {
        // The run of 06:00: the answer goes on (with an older run's hours), the report doesn't.
        val status = OpenMeteoAnswers.metaFile(1_798_502_400 + 6 * 3600)
        val http = morningServer({ status }, ::calm)
        val provider = OpenMeteoEnsembleProvider(http)
        val selection = provider.latestRun(384, morning)
        assertNull(selection.lastHour)
        val forecast = provider.forecast(F.istanbul, selection, 384, morning)
        assertTrue(http.requests[1].contains("forecast_days=16"), http.requests[1])
        assertEquals(384, forecast.horizonHours)
        assertEquals(64, forecast.series[ForecastVariable.PRECIPITATION]?.size)
        // It ends on 14 January at 06:00 UTC: one window of the 16th day in Istanbul, none of it in New York.
        val here = EnsembleAnalysisEngine().analyze(forecast, timeZone = F.istanbulZone, now = morning)
        assertEquals(16, here.days.last().dayNumber)
        assertTrue(here.days.last().isPartial)
        assertEquals("1 – 13 Ocak", DayOutlookEngine().daysAfterTomorrow(null, morning, report = here)?.title)
        // In the east the day began earlier, but it isn't over there either.
        val tokyo = EnsembleAnalysisEngine().analyze(forecast, timeZone = ZoneId.of("Asia/Tokyo"), now = morning)
        assertTrue(tokyo.days.last().isPartial)
        val newYork = EnsembleAnalysisEngine().analyze(forecast, timeZone = ZoneId.of("America/New_York"), now = morning)
        assertEquals(15, newYork.days.last().dayNumber)
    }

    /** At 387 and 393 h another run's temperatures stay, and the hours around them are interpolated with those. */
    @Test fun testTheJoinOfTheDeliveriesMakesNoExtremes() {
        val foreign = ((385..389) + (391..395)).map(::position).toSet()
        fun reading(special: Map<Int, Double> = emptyMap()): EnsembleForecast =
            readOn(answer(hours = 19 * 24, start = F.utc(2026, 12, 30)) { name, member, hour ->
                when (name) {
                    "precipitation" -> 0.5
                    "temperature_2m" -> special[hour] ?: if (hour in foreign) (if (member % 2 == 0) 25.0 else -10.0) else 10.0
                    else -> calm(name, member, hour)
                }
            })
        fun lastDay(forecast: EnsembleForecast): EnsembleDay =
            EnsembleAnalysisEngine().analyze(forecast, timeZone = F.istanbulZone, now = morning).days.last()
        val day = lastDay(reading())
        assertEquals(16, day.dayNumber)
        assertEquals(10.0, day.maximumTemperature?.p90)
        assertEquals(10.0, day.minimumTemperature?.p10)
        assertEquals(12.0, day.precipitation?.amount?.median, "the rain of all 24 hours")
        // What the second delivery brought itself counts: 390 and 396 h, and from there every hour.
        assertEquals(3.0, lastDay(reading(mapOf(position(390) to 3.0))).minimumTemperature?.median)
        assertEquals(14.0, lastDay(reading(mapOf(position(396) to 14.0))).maximumTemperature?.median)
        assertEquals(15.0, lastDay(reading(mapOf(position(399) to 15.0))).maximumTemperature?.median)
        // 384 h is the end of the first delivery: part of its own window only.
        val warm = reading(mapOf(position(384) to 20.0))
        assertEquals(10.0, lastDay(warm).maximumTemperature?.median)
        assertEquals(20.0, warm.step(ForecastVariable.TEMPERATURE_2M_MAX, 63).values[0])
    }

    /**
     * Wind, humidity, pressure and temperature of 384 h are another run's than those after it, and in Istanbul that hour
     * is 03:00 of the 16th day.
     */
    @Test fun testTheInstantsAtTheJoinDoNotCountForTheSixteenthDay() {
        val data = answer(hours = 19 * 24, start = F.utc(2026, 12, 30)) { name, member, hour ->
            if (hour != position(384)) calm(name, member, hour)
            else when (name) {
                "temperature_2m" -> 20.0
                "wind_speed_10m" -> 90.0
                "relative_humidity_2m" -> 100.0
                "pressure_msl" -> 980.0
                else -> calm(name, member, hour)
            }
        }
        val instants = listOf(
            ForecastVariable.TEMPERATURE_2M, ForecastVariable.RELATIVE_HUMIDITY_2M, ForecastVariable.WIND_U_10M,
            ForecastVariable.WIND_V_10M, ForecastVariable.SEA_LEVEL_PRESSURE,
        )
        val join = yesterday.referenceTime.plusSeconds(384 * 3600L)
        val forecast = readOn(data)
        for (variable in instants) {
            assertEquals(76, forecast.series.getValue(variable).size, "77 windows, one instant less: $variable")
            assertTrue(forecast.series.getValue(variable).none { it.validTime == join }, "$variable")
        }
        val day = EnsembleAnalysisEngine().analyze(forecast, timeZone = F.istanbulZone, now = morning).days.last()
        assertEquals(16, day.dayNumber)
        assertFalse(day.isPartial)
        assertEquals(5.0, day.windSpeed!!.maximum, 1e-9, "18 km/h")
        assertEquals(31, day.windSpeed!!.count)
        assertEquals(50.0, day.humidity?.median)
        assertEquals(1015.0, day.pressure?.median)
        // The windows that end there are the first delivery's as a whole.
        assertEquals(join, forecast.step(ForecastVariable.TEMPERATURE_2M_MAX, 63).validTime)
        assertEquals(20.0, forecast.step(ForecastVariable.TEMPERATURE_2M_MAX, 63).values[0])
        assertEquals(31, forecast.step(ForecastVariable.PRECIPITATION, 63).values.size)
        // Without the later hours there is no join: the last instant stays.
        val first = OpenMeteoEnsemble.forecast(data, yesterday, F.istanbul, 384, morning, lastHour = null)
        for (variable in instants) assertEquals(join, first.series.getValue(variable).last().validTime, "$variable")
        assertEquals(980.0, first.series.getValue(ForecastVariable.SEA_LEVEL_PRESSURE).last().values[0])
    }

    @Test fun testBeyondTheHorizonNothingIsListedAsMissing() {
        // The answer has no numbers after 400 h, and one member less in the window before that.
        val forecast = readOn(answer(hours = 19 * 24, start = F.utc(2026, 12, 30)) { name, member, hour ->
            if (hour > position(400) || (member == 5 && hour > position(396))) null else calm(name, member, hour)
        })
        assertEquals(396, forecast.horizonHours)
        assertEquals(66, forecast.series[ForecastVariable.PRECIPITATION]?.size)
        assertEquals(31, forecast.series[ForecastVariable.TEMPERATURE_2M]?.last()?.values?.size)
        val days = EnsembleAnalysisEngine().analyze(forecast, timeZone = F.istanbulZone, now = morning).days
        assertTrue(days.last().isPartial, "half of the 16th day is no 16th day")
        // No later hours at all: as before.
        val none = readOn(answer(hours = position(384) + 1, start = F.utc(2026, 12, 30), values = ::calm))
        assertEquals(384, none.horizonHours)
        assertEquals(64, none.series[ForecastVariable.PRECIPITATION]?.size)
    }

    /** The same run comes twice: a copy from its first delivery must not stand in for the second one. */
    @Test fun testACopyOfTheFirstDeliveryIsReplacedByTheSecond() = runTest {
        val directory = createTempDirectory("lr").toFile()
        try {
            var status = OpenMeteoAnswers.metaFile(1_798_502_400)
            val http = morningServer({ status }, ::calm)
            suspend fun ask(now: Instant): EnsembleForecast =
                CachedEnsembleForecastRepository(OpenMeteoEnsembleProvider(http), directory).ensembleForecast(F.istanbul, 384, now)
            fun downloads(): Int = http.requests.count { URI(it).path.endsWith("ensemble") }
            fun files(): List<String> = directory.list().orEmpty().toList()

            assertEquals(384, ask(F.utc(2026, 12, 29, 10)).horizonHours)
            assertEquals(listOf(true), files().map { it.endsWith("_2026122900.json") }, "the name of the copies so far")
            status = OpenMeteoAnswers.metaFile(1_798_502_400, dataEndAfter = 843)
            assertEquals(462, ask(morning).horizonHours)
            assertEquals(2, downloads())
            assertEquals(1, files().size, "the first copy is gone")
            ask(morning)
            assertEquals(2, downloads(), "read from the copy")
            http.route = { throw LongRangeError.Network }
            val offline = ask(morning)
            assertTrue(offline.isCachedFallback)
            assertEquals(462, offline.horizonHours)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun testARunThatGrowsBetweenTheRequestsIsNotTrusted() = runTest {
        val first = OpenMeteoAnswers.metaFile(1_798_502_400)
        val second = OpenMeteoAnswers.metaFile(1_798_502_400, dataEndAfter = 843)
        val provider = OpenMeteoEnsembleProvider(morningServer({ if (it == 1) first else second }, ::calm))
        val selection = provider.latestRun(384, morning)
        assertEquals(LongRangeError.Network, assertFailsWith<LongRangeError> { provider.forecast(F.istanbul, selection, 384, morning) })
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
        val last = report.days.first { it.dayNumber == 16 }
        assertFalse(last.isPartial)
        assertNotNull(last.maximumTemperature, "the 16th day is whole")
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
