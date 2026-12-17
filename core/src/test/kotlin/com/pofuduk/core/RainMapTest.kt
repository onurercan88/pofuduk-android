package com.pofuduk.core

import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.provider.HttpClient
import com.pofuduk.core.provider.HttpResponse
import com.pofuduk.core.rainmap.PublishedRainMapProvider
import com.pofuduk.core.rainmap.RainMap
import com.pofuduk.core.rainmap.RainMapBounds
import com.pofuduk.core.rainmap.RainMapError
import com.pofuduk.core.rainmap.RainMapException
import com.pofuduk.core.rainmap.RainMapFrame
import com.pofuduk.core.rainmap.RainMapManifest
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RainMapTest {
    private val base = "https://data.example.test/rain-map/"
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    /** 2026-12-10 20:00 UTC = 23.00 in İstanbul. */
    private val eight: Instant = Instant.parse("2026-12-10T20:00:00Z")

    private fun at(hours: Double): Instant = eight.plusSeconds((hours * 3600).toLong())

    private fun manifest(hours: Int = 30, path: (Int) -> String = { "v1/frames/run_$it.png" }) = RainMapManifest(
        schema = RainMap.SCHEMA, run = at(-5.0), publishedAt = at(-1.0), bounds = RainMap.coverage, attribution = "DWD",
        frames = (0 until hours).map { RainMapFrame(at(it.toDouble()), path(it)) },
    )

    private fun data(manifest: RainMapManifest) = Json.encodeToString(manifest).toByteArray()

    private fun refused(data: ByteArray) =
        assertEquals(RainMapError.INVALID_DATA, assertFailsWith<RainMapException> { RainMap.manifest(data) }.error)

    @Test fun aValidManifestIsRead() {
        assertEquals(manifest(), RainMap.manifest(data(manifest())))
    }

    /** The format build_frames.py writes. */
    @Test fun theJobsJsonIsRead() {
        val json = """
            {"schema":1,"run":"2026-12-10T15:00:00Z","publishedAt":"2026-12-10T19:00:00Z",
             "bounds":{"west":25,"south":35,"east":45.5,"north":43},"attribution":"DWD",
             "frames":[{"start":"2026-12-10T20:00:00Z","path":"v1/frames/2026121015_006.png"}]}
        """
        val read = RainMap.manifest(json.toByteArray())
        assertEquals(eight, read.frames.first().start)
        assertEquals(RainMap.coverage, read.bounds)
    }

    @Test fun unsafeOrBrokenManifestsAreRefused() {
        for (path in listOf("https://elsewhere.test/a.png", "v1/frames/../../a.png", "v1/frames/a.jpg", "v1/frames/.png")) {
            refused(data(manifest(hours = 1) { path }))
        }
        refused(data(manifest().copy(schema = 2)))
        refused(data(manifest().copy(bounds = RainMapBounds(45.0, 35.0, 25.0, 43.0))))
        refused(data(manifest(hours = 0)))
        refused("<html>".toByteArray())
        refused("""{"schema":1,"run":"yesterday"}""".toByteArray())
    }

    @Test fun pastHoursAreDroppedAndTheRunningOneComesFirst() {
        val frames = RainMap.upcoming(manifest(), at(2.5))
        assertEquals(at(2.0), frames.first().start)
        assertEquals(RainMap.HOURS_SHOWN, frames.size)
        assertTrue(RainMap.upcoming(manifest(), at(31.0)).isEmpty())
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

    @Test fun coverageIsTurkey() {
        assertTrue(RainMap.coverage.contains(Coordinate(41.0, 29.0)))
        assertTrue(RainMap.coverage.contains(Coordinate(38.5, 43.4)))
        assertFalse(RainMap.coverage.contains(Coordinate(51.5, -0.1)))
    }

    @Test fun staleAfterHalfADay() {
        assertFalse(RainMap.isStale(manifest(), eight))
        assertTrue(RainMap.isStale(manifest(), at(12.0)))
    }

    @Test fun loadedImagesAreReusedForHalfAnHourUnlessTheirFirstHourHasEnded() {
        val frames = manifest(hours = 3).frames
        val loadedAt = at(50.0 / 60) // 23.50 in İstanbul; the first image is the 23.00 hour
        assertTrue(RainMap.canReuse(frames, loadedAt, at(55.0 / 60)))
        // 15 minutes later it is within half an hour but the 23.00 hour is over: load again
        assertFalse(RainMap.canReuse(frames, loadedAt, at(65.0 / 60)))
        // the same hour, but half an hour has passed
        assertFalse(RainMap.canReuse(frames, at(5.0 / 60), at(36.0 / 60)))
        assertTrue(RainMap.canReuse(frames, at(5.0 / 60), at(34.0 / 60)))
        // the edges: exactly half an hour old, and exactly when the first hour ends, both load again
        assertFalse(RainMap.canReuse(frames, at(5.0 / 60), at(35.0 / 60)))
        assertFalse(RainMap.canReuse(frames, at(50.0 / 60), at(1.0)))
        assertFalse(RainMap.canReuse(emptyList(), loadedAt, loadedAt))
    }

    /** Answers the manifest request with [list] and every other one through [frame]. */
    private class Routed(private val list: ByteArray, private val frame: (String) -> HttpResponse) : HttpClient {
        val requests = CopyOnWriteArrayList<String>()

        override suspend fun get(url: String, headers: Map<String, String>): HttpResponse {
            requests += url
            return if (url.endsWith("manifest.json")) HttpResponse(list, 200) else frame(url)
        }
    }

    private suspend fun failure(http: HttpClient, now: Instant): RainMapError =
        assertFailsWith<RainMapException> { PublishedRainMapProvider(http, base).content(now) }.error

    @Test fun providerReturnsTheImagesInOrder() = runTest {
        val http = Routed(data(manifest(hours = 5))) { HttpResponse(png + it.substringAfterLast('/').toByteArray(), 200) }
        val content = PublishedRainMapProvider(http, base).content(eight.plusSeconds(3700))
        assertEquals((1..4).map { "v1/frames/run_$it.png" }, content.frames.map { it.path })
        content.images.forEachIndexed { i, image -> assertContentEquals(png + "run_${i + 1}.png".toByteArray(), image) }
        assertTrue(http.requests.all { it.startsWith(base) })
    }

    @Test fun providerReportsWhatWentWrong() = runTest {
        val list = data(manifest(hours = 2))
        val missing = Routed(list) { HttpResponse(ByteArray(0), 404) }
        assertEquals(RainMapError.NETWORK, failure(missing, eight))
        assertEquals(2, missing.requests.count { it.endsWith("manifest.json") })
        val page = Routed(list) { HttpResponse("<html>".toByteArray(), 200) }
        assertEquals(RainMapError.INVALID_DATA, failure(page, eight))
        val old = Routed(list) { HttpResponse(png, 200) }
        assertEquals(RainMapError.OUTDATED, failure(old, at(3.0)))
        assertEquals(1, old.requests.size)
        assertEquals(RainMapError.NETWORK, failure(StubHttpClient(error = networkError), eight))
    }
}
