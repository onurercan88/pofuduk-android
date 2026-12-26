package com.pofuduk.core.conversation

import com.pofuduk.core.data.TurkishProvinces
import com.pofuduk.core.data.WorldCities
import com.pofuduk.core.model.Place
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * "Nereye?": the places offered for what is typed in the travel screen. Provinces first (also for "Bursa'ya"), then the
 * geocoder's Turkish districts, a few cities of the offline world list, and last what the geocoder knows abroad.
 */
class DestinationResolver(
    private val inTurkey: suspend (text: String) -> List<Place>,
    private val anywhere: suspend (text: String) -> List<Place>,
) {
    /**
     * The list, and a longer one if the geocoder knows more places abroad: they go to the end, so no row moves under the
     * finger. Their time zone is still empty ([PlaceLookup.withTimeZone]).
     */
    fun candidates(text: String): Flow<List<Place>> = flow {
        val provinces = (listOfNotNull(WeatherQueryParser().province(text)) + TurkishProvinces.search(text).take(5))
            .distinct().map { it.place }
        val districts = inTurkey(text).filter { p -> provinces.none { it.displayName == p.displayName } }
        // The country stands under the name, as in the location picker.
        val cities = WorldCities.Region.entries.flatMap { WorldCities.search(text, it) }.take(MAX_LISTED_CITIES)
            .map { it.place.copy(province = it.country) }
        val found = (provinces + districts + cities).take(MAX_CANDIDATES)
        emit(found)
        // The typed name itself is there ("Kadıköy", "Berlin"): the geocoder is not asked a second time.
        if (found.size == MAX_CANDIDATES || PlaceMention.firstMatch(text, found, exactly = true) != null) return@flow
        val abroad = anywhere(text)
            // Results in Turkey come with their time zone; they were searched for above.
            .filter { it.timeZoneIdentifier.isEmpty() && it.name != PlaceMention.UNNAMED_PLACE }
            .filter { p -> cities.none { TurkishProvinces.distanceKm(it.coordinate, p.coordinate) < SAME_CITY_KM } }
            // Abroad the city is the name; the district is a county ("Los Angeles County").
            .map { it.copy(district = null) }
            .distinctBy { it.name to it.province }
        if (abroad.isNotEmpty()) emit((found + abroad).take(MAX_CANDIDATES))
    }

    private companion object {
        const val MAX_CANDIDATES = 12
        /** The list also matches countries: "Almanya" alone would fill the screen. */
        const val MAX_LISTED_CITIES = 5
        /** A result this close to a listed city is that city, whatever the geocoder calls it ("London", "Londra"). */
        const val SAME_CITY_KM = 20.0
    }
}
