package com.pofuduk.core.matchday

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import java.time.Instant

// "Maç günü": the weather where a favourite club plays its next match. The shared contract is MATCHDAY.md in the iOS
// repository; this package is the pure core of it (no UI, no networking). Same names and rules as iOS `MatchDay/`.

/** Why match-day data was refused. Everything that comes from the network or a file ends up here, never in a crash. */
sealed class MatchDayException(message: String) : Exception(message) {
    /** Not JSON, not the expected shape, or a value of the wrong type (iOS `malformedJson`). */
    class MalformedJson : MatchDayException("malformed JSON")

    /** A field the contract requires is absent (or blank). */
    class MissingField(val field: String) : MatchDayException("missing field: $field")

    /** A date or instant that does not parse (iOS `badDate`). */
    class InvalidDate(val field: String, val value: String) : MatchDayException("invalid date in $field: $value")

    /** A club-catalog entry that fails validation; the whole catalog is refused. [clubId] is "#<position>" when the club has no id. */
    class InvalidClub(val clubId: String) : MatchDayException("invalid club $clubId")
}

/**
 * One football match. A time of day is known ([kickoffUtc]) or only a day ([dateOnly], "yyyy-MM-dd"); the fields
 * [venueName], [venueLat] and [venueLon] are the source's own venue (UEFA rows) and may be absent.
 */
data class MatchFixture(
    val id: String,
    val competition: String? = null,
    val isUefa: Boolean = false,
    val home: String,
    val away: String,
    val kickoffUtc: Instant? = null,
    val dateOnly: String? = null,
    val venueName: String? = null,
    val venueLat: Double? = null,
    val venueLon: Double? = null,
    val finished: Boolean = false,
) {
    companion object {
        /** The contract's `"match"` object. */
        fun decode(json: String): MatchFixture = MatchDayJson.guarded { fromJson(MatchDayJson.parseObject(json)) }

        fun decode(data: ByteArray): MatchFixture = decode(data.toString(Charsets.UTF_8))

        /**
         * Required: `id`, `home`, `away` and at least one of `kickoffUtc` / `dateOnly`. Every text is trimmed and a blank
         * one counts as absent. `uefa` and `finished` default to false. Coordinates that are not a complete pair inside
         * -90..90 / -180..180 are both left out (the resolver then falls back to the club table) rather than failing the
         * whole match.
         */
        internal fun fromJson(o: JsonObject): MatchFixture {
            val kickoff = o.optText("kickoffUtc")?.let { MatchDayJson.instant("kickoffUtc", it) }
            val dateOnly = o.optText("dateOnly")?.let { MatchDayJson.dateOnly("dateOnly", it) }
            val lat = o.optDouble("venueLat")
            val lon = o.optDouble("venueLon")
            val hasCoordinates = lat != null && lon != null && lat.isFinite() && lon.isFinite() &&
                lat in -90.0..90.0 && lon in -180.0..180.0
            val id = o.requiredText("id")
            val home = o.requiredText("home")
            val away = o.requiredText("away")
            // A match without any date or time cannot be planned.
            if (kickoff == null && dateOnly == null) throw MatchDayException.MissingField("kickoffUtc")
            return MatchFixture(
                id = id,
                competition = o.optText("competition"),
                isUefa = o.optBoolean("uefa") ?: false,
                home = home,
                away = away,
                kickoffUtc = kickoff,
                dateOnly = dateOnly,
                venueName = o.optText("venueName"),
                venueLat = if (hasCoordinates) lat else null,
                venueLon = if (hasCoordinates) lon else null,
                finished = o.optBoolean("finished") ?: false,
            )
        }
    }
}

/** The answer of `GET /next?club=<id>`: [match] is null when the club has no match in the Worker's window. */
data class NextMatchResponse(val club: String, val generatedAt: Instant, val match: MatchFixture?) {
    companion object {
        /** `club`, `generatedAt` and the `match` key itself are required (null is a valid value for `match`, absence is a broken answer). */
        fun decode(json: String): NextMatchResponse = MatchDayJson.guarded {
            val o = MatchDayJson.parseObject(json)
            val club = o.requiredText("club")
            val generatedAt = MatchDayJson.instant("generatedAt", o.requiredText("generatedAt"))
            if ("match" !in o) throw MatchDayException.MissingField("match")
            val match = when (val m = o["match"]) {
                is JsonNull -> null
                is JsonObject -> MatchFixture.fromJson(m)
                else -> throw MatchDayException.MalformedJson()
            }
            NextMatchResponse(club, generatedAt, match)
        }

        fun decode(data: ByteArray): NextMatchResponse = decode(data.toString(Charsets.UTF_8))
    }
}

/** A field with the wrong JSON type (a number where text belongs, ...). */
internal class JsonFieldTypeException(val field: String) : Exception("wrong type: $field")

internal object MatchDayJson {
    /** Anything that is not already a [MatchDayException] (a type mismatch, a parser failure) becomes `MalformedJson`. */
    inline fun <T> guarded(block: () -> T): T = try {
        block()
    } catch (e: MatchDayException) {
        throw e
    } catch (e: Exception) {
        throw MatchDayException.MalformedJson()
    } catch (e: StackOverflowError) { // absurdly deep nesting
        throw MatchDayException.MalformedJson()
    }

    fun parseObject(text: String): JsonObject {
        val element = try {
            Json.parseToJsonElement(if (text.startsWith('\uFEFF')) text.substring(1) else text)
        } catch (e: Exception) { // broken JSON
            throw MatchDayException.MalformedJson()
        } catch (e: StackOverflowError) {
            throw MatchDayException.MalformedJson()
        }
        return element as? JsonObject ?: throw MatchDayException.MalformedJson()
    }

    fun instant(field: String, text: String): Instant = MatchDayDates.parseIsoInstant(text) ?: throw MatchDayException.InvalidDate(field, text)

    /** "yyyy-MM-dd" of a real calendar day. */
    fun dateOnly(field: String, text: String): String {
        MatchDayDates.parseDateOnly(text) ?: throw MatchDayException.InvalidDate(field, text)
        return text
    }
}

internal fun JsonObject.optString(key: String): String? {
    val value = this[key]
    if (value == null || value is JsonNull) return null
    if (value !is JsonPrimitive || !value.isString) throw JsonFieldTypeException(key)
    return value.content
}

/** A text field, trimmed; null when it is absent, null or blank. */
internal fun JsonObject.optText(key: String): String? = optString(key)?.trimSpacesAndNewlines()?.takeIf { it.isNotEmpty() }

/** A text field that must be there and not blank. */
internal fun JsonObject.requiredText(key: String): String = optText(key) ?: throw MatchDayException.MissingField(key)

internal fun JsonObject.optDouble(key: String): Double? {
    val value = this[key]
    if (value == null || value is JsonNull) return null
    if (value !is JsonPrimitive || value.isString) throw JsonFieldTypeException(key)
    return value.doubleOrNull ?: throw JsonFieldTypeException(key)
}

internal fun JsonObject.optBoolean(key: String): Boolean? {
    val value = this[key]
    if (value == null || value is JsonNull) return null
    if (value !is JsonPrimitive || value.isString) throw JsonFieldTypeException(key)
    return value.booleanOrNull ?: throw JsonFieldTypeException(key)
}
