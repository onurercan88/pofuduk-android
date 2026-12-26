package com.pofuduk.core

import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.provider.HttpClient
import com.pofuduk.core.provider.HttpResponse
import com.pofuduk.core.rainmap.PublishedRainMapProvider
import com.pofuduk.core.rainmap.RainMap
import com.pofuduk.core.rainmap.RainMapArea
import com.pofuduk.core.rainmap.RainMapContent
import com.pofuduk.core.rainmap.RainMapError
import com.pofuduk.core.rainmap.RainMapException
import com.pofuduk.core.rainmap.RainMapFrame
import com.pofuduk.core.rainmap.RainMapKind
import com.pofuduk.core.rainmap.RainMapLines
import com.pofuduk.core.rainmap.RainMapPalette
import com.pofuduk.core.rainmap.RainMapSample
import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RainMapTest {
    private val base = "https://data.example.test/rain-map/"

    /** 2026-12-10 20:00 UTC = 23.00 in İstanbul. */
    private val eight: Instant = Instant.parse("2026-12-10T20:00:00Z")

    private fun at(hours: Double): Instant = eight.plusSeconds((hours * 3600).toLong())
    private fun at(hours: Int): Instant = at(hours.toDouble())
    private fun minutes(count: Int): Instant = eight.plusSeconds(count * 60L)

    private val square = "[[30000,38000,1000,0,0,1000,-1000,0]]"

    private fun frame(start: Int, hours: Int, areas: String = """[{"kind":"sleet","level":1,"shapes":[$square]}]""") =
        """{"start":"${at(start)}","hours":$hours,"areas":$areas}"""

    private fun frames(starts: Iterable<Int>, hours: Int) = starts.joinToString(",", "[", "]") { frame(it, hours) }

    /** The format rain_areas.py writes: whole thousandths of a degree, the first point and then the steps. */
    private fun json(
        frames: String = "[${frame(0, 1)}]", schema: Int = 2, levels: String = "[0.2,1,2.5]", extra: String = "",
        bounds: String = """{"west":25,"south":35,"east":45.5,"north":43}""", published: Int = -1,
    ) = """{"schema":$schema,"run":"${at(-5)}","publishedAt":"${at(published)}","bounds":$bounds,
         "attribution":"DWD","levels":$levels,"frames":$frames$extra}""".toByteArray()

    // Reading

    @Test fun theJobsJsonIsRead() {
        val ring = "[30000,38000,1000,0,0,1000,-1000,0]"
        val hole = "[30200,38200,0,300,300,0]"
        val sheet = RainMap.sheet(json(
            frames = "[${frame(-2, 6, """[{"kind":"snow","level":2,"shapes":[[$ring,$hole]]}]""")}]",
            extra = ""","totalLevels":[0.2,5],"totals":[${frame(-2, 24)}]""",
        ))
        assertEquals(at(-5), sheet.run)
        assertEquals(at(-1), sheet.publishedAt)
        assertEquals(RainMap.coverage, sheet.bounds)
        assertEquals(listOf(0.2, 1.0, 2.5), sheet.levels)
        assertEquals(listOf(0.2, 5.0), sheet.totalLevels)
        assertEquals(24, sheet.totals.first().hours)
        val read = sheet.frames.first()
        assertEquals(listOf(at(-2), at(4)), listOf(read.start, read.end))
        fun points(vararg list: Pair<Double, Double>) = list.map { Coordinate(latitude = it.second, longitude = it.first) }
        assertEquals(listOf(RainMapArea(RainMapKind.SNOW, 2, listOf(listOf(
            points(30.0 to 38.0, 31.0 to 38.0, 31.0 to 39.0, 30.0 to 39.0), points(30.2 to 38.2, 30.2 to 38.5, 30.5 to 38.5),
        )))), read.areas)
    }

    @Test fun brokenFilesAreRefused() {
        fun areas(text: String) = json(frames = "[${frame(0, 1, text)}]")
        fun ring(numbers: String) = areas("""[{"kind":"rain","level":0,"shapes":[[$numbers]]}]""")
        val broken = mapOf(
            "a page instead of data" to "<html>".toByteArray(),
            "another schema" to json(schema = 1),
            "bounds the wrong way round" to json(bounds = """{"west":45,"south":35,"east":25,"north":43}"""),
            "no frames" to json(frames = "[]"),
            "frames out of order" to json(frames = "[${frame(1, 1)},${frame(0, 1)}]"),
            "levels out of order" to json(levels = "[1,0.2,2.5]"),
            "too many levels for the colours" to json(levels = "[1,2,3,4,5,6,7]"),
            "no levels" to json(levels = "[]"),
            "an endless frame" to json(frames = "[${frame(0, 25)}]"),
            "a level without a colour" to areas("""[{"kind":"rain","level":3,"shapes":[$square]}]"""),
            "an unknown kind" to areas("""[{"kind":"hail","level":0,"shapes":[$square]}]"""),
            "a shape without an outline" to areas("""[{"kind":"rain","level":0,"shapes":[[]]}]"""),
            "two points" to ring("[30000,38000,1000,0]"),
            "half a point" to ring("[30000,38000,1000,0,0,1000,-1000]"),
            "outside the map" to ring("[30000,38000,20000,0,0,1000]"),
            "a step that would overflow" to ring("[30000,38000,9223372036854775807,0,0,1000]"),
            "the lowest number, which has no opposite" to ring("[30000,38000,-2147483648,0,0,1000]"),
            "a date that is none" to String(json()).replace(at(-5).toString(), "yesterday").toByteArray(),
        )
        for ((name, data) in broken) {
            assertEquals(RainMapError.INVALID_DATA, assertFailsWith<RainMapException>(name) { RainMap.sheet(data) }.error, name)
        }
        RainMap.sheet(json())
    }

    @Test fun theCoastIsRead() {
        val lines = RainMapLines.coast("""{"lines":[[26000,40000,500,0,0,-250],[1],[27000,41000,10,10]]}""".toByteArray())
        assertEquals(2, lines.size)
        assertEquals(listOf(Coordinate(40.0, 26.0), Coordinate(40.0, 26.5), Coordinate(39.75, 26.5)), lines.first())
        assertEquals(emptyList(), RainMapLines.coast("x".toByteArray()))
    }

    // What is shown

    private fun content(now: Instant, hours: Iterable<Int> = 0 until 30, periods: Iterable<Int> = -2 until 28 step 6, totals: String = "[]") =
        RainMapContent.of(
            hours = RainMap.sheet(json(frames = frames(hours, 1), published = -2)),
            periods = RainMap.sheet(json(frames = frames(periods, 6), levels = "[0.5,4]", extra = ""","totalLevels":[0.2,5],"totals":$totals""")),
            now = now,
        )

    @Test fun pastFramesAreDroppedAndTheRunningOnesComeFirst() {
        val shown = assertNotNull(content(at(4.5), totals = "[${frame(-2, 24)},${frame(4, 24)}]"))
        assertEquals((4 until 28).map { at(it) }, shown.hours.map { it.start })
        assertEquals(listOf(4, 10, 16, 22).map { at(it) }, shown.periods.map { it.start })
        assertEquals(at(4), shown.total?.start)
        assertEquals(listOf(listOf(0.2, 1.0, 2.5), listOf(0.5, 4.0), listOf(0.2, 5.0)), listOf(shown.hourLevels, shown.periodLevels, shown.totalLevels))
        assertEquals(at(-2), shown.publishedAt) // the older of the two
    }

    @Test fun aTotalThatBeginsAnotherTimeIsNotShown() {
        assertNull(assertNotNull(content(at(4.5), totals = "[${frame(-2, 24)}]")).total)
    }

    @Test fun aFrameEndsWhenTheNextOneBegins() {
        val shown = assertNotNull(content(at(4)))
        assertEquals(at(4), shown.hours.first().start)
        assertEquals(at(4), shown.periods.first().start)
    }

    @Test fun nothingLeftOfOneOfTheFilesIsOutdated() {
        assertNull(content(at(31)))
        assertNull(content(at(5), hours = 0 until 4))
        assertNull(content(at(5), periods = -8 until 4 step 6))
    }

    @Test fun hourLabels() {
        val now = eight.plusSeconds(600)
        fun label(hours: Double) = RainMap.hourLabel(at(hours), now, TestClock.istanbul)
        assertEquals("Şimdi", label(0.0))
        assertEquals("Yarın 00.00", label(1.0))
        assertEquals("Yarın 22.00", label(23.0))
        assertEquals("Cumartesi 00.00", label(25.0))
        assertEquals("Bugün 21.00", RainMap.hourLabel(eight.plusSeconds(-7200), eight.plusSeconds(-10_000), TestClock.istanbul))
    }

    @Test fun periodLabels() {
        fun label(start: Int, hours: Int) = RainMap.spanLabel(RainMapFrame(at(start), hours), eight, TestClock.istanbul)
        assertEquals("Bugün 18.00–00.00", label(-5, 6))
        assertEquals("Yarın 00.00–06.00", label(1, 6))
        assertEquals("Cumartesi 00.00–06.00", label(25, 6))
        assertEquals("Bugün 21.00–00.00", label(-2, 3))
        assertEquals("Bugün 18.00 – Yarın 18.00", label(-5, 24))
        assertEquals("23.00–00.00", RainMap.clockSpan(RainMapFrame(at(0), 1), TestClock.istanbul))
    }

    @Test fun amountsOfTheLegend() {
        assertEquals(listOf("0,2", "1", "2,5", "10", "0,3"), listOf(0.2, 1.0, 2.5, 10.0, 0.25).map(RainMap::number))
        assertEquals("0,2–1 mm", RainMap.amountText(0, listOf(0.2, 1.0, 2.5)))
        assertEquals("2,5 mm ve üstü", RainMap.amountText(2, listOf(0.2, 1.0, 2.5)))
        assertEquals("", RainMap.amountText(3, listOf(0.2, 1.0, 2.5)))
    }

    /** The same numbers as on iOS (`RainMapPalette`): the two maps must look alike. */
    @Test fun everyKindHasSixColoursFromLightToDeep() {
        for (kind in RainMapKind.entries) {
            val brightness = RainMapPalette.colors(kind).map { (it shr 16 and 0xFF) + (it shr 8 and 0xFF) + (it and 0xFF) }
            assertEquals(6, brightness.size)
            assertEquals(brightness.sortedDescending(), brightness, kind.name)
            assertEquals(RainMapPalette.colors(kind).last(), RainMapPalette.color(kind, 9))
        }
        assertEquals(0x4669B2, RainMapPalette.outline(0x6496FF))
    }

    @Test fun aLoadedMapIsReusedForHalfAnHourUnlessItsFirstHourHasEnded() {
        val shown = assertNotNull(content(eight))
        assertTrue(RainMap.canReuse(shown, minutes(50), minutes(55))) // 23.50; the first hour is 23.00
        // 15 minutes later it is within half an hour but the 23.00 hour is over: load again
        assertFalse(RainMap.canReuse(shown, minutes(50), minutes(65)))
        assertFalse(RainMap.canReuse(shown, minutes(5), minutes(36)))
        assertTrue(RainMap.canReuse(shown, minutes(5), minutes(34)))
        // the edges: exactly half an hour old, and exactly when the first hour ends, both load again
        assertFalse(RainMap.canReuse(shown, minutes(5), minutes(35)))
        assertFalse(RainMap.canReuse(shown, minutes(50), minutes(60)))
    }

    @Test fun coverageIsTurkey() {
        assertTrue(RainMap.coverage.contains(Coordinate(41.0, 29.0)))
        assertTrue(RainMap.coverage.contains(Coordinate(38.5, 43.4)))
        assertFalse(RainMap.coverage.contains(Coordinate(51.5, -0.1)))
    }

    @Test fun staleAfterHalfADay() {
        assertFalse(RainMap.isStale(at(-12), eight))
        assertTrue(RainMap.isStale(at(-12.1), eight))
    }

    @Test fun theSampleLooksLikePublishedData() {
        val sample = RainMapSample.content(at(1.4)) // 00.24 in İstanbul
        assertEquals((1 until 25).map { at(it) }, sample.hours.map { it.start })
        assertEquals(listOf(1, 7, 13, 19).map { at(it) }, sample.periods.map { it.start }) // 00, 06, 12 and 18 o'clock
        assertEquals(sample.periods.last().end, sample.total?.end)
        val sheets = listOf(sample.hours to sample.hourLevels, sample.periods to sample.periodLevels, listOfNotNull(sample.total) to sample.totalLevels)
        for ((frames, levels) in sheets) for (frame in frames) {
            assertEquals(RainMapKind.entries.toSet(), frame.areas.map { it.kind }.toSet())
            assertTrue(frame.areas.all { it.level in levels.indices })
            assertTrue(frame.areas.flatMap { it.shapes }.flatten().flatten().all(RainMap.coverage::contains))
        }
    }

    // From the network

    private class Routed(private val answer: (String) -> HttpResponse) : HttpClient {
        val requests = CopyOnWriteArrayList<String>()

        override suspend fun get(url: String, headers: Map<String, String>): HttpResponse {
            requests += url
            return answer(url)
        }
    }

    @Test fun theProviderReadsBothFiles() = runTest {
        val hours = json(frames = frames(0 until 5, 1))
        val periods = json(frames = frames(-2 until 10 step 6, 6))
        val http = Routed { HttpResponse(if (it.endsWith("hours.json")) hours else periods, 200) }
        val shown = PublishedRainMapProvider(http, base).content(at(1.5))
        assertEquals((1..4).map { at(it) }, shown.hours.map { it.start })
        assertEquals(listOf(6, 6), shown.periods.map { it.hours })
        assertEquals(setOf("${base}v2/hours.json", "${base}v2/periods.json"), http.requests.toSet())
    }

    @Test fun theProviderReportsWhatWentWrong() = runTest {
        val good = json(frames = frames(0 until 2, 1))
        suspend fun failure(http: HttpClient, now: Instant = eight) =
            assertFailsWith<RainMapException> { PublishedRainMapProvider(http, base).content(now) }.error
        assertEquals(RainMapError.NETWORK, failure(Routed {
            if (it.endsWith("hours.json")) HttpResponse(good, 200) else HttpResponse(ByteArray(0), 404)
        }))
        assertEquals(RainMapError.INVALID_DATA, failure(Routed { HttpResponse("<html>".toByteArray(), 200) }))
        assertEquals(RainMapError.OUTDATED, failure(Routed { HttpResponse(good, 200) }, at(3)))
        assertEquals(RainMapError.NETWORK, failure(StubHttpClient(error = networkError)))
        PublishedRainMapProvider(Routed { HttpResponse(good, 200) }, base).content(eight)
    }
}
