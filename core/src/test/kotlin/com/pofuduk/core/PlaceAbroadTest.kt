package com.pofuduk.core

import com.pofuduk.core.alert.OfficialWarningSource
import com.pofuduk.core.data.TurkishProvinces
import com.pofuduk.core.data.WorldCities
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.Place
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Whether a place is in Turkey, what it is called abroad, and whose official warnings count there. */
class PlaceAbroadTest {
    private fun place(
        name: String, latitude: Double, longitude: Double, zone: String, province: String? = null, district: String? = null,
    ) = Place(name, district, province, Coordinate(latitude, longitude), zone, LocationSource.GPS)

    private val augsburg = place("Augsburg", 48.37, 10.90, "Europe/Berlin", province = "Bayern", district = "Schwaben")
    private val kadikoy = place("İstanbul", 40.99, 29.03, "Europe/Istanbul", province = "İstanbul", district = "Kadıköy")

    @Test fun everyProvinceIsInTurkey() {
        for (province in TurkishProvinces.all) {
            assertTrue(province.place.isInTurkey, province.name)
            assertTrue(province.place.copy(timeZoneIdentifier = "").isInTurkey, "${province.name} without a time zone")
        }
    }

    @Test fun theEdgesOfTurkeyAreInTurkey() {
        assertTrue(kadikoy.isInTurkey)
        assertTrue(place("Edirne", 41.68, 26.56, "Europe/Istanbul", province = "Edirne").isInTurkey)
        assertTrue(place("Kars", 40.60, 43.10, "Europe/Istanbul", province = "Kars").isInTurkey)
        assertTrue(place("Hakkâri", 37.58, 43.74, "", province = "Hakkâri").isInTurkey)
        assertTrue(place("Çanakkale", 40.19, 25.90, "Europe/Istanbul", province = "Çanakkale", district = "Gökçeada").isInTurkey)
        assertTrue(place("Bulunduğun konum", 39.50, 33.20, "Europe/Istanbul").isInTurkey, "a device fix nobody could name")
        assertTrue(place("İstanbul", 41.01, 28.98, "Europe/Berlin", province = "Istanbul").isInTurkey, "the phone has another time zone")
    }

    @Test fun theNeighboursAreNotInTurkey() {
        assertFalse(place("Midilli", 39.10, 26.55, "Europe/Athens", province = "Kuzey Ege").isInTurkey, "Lesbos")
        assertFalse(place("Batum", 41.64, 41.64, "Asia/Tbilisi", province = "Acara").isInTurkey)
        assertFalse(place("Halep", 36.20, 37.16, "Asia/Damascus").isInTurkey)
        assertFalse(place("Lefkoşa", 35.18, 33.36, "Asia/Nicosia").isInTurkey)
        assertFalse(place("Berlin", 52.52, 13.40, "Europe/Berlin", province = "Berlin").isInTurkey)
        assertFalse(place("Bulunduğun konum", 52.52, 13.40, "Europe/Istanbul").isInTurkey, "the phone kept its time zone")
        assertFalse(place("Batum", 41.64, 41.64, "").isInTurkey, "the time zone is not known yet")
        assertFalse(place("Ordu", 50.00, 10.00, "Europe/Berlin", province = "Ordu").isInTurkey, "the name alone is not enough")
    }

    @Test fun noListedCityAbroadIsInTurkey() {
        assertEquals(emptyList(), WorldCities.all.filter { it.place.isInTurkey }.map { it.name })
    }

    @Test fun aCityAbroadIsNamedWithoutItsCounty() {
        assertEquals("Augsburg", augsburg.withoutCountyAbroad.displayName)
        assertEquals("Bayern", augsburg.withoutCountyAbroad.province)
        val losAngeles = place("Los Angeles", 34.05, -118.24, "", province = "Kaliforniya", district = "Los Angeles County")
        assertEquals("Los Angeles", losAngeles.withoutCountyAbroad.displayName)
    }

    @Test fun theCountyStaysWhenNoCityIsKnown() {
        val region = augsburg.copy(name = "Bayern")
        assertEquals(region, region.withoutCountyAbroad)
        assertEquals("Schwaben, Bayern", region.withoutCountyAbroad.displayName)
        val berlin = place("Berlin", 52.52, 13.40, "Europe/Berlin", province = "Berlin", district = "Mitte")
        assertEquals(berlin, berlin.withoutCountyAbroad)
    }

    @Test fun aPlaceInTurkeyKeepsItsDistrict() {
        assertEquals(kadikoy, kadikoy.withoutCountyAbroad)
        val named = kadikoy.copy(name = "Moda")
        assertEquals(named, named.withoutCountyAbroad)
    }

    @Test fun theWarningsOfTurkeyAreThoseOfMGM() {
        val source = OfficialWarningSource.of(kadikoy)
        assertEquals(OfficialWarningSource.MGM, source)
        assertEquals("Resmi MGM uyarıları", source.title)
        assertEquals(
            "Pofuduk resmi MGM uyarılarını henüz otomatik gösteremiyor. Bölgendeki güncel uyarıları MGM'nin sayfasından görebilirsin.",
            source.reason,
        )
        assertEquals("Resmi uyarıları mgm.gov.tr'de kontrol et", source.linkTitle)
        assertEquals("https://www.mgm.gov.tr/meteouyari/turkiye.aspx", source.page)
    }

    @Test fun abroadTheCardPointsToTheCountryAndToMeteoAlarm() {
        val source = OfficialWarningSource.of(augsburg)
        assertEquals(OfficialWarningSource.ABROAD, source)
        assertEquals("Resmi hava uyarıları", source.title)
        assertEquals(
            "Pofuduk resmi hava uyarılarını gösteremiyor. Buradaki güncel uyarılar için bu ülkenin meteoroloji kurumuna bakabilirsin.",
            source.reason,
        )
        assertEquals("Avrupa'nın resmi uyarıları: meteoalarm.org (İngilizce)", source.linkTitle)
        assertEquals("https://meteoalarm.org/en/live/", source.page)
    }
}
