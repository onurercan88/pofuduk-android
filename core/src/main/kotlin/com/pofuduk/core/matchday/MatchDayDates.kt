package com.pofuduk.core.matchday

import java.time.Instant

/** A calendar date as numbers (not yet checked unless it comes from [MatchDayDates.parseDateOnly]). */
internal class CalendarDay(val year: Int, val month: Int, val day: Int)

/**
 * Date arithmetic for the match-day code that needs neither `java.time` parsers nor a time zone: a calendar date plus a
 * time of day in UTC becomes an instant by plain arithmetic, so parsing a big calendar file stays fast and gives the same
 * answer on every platform (same sums as `MatchDayDates.swift` in the iOS core).
 */
internal object MatchDayDates {
    /** Days between 1970-01-01 and the (proleptic Gregorian) date. */
    fun daysSinceEpoch(year: Int, month: Int, day: Int): Long {
        val y = if (month <= 2) year - 1 else year
        val era = (if (y >= 0) y else y - 399) / 400
        val yearOfEra = y - era * 400
        val dayOfYear = (153 * ((month + 9) % 12) + 2) / 5 + day - 1
        val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
        return era.toLong() * 146_097 + dayOfEra - 719_468
    }

    fun isValidDate(year: Int, month: Int, day: Int): Boolean {
        if (year !in 1..9999 || month !in 1..12 || day < 1) return false
        val leap = (year % 4 == 0 && year % 100 != 0) || year % 400 == 0
        val lengths = intArrayOf(31, if (leap) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
        return day <= lengths[month - 1]
    }

    /** The instant of a UTC date and time; null when any part is out of range. */
    fun utcInstant(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int): Instant? {
        if (!isValidDate(year, month, day) || hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null
        return Instant.ofEpochSecond(daysSinceEpoch(year, month, day) * 86_400 + hour * 3600 + minute * 60 + second)
    }

    /** "yyyy-MM-dd" (exactly that shape) as year, month, day; null when it is not a real date. */
    fun parseDateOnly(text: String): CalendarDay? {
        if (text.length != 10 || text[4] != '-' || text[7] != '-') return null
        val y = number(text, 0, 4) ?: return null
        val m = number(text, 5, 2) ?: return null
        val d = number(text, 8, 2) ?: return null
        return if (isValidDate(y, m, d)) CalendarDay(y, m, d) else null
    }

    fun dateOnlyString(year: Int, month: Int, day: Int): String = "${pad(year, 4)}-${pad(month, 2)}-${pad(day, 2)}"

    /**
     * "2026-12-18T17:00:00Z" (fractional seconds are dropped; "+03:00" / "+0300" offsets are applied). A capital T and Z
     * only; a leap second or an impossible date gives null.
     */
    fun parseIsoInstant(text: String): Instant? {
        if (text.length < 20 || text[4] != '-' || text[7] != '-' || text[10] != 'T' || text[13] != ':' || text[16] != ':') return null
        val y = number(text, 0, 4) ?: return null
        val mo = number(text, 5, 2) ?: return null
        val d = number(text, 8, 2) ?: return null
        val h = number(text, 11, 2) ?: return null
        val mi = number(text, 14, 2) ?: return null
        val s = number(text, 17, 2) ?: return null
        var i = 19
        if (text[i] == '.') {
            i++
            val digitsStart = i
            while (i < text.length && text[i] in '0'..'9') i++
            if (i == digitsStart) return null
        }
        if (i >= text.length) return null
        var offsetSeconds = 0
        if (text[i] == 'Z') {
            if (i != text.length - 1) return null
        } else if (text[i] == '+' || text[i] == '-') {
            val sign = if (text[i] == '+') 1 else -1
            val rest = text.length - i - 1
            val oh = number(text, i + 1, 2) ?: return null
            val om = if (rest == 5 && text[i + 3] == ':') number(text, i + 4, 2) else if (rest == 4) number(text, i + 3, 2) else return null
            val minutes = om ?: return null
            if (oh > 23 || minutes > 59) return null
            offsetSeconds = sign * (oh * 3600 + minutes * 60)
        } else {
            return null
        }
        val utc = utcInstant(y, mo, d, h, mi, s) ?: return null
        return utc.minusSeconds(offsetSeconds.toLong())
    }

    /** [count] ASCII digits of [text] starting at [from] as a number; null when any of them is not a digit or the text is short. */
    fun number(text: String, from: Int, count: Int): Int? {
        if (from < 0 || from + count > text.length) return null
        var value = 0
        for (i in from until from + count) {
            val c = text[i]
            if (c !in '0'..'9') return null
            value = value * 10 + (c - '0')
        }
        return value
    }

    private fun pad(value: Int, width: Int): String = value.toString().padStart(width, '0')
}

// Foundation's character sets, which Kotlin's trim() does not match exactly (it also trims U+001C..U+001F and keeps U+0085).

/** `CharacterSet.whitespaces`: the Unicode space separators and the tab. */
internal fun Char.isInlineSpace(): Boolean = this == '\t' || Character.getType(this) == Character.SPACE_SEPARATOR.toInt()

/** `CharacterSet.whitespacesAndNewlines`: inline spaces plus U+000A..U+000D, U+0085, U+2028 and U+2029. */
internal fun Char.isSpaceOrNewline(): Boolean = isInlineSpace() || this in '\n'..'\r' || this == '\u0085' || this == '\u2028' || this == '\u2029'

internal fun String.trimInlineSpaces(): String = trim { it.isInlineSpace() }

internal fun String.trimSpacesAndNewlines(): String = trim { it.isSpaceOrNewline() }
