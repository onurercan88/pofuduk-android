package com.pofuduk.core.conversation

import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.Place

/**
 * Looks up a name from a question with the platform geocoder. Android's geocoder gives no time zone, so a result
 * abroad comes with an empty one, which is asked for only once the result really is the named place
 * ([PlaceMention]); without it the forecast's days and hours would be wrong, so there is then no place.
 */
class PlaceLookup(
    private val search: suspend (name: String) -> List<Place>,
    private val zoneAt: suspend (Coordinate) -> String?,
) {
    suspend fun find(mention: String, exactly: Boolean): Place? {
        val match = PlaceMention.firstMatch(mention, search(mention), exactly) ?: return null
        if (match.timeZoneIdentifier.isNotEmpty()) return match
        val zone = zoneAt(match.coordinate) ?: return null
        return match.copy(timeZoneIdentifier = zone)
    }
}
