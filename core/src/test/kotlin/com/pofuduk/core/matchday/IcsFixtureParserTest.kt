package com.pofuduk.core.matchday

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** All calendar text here is made up for the tests; no real feed is pasted. */
class IcsFixtureParserTest {
    private val t = MatchDayTestData

    private fun utc(iso: String): Instant = Instant.parse(iso)

    private fun event(vararg lines: String) = t.event(*lines)

    private fun parse(vararg events: String, competition: String? = "Süper Lig", uefa: Boolean = false): List<MatchFixture> =
        IcsFixtureParser.parse(t.calendar(events.toList()), competition, uefa)

    private fun parseText(text: String): List<MatchFixture> = IcsFixtureParser.parse(text, null, false)

    private fun single(vararg lines: String): MatchFixture {
        val found = parse(event(*lines))
        assertEquals(1, found.size)
        return found[0]
    }

    private fun ids(fixtures: List<MatchFixture>) = fixtures.map { it.id }

    // ---- one event ---------------------------------------------------------------------------------------------

    @Test
    fun `reads a UTC kick-off`() {
        val m = single("UID:a1@test", "SUMMARY:Kasımpaşa - Fenerbahçe", "DTSTART:20261218T170000Z")
        assertEquals("a1@test", m.id)
        assertEquals("Süper Lig", m.competition)
        assertFalse(m.isUefa)
        assertEquals("Kasımpaşa", m.home)
        assertEquals("Fenerbahçe", m.away)
        assertEquals(utc("2026-12-18T17:00:00Z"), m.kickoffUtc)
        assertNull(m.dateOnly)
        assertNull(m.venueName)
        assertFalse(m.finished)
    }

    @Test
    fun `reads a timed UTC event`() {
        val fixtures = parse(
            event(
                "UID:abc-1@example.test", "DTSTAMP:20261201T000000Z", "DTSTART:20261218T170000Z",
                "DTEND:20261218T190000Z", "SUMMARY:Kasımpaşa - Fenerbahçe", "STATUS:CONFIRMED",
            ),
        )
        assertEquals(
            listOf(
                MatchFixture(
                    id = "abc-1@example.test", competition = "Süper Lig", isUefa = false, home = "Kasımpaşa", away = "Fenerbahçe",
                    kickoffUtc = utc("2026-12-18T17:00:00Z"), dateOnly = null, venueName = null, venueLat = null, venueLon = null,
                    finished = false,
                ),
            ),
            fixtures,
        )
    }

    @Test
    fun `competition and the UEFA flag come from the caller`() {
        val fixtures = parse(event("UID:u1", "DTSTART:20261218T170000Z", "SUMMARY:A - B"), competition = null, uefa = true)
        assertNull(fixtures[0].competition)
        assertTrue(fixtures[0].isUefa)
    }

    @Test
    fun `the UEFA flag and competition are passed to every fixture`() {
        val found = IcsFixtureParser.parse(t.calendar(listOf(event("SUMMARY:A - B", "DTSTART:20270217T200000Z"))), "Şampiyonlar Ligi", true)
        assertEquals("Şampiyonlar Ligi", found[0].competition)
        assertTrue(found[0].isUefa)
        assertNull(IcsFixtureParser.parse(t.calendar(listOf(event("SUMMARY:A - B", "DTSTART:20270217T200000Z"))), null, false)[0].competition)
    }

    // ---- lines -------------------------------------------------------------------------------------------------

    @Test
    fun `line endings may be CRLF or LF`() {
        val events = listOf(
            event("UID:a", "SUMMARY:A - B", "DTSTART:20261218T170000Z"),
            event("UID:b", "SUMMARY:C - D", "DTSTART:20261219T170000Z"),
        )
        val crlf = IcsFixtureParser.parse(t.calendar(events), "Süper Lig", false)
        val lf = IcsFixtureParser.parse(t.calendar(events).replace("\r\n", "\n"), "Süper Lig", false)
        assertEquals(2, crlf.size)
        assertEquals(crlf, lf)
    }

    @Test
    fun `unfolds lines with CRLF, LF, space and tab`() {
        val crlf = "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:fold-1\r\nDTSTART:20261218T170000Z\r\nSUMMARY:Kasım\r\n paşa - Fener\r\n\tbahçe\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"
        val lf = crlf.replace("\r\n", "\n")
        for (text in listOf(crlf, lf)) {
            val fixtures = parseText(text)
            assertEquals(1, fixtures.size)
            assertEquals("Kasımpaşa", fixtures.first().home)
            assertEquals("Fenerbahçe", fixtures.first().away)
        }
        // the fold may also fall inside the value of a date
        val inDate = parseText("BEGIN:VEVENT\nUID:f2\nDTSTART:2026121\n 8T170000Z\nSUMMARY:Ç - Ü\nEND:VEVENT\n")
        assertEquals(utc("2026-12-18T17:00:00Z"), inDate.first().kickoffUtc)
    }

