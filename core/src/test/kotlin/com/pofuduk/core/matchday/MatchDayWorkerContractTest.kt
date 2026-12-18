package com.pofuduk.core.matchday

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The real decoders against the Worker's golden answers: `tools/match-fixtures-worker/test/golden/next-*.json` in the iOS repository
 * are the exact bodies of `GET /next?club=<id>` produced by the Worker's end-to-end test; `npm run golden:sync` in that folder
 * copies them to `src/test/resources/matchday/golden/` here (and `npm run golden:check` fails when the copies differ). A change of
 * those files is a change of the contract (MATCHDAY.md). Twin of the iOS `MatchDayWorkerContractTests`: same checks, same table.
 * The expected values come from kotlinx's JSON tree and `java.time`, not from the code under test.
 */
class MatchDayWorkerContractTest {
    private val topLevelKeys = setOf("club", "generatedAt", "match")
    private val matchKeys = setOf("id", "competition", "uefa", "home", "away", "kickoffUtc", "dateOnly", "venueName", "venueLat", "venueLon")

    /** Test resources are a plain folder under Gradle, so the class loader can list it. */
    private fun goldenFolder(): File {
        val url = javaClass.classLoader.getResource("matchday/golden") ?: fail("test resource folder matchday/golden is missing (run npm run golden:sync in tools/match-fixtures-worker)")
        assertEquals("file", url.protocol, "the golden folder must be a plain folder on disk")
        return File(url.toURI())
    }

    /** The golden files by name, sorted. */
    private fun goldenFiles(): List<File> {
        val files = goldenFolder().listFiles { f -> f.isFile && f.name.endsWith(".json") }.orEmpty().sortedBy { it.name }
        assertTrue(files.size >= 5, "only ${files.size} golden files found")
        return files
    }

    private fun bytes(file: File): ByteArray = file.readBytes()

    private fun jsonObject(file: File): JsonObject = Json.parseToJsonElement(bytes(file).toString(Charsets.UTF_8)) as JsonObject

