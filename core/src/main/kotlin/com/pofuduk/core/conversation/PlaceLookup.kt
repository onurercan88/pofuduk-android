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
    suspend fun find(mention: String, exactly: Boolean): Place? =
        PlaceMention.firstMatch(mention, search(mention), exactly)?.let { withTimeZone(it) }

    /** The place with its time zone, which is asked for only if it is missing; null when it could not be had. */
    suspend fun withTimeZone(place: Place): Place? {
        if (place.timeZoneIdentifier.isNotEmpty()) return place
        val zone = zoneAt(place.coordinate) ?: return null
        return place.copy(timeZoneIdentifier = zone)
    }
}