    @Test
    fun `unfolds continuation lines that start with a space or a tab`() {
        val text = "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:fold\r\nSUMMARY:Fener\r\n bahçe - Gala\r\n\ttasaray\r\n" +
            "DTSTART:2026121\r\n 8T170000Z\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"
        val m = parseText(text).single()
        assertEquals("Fenerbahçe", m.home)
        assertEquals("Galatasaray", m.away)
        assertEquals(utc("2026-12-18T17:00:00Z"), m.kickoffUtc)
        // only the first whitespace character is the fold: the second one belongs to the text
        val spaced = parseText("BEGIN:VEVENT\nSUMMARY:Alpha - United\n  City\nDTSTART:20261218T170000Z\nEND:VEVENT\n").single()
        assertEquals("United City", spaced.away)
    }

    @Test
    fun `only CRLF and LF end a line, a lone CR does not`() {
        // every line ends with a lone CR: the whole text is one line and no event begins
        val loneCr = "BEGIN:VEVENT\rUID:cr\rSUMMARY:A - B\rDTSTART:20261218T170000Z\rEND:VEVENT\r"
        assertEquals(emptyList(), parseText(loneCr))
        assertEquals(emptyList(), parseText(loneCr.replace("\r", "\r\r")))
        // a lone CR inside a value stays in the value
        val inside = single("UID:cr2", "SUMMARY:Home - Away\rExtra", "DTSTART:20261218T170000Z")
        assertEquals("Away\rExtra", inside.away)
        // CR LF mixed with LF in one file
        val mixed = "BEGIN:VEVENT\r\nUID:mix\nSUMMARY:A - B\r\nDTSTART:20261218T170000Z\nEND:VEVENT\r\n"
        assertEquals(listOf("mix"), ids(parseText(mixed)))
    }

    @Test
    fun `a byte order mark at the start does not matter`() {
        val m = parseText("\uFEFF" + t.calendar(listOf(event("UID:a", "SUMMARY:A - B", "DTSTART:20261218T170000Z")))).single()
        assertEquals("a", m.id)
    }

    @Test
    fun `a byte order mark before BEGIN VEVENT on the first line is stripped`() {
        // no VCALENDAR around the event: without the stripping the first line would not be BEGIN:VEVENT
        val event = "BEGIN:VEVENT\r\nUID:bom\r\nSUMMARY:A - B\r\nDTSTART:20261218T170000Z\r\nEND:VEVENT\r\n"
        assertEquals(listOf("bom"), ids(parseText("\uFEFF$event")))
        assertEquals(listOf("bom"), ids(parseText("\uFEFF" + event.replace("\r\n", "\n"))))
        assertEquals(listOf("bom"), ids(parseText(event)))
        // only one is removed, and only at the very start
        assertEquals(emptyList(), parseText("\uFEFF\uFEFF$event"))
        assertEquals(emptyList(), parseText("BEGIN:VCALENDAR\r\n\uFEFF$event"))
    }

    // ---- summary -----------------------------------------------------------------------------------------------

    @Test
    fun `splits the teams at the first spaced hyphen only`() {
        val m = single("SUMMARY:Bodrum-Spor - Sivas Belediye-Spor", "DTSTART:20261218T170000Z")
        assertEquals("Bodrum-Spor", m.home)
        assertEquals("Sivas Belediye-Spor", m.away)
        val three = single("SUMMARY:A - B - C", "DTSTART:20261218T170000Z")
        assertEquals("A", three.home)
        assertEquals("B - C", three.away)
    }

    @Test
    fun `only the first spaced hyphen separates the teams`() {
        val fixtures = parse(
            event("UID:h1", "DTSTART:20261218T170000Z", "SUMMARY:Bodrum-Spor - Adana Demir-spor"),
            event("UID:h2", "DTSTART:20261218T180000Z", "SUMMARY:Home - Away - Reserves"),
            event("UID:h3", "DTSTART:20261218T190000Z", "SUMMARY:Home  -  Away"),
        )
        assertEquals(listOf("Bodrum-Spor", "Home", "Home"), fixtures.map { it.home })
        assertEquals(listOf("Adana Demir-spor", "Away - Reserves", "Away"), fixtures.map { it.away })
    }

    @Test
    fun `a trailing score means finished and is not part of the away name`() {
        val m = single("SUMMARY:Galatasaray - Göztepe (2-1)", "DTSTART:20261212T170000Z")
        assertTrue(m.finished)
        assertEquals("Göztepe", m.away)
        assertFalse(single("SUMMARY:Galatasaray - Göztepe", "DTSTART:20261226T170000Z").finished)
        assertEquals("Hatay-Spor", single("SUMMARY:Rize - Hatay-Spor (0-0)", "DTSTART:20261212T170000Z").away)
    }