    /** null for JSON null; the text for a string. */
    private fun JsonObject.text(key: String): String? = (getValue(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private fun instant(stamp: String): Instant = Instant.parse(stamp)

    @Test
    fun `every golden file decodes to what it says`() {
        for (file in goldenFiles()) {
            val name = file.name
            val root = jsonObject(file)
            // The keys are the contract: always present, nothing else (the stored homeId/awayId/finished stay in the Worker).
            assertEquals(topLevelKeys, root.keys, name)

            val response = NextMatchResponse.decode(bytes(file))
            assertEquals(response, NextMatchResponse.decode(bytes(file).toString(Charsets.UTF_8)), "$name: bytes and text read alike")
            assertEquals(root.text("club"), response.club, name)
            assertEquals(instant(root.text("generatedAt")!!), response.generatedAt, name)

            val node = root.getValue("match")
            if (node is JsonNull) {
                assertNull(response.match, "$name: null match")
                continue
            }
            val json = node as? JsonObject ?: fail("$name: match is neither null nor an object")
            assertEquals(matchKeys, json.keys, name)
            val match = assertNotNull(response.match, "$name: match was dropped")

            assertEquals(json.text("id"), match.id, name)
            assertEquals(json.text("competition"), match.competition, name)
            assertEquals((json.getValue("uefa") as JsonPrimitive).boolean, match.isUefa, name)
            assertEquals(json.text("home"), match.home, name)
            assertEquals(json.text("away"), match.away, name)
            val stamp = json.text("kickoffUtc")
            if (stamp != null) {
                assertEquals(instant(stamp), match.kickoffUtc, name)
            } else {
                assertTrue(json.getValue("kickoffUtc") is JsonNull, "$name: kickoffUtc must be present as null")
                assertNull(match.kickoffUtc, name)
            }
            assertEquals(json.text("dateOnly"), match.dateOnly, name)
            assertEquals(json.text("venueName"), match.venueName, name)
            // The Worker never knows coordinates: the app resolves the venue (stadium name or the club table).
            assertTrue(json.getValue("venueLat") is JsonNull && json.getValue("venueLon") is JsonNull, "$name: coordinates must be null")
            assertNull(match.venueLat, name)
            assertNull(match.venueLon, name)
            assertFalse(match.finished, "$name: finished is not in the contract and defaults to false")

            // Exactly one of the two time fields; a 00:00:00 UTC kick-off never leaves the Worker (it becomes dateOnly).
            assertNotEquals(match.kickoffUtc == null, match.dateOnly == null, "$name: exactly one of kickoffUtc / dateOnly")
            match.kickoffUtc?.let { assertNotEquals(0L, Math.floorMod(it.epochSecond, 86_400L), "$name: placeholder midnight") }
        }
    }

    @Test
    fun `the match object alone reads to the same fixture as inside the whole answer`() {
        for (file in goldenFiles()) {
            val match = jsonObject(file).getValue("match") as? JsonObject ?: continue
            assertEquals(NextMatchResponse.decode(bytes(file)).match, MatchFixture.decode(match.toString()), file.name)
        }
    }

    /**
     * Expected [KickoffRule.classify] of each golden match at the injected `now` (the Worker's run time, 2026-12-18T06:10:00Z),
     * worked out by hand: a time of day within 240 h or any timed UEFA match is final, a league time beyond is provisional, a
     * day without a time is unknown (null: no match, nothing to classify). A new golden file must be added here.
     */
    private val confidenceAtRunTime: Map<String, KickoffConfidence?> = mapOf(
        "next-after-kickoff.json" to KickoffConfidence.PROVISIONAL, // league, 2027-01-03T17:00Z, 16 days ahead
        "next-away-in-the-derby.json" to KickoffConfidence.PROVISIONAL, // the same match, seen from the other club
        "next-date-only.json" to KickoffConfidence.UNKNOWN, // 2026-12-20, no time
        "next-finished-then-next.json" to KickoffConfidence.FINAL, // league, 2026-12-22T17:00Z, 4.5 days ahead
        "next-merged-different-spellings.json" to KickoffConfidence.FINAL, // UEFA with a time, 36 days ahead
        "next-no-match.json" to null, // no match
        "next-placeholder-midnight.json" to KickoffConfidence.UNKNOWN, // 2026-12-21, the midnight placeholder became dateOnly
        "next-timed-league-no-venue.json" to KickoffConfidence.FINAL, // league, 2026-12-18T17:00Z, today
        "next-turkish-letters.json" to KickoffConfidence.FINAL, // cup, 2026-12-23T17:00Z, 5.5 days ahead
        "next-uefa-placeholder-midnight.json" to KickoffConfidence.UNKNOWN, // UEFA, 2027-01-21, no time
        "next-uefa-with-venue.json" to KickoffConfidence.FINAL, // UEFA with a time, 34 days ahead
    )

    private fun decoded(name: String): MatchFixture = assertNotNull(
        NextMatchResponse.decode(File(goldenFolder(), name).readBytes()).match,
        "$name has no match",
    )

    @Test
    fun `KickoffRule classifies the decoded golden matches`() {
        val now = instant("2026-12-18T06:10:00Z")
        val files = goldenFiles()
        assertEquals(confidenceAtRunTime.keys.sorted(), files.map { it.name }, "the expectation table and the golden folder must list the same files")
        for (file in files) {
            val actual = NextMatchResponse.decode(bytes(file)).match?.let { KickoffRule.classify(it, now) }
            assertEquals(confidenceAtRunTime.getValue(file.name), actual, file.name)
        }

        // The 240 h boundary on a decoded league fixture (2027-01-03T17:00:00Z): inclusive, one second more is provisional.
        val league = decoded("next-after-kickoff.json")
        val kickoff = assertNotNull(league.kickoffUtc)
        assertEquals(KickoffConfidence.FINAL, KickoffRule.classify(league, kickoff.minus(Duration.ofHours(240))))
        assertEquals(KickoffConfidence.PROVISIONAL, KickoffRule.classify(league, kickoff.minus(Duration.ofHours(240)).minusSeconds(1)))
        assertEquals(KickoffConfidence.FINAL, KickoffRule.classify(league, kickoff.plus(Duration.ofHours(1))), "in play or just over: final")

        // A UEFA match with a time is final however far away; the same match with only a day is unknown.
        val uefa = decoded("next-uefa-with-venue.json")
        val uefaKickoff = assertNotNull(uefa.kickoffUtc)
        assertEquals(KickoffConfidence.FINAL, KickoffRule.classify(uefa, uefaKickoff.minus(Duration.ofDays(90))))
        assertEquals(KickoffConfidence.UNKNOWN, KickoffRule.classify(uefa.copy(kickoffUtc = null, dateOnly = "2027-01-21"), now))
    }
}
