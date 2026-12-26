package com.pofuduk.core

import com.pofuduk.core.conversation.DestinationResolver
import com.pofuduk.core.conversation.PlaceMention
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.Place
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** "Nereye?": which places are offered for what is typed, in which order, and when the whole world is searched. */
class DestinationResolverTest {
    private val searchedWorldwide = mutableListOf<String>()

    private fun turkish(name: String, district: String? = null) = Place(
        name = name, district = district, province = name, coordinate = Coordinate(40.99, 29.03),
        timeZoneIdentifier = "Europe/Istanbul", source = LocationSource.MANUAL,
    )

    /** As the geocoder tells it: with a county, without a time zone. */
    private fun abroad(name: String, province: String? = null, county: String? = null, at: Coordinate = Coordinate(49.41, 8.69)) = Place(
        name = name, district = county, province = province, coordinate = at, timeZoneIdentifier = "", source = LocationSource.MANUAL,
    )

    /** Every list that is shown for the text, the last one being the full one. */
    private fun lists(text: String, inTurkey: List<Place> = emptyList(), anywhere: List<Place> = emptyList()): List<List<Place>> =
        runBlocking {
            DestinationResolver(inTurkey = { inTurkey }, anywhere = { searchedWorldwide += it; anywhere }).candidates(text).toList()
        }

    @Test fun aTurkishDistrictIsFoundWithOneSearch() {
        val kadikoy = turkish("İstanbul", district = "Kadıköy")
        assertEquals(listOf(listOf(kadikoy)), lists("Kadıköy", inTurkey = listOf(kadikoy)))
        assertTrue(searchedWorldwide.isEmpty())
    }

    @Test fun aProvinceComesFirstAndOnce() {
        val nilufer = turkish("Bursa", district = "Nilüfer")
        val found = lists("Bursa'ya", inTurkey = listOf(turkish("Bursa"), nilufer)).last()
        assertEquals(listOf("Bursa", "Nilüfer, Bursa"), found.map { it.displayName })
    }

    @Test fun aListedCityAbroadNeedsNoSearch() {
        val london = lists("Londra").single().single()
        assertEquals("Londra", london.displayName)
        assertEquals("Birleşik Krallık", london.province)
        assertEquals("Europe/London", london.timeZoneIdentifier)
        assertTrue(searchedWorldwide.isEmpty())
    }

    @Test fun aCityAbroadIsNamedWithoutItsCounty() {
        val found = lists("Heidelberg", anywhere = listOf(abroad("Heidelberg", "Baden-Württemberg", county = "Karlsruhe Bölgesi")))
        assertEquals(listOf("Heidelberg"), searchedWorldwide)
        assertEquals("Heidelberg", found.last().single().displayName)
        assertEquals("Baden-Württemberg", found.last().single().province)
        assertEquals("", found.last().single().timeZoneIdentifier, "asked for with the forecast")
    }

    @Test fun placesAbroadAreAddedBelowWhatIsShown() {
        val kartal = turkish("İstanbul", district = "Kartal")
        val kartuzy = abroad("Kartuzy", at = Coordinate(54.33, 18.20))
        val (first, second) = lists("Kart", inTurkey = listOf(kartal), anywhere = listOf(kartal, kartuzy))
        assertEquals(listOf("Kartal, İstanbul", "Cakarta"), first.map { it.displayName })
        assertEquals(first.map { it.displayName } + "Kartuzy", second.map { it.displayName })
    }

    @Test fun aListedCityACountryAndARepetitionAreLeftOut() {
        val results = listOf(
            abroad("Genève", "Genève", at = Coordinate(46.204, 6.143)),
            abroad(PlaceMention.UNNAMED_PLACE),
            abroad("Cenevre", "New York", county = "Ontario County", at = Coordinate(42.87, -76.99)),
            abroad("Cenevre", "New York", at = Coordinate(42.88, -76.98)),
        )
        assertEquals(listOf("İsviçre", "New York"), lists("Cenev", anywhere = results).last().map { it.province })
    }

    @Test fun turkishDistrictsAreNotPushedOutByAWholeCountry() {
        val districts = List(8) { turkish("Ankara", district = "İlçe $it") }
        val found = lists("Almanya", inTurkey = districts).single()
        assertEquals(12, found.size)
        assertEquals(districts, found.take(8))
        assertEquals(5, lists("Almanya").single().size)
    }
}