    @Test
    fun `a trailing score means finished, three events`() {
        val fixtures = parse(
            event("UID:s1", "DTSTART:20261201T170000Z", "SUMMARY:Galatasaray - Beşiktaş (2-1)"),
            event("UID:s2", "DTSTART:20261202T170000Z", "SUMMARY:Trabzonspor - Kasımpaşa (0 - 0)"),
            event("UID:s3", "DTSTART:20261203T170000Z", "SUMMARY:Fenerbahçe - Arsenal"),
        )
        assertEquals(listOf("Beşiktaş", "Kasımpaşa", "Arsenal"), fixtures.map { it.away })
        assertEquals(listOf(true, true, false), fixtures.map { it.finished })
    }

    @Test
    fun `brackets that are not a score stay`() {
        val fixtures = parse(
            event("UID:b1", "DTSTART:20261218T170000Z", "SUMMARY:Fenerbahçe - Galatasaray (U19)"),
            event("UID:b2", "DTSTART:20261219T170000Z", "SUMMARY:Fenerbahçe (K) - Galatasaray (K)"),
        )
        assertEquals(listOf("Galatasaray (U19)", "Galatasaray (K)"), fixtures.map { it.away })
        assertEquals(listOf("Fenerbahçe", "Fenerbahçe (K)"), fixtures.map { it.home })
        assertEquals(listOf(false, false), fixtures.map { it.finished })
    }

    @Test
    fun `the score is exactly (d-d) or (d - d) at the very end`() {
        fun away(summary: String) = single("UID:x", "DTSTART:20261218T170000Z", "SUMMARY:$summary")
        // no space is needed before the bracket
        val glued = away("Home - Away(2-1)")
        assertTrue(glued.finished)
        assertEquals("Away", glued.away)
        assertTrue(away("Home - Away (2 - 1)").finished)
        assertTrue(away("Home - Away (10-12)").finished)
        assertTrue(away("  Home - Away (2-1)  ").finished) // trailing spaces do not hide it
        assertEquals("Away", away("Home - Away (2 - 1)").away)
        // no space after the opening bracket or before the closing one
        for (text in listOf("Away ( 2-1)", "Away (2-1 )", "Away ( 2 - 1 )", "Away (2-)", "Away (-1)", "Away (a-1)", "Away (2-b)",
            "Away (2:1)", "Away (2–1)", "Away (2-1", "Away 2-1)", "Away ()", "Away (2)", "Away (2-1) x", "Away (2-1)(x)")) {
            val m = away("Home - $text")
            assertFalse(m.finished, text)
            assertEquals(text, m.away, text)
        }
    }

    // ---- DTSTART -----------------------------------------------------------------------------------------------

    @Test
    fun `a day without a time is date-only`() {
        val m = single("SUMMARY:A - B", "DTSTART;VALUE=DATE:20261222")
        assertNull(m.kickoffUtc)
        assertEquals("2026-12-22", m.dateOnly)
    }

    @Test
    fun `a date-only event has no kick-off`() {
        val fixtures = parse(event("UID:d1", "DTSTART;VALUE=DATE:20261220", "SUMMARY:Konyaspor - Rizespor"))
        assertNull(fixtures[0].kickoffUtc)
        assertEquals("2026-12-20", fixtures[0].dateOnly)
        // a zone does not matter for a day
        assertEquals("2026-12-20", single("SUMMARY:A - B", "DTSTART;TZID=Europe/Istanbul:20261220").dateOnly)
        assertEquals("2026-12-20", single("SUMMARY:A - B", "DTSTART;VALUE=DATE;TZID=Nowhere/Land:20261220").dateOnly)
    }

    @Test
    fun `a midnight UTC start is a placeholder and keeps only the day`() {
        val m = single("SUMMARY:A - B", "DTSTART:20261223T000000Z")
        assertNull(m.kickoffUtc)
        assertEquals("2026-12-23", m.dateOnly)
        // one second later is a real time
        assertEquals(utc("2026-12-23T00:00:01Z"), single("SUMMARY:A - B", "DTSTART:20261223T000001Z").kickoffUtc)
    }

    @Test
    fun `midnight UTC is a placeholder and stays date only`() {
        val fixtures = parse(
            event("UID:m1", "DTSTART:20261221T000000Z", "SUMMARY:Konyaspor - Rizespor"),
            event("UID:m2", "DTSTART:20261221T000100Z", "SUMMARY:Alanyaspor - Antalyaspor"),
        )
        assertNull(fixtures[0].kickoffUtc)
        assertEquals("2026-12-21", fixtures[0].dateOnly)
        assertEquals(utc("2026-12-21T00:01:00Z"), fixtures[1].kickoffUtc)
        assertNull(fixtures[1].dateOnly)
        // the zone of a Z time is UTC whatever the parameters say
        val withZone = single("SUMMARY:A - B", "DTSTART;TZID=Europe/Istanbul:20261221T000000Z")
        assertNull(withZone.kickoffUtc)
        assertEquals("2026-12-21", withZone.dateOnly)
    }

