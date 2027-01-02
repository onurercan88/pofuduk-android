package com.pofuduk.core

import com.pofuduk.core.conversation.PlaceMention
import com.pofuduk.core.conversation.PlacePickerSearch
import com.pofuduk.core.conversation.PlacesAbroad
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.Place
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "Konum seç": which places are listed under "İlçe ve şehir sonuçları", and when the whole world is searched. */
class PlacePickerSearchTest {
    private val searchedWorldwide = mutableListOf<String>()

    private fun turkish(name: String, district: String? = null) = Place(
        name = name, district = district, province = name, coordinate = Coordinate(40.99, 29.03),
        timeZoneIdentifier = "Europe/Istanbul", source = LocationSource.MANUAL,
    )

    /** As the geocoder tells it: with a county, without a time zone. */
    private fun abroad(name: String, province: String? = null, county: String? = null, at: Coordinate = Coordinate(48.37, 10.90)) = Place(
        name = name, district = county, province = province, coordinate = at, timeZoneIdentifier = "", source = LocationSource.MANUAL,
    )

    /** Every list that is shown for the text, the last one being the full one. */
    private suspend fun lists(text: String, inTurkey: List<Place> = emptyList(), anywhere: List<Place> = emptyList()): List<List<Place>> =
        PlacePickerSearch(inTurkey = { inTurkey }, anywhere = { searchedWorldwide += it; anywhere }).results(text).toList()

    @Test fun aCityAbroadIsFoundAndNamedWithoutItsCounty() = runTest {
        val (first, second) = lists("Augsburg", anywhere = listOf(abroad("Augsburg", "Bayern", county = "Schwaben")))
        assertEquals(emptyList(), first)
        assertEquals(listOf("Augsburg"), searchedWorldwide)
        assertEquals("Augsburg", second.single().displayName)
        assertEquals("Bayern", second.single().province)
        assertEquals("", second.single().timeZoneIdentifier, "asked for once it is chosen")
    }

    @Test fun placesAbroadAreAddedBelowTheTurkishOnes() = runTest {
        val kartal = turkish("İstanbul", district = "Kartal")
        val kartuzy = abroad("Kartuzy", at = Coordinate(54.33, 18.20))
        val (first, second) = lists("Kart", inTurkey = listOf(kartal), anywhere = listOf(kartal, kartuzy))
        assertEquals(listOf(kartal), first)
        assertEquals(listOf(kartal, kartuzy), second)
    }

    @Test fun theWorldIsNotSearchedForANameThatIsThere() = runTest {
        val kadikoy = turkish("İstanbul", district = "Kadıköy")
        assertEquals(listOf(listOf(kadikoy)), lists("Kadıköy", inTurkey = listOf(kadikoy)))
        assertEquals(listOf(listOf(kadikoy)), lists("kadikoy ", inTurkey = listOf(kadikoy)))
        assertEquals(listOf(emptyList()), lists("Muğla"), "a province")
        assertEquals(listOf(emptyList()), lists("Londra"), "a listed city")
        assertTrue(searchedWorldwide.isEmpty())
    }

    @Test fun theWorldIsSearchedForAPartOfAName() = runTest {
        lists("Kadı", inTurkey = listOf(turkish("İstanbul", district = "Kadıköy")))
        lists("London")
        lists("Almanya")
        assertEquals(listOf("Kadı", "London", "Almanya"), searchedWorldwide, "the list has Londra, and no city called Almanya")
    }

    @Test fun whatIsListedAlreadyIsLeftOut() = runTest {
        val results = listOf(
            turkish("Bursa"),
            abroad("Bursa", "Bursa", at = Coordinate(40.19, 29.06)),
            abroad(PlaceMention.UNNAMED_PLACE),
            abroad("London", "England", at = Coordinate(51.51, -0.12)),
            abroad("London", "Ontario", county = "Middlesex County", at = Coordinate(42.98, -81.25)),
            abroad("London", "Ontario", at = Coordinate(42.99, -81.24)),
        )
        assertEquals(listOf("London" to "Ontario"), lists("London", anywhere = results).last().map { it.name to it.province })
    }

    /** Only what the text finds in the world list stands below: "Neuss" is near Düsseldorf, which is not there. */
    @Test fun aTownNearAListedCityIsOfferedWhenThatCityIsNotListed() = runTest {
        val neuss = abroad("Neuss", "Kuzey Ren-Vestfalya", at = Coordinate(51.20, 6.69))
        assertEquals(listOf(neuss), lists("Neuss", anywhere = listOf(neuss)).last())
    }

    @Test fun theSameNameInTwoRegionsIsListedTwice() = runTest {
        val illinois = abroad("Springfield", "Illinois", at = Coordinate(39.80, -89.64))
        val missouri = abroad("Springfield", "Missouri", at = Coordinate(37.21, -93.29))
        val found = lists("Springfield", anywhere = listOf(illinois, missouri)).last()
        assertEquals(listOf("Illinois", "Missouri"), found.map(PlacesAbroad::detail))
    }

    @Test fun underTheNameStandsTheRegionOrTheCounty() {
        assertEquals("Bayern", PlacesAbroad.detail(abroad("Augsburg", "Bayern")))
        assertNull(PlacesAbroad.detail(abroad("Hamburg", "Hamburg")), "not the same twice")
        assertEquals("Schwaben", PlacesAbroad.detail(abroad("Bayern", "Bayern", county = "Schwaben")))
        assertNull(PlacesAbroad.detail(abroad("Monako")))
    }

    @Test fun nothingIsFoundAnywhere() = runTest {
        assertEquals(listOf(emptyList()), lists("Qqqq"))
        assertEquals(listOf("Qqqq"), searchedWorldwide)
    }

    /** The geocoder of older phones answers even when nobody waits any more: that must not reach the list. */
    @Test fun anAnswerToAnOlderTextIsNotShown() = runTest {
        val shown = mutableListOf<List<Place>>()
        val late = PlacePickerSearch(
            inTurkey = { emptyList() },
            anywhere = { withContext(NonCancellable) { delay(1_000) }; listOf(abroad("Augsburg", "Bayern")) },
        )
        val older = launch { late.results("Augsburg").collect { shown += it } }
        delay(500)
        older.cancel()
        older.join()
        assertEquals(listOf(emptyList()), shown)
    }
}
