package com.pofuduk.core.matchday

import java.time.Instant
import java.time.LocalDateTime
import java.util.Locale

/**
 * Reads fixtures out of a calendar (RFC 5545 / ICS) file such as the fixtur.es league feeds: `SUMMARY:Home - Away`
 * (`... (2-1)` once played), `DTSTART` in UTC, local time with a `TZID`, or date only, `LOCATION` on UEFA rows.
 * Anything it cannot read is skipped; it never throws or crashes. Same rules as `IcsFixtureParser.swift` in iOS.
 *
 * Lines end with LF or CRLF (a lone CR is not a line end) and one leading byte order mark is ignored. `DTSTART` forms:
 * `20261218T170000Z` (UTC), `20261218T170000` with a `TZID` the platform knows, `20261218` (a day only). A midnight-UTC
 * start is a placeholder: the day is kept, the time is not. A local time without a `TZID`, or with an unknown one, is
 * skipped (never guessed as UTC).
 */
object IcsFixtureParser {
    /**
     * Every VEVENT with a readable "Home - Away" SUMMARY and a DTSTART, sorted by kick-off (a date-only event counts as
     * 00:00 UTC of its day), then by home name.
     */
    fun parse(text: String, competition: String?, isUefa: Boolean): List<MatchFixture> {
        val events = EventReader(competition, isUefa)
        val body = if (text.startsWith('\uFEFF')) text.substring(1) else text
        val logical = StringBuilder()
        var haveLine = false
        var start = 0
        while (start < body.length) {
            var end = body.indexOf('\n', start)
            if (end < 0) end = body.length
            var contentEnd = end
            if (contentEnd > start && body[contentEnd - 1] == '\r') contentEnd--
            // RFC 5545 unfolding: a line that starts with a space or a tab continues the line before it.
            if (haveLine && contentEnd > start && (body[start] == ' ' || body[start] == '\t')) {
                logical.append(body, start + 1, contentEnd)
            } else {
                if (haveLine) events.read(logical.toString())
                logical.setLength(0)
                logical.append(body, start, contentEnd)
                haveLine = true
            }
            start = end + 1
        }
        if (haveLine) events.read(logical.toString())
        return events.sortedFixtures()
    }

    // ---- reading -----------------------------------------------------------------------------------------------

    private class Found(val sortKey: Instant, val fixture: MatchFixture)

    /** The event being read plus the finished ones. A truncated last event (no END:VEVENT) is dropped. */
    private class EventReader(private val competition: String?, private val isUefa: Boolean) {
        private val found = ArrayList<Found>()
        private var inEvent = false

        /** Depth of components inside the event (a VALARM has its own SUMMARY that is not the match). */
        private var nested = 0
        private var summary: String? = null
        private var start: String? = null
        private var startZone: String? = null
        private var location: String? = null
        private var uid: String? = null

        fun read(line: String) {
            // "NAME;PARAM=x:value": the name ends at the first ';' or ':'; a ':' inside quotes belongs to a parameter.
            var nameEnd = -1
            var colon = -1
            var quoted = false
            for (i in line.indices) {
                val c = line[i]
                if (c == '"') {
                    quoted = !quoted
                } else if (!quoted) {
                    if (c == ';' && nameEnd < 0) nameEnd = i else if (c == ':') { colon = i; break }
                }
            }
            if (colon <= 0) return
            if (nameEnd < 0) nameEnd = colon
            val name = line.substring(0, nameEnd).uppercase(Locale.ROOT)
            val value = line.substring(colon + 1)

            when (name) {
                "BEGIN" -> {
                    if (value.trimInlineSpaces().uppercase(Locale.ROOT) == "VEVENT") {
                        reset()
                        inEvent = true
                    } else if (inEvent) {
                        nested++
                    }
                }
                "END" -> {
                    if (!inEvent) return
                    if (value.trimInlineSpaces().uppercase(Locale.ROOT) == "VEVENT") {
                        finishEvent()
                        inEvent = false
                    } else {
                        nested = maxOf(0, nested - 1)
                    }
                }
                "SUMMARY" -> if (inEvent && nested == 0 && summary == null) summary = value
                "LOCATION" -> if (inEvent && nested == 0 && location == null) location = value
                "UID" -> if (inEvent && nested == 0 && uid == null) uid = value
                "DTSTART" -> if (inEvent && nested == 0 && start == null) {
                    start = value
                    startZone = if (nameEnd < colon) parameter("TZID", line.substring(nameEnd + 1, colon)) else null
                }
            }
        }

        /** The value of one parameter ("TZID=Europe/Istanbul" or TZID="Europe/Istanbul"), null when absent or empty. */
        private fun parameter(wanted: String, params: String): String? {
            val parts = ArrayList<StringBuilder>().apply { add(StringBuilder()) }
            var quoted = false
            for (c in params) {
                if (c == '"') quoted = !quoted
                if (c == ';' && !quoted) parts.add(StringBuilder()) else parts.last().append(c)
            }
            for (part in parts) {
                val text = part.toString()
                val equals = text.indexOf('=')
                if (equals < 0) continue
                if (text.substring(0, equals).trimInlineSpaces().uppercase(Locale.ROOT) != wanted) continue
                val value = text.substring(equals + 1).trim { it.isInlineSpace() || it == '"' }
                return value.ifEmpty { null }
            }
            return null
        }

        private fun reset() {
            nested = 0
            summary = null
            start = null
            startZone = null
            location = null
            uid = null
        }