    @Test
    fun `a time with a TZID is converted from that zone`() {
        val istanbul = single("SUMMARY:A - B", "DTSTART;TZID=Europe/Istanbul:20261218T200000")
        assertEquals(utc("2026-12-18T17:00:00Z"), istanbul.kickoffUtc)
        assertNull(istanbul.dateOnly)
        // summer time in London, and a quoted zone name
        val london = single("SUMMARY:A - B", "DTSTART;TZID=\"Europe/London\":20260711T200000")
        assertEquals(utc("2026-07-11T19:00:00Z"), london.kickoffUtc)
        // a local midnight is a real time when a zone is given
        assertEquals(utc("2026-12-17T21:00:00Z"), single("SUMMARY:A - B", "DTSTART;TZID=Europe/Istanbul:20261218T000000").kickoffUtc)
    }

    @Test
    fun `local time with a TZID is converted in that zone`() {
        val fixtures = parse(
            event("UID:z1", "DTSTART;TZID=Europe/Istanbul:20261218T200000", "SUMMARY:A - B"),
            event("UID:z2", "DTSTART;TZID=\"Europe/London\":20260715T200000", "SUMMARY:C - D"),
            event("UID:z3", "DTSTART;TZID=Europe/London:20261215T200000", "SUMMARY:E - F"),
        )
        assertEquals(listOf("z2", "z3", "z1"), ids(fixtures))
        assertEquals(utc("2026-12-18T17:00:00Z"), fixtures.first { it.id == "z1" }.kickoffUtc)
        // London in July is on summer time (UTC+1), in December on UTC
        assertEquals(utc("2026-07-15T19:00:00Z"), fixtures.first { it.id == "z2" }.kickoffUtc)
        assertEquals(utc("2026-12-15T20:00:00Z"), fixtures.first { it.id == "z3" }.kickoffUtc)
    }

    @Test
    fun `a time without a zone is skipped, never read as UTC`() {
        assertTrue(parse(event("UID:f1", "SUMMARY:A - B", "DTSTART:20261218T170000")).isEmpty())
        // not even as a midnight placeholder
        assertTrue(parse(event("UID:f2", "SUMMARY:A - B", "DTSTART:20261218T000000")).isEmpty())
        assertTrue(parse(event("UID:f3", "SUMMARY:A - B", "DTSTART;VALUE=DATE-TIME:20261218T170000")).isEmpty())
        // an empty TZID is no zone
        assertTrue(parse(event("UID:f4", "SUMMARY:A - B", "DTSTART;TZID=:20261218T170000")).isEmpty())
    }

    @Test
    fun `an unknown TZID skips the event`() {
        assertTrue(parse(event("SUMMARY:A - B", "DTSTART;TZID=Mars/Olympus:20261218T200000")).isEmpty())
        // an offset is not a zone id
        assertTrue(parse(event("SUMMARY:A - B", "DTSTART;TZID=+03:00:20261218T200000")).isEmpty())
        assertTrue(parse(event("SUMMARY:A - B", "DTSTART;TZID=\"+03:00\":20261218T200000")).isEmpty())
        assertTrue(parse(event("SUMMARY:A - B", "DTSTART;TZID=UTC+3:20261218T200000")).isEmpty())
    }

    @Test
    fun `local time without a known zone is skipped`() {
        val fixtures = parse(
            event("UID:k1", "DTSTART;TZID=Nowhere/Land:20261218T200000", "SUMMARY:A - B"),
            event("UID:k2", "DTSTART:20261218T200000", "SUMMARY:C - D"),
            event("UID:k3", "DTSTART:20261218T200000Z", "SUMMARY:E - F"),
        )
        assertEquals(listOf("k3"), ids(fixtures))
    }

    @Test
    fun `a known zone gives the real instant`() {
        assertEquals(utc("2026-12-18T17:00:00Z"), single("SUMMARY:A - B", "DTSTART;TZID=Europe/Istanbul:20261218T200000").kickoffUtc)
        assertEquals(utc("2026-12-18T20:00:00Z"), single("SUMMARY:A - B", "DTSTART;TZID=UTC:20261218T200000").kickoffUtc)
        assertEquals(utc("2026-12-18T15:30:00Z"), single("SUMMARY:A - B", "DTSTART;TZID=Asia/Kolkata:20261218T210000").kickoffUtc)
    }

