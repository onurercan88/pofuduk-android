package com.pofuduk.app.home

import com.pofuduk.core.data.TurkishProvinces
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.Place
import kotlin.test.Test
import kotlin.test.assertEquals

/** "Konum seç": two rows with the same key would crash the list. */
class LocationPickerTest {
    private fun place(name: String, province: String?, district: String? = null, zone: String = "", at: Coordinate = Coordinate(39.80, -89.64)) =
        Place(name, district, province, at, zone, LocationSource.MANUAL)

    @Test
    fun everyResultHasAKeyOfItsOwn() {
        val kadikoy = TurkishProvinces.search("İstanbul").first().place.copy(district = "Kadıköy")
        val results = listOf(
            kadikoy, kadikoy.copy(district = "Kartal"), kadikoy.copy(district = null),
            place("Springfield", "Illinois"), place("Springfield", "Missouri"), place("Springfield", null),
            place("İstanbul", "İstanbul"), // a namesake abroad
        )
        assertEquals(results.size, results.map(::resultKey).toSet().size)
    }
}
