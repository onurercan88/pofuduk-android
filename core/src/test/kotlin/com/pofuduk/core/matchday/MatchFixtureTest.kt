package com.pofuduk.core.matchday

import com.pofuduk.core.matchday.MatchDayTestData.utc
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MatchFixtureTest {
    private val timed = """
        {"id":"m-1","competition":"Süper Lig","uefa":false,"home":"Kasımpaşa","away":"Fenerbahçe",
         "kickoffUtc":"2026-12-18T17:00:00Z","dateOnly":null,"venueName":null,"venueLat":null,"venueLon":null}
    """

    private fun fixture(extra: String) = MatchFixture.decode("""{"id":"m","home":"A","away":"B",$extra}""")

    private fun kickoff(stamp: String): Instant? = fixture(""""kickoffUtc":"$stamp"""").kickoffUtc

    // ---- the contract match ------------------------------------------------------------------------------------

    @Test
    fun `decodes the contract match with a kick-off time`() {
        val m = MatchFixture.decode(timed)
        assertEquals("m-1", m.id)
        assertEquals("Süper Lig", m.competition)
        assertFalse(m.isUefa)
        assertEquals("Kasımpaşa", m.home)
        assertEquals("Fenerbahçe", m.away)
        assertEquals(Instant.ofEpochSecond(1_797_613_200), m.kickoffUtc)
        assertEquals(utc("2026-12-18T17:00:00Z"), m.kickoffUtc)
        assertNull(m.dateOnly)
        assertNull(m.venueName)
        assertNull(m.venueLat)
        assertNull(m.venueLon)
        assertFalse(m.finished) // not in the contract: defaults to false
    }

    @Test
    fun `decodes a date-only match with a venue`() {
        val m = MatchFixture.decode(
            """{"id":"m-2","competition":"UEFA Champions League","uefa":true,"home":"Galatasaray","away":"Arsenal",
                "kickoffUtc":null,"dateOnly":"2027-01-20","venueName":"RAMS Park","venueLat":41.1033,"venueLon":28.9906}""",
        )
        assertTrue(m.isUefa)
        assertNull(m.kickoffUtc)
        assertEquals("2027-01-20", m.dateOnly)
        assertEquals("RAMS Park", m.venueName)
        assertEquals(41.1033, m.venueLat)
        assertEquals(28.9906, m.venueLon)
    }

    @Test
    fun `decodes a date-only UEFA match with its venue`() {
        val m = MatchFixture.decode(
            """{"id":"u-9","competition":"Şampiyonlar Ligi","uefa":true,"home":"Arsenal","away":"Galatasaray",
                "kickoffUtc":null,"dateOnly":"2027-02-17","venueName":"Emirates Stadium","venueLat":51.5549,"venueLon":-0.1084,
                "finished":true}""",
        )
        assertTrue(m.isUefa)
        assertNull(m.kickoffUtc)
        assertEquals("2027-02-17", m.dateOnly)
        assertEquals("Emirates Stadium", m.venueName)
        assertEquals(51.5549, m.venueLat!!, 1e-9)
        assertEquals(-0.1084, m.venueLon!!, 1e-9)
        assertTrue(m.finished)
    }

    @Test
    fun `finished and uefa default to false and are read when present`() {
        val played = MatchFixture.decode(
            """{"id":"m-3","home":"A","away":"B","kickoffUtc":"2026-12-18T17:00:00Z","finished":true,"uefa":true}""",
        )
        assertTrue(played.finished)
        assertTrue(played.isUefa)
        assertNull(played.competition)
        val plain = MatchFixture.decode(timed)
        assertFalse(plain.finished)
        assertFalse(plain.isUefa)
    }

    @Test
    fun `optional fields may be absent and unknown fields are ignored`() {
        val m = MatchFixture.decode("""{"id":"x","home":"A","away":"B","kickoffUtc":"2026-12-18T17:00:00Z","stadiumCapacity":50000}""")
        assertNull(m.competition)
        assertFalse(m.isUefa)
        assertNull(m.venueName)
    }

    // ---- the next-match answer ---------------------------------------------------------------------------------

    @Test
    fun `decodes the next response with a match`() {
        val response = NextMatchResponse.decode("""{"club":"Q6601875","generatedAt":"2026-12-18T06:00:00Z","match":$timed}""")
        assertEquals("Q6601875", response.club)
        assertEquals(Instant.ofEpochSecond(1_797_573_600), response.generatedAt)
        assertEquals("m-1", assertNotNull(response.match).id)
        assertEquals("Fenerbahçe", response.match?.away)
    }

    @Test
    fun `decodes the next response without a match`() {
        val response = NextMatchResponse.decode("""{"club":"Q1","generatedAt":"2026-12-18T06:00:00Z","match":null}""")
        assertEquals(NextMatchResponse("Q1", Instant.ofEpochSecond(1_797_573_600), null), response)
    }

    @Test
    fun `an answer without the match key is broken`() {
        val e = assertFailsWith<MatchDayException.MissingField> {
            NextMatchResponse.decode("""{"club":"Q1","generatedAt":"2026-12-18T06:00:00Z"}""")
        }
        assertEquals("match", e.field)
    }

    @Test
    fun `decodes bytes like text`() {
        val response = NextMatchResponse.decode("""{"club":"fb","generatedAt":"2026-12-18T06:00:00Z","match":$timed}""".toByteArray())
        assertEquals("Kasımpaşa", response.match?.home)
        assertEquals("m-1", MatchFixture.decode(timed.toByteArray()).id)
    }

    // ---- errors ------------------------------------------------------------------------------------------------

    @Test
    fun `broken JSON is a typed error`() {
        for (text in listOf("", "   ", "{", """{"id":""", "not json", "[]", "42", "null", """{"id":"x"} trailing""")) {
            assertFailsWith<MatchDayException.MalformedJson>(text) { MatchFixture.decode(text) }
            assertFailsWith<MatchDayException>(text) { NextMatchResponse.decode(text) }
        }
    }

    @Test
    fun `malformed JSON is a typed error and never a crash`() {
        val broken = listOf(
            "", "not json", "{", "[]", "null", "42", """{"id":"m""", """{"id":5,"home":"A","away":"B"}""",
            """{"id":"m","home":"A","away":"B","uefa":"yes","kickoffUtc":"2026-12-18T17:00:00Z"}""",
        )
        for (text in broken) {
            assertFailsWith<MatchDayException.MalformedJson>(text) { MatchFixture.decode(text) }
            assertFailsWith<MatchDayException>(text) { NextMatchResponse.decode(text) }
        }
        assertFailsWith<MatchDayException.MalformedJson> {
            NextMatchResponse.decode("""{"club":"Q1","generatedAt":"2026-12-18T06:00:00Z","match":"x"}""")
        }
    }

    @Test
    fun `a missing or blank required field names the field`() {
        fun field(json: String) = assertFailsWith<MatchDayException.MissingField> { MatchFixture.decode(json) }.field
        assertEquals("id", field("""{"home":"A","away":"B","kickoffUtc":"2026-12-18T17:00:00Z"}"""))
        assertEquals("home", field("""{"id":"x","away":"B","kickoffUtc":"2026-12-18T17:00:00Z"}"""))
        assertEquals("away", field("""{"id":"x","home":"A","away":"  ","kickoffUtc":"2026-12-18T17:00:00Z"}"""))
        assertEquals("kickoffUtc", field("""{"id":"x","home":"A","away":"B","kickoffUtc":null,"dateOnly":null}"""))

        val club = assertFailsWith<MatchDayException.MissingField> { NextMatchResponse.decode("""{"generatedAt":"2026-12-18T06:00:00Z"}""") }
        assertEquals("club", club.field)
        val at = assertFailsWith<MatchDayException.MissingField> { NextMatchResponse.decode("""{"club":"fb","match":null}""") }
        assertEquals("generatedAt", at.field)
        val inner = assertFailsWith<MatchDayException.MissingField> {
            NextMatchResponse.decode("""{"club":"fb","generatedAt":"2026-12-18T06:00:00Z","match":{"home":"A","away":"B","dateOnly":"2026-12-18"}}""")
        }
        assertEquals("id", inner.field)
    }

    @Test
    fun `missing required fields name the field`() {
        fun fail(json: String, field: String) {
            assertEquals(field, assertFailsWith<MatchDayException.MissingField>(json) { MatchFixture.decode(json) }.field, json)
        }
        fail("""{"home":"A","away":"B","kickoffUtc":"2026-12-18T17:00:00Z"}""", "id")
        fail("""{"id":"m","away":"B","kickoffUtc":"2026-12-18T17:00:00Z"}""", "home")
        fail("""{"id":"m","home":"A","kickoffUtc":"2026-12-18T17:00:00Z"}""", "away")
        fail("""{"id":"m","home":"  ","away":"B","kickoffUtc":"2026-12-18T17:00:00Z"}""", "home")
        fail("""{"id":"m","home":"A","away":"B","kickoffUtc":null,"dateOnly":null}""", "kickoffUtc")
        assertEquals(
            "club",
            assertFailsWith<MatchDayException.MissingField> { NextMatchResponse.decode("""{"generatedAt":"2026-12-18T06:00:00Z","match":null}""") }.field,
        )
        assertEquals(
            "generatedAt",
            assertFailsWith<MatchDayException.MissingField> { NextMatchResponse.decode("""{"club":"Q1","match":null}""") }.field,
        )
        // an error inside the match comes out as it is
        assertEquals(
            "home",
            assertFailsWith<MatchDayException.MissingField> {
                NextMatchResponse.decode("""{"club":"Q1","generatedAt":"2026-12-18T06:00:00Z","match":{"id":"m","away":"B"}}""")
            }.field,
        )
    }

    @Test
    fun `a bad date string is a typed error`() {
        fun badDate(json: String) = assertFailsWith<MatchDayException.InvalidDate>(json) { MatchFixture.decode(json) }
        val kick = badDate("""{"id":"x","home":"A","away":"B","kickoffUtc":"tomorrow evening"}""")
        assertEquals("kickoffUtc", kick.field)
        assertEquals("tomorrow evening", kick.value)
        assertEquals("kickoffUtc", badDate("""{"id":"x","home":"A","away":"B","kickoffUtc":"2026-13-40T99:00:00Z"}""").field)
        for (day in listOf("18.12.2026", "2026-12-1", "2026-02-30", "2026-13-01", "20261218")) {
            assertEquals("dateOnly", badDate("""{"id":"x","home":"A","away":"B","dateOnly":"$day"}""").field, day)
        }
        assertFailsWith<MatchDayException.InvalidDate> {
            NextMatchResponse.decode("""{"club":"fb","generatedAt":"yesterday","match":null}""")
        }
    }

    @Test
    fun `a bad date is a typed error naming the field`() {
        fun fail(json: String, field: String) {
            assertEquals(field, assertFailsWith<MatchDayException.InvalidDate>(json) { MatchFixture.decode(json) }.field, json)
        }
        fail("""{"id":"m","home":"A","away":"B","kickoffUtc":"2026-12-18 17:00"}""", "kickoffUtc")
        fail("""{"id":"m","home":"A","away":"B","kickoffUtc":"yarın akşam"}""", "kickoffUtc")
        fail("""{"id":"m","home":"A","away":"B","kickoffUtc":"2026-13-18T17:00:00Z"}""", "kickoffUtc")
        fail("""{"id":"m","home":"A","away":"B","kickoffUtc":"2026-12-18T25:00:00Z"}""", "kickoffUtc")
        fail("""{"id":"m","home":"A","away":"B","dateOnly":"2026-02-30"}""", "dateOnly")
        fail("""{"id":"m","home":"A","away":"B","dateOnly":"18.12.2026"}""", "dateOnly")
        assertEquals(
            "generatedAt",
            assertFailsWith<MatchDayException.InvalidDate> { NextMatchResponse.decode("""{"club":"Q1","generatedAt":"soon","match":null}""") }.field,
        )
    }

    @Test
    fun `a value of the wrong type is a typed error`() {
        for (json in listOf(
            """{"id":"x","home":"A","away":"B","dateOnly":"2026-12-18","venueLat":"41.0"}""",
            """{"id":"x","home":"A","away":"B","dateOnly":"2026-12-18","uefa":"yes"}""",
            """{"id":12,"home":"A","away":"B","dateOnly":"2026-12-18"}""",
            """{"id":"x","home":"A","away":"B","kickoffUtc":1766077200}""",
            """{"id":"x","home":"A","away":"B","dateOnly":"2026-12-18","finished":1}""",
            """{"id":"x","home":"A","away":"B","dateOnly":"2026-12-18","venueName":["Saha"]}""",
        )) {
            assertFailsWith<MatchDayException.MalformedJson>(json) { MatchFixture.decode(json) }
        }
        assertFailsWith<MatchDayException.MalformedJson> {
            NextMatchResponse.decode("""{"club":"fb","generatedAt":"2026-12-18T06:00:00Z","match":"soon"}""")
        }
        assertFailsWith<MatchDayException.MalformedJson> { NextMatchResponse.decode("""{"club":5,"generatedAt":"2026-12-18T06:00:00Z","match":null}""") }
        assertFailsWith<MatchDayException.MalformedJson> {
            NextMatchResponse.decode("""{"club":"fb","generatedAt":"2026-12-18T06:00:00Z","match":[]}""")
        }
    }

    // ---- instants and dates ------------------------------------------------------------------------------------

    @Test
    fun `instants accept fractions and offsets`() {
        val expected = Instant.ofEpochSecond(1_797_613_200)
        assertEquals(expected, kickoff("2026-12-18T17:00:00.000Z"))
        assertEquals(expected, kickoff("2026-12-18T20:00:00+03:00"))
        assertEquals(expected, kickoff("2026-12-18T12:00:00-0500"))
    }

    @Test
    fun `instants in every accepted form`() {
        val expected = utc("2026-12-18T17:00:00Z")
        for (stamp in listOf(
            "2026-12-18T17:00:00Z", "2026-12-18T17:00:00.5Z", "2026-12-18T17:00:00.999Z", "2026-12-18T17:00:00.123456789Z",
            "2026-12-18T20:00:00+03:00", "2026-12-18T20:00:00+0300", "2026-12-18T12:00:00-05:00", "2026-12-18T12:00:00-0500",
            "2026-12-18T20:30:00.25+03:30", "2026-12-18T17:00:00+00:00", "2026-12-18T17:00:00-0000", " 2026-12-18T17:00:00Z\\n",
        )) {
            assertEquals(expected, kickoff(stamp), stamp)
        }
        // an offset moves the instant across the day boundary
        assertEquals(utc("2026-12-17T22:00:00Z"), kickoff("2026-12-18T01:00:00+03:00"))
        assertEquals(utc("2027-01-01T02:00:00Z"), kickoff("2026-12-31T23:00:00-03:00"))
        // fractions are dropped, not rounded
        assertEquals(utc("2026-12-18T17:00:00Z"), kickoff("2026-12-18T17:00:00.999999Z"))
    }

    @Test
    fun `instants that are not exactly the contract forms are bad dates`() {
        for (stamp in listOf(
            "2026-12-18T17:00:00", "2026-12-18t17:00:00Z", "2026-12-18T17:00:00z", "2026-12-18T23:59:60Z", "2016-12-31T23:59:60Z",
            "2026-12-18T17:60:00Z", "2026-12-18T24:00:00Z", "2026-02-30T12:00:00Z", "2027-02-29T12:00:00Z", "2026-04-31T12:00:00Z",
            "0000-12-18T17:00:00Z", "2026-00-18T17:00:00Z", "2026-12-00T17:00:00Z", "2026-12-18T17:00:00.Z",
            "2026-12-18T17:00:00+3:00", "2026-12-18T17:00:00+03", "2026-12-18T17:00:00+03:0", "2026-12-18T17:00:00+24:00",
            "2026-12-18T17:00:00+03:60", "2026-12-18T17:00:00+03:00Z", "2026-12-18T17:00:00 Z", "2026-12-18T17:00Z",
            "20261218T170000Z", "2026-12-18T17:00:00,5Z", "2026-12-18T17:00:00+03-00", "2026-12-18 17:00:00Z",
        )) {
            val e = assertFailsWith<MatchDayException.InvalidDate>(stamp) { kickoff(stamp) }
            assertEquals("kickoffUtc", e.field, stamp)
        }
    }

    @Test
    fun `leap days are real dates only in leap years`() {
        assertEquals("2028-02-29", fixture(""""dateOnly":"2028-02-29"""").dateOnly)
        assertFailsWith<MatchDayException.InvalidDate> { fixture(""""dateOnly":"2027-02-29"""") }
        assertEquals(Instant.ofEpochSecond(0), fixture(""""kickoffUtc":"1970-01-01T00:00:00Z"""").kickoffUtc)
        assertEquals(Instant.ofEpochSecond(951_825_600), fixture(""""kickoffUtc":"2000-02-29T12:00:00Z"""").kickoffUtc)
        // centuries: only every fourth one is a leap year
        assertEquals("2000-02-29", fixture(""""dateOnly":"2000-02-29"""").dateOnly)
        for (day in listOf("1900-02-29", "2100-02-29")) {
            assertFailsWith<MatchDayException.InvalidDate>(day) { fixture(""""dateOnly":"$day"""") }
        }
        assertFailsWith<MatchDayException.InvalidDate> { fixture(""""kickoffUtc":"1900-02-29T12:00:00Z"""") }
    }

    @Test
    fun `a day-only date must be a real calendar date from year 1`() {
        for (day in listOf("0001-01-01", "2026-12-18", "9999-12-31")) assertEquals(day, fixture(""""dateOnly":"$day"""").dateOnly)
        for (day in listOf(
            "0000-12-18", "0000-01-01", "2026-00-10", "2026-12-00", "2026-04-31", "2026-12-32", "2026-13-01", "2026-1-01",
            "2026/12/18", "+2026-12-18", "2026-12-18T00:00:00Z", "18.12.2026", "20261218",
        )) {
            val e = assertFailsWith<MatchDayException.InvalidDate>(day) { fixture(""""dateOnly":"$day"""") }
            assertEquals("dateOnly", e.field, day)
        }
    }

    // ---- texts ---------------------------------------------------------------------------------------------------

    @Test
    fun `texts are trimmed`() {
        val m = MatchFixture.decode(
            "{\"id\":\" m-1 \",\"home\":\"\\u00A0Kasımpaşa\\u00A0\",\"away\":\"\\tFenerbahçe\\n\",\"competition\":\"  Süper Lig \"," +
                "\"kickoffUtc\":\" 2026-12-18T17:00:00Z \",\"dateOnly\":\" 2026-12-18 \",\"venueName\":\" Saha \"}",
        )
        assertEquals("m-1", m.id)
        assertEquals("Kasımpaşa", m.home)
        assertEquals("Fenerbahçe", m.away)
        assertEquals("Süper Lig", m.competition)
        assertEquals(utc("2026-12-18T17:00:00Z"), m.kickoffUtc)
        assertEquals("2026-12-18", m.dateOnly)
        assertEquals("Saha", m.venueName)
        val r = NextMatchResponse.decode("""{"club":" Q1 ","generatedAt":" 2026-12-18T06:00:00Z ","match":null}""")
        assertEquals("Q1", r.club)
        assertEquals(utc("2026-12-18T06:00:00Z"), r.generatedAt)
    }

    @Test
    fun `a blank text is absent`() {
        // an empty kickoffUtc with a valid dateOnly is a date-only match
        for (blank in listOf("", "   ", "\\t\\n")) {
            val m = fixture(""""kickoffUtc":"$blank","dateOnly":"2026-12-18"""")
            assertNull(m.kickoffUtc, blank)
            assertEquals("2026-12-18", m.dateOnly, blank)
        }
        // an empty dateOnly with a valid kickoffUtc is a timed match
        val timedOnly = fixture(""""kickoffUtc":"2026-12-18T17:00:00Z","dateOnly":" """")
        assertEquals(utc("2026-12-18T17:00:00Z"), timedOnly.kickoffUtc)
        assertNull(timedOnly.dateOnly)
        // neither is a missing field, not a bad date
        assertEquals("kickoffUtc", assertFailsWith<MatchDayException.MissingField> { fixture(""""kickoffUtc":"","dateOnly":"  """") }.field)
        assertEquals("kickoffUtc", assertFailsWith<MatchDayException.MissingField> { fixture(""""kickoffUtc":""""") }.field)
        // optional texts
        val bare = fixture(""""dateOnly":"2026-12-18","competition":"","venueName":"  """")
        assertNull(bare.competition)
        assertNull(bare.venueName)
        assertNull(fixture(""""dateOnly":"2026-12-18","venueName":""""").venueName)
        // required texts
        for (blank in listOf("", " ", "\\t")) {
            for (name in listOf("id", "home", "away")) {
                val text = mapOf("id" to "m", "home" to "A", "away" to "B").toMutableMap().also { it[name] = blank }
                val json = """{"id":"${text["id"]}","home":"${text["home"]}","away":"${text["away"]}","dateOnly":"2026-12-18"}"""
                assertEquals(name, assertFailsWith<MatchDayException.MissingField>(json) { MatchFixture.decode(json) }.field, json)
            }
        }
        for (club in listOf("", "  ")) {
            val e = assertFailsWith<MatchDayException.MissingField> {
                NextMatchResponse.decode("""{"club":"$club","generatedAt":"2026-12-18T06:00:00Z","match":null}""")
            }
            assertEquals("club", e.field)
        }
        assertEquals(
            "generatedAt",
            assertFailsWith<MatchDayException.MissingField> { NextMatchResponse.decode("""{"club":"Q1","generatedAt":" ","match":null}""") }.field,
        )
    }

    // ---- coordinates ---------------------------------------------------------------------------------------------

    @Test
    fun `coordinates that are not a complete valid pair are left out`() {
        fun venue(coordinates: String) = MatchFixture.decode(
            """{"id":"m","home":"A","away":"B","dateOnly":"2026-12-18","venueName":"Saha",$coordinates}""",
        )
        assertEquals(41.0, venue(""""venueLat":41.0,"venueLon":29.0""").venueLat)
        assertEquals(29.0, venue(""""venueLat":41.0,"venueLon":29.0""").venueLon)
        for (bad in listOf(
            """"venueLat":91,"venueLon":29""", """"venueLat":41,"venueLon":-181""", """"venueLat":41""", """"venueLon":29""",
            """"venueLat":-90.0001,"venueLon":29""", """"venueLat":41,"venueLon":180.0001""", """"venueLat":null,"venueLon":29""",
            """"venueLat":41,"venueLon":null""",
        )) {
            val match = venue(bad)
            assertNull(match.venueLat, bad)
            assertNull(match.venueLon, bad)
            assertEquals("Saha", match.venueName, bad)
        }
        // the limits themselves are valid
        for ((lat, lon) in listOf("90" to "180", "-90" to "-180", "0" to "0")) {
            val match = venue(""""venueLat":$lat,"venueLon":$lon""")
            assertEquals(lat.toDouble(), match.venueLat)
            assertEquals(lon.toDouble(), match.venueLon)
        }
    }
}