    @Test
    fun `DTSTART values are read exactly as written, lower case letters are not accepted`() {
        for (value in listOf("20261218t170000z", "20261218T170000z", "20261218t170000Z", "20261218t170000")) {
            assertTrue(parse(event("UID:l", "SUMMARY:A - B", "DTSTART:$value")).isEmpty(), value)
        }
        assertTrue(parse(event("UID:l", "SUMMARY:A - B", "DTSTART;TZID=Europe/Istanbul:20261218t200000")).isEmpty())
        assertEquals(1, parse(event("UID:l", "SUMMARY:A - B", "DTSTART:20261218T170000Z")).size)
    }

    // ---- location, ids -----------------------------------------------------------------------------------------

    @Test
    fun `location becomes the venue with its escapes decoded`() {
        val m = single("SUMMARY:Arsenal - Galatasaray", "DTSTART:20270217T200000Z", "LOCATION:Emirates Stadium\\, London\\; UK\\nSecond \\\\ line")
        assertEquals("Emirates Stadium, London; UK\nSecond \\ line", m.venueName)
        assertNull(single("SUMMARY:A - B", "DTSTART:20261218T170000Z", "LOCATION:").venueName)
        assertNull(single("SUMMARY:A - B", "DTSTART:20261218T170000Z", "LOCATION:   ").venueName)
        assertNull(single("SUMMARY:A - B", "DTSTART:20261218T170000Z").venueName)
        assertEquals("Stadio", single("SUMMARY:A - B", "DTSTART:20261218T170000Z", "LOCATION;LANGUAGE=en:Stadio").venueName)
    }

    @Test
    fun `location is decoded and empty ones are ignored`() {
        val fixtures = parse(
            event("UID:l1", "DTSTART:20261218T170000Z", "SUMMARY:A - B", "LOCATION:Atatürk Olimpiyat Stadı\\, İstanbul"),
            event("UID:l2", "DTSTART:20261218T180000Z", "SUMMARY:C - D", "LOCATION:"),
            event("UID:l3", "DTSTART:20261218T190000Z", "SUMMARY:E - F", "LOCATION:   "),
            event("UID:l4", "DTSTART:20261218T200000Z", "SUMMARY:G - H", "LOCATION:Saha\\; kuzey\\nKapı \\\\ 2"),
            event("UID:l5", "DTSTART:20261218T210000Z", "SUMMARY:I - J"),
        )
        assertEquals(listOf("Atatürk Olimpiyat Stadı, İstanbul", null, null, "Saha; kuzey\nKapı \\ 2", null), fixtures.map { it.venueName })
    }

    @Test
    fun `only the five iCalendar escapes are decoded, any other backslash stays`() {
        fun venue(text: String) = single("UID:e", "DTSTART:20261218T170000Z", "SUMMARY:A - B", "LOCATION:$text").venueName
        assertEquals("A\nB", venue("A\\nB"))
        assertEquals("A\nB", venue("A\\NB"))
        assertEquals("A,B;C\\D", venue("A\\,B\\;C\\\\D"))
        // anything else keeps its backslash
        assertEquals("Saha\\tKapı \\q\\", venue("Saha\\tKapı \\q\\"))
        assertEquals("A\\:B", venue("A\\:B"))
        assertEquals("A\\ B", venue("A\\ B"))
        assertEquals("A\\\"B", venue("A\\\"B"))
        assertEquals("A\\u0041", venue("A\\u0041"))
        assertEquals("\\x\\y", venue("\\x\\y"))
        // an escaped backslash is not the start of another escape
        assertEquals("A\\tB", venue("A\\\\tB"))
        assertEquals("A\\nB", venue("A\\\\nB"))
        // the escapes are decoded in the teams too
        val m = single("UID:e2", "DTSTART:20261218T170000Z", "SUMMARY:Alpha\\, FC - Beta\\; SK\\x")
        assertEquals("Alpha, FC", m.home)
        assertEquals("Beta; SK\\x", m.away)
    }

    @Test
    fun `without a UID the id is built from the teams and the start`() {
        val timed = single("SUMMARY:Home FC - Away FC", "DTSTART:20261218T170000Z")
        assertEquals("Home FC|Away FC|1797613200", timed.id)
        assertEquals("Home FC|Away FC|2026-12-22", single("SUMMARY:Home FC - Away FC", "DTSTART;VALUE=DATE:20261222").id)
        assertEquals("Home FC|Away FC|1797613200", single("UID:", "SUMMARY:Home FC - Away FC", "DTSTART:20261218T170000Z").id)
    }

    @Test
    fun `the id falls back to a stable string without a UID`() {
        val timed = parse(event("DTSTART:20261218T170000Z", "SUMMARY:Kasımpaşa - Fenerbahçe"))
        assertEquals("Kasımpaşa|Fenerbahçe|1797613200", timed[0].id)
        assertEquals(timed[0].id, parse(event("DTSTART:20261218T170000Z", "SUMMARY:Kasımpaşa - Fenerbahçe (1-0)"))[0].id)
        val dated = parse(event("UID:  ", "DTSTART;VALUE=DATE:20261220", "SUMMARY:Konyaspor - Rizespor"))
        assertEquals("Konyaspor|Rizespor|2026-12-20", dated[0].id)
    }

