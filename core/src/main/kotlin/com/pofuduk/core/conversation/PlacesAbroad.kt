package com.pofuduk.core.conversation

import com.pofuduk.core.data.TurkishProvinces
import com.pofuduk.core.data.WorldCities
import com.pofuduk.core.model.Place

/**
 * The places abroad in "Konum seç". The results in Turkey are shown first; this decides whether the whole world is searched as
 * well, and which of its results are added below them. Port of iOS `PlacesAbroad.swift`; the travel screen's
 * [DestinationResolver] follows the same rule with its own lists.
 */
object PlacesAbroad {
    /** A result this close to a listed city is that city, whatever the geocoder calls it ("London", "Londra"). */
    private const val SAME_CITY_KM = 20.0

    /** False when the typed name itself is there already, also in the offline lists of the picker. */
    fun isSearchNeeded(text: String, inTurkey: List<Place>): Boolean =
        !isNamed(text, TurkishProvinces.search(text).map { it.place } + inTurkey + listedCities(text))

    /** What the worldwide search adds, named by the city. No two of them have the same name and province. */
    fun additions(results: List<Place>, text: String): List<Place> =
        unlisted(results.filter { !it.isInTurkey }, cities = listedCities(text)).map { it.withoutCountyAbroad }

    /** What stands under the name of a place abroad: its province or region; the county if that is the name already. */
    fun detail(place: Place): String? = if (place.province == place.name) place.district else place.province

    /** The typed name itself is there ("Kadıköy", "Berlin"): the geocoder is not asked a second time. */
    internal fun isNamed(text: String, listed: List<Place>): Boolean = PlaceMention.firstMatch(text, listed, exactly = true) != null

    /** Without countries, repetitions and the [cities] that are in the list already. */
    internal fun unlisted(results: List<Place>, cities: List<Place>): List<Place> = results
        .filter { it.name != PlaceMention.UNNAMED_PLACE }
        .filter { p -> cities.none { TurkishProvinces.distanceKm(it.coordinate, p.coordinate) < SAME_CITY_KM } }
        .distinctBy { it.name to it.province }

    private fun listedCities(text: String): List<Place> =
        WorldCities.Region.entries.flatMap { WorldCities.search(text, it) }.map { it.place }
}
