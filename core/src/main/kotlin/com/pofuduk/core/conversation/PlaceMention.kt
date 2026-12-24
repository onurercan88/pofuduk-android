package com.pofuduk.core.conversation

import com.pofuduk.core.data.WorldCities
import com.pofuduk.core.model.Place
import kotlin.math.min

/**
 * A name from a question ("Kadıköy'de hava nasıl?") that no offline list knows. The app looks it up with the
 * platform geocoder; this decides whether what came back is the place that was asked about, so a question about one
 * place is never answered with another. Port of iOS `PlaceMention.swift`.
 */
object PlaceMention {
    /** What the geocoder calls a result that has no name of its own (a country, a region): not a place to ask about. */
    const val UNNAMED_PLACE = "Seçilen konum"

    /** What the place of a device fix is called when nobody could name it. */
    const val UNNAMED_HERE = "Bulunduğun konum"

    /** Whether others can be told this name: to them "Bulunduğun konum" would be where they are. */
    fun hasName(place: Place): Boolean = place.name != UNNAMED_PLACE && place.name != UNNAMED_HERE

    /**
     * The result, named as it was asked about ("Kadıköy", not its province "İstanbul"), if its name or district is
     * the mention: the same, its first word(s) ("Frankfurt" ↔ "Frankfurt am Main") or one or two letters off
     * ("Hannovr"). `exactly`: for a guess (a word that may be no name at all) only the same name counts.
     */
    fun named(mention: String, place: Place, exactly: Boolean = false): Place? {
        if (place.name == UNNAMED_PLACE) return null
        val wanted = WorldCities.normalize(mention)
        if (wanted.length < 3) return null
        val label = listOfNotNull(place.name, place.district).firstOrNull { candidate ->
            val name = WorldCities.normalize(candidate)
            when {
                name == wanted -> true
                exactly -> false
                wanted.length >= 4 && (name.startsWith("$wanted ") || name.startsWith("$wanted-")) -> true
                else -> {
                    val allowed = if (wanted.length >= 8) 2 else if (wanted.length >= 5) 1 else 0
                    allowed > 0 && editDistance(wanted, name) <= allowed
                }
            }
        } ?: return null
        return place.copy(name = label, district = null)
    }

    /** The first result that is the named place. */
    fun firstMatch(mention: String, places: List<Place>, exactly: Boolean = false): Place? =
        places.firstNotNullOfOrNull { named(mention, it, exactly) }

    /** Levenshtein distance; names are short, so the plain two-row version is enough. */
    internal fun editDistance(a: String, b: String): Int {
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var previous = IntArray(b.length + 1) { it }
        for ((i, left) in a.withIndex()) {
            val current = IntArray(b.length + 1)
            current[0] = i + 1
            for ((j, right) in b.withIndex()) {
                current[j + 1] = min(min(previous[j + 1] + 1, current[j] + 1), previous[j] + if (left == right) 0 else 1)
            }
            previous = current
        }
        return previous[b.length]
    }
}