    @Test
    fun `the fallback id of a timed event is its epoch seconds, of a placeholder or a day its date`() {
        // the same instant through a zone gives the same id
        assertEquals("A|B|1797613200", single("SUMMARY:A - B", "DTSTART;TZID=Europe/Istanbul:20261218T200000").id)
        assertEquals("A|B|1797613200", single("SUMMARY:A - B", "DTSTART:20261218T170000Z").id)
        // a midnight-UTC placeholder is a day, not the instant
        assertEquals("A|B|2026-12-21", single("SUMMARY:A - B", "DTSTART:20261221T000000Z").id)
        assertEquals("A|B|2026-12-21", single("SUMMARY:A - B", "DTSTART;VALUE=DATE:20261221").id)
        // before 1970 the seconds are negative
        assertEquals("A|B|-86399", single("SUMMARY:A - B", "DTSTART:19691231T000001Z").id)
        // a UID is kept as it is, trimmed
        assertEquals("keep-me", single("UID:  keep-me ", "SUMMARY:A - B", "DTSTART:20261218T170000Z").id)
    }

    // ---- unreadable events, other components ------------------------------------------------------------------

    @Test
    fun `events that cannot be read are skipped and the rest survive`() {
        val text = t.calendar(
            listOf(
                event("UID:no-summary", "DTSTART:20261218T170000Z"),
                event("UID:no-start", "SUMMARY:A - B"),
                event("UID:no-separator", "SUMMARY:Fenerbahçe vs Galatasaray", "DTSTART:20261218T170000Z"),
                event("UID:no-home", "SUMMARY: - B", "DTSTART:20261218T170000Z"),
                event("UID:no-away", "SUMMARY:A - ", "DTSTART:20261218T170000Z"),
                event("UID:bad-month", "SUMMARY:A - B", "DTSTART:20261318T170000Z"),
                event("UID:bad-day", "SUMMARY:A - B", "DTSTART:20260230T170000Z"),
                event("UID:bad-hour", "SUMMARY:A - B", "DTSTART:20261218T250000Z"),
                event("UID:garbage", "SUMMARY:A - B", "DTSTART:soon"),
                event("UID:short", "SUMMARY:A - B", "DTSTART:2026"),
                event("UID:no-colon", "SUMMARY"),
                event("UID:good", "SUMMARY:C - D", "DTSTART:20261218T170000Z"),
            ),
        )
        assertEquals(listOf("good"), ids(IcsFixtureParser.parse(text, "Süper Lig", false)))
    }

    @Test
    fun `events without a readable summary or start are skipped`() {
        val fixtures = parse(
            event("UID:x1", "DTSTART:20261218T170000Z"),
            event("UID:x2", "DTSTART:20261218T170000Z", "SUMMARY:Tek takım adı"),
            event("UID:x3", "DTSTART:20261218T170000Z", "SUMMARY: - Away"),
            event("UID:x4", "DTSTART:20261218T170000Z", "SUMMARY:Home - "),
            event("UID:x5", "SUMMARY:A - B"),
            event("UID:x6", "DTSTART:soon", "SUMMARY:A - B"),
            event("UID:x7", "DTSTART:20261318T170000Z", "SUMMARY:A - B"),
            event("UID:x8", "DTSTART:20261218T250000Z", "SUMMARY:A - B"),
            event("UID:ok", "DTSTART:20261218T170000Z", "SUMMARY:A - B"),
        )
        assertEquals(listOf("ok"), ids(fixtures))
    }

    @Test
    fun `other components and nested alarms are not events`() {
        val text = listOf(
            "BEGIN:VCALENDAR",
            "BEGIN:VTIMEZONE", "TZID:Europe/Istanbul", "BEGIN:STANDARD", "DTSTART:19700101T000000", "SUMMARY:Old - Rule", "END:STANDARD", "END:VTIMEZONE",
            "BEGIN:VTODO", "UID:todo", "SUMMARY:Buy - Tickets", "DTSTART:20261218T170000Z", "END:VTODO",
            "BEGIN:VEVENT", "UID:with-alarm",
            "BEGIN:VALARM", "ACTION:DISPLAY", "SUMMARY:Reminder - Soon", "DTSTART:20250101T000000Z", "END:VALARM",
            "SUMMARY:Real - Match", "DTSTART:20261218T170000Z",
            "END:VEVENT",
            "END:VCALENDAR",
        ).joinToString("\r\n")
        val found = parseText(text)
        assertEquals(1, found.size)
        assertEquals("Real", found[0].home)
        assertEquals(utc("2026-12-18T17:00:00Z"), found[0].kickoffUtc)
    }