        private fun finishEvent() {
            val raw = summary
            val rawStart = start
            val rawZone = startZone
            val rawLocation = location
            val rawUid = uid
            reset()
            val teams = teams(unescape(raw ?: return)) ?: return
            val whenStarts = startTime(rawStart ?: return, rawZone) ?: return
            val venue = rawLocation?.let { unescape(it).trimSpacesAndNewlines() }?.takeIf { it.isNotEmpty() }
            val key = whenStarts.kickoff?.epochSecond?.toString() ?: (whenStarts.dateOnly ?: "")
            val given = rawUid?.trimSpacesAndNewlines().orEmpty()
            found += Found(
                whenStarts.sortKey,
                MatchFixture(
                    id = given.ifEmpty { "${teams.home}|${teams.away}|$key" },
                    competition = competition,
                    isUefa = isUefa,
                    home = teams.home,
                    away = teams.away,
                    kickoffUtc = whenStarts.kickoff,
                    dateOnly = whenStarts.dateOnly,
                    venueName = venue,
                    finished = teams.finished,
                ),
            )
        }

        fun sortedFixtures(): List<MatchFixture> =
            found.sortedWith(
                compareBy<Found> { it.sortKey }.thenBy { it.fixture.home }.thenBy { it.fixture.away }.thenBy { it.fixture.id },
            ).map { it.fixture }
    }

    // ---- SUMMARY -----------------------------------------------------------------------------------------------

    private class Teams(val home: String, val away: String, val finished: Boolean)

    /**
     * "Home - Away" (split at the first " - " with spaces on both sides, so "Bodrum-Spor" stays one name) with an optional
     * trailing score "(2-1)" / "(2 - 1)" that marks the match as played and is not part of the away name.
     */
    private fun teams(summary: String): Teams? {
        var text = summary.trimSpacesAndNewlines()
        var finished = false
        scoreStart(text)?.let {
            text = text.substring(0, it).trimSpacesAndNewlines()
            finished = true
        }
        val split = text.indexOf(" - ")
        if (split < 0) return null
        val home = text.substring(0, split).trimSpacesAndNewlines()
        val away = text.substring(split + 3).trimSpacesAndNewlines()
        return if (home.isEmpty() || away.isEmpty()) null else Teams(home, away, finished)
    }

    /** Index of the "(" of a trailing "(2-1)" / "(2 - 1)", null when the text does not end in a score. */
    private fun scoreStart(text: String): Int? {
        if (!text.endsWith(')')) return null
        val open = text.lastIndexOf('(')
        if (open < 0) return null
        val end = text.length - 1
        var i = open + 1
        fun digits(): Boolean {
            val from = i
            while (i < end && text[i] in '0'..'9') i++
            return i > from
        }
        fun spaces() { while (i < end && text[i] == ' ') i++ }
        if (!digits()) return null
        spaces()
        if (i >= end || text[i] != '-') return null
        i++
        spaces()
        if (!digits() || i != end) return null
        return open
    }

    // ---- DTSTART -----------------------------------------------------------------------------------------------

    private class StartTime(
        val kickoff: Instant?,
        val dateOnly: String?,
        /** The instant used for sorting: the kick-off, or 00:00 UTC of the day. */
        val sortKey: Instant,
    )

    /**
     * "20261218T170000Z" (UTC), "20261218T170000" with a known TZID, "20261218" (a date). Midnight UTC is a placeholder that
     * stands for "some time that day": date only. Null when unreadable, or local time without a known zone.
     */
    private fun startTime(value: String, zone: String?): StartTime? {
        val v = value.trimSpacesAndNewlines()
        if (v.length < 8) return null
        val y = MatchDayDates.number(v, 0, 4) ?: return null
        val mo = MatchDayDates.number(v, 4, 2) ?: return null
        val d = MatchDayDates.number(v, 6, 2) ?: return null
        if (!MatchDayDates.isValidDate(y, mo, d)) return null
        val day = MatchDayDates.dateOnlyString(y, mo, d)
        val midnight = Instant.ofEpochSecond(MatchDayDates.daysSinceEpoch(y, mo, d) * 86_400)
        if (v.length == 8) return StartTime(null, day, midnight)

        if ((v.length != 15 && v.length != 16) || v[8] != 'T') return null
        val h = MatchDayDates.number(v, 9, 2) ?: return null
        val mi = MatchDayDates.number(v, 11, 2) ?: return null
        val s = MatchDayDates.number(v, 13, 2) ?: return null
        if (h !in 0..23 || mi !in 0..59 || s !in 0..59) return null
        if (v.length == 16) {
            if (v[15] != 'Z') return null
            val instant = MatchDayDates.utcInstant(y, mo, d, h, mi, s) ?: return null
            if (h == 0 && mi == 0 && s == 0) return StartTime(null, day, midnight)
            return StartTime(instant, null, instant)
        }
        // Local time: only with a zone the platform knows ("Europe/Istanbul"); a time without a zone is skipped, never guessed.
        if (zone == null || !MatchDayZone.isKnown(zone)) return null
        val instant = LocalDateTime.of(y, mo, d, h, mi, s).atZone(MatchDayZone.resolve(zone)).toInstant()
        return StartTime(instant, null, instant)
    }

    // ---- text escapes ------------------------------------------------------------------------------------------

    /** iCalendar TEXT escapes: `\\` `\;` `\,` and `\n` / `\N` (a line break). Any other backslash stays as it is. */
    internal fun unescape(value: String): String {
        if (value.indexOf('\\') < 0) return value
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                val next = value[i + 1]
                if (next == 'n' || next == 'N') { out.append('\n'); i += 2; continue }
                if (next == '\\' || next == ';' || next == ',') { out.append(next); i += 2; continue }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }
}