    @Test
    fun `only VEVENT blocks are read`() {
        val text = listOf(
            "BEGIN:VCALENDAR",
            "BEGIN:VTIMEZONE", "TZID:Europe/Istanbul", "BEGIN:STANDARD", "DTSTART:19700101T000000", "SUMMARY:Not - AMatch", "END:STANDARD", "END:VTIMEZONE",
            "BEGIN:VTODO", "UID:todo", "DTSTART:20261218T170000Z", "SUMMARY:Task - Force", "END:VTODO",
            "BEGIN:VEVENT", "UID:real", "DTSTART:20261218T170000Z", "SUMMARY:Home - Away",
            "BEGIN:VALARM", "ACTION:DISPLAY", "SUMMARY:Alarm - Text", "DTSTART:20250101T000000Z", "END:VALARM",
            "END:VEVENT", "END:VCALENDAR",
        ).joinToString("\r\n")
        val fixtures = parseText(text)
        assertEquals(listOf("real"), ids(fixtures))
        assertEquals("Home", fixtures[0].home)
        assertEquals(utc("2026-12-18T17:00:00Z"), fixtures[0].kickoffUtc)
    }

    @Test
    fun `a truncated last event is dropped`() {
        val text = t.calendar(listOf(event("UID:a", "SUMMARY:A - B", "DTSTART:20261218T170000Z"))).removeSuffix("END:VCALENDAR\r\n") +
            "BEGIN:VEVENT\r\nUID:cut\r\nSUMMARY:C - D\r\nDTSTART:20261219T170000Z\r\n"
        assertEquals(listOf("a"), ids(parseText(text)))
    }

    @Test
    fun `empty and garbage text give no fixtures and no crash`() {
        for (text in listOf("", "\r\n\r\n", "hello", "BEGIN:VCALENDAR", "\u0000\u0001:::;;;", "END:VEVENT\r\nEND:VEVENT", " \r\n \r\n", "\uFEFF")) {
            assertTrue(parseText(text).isEmpty(), text)
        }
    }

    @Test
    fun `garbage never crashes`() {
        val inputs = listOf(
            "", "\r\n\r\n", "BEGIN:VEVENT", "END:VEVENT", "no colon here\nSUMMARY", ":::\n;;;\n", "BEGIN:VEVENT\nSUMMARY:A - B",
            "BEGIN:VEVENT\nBEGIN:VEVENT\nUID:r\nDTSTART:20261218T170000Z\nSUMMARY:A - B\nEND:VEVENT\nEND:VEVENT",
            " leading fold\n continuation",
            "\uFEFFBEGIN:VEVENT\nUID:bom\nDTSTART:20261218T170000Z\nSUMMARY:A - B\nEND:VEVENT",
            "BEGIN:VEVENT\nDTSTART;TZID=\"Europe/Istanbul:20261218T170000\nSUMMARY:A - B\nEND:VEVENT",
            "BEGIN:VEVENT\nSUMMARY:A - B (\nDTSTART:20261218T170000Z\nEND:VEVENT",
            "BEGIN:VEVENT\nSUMMARY:\\\nDTSTART:20261218T170000Z\nEND:VEVENT",
        )
        for (text in inputs) parseText(text)
        // an event that restarts (no END) is replaced by the next one; one that is cut off at the end is dropped
        assertEquals(listOf("r"), ids(parseText(inputs[7])))
        assertEquals(emptyList(), parseText(inputs[6]))
        assertEquals(listOf("bom"), ids(parseText(inputs[9])))
    }

    // ---- names, order ------------------------------------------------------------------------------------------

    @Test
    fun `property names are not case sensitive`() {
        val m = parseText("begin:vcalendar\r\nbegin:vevent\r\nuid:low\r\nsummary:A - B\r\ndtstart;value=date:20261222\r\nend:vevent\r\nend:vcalendar\r\n").single()
        assertEquals("low", m.id)
        assertEquals("2026-12-22", m.dateOnly)
        // lower case names and a zone, with the value in the usual capitals
        val timed = parseText("begin:vevent\nuid:low2\nsummary:A - B\ndtstart;tzid=Europe/Istanbul:20261218T200000\nend:vevent\n").single()
        assertEquals(utc("2026-12-18T17:00:00Z"), timed.kickoffUtc)
    }

    @Test
    fun `sorts by kick-off then home name, a day-only event at midnight UTC of its day`() {
        val text = t.calendar(
            listOf(
                event("UID:late", "SUMMARY:Zeta - Q", "DTSTART:20261219T170000Z"),
                event("UID:bursa", "SUMMARY:Bursaspor - Q", "DTSTART:20261218T170000Z"),
                event("UID:antalya", "SUMMARY:Antalyaspor - Q", "DTSTART:20261218T170000Z"),
                event("UID:day", "SUMMARY:Mersin - Q", "DTSTART;VALUE=DATE:20261218"),
                event("UID:early", "SUMMARY:Yeni - Q", "DTSTART:20261217T170000Z"),
                event("UID:midnight", "SUMMARY:Adana - Q", "DTSTART:20261219T000000Z"),
            ),
        )
        assertEquals(listOf("early", "day", "antalya", "bursa", "midnight", "late"), ids(IcsFixtureParser.parse(text, "Süper Lig", false)))
    }

    @Test
    fun `sorted by kick-off then home name`() {
        val fixtures = parse(
            event("UID:o1", "DTSTART:20261219T170000Z", "SUMMARY:Zeta - Y"),
            event("UID:o2", "DTSTART:20261218T170000Z", "SUMMARY:Beta - Y"),
            event("UID:o3", "DTSTART:20261218T170000Z", "SUMMARY:Alfa - Y"),
            event("UID:o4", "DTSTART;VALUE=DATE:20261218", "SUMMARY:Gama - Y"),
            event("UID:o5", "DTSTART:20261218T000000Z", "SUMMARY:Alfa - Z"),
            event("UID:o6", "DTSTART:20261217T230000Z", "SUMMARY:Omega - Y"),
        )
        // 17 Dec 23:00, then the day-only ones at 18 Dec 00:00 (Alfa, Gama), then 18 Dec 17:00 (Alfa, Beta), then 19 Dec
        assertEquals(listOf("o6", "o5", "o4", "o3", "o2", "o1"), ids(fixtures))
    }

    // ---- size ----------------------------------------------------------------------------------------------------

    @Test
    fun `a 1_3 MB feed with 2000 events parses in well under a second`() {
        val padding = "x".repeat(480)
        val text = buildString {
            append("BEGIN:VCALENDAR\r\nVERSION:2.0\r\n")
            for (i in 0 until 2000) {
                val day = 1 + i % 28
                append("BEGIN:VEVENT\r\nUID:perf-$i@test\r\nSUMMARY:Team ${i} - Rival ${i} (1-0)\r\n")
                append("DTSTART:2026${(1 + i % 12).toString().padStart(2, '0')}${day.toString().padStart(2, '0')}T170000Z\r\n")
                append("DESCRIPTION:")
                padding.chunked(60).forEachIndexed { n, part -> append(if (n == 0) "" else "\r\n ").append(part) }
                append("\r\nLOCATION:Ground\\, $i\r\nEND:VEVENT\r\n")
            }
            append("END:VCALENDAR\r\n")
        }
        assertTrue(text.length > 1_200_000, "test data is ${text.length} characters")
        val started = System.nanoTime()
        val found = parseText(text)
        val millis = (System.nanoTime() - started) / 1_000_000
        assertEquals(2000, found.size)
        assertTrue(millis < 1000, "took $millis ms")
    }

    @Test
    fun `a big file parses in well under a second`() {
        fun pad2(value: Int) = if (value < 10) "0$value" else "$value"
        // folded at 75 characters like a real feed
        fun fold(line: String): String {
            val out = StringBuilder()
            var rest = line
            while (rest.isNotEmpty()) {
                val chunk = rest.take(if (out.isEmpty()) 75 else 74)
                out.append(if (out.isEmpty()) "" else "\r\n ").append(chunk)
                rest = rest.drop(chunk.length)
            }
            return out.toString()
        }
        val filler = "Lorem ipsum dolor sit amet, ".repeat(16)
        val events = (0 until 2000).map { i ->
            val stamp = "2026${pad2(1 + i % 12)}${pad2(1 + i % 28)}T${pad2(10 + i % 12)}0000Z"
            event(
                "UID:big-$i@example.test", "DTSTAMP:20261201T000000Z", "DTSTART:$stamp", "DTEND:$stamp",
                "SUMMARY:Takım $i - Rakip $i (1-0)", "CATEGORIES:Football", fold("DESCRIPTION:$filler"),
                "LOCATION:Saha $i\\, Şehir", "TRANSP:TRANSPARENT",
            )
        }
        val text = t.calendar(events)
        assertTrue(text.toByteArray().size > 1_200_000)
        val started = System.nanoTime()
        val fixtures = IcsFixtureParser.parse(text, "Test", false)
        val seconds = (System.nanoTime() - started) / 1e9
        assertEquals(2000, fixtures.size)
        assertEquals(2000, fixtures.count { it.finished })
        assertTrue(seconds < 1.0, "took $seconds s")
        assertEquals(true, fixtures.first().venueName?.startsWith("Saha "))
        for ((a, b) in fixtures.zipWithNext()) {
            assertTrue((a.kickoffUtc ?: Instant.MIN) <= (b.kickoffUtc ?: Instant.MIN))
        }
    }
}
