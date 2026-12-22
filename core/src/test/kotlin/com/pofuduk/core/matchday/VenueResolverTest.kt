package com.pofuduk.core.matchday

import com.pofuduk.core.matchday.MatchDayTestData.club
import com.pofuduk.core.matchday.MatchDayTestData.fixture
import com.pofuduk.core.matchday.MatchDayTestData.istanbul
import com.pofuduk.core.matchday.MatchDayTestData.london
import com.pofuduk.core.matchday.MatchDayTestData.utc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VenueResolverTest {
    private val catalog = MatchDayTestData.catalog
    private val kickoff = utc("2026-12-20T17:00:00Z")

    private fun resolve(f: MatchFixture) = VenueResolver.resolve(f, catalog)

    @Test
    fun `the fixture's own coordinates come first`() {
        val venue = resolve(fixture(home = "Kasımpaşa", venueName = "Neutral Arena", lat = 36.9, lon = 30.7))
        assertEquals(ResolvedVenue("Neutral Arena", 36.9, 30.7, null, ResolvedVenue.Source.FIXTURE_COORDINATES, approximate = false), venue)
    }

    @Test
    fun `the zone of own coordinates is looked up from the stadium name`() {
        val venue = assertNotNull(resolve(fixture(home = "Arsenal", venueName = "EMIRATES STADIUM", lat = 51.55, lon = -0.11)))
        assertEquals(ResolvedVenue.Source.FIXTURE_COORDINATES, venue.source)
        assertEquals("EMIRATES STADIUM", venue.name)
        assertEquals(51.55, venue.lat)
        assertEquals(london, venue.timezone)
    }

    @Test
    fun `the fixture's own coordinates win and the zone comes from a catalog ground of the same name`() {
        val v = assertNotNull(
            resolve(fixture("Arsenal", "Galatasaray", kickoff, uefa = true, venueName = "EMIRATES STADIUM", lat = 51.5, lon = -0.1)),
        )
        assertEquals(ResolvedVenue.Source.FIXTURE_COORDINATES, v.source)
        assertEquals("EMIRATES STADIUM", v.name)
        assertEquals(51.5, v.lat, 1e-9)
        assertEquals(-0.1, v.lon, 1e-9)
        assertEquals("Europe/London", v.timezone)
        assertFalse(v.approximate)
    }

    @Test
    fun `fixture coordinates at an unknown ground have no zone`() {
        val v = assertNotNull(resolve(fixture("Team A", "Team B", kickoff, uefa = true, venueName = "Neutral Arena", lat = 25.0, lon = 55.0)))
        assertEquals(ResolvedVenue.Source.FIXTURE_COORDINATES, v.source)
        assertEquals("Neutral Arena", v.name)
        assertNull(v.timezone)
        assertFalse(v.approximate)
    }

    @Test
    fun `coordinates without a venue name have no name and no zone`() {
        val venue = assertNotNull(resolve(fixture(home = "Arsenal", lat = 51.55, lon = -0.11)))
        assertEquals(ResolvedVenue.Source.FIXTURE_COORDINATES, venue.source)
        assertEquals("", venue.name)
        assertNull(venue.timezone)
    }

    @Test
    fun `fixture coordinates without a venue name give an empty name`() {
        val v = assertNotNull(resolve(fixture("Team A", "Team B", kickoff, lat = 25.0, lon = 55.0)))
        assertEquals("", v.name)
        assertNull(v.timezone)
        assertEquals(ResolvedVenue.Source.FIXTURE_COORDINATES, v.source)
    }

    @Test
    fun `a stadium name that the catalog knows gives the catalog stadium`() {
        val venue = resolve(fixture(home = "Somebody Else", venueName = "RAMS PARK"))
        assertEquals(ResolvedVenue("RAMS Park", 41.1033, 28.9906, istanbul, ResolvedVenue.Source.CATALOG_STADIUM, approximate = false), venue)
        val folded = assertNotNull(resolve(fixture(home = "Somebody Else", venueName = "ulker stadyumu sukru saracoglu spor kompleksi")))
        assertEquals(ResolvedVenue.Source.CATALOG_STADIUM, folded.source)
        assertEquals("Ülker Stadyumu Şükrü Saracoğlu Spor Kompleksi", folded.name)
    }

    @Test
    fun `a venue name in the catalog beats the home club`() {
        val v = assertNotNull(resolve(fixture("Galatasaray", "Beşiktaş", kickoff, venueName = "ulker stadyumu sukru saracoglu spor kompleksi")))
        assertEquals(ResolvedVenue.Source.CATALOG_STADIUM, v.source)
        assertEquals("Ülker Stadyumu Şükrü Saracoğlu Spor Kompleksi", v.name) // the catalog's spelling
        assertEquals(40.9877, v.lat, 1e-9)
        assertEquals(29.0369, v.lon, 1e-9)
        assertEquals("Europe/Istanbul", v.timezone)
        assertFalse(v.approximate)
    }

    @Test
    fun `the home club's stadium is used without any venue info`() {
        val venue = resolve(fixture(home = "Fenerbahçe", away = "Galatasaray"))
        assertEquals(
            ResolvedVenue(
                "Ülker Stadyumu Şükrü Saracoğlu Spor Kompleksi", 40.9877, 29.0369, istanbul,
                ResolvedVenue.Source.HOME_CLUB_STADIUM, approximate = false,
            ),
            venue,
        )
    }

    @Test
    fun `the derby is at Kadıköy only when Fenerbahçe is home`() {
        assertEquals(40.9877, resolve(fixture(home = "Fenerbahçe", away = "Galatasaray"))?.lat)
        val away = assertNotNull(resolve(fixture(home = "Galatasaray", away = "Fenerbahçe")))
        assertEquals("RAMS Park", away.name)
        assertEquals(41.1033, away.lat)
        assertEquals(ResolvedVenue.Source.HOME_CLUB_STADIUM, away.source)
    }

    @Test
    fun `the home club's ground is the venue, never the favourite's`() {
        val atFener = assertNotNull(resolve(fixture("Fenerbahçe", "Galatasaray", kickoff)))
        assertEquals("Ülker Stadyumu Şükrü Saracoğlu Spor Kompleksi", atFener.name)
        assertEquals(ResolvedVenue.Source.HOME_CLUB_STADIUM, atFener.source)
        val atGala = assertNotNull(resolve(fixture("Galatasaray", "Fenerbahçe", kickoff)))
        assertEquals("RAMS Park", atGala.name)
        assertEquals(41.1033, atGala.lat, 1e-9)
        val atKasimpasa = assertNotNull(resolve(fixture("Kasımpaşa", "Fenerbahçe", kickoff)))
        assertEquals("Recep Tayyip Erdoğan Stadyumu", atKasimpasa.name)
        assertEquals("Europe/Istanbul", atKasimpasa.timezone)
    }

    @Test
    fun `an unknown venue name falls back to the home club`() {
        val venue = assertNotNull(resolve(fixture(home = "Trabzonspor", venueName = "Some Unknown Ground")))
        assertEquals(ResolvedVenue.Source.HOME_CLUB_STADIUM, venue.source)
        assertEquals("Papara Park", venue.name)
        assertTrue(venue.approximate) // it may be neutral ground
    }

    @Test
    fun `the home ground is recognised with its city behind a comma`() {
        val own = assertNotNull(resolve(fixture(home = "Trabzonspor", venueName = "Papara Park, Trabzon")))
        assertEquals(ResolvedVenue.Source.CATALOG_STADIUM, own.source)
        assertFalse(own.approximate)
        // Somebody else's ground is not: the name before the comma could be anybody's.
        val other = assertNotNull(resolve(fixture(home = "Trabzonspor", venueName = "RAMS Park, İstanbul")))
        assertEquals("Papara Park", other.name)
        assertTrue(other.approximate)
        assertNull(resolve(fixture(home = "Real Madrid", venueName = ", Madrid")))
    }

    @Test
    fun `an unknown or blank venue name falls through to the home club`() {
        assertEquals(ResolvedVenue.Source.HOME_CLUB_STADIUM, assertNotNull(resolve(fixture("Kasımpaşa", "Fenerbahçe", kickoff, venueName = "Some Ground"))).source)
        assertEquals(ResolvedVenue.Source.HOME_CLUB_STADIUM, assertNotNull(resolve(fixture("Kasımpaşa", "Fenerbahçe", kickoff, venueName = "   "))).source)
    }

    @Test
    fun `a day-only fixture resolves like a timed one`() {
        val v = assertNotNull(resolve(fixture("Trabzonspor", "Fenerbahçe", dateOnly = "2026-12-22")))
        assertEquals("Papara Park", v.name)
    }

    @Test
    fun `a home club found by a prefix is approximate`() {
        val venue = assertNotNull(resolve(fixture(home = "Kasimp")))
        assertEquals("Recep Tayyip Erdoğan Stadyumu", venue.name)
        assertTrue(venue.approximate)
        assertEquals(false, resolve(fixture(home = "KASIMPAŞA SK"))?.approximate)
    }

    @Test
    fun `only a prefix match of the home club is approximate`() {
        assertFalse(assertNotNull(resolve(fixture("Fenerbahçe SK", "X", kickoff))).approximate)
        assertFalse(assertNotNull(resolve(fixture("FENERBAHCE", "X", kickoff))).approximate)
        val approximate = assertNotNull(resolve(fixture("Trabzon", "X", kickoff)))
        assertEquals("Papara Park", approximate.name)
        assertTrue(approximate.approximate)
        assertEquals(ResolvedVenue.Source.HOME_CLUB_STADIUM, approximate.source)
    }

    @Test
    fun `nothing is known gives null`() {
        assertNull(resolve(fixture(home = "Real Madrid", away = "Fenerbahçe")))
        assertNull(resolve(fixture(home = "Real Madrid", venueName = "Santiago Bernabéu")))
        assertNull(VenueResolver.resolve(fixture(home = "Fenerbahçe"), ClubCatalog(emptyList())))
    }

    @Test
    fun `no venue when the home club is unknown or ambiguous`() {
        assertNull(resolve(fixture("Real Madrid", "Fenerbahçe", kickoff)))
        assertNull(resolve(fixture("FK", "Fenerbahçe", kickoff)))
        // two clubs start with "Ankara"
        val own = ClubCatalog(listOf(club("a", "MKE Ankaragücü", listOf("Ankaragucu")), club("b", "Ankara Keçiörengücü")))
        assertNull(VenueResolver.resolve(fixture("Ankara", "Fenerbahçe", kickoff), own))
        // two clubs with one folded name
        val twins = ClubCatalog(listOf(club("a", "Gençlerbirliği"), club("b", "Genclerbirligi SK")))
        assertNull(VenueResolver.resolve(fixture("Genclerbirligi", "Fenerbahçe", kickoff), twins))
    }

    @Test
    fun `half or impossible fixture coordinates are ignored`() {
        val onlyLat = assertNotNull(resolve(fixture("Fenerbahçe", "Galatasaray", kickoff, lat = 25.0)))
        assertEquals(ResolvedVenue.Source.HOME_CLUB_STADIUM, onlyLat.source)
        val tooFar = assertNotNull(resolve(fixture("Fenerbahçe", "Galatasaray", kickoff, lat = 95.0, lon = 29.0)))
        assertEquals(ResolvedVenue.Source.HOME_CLUB_STADIUM, tooFar.source)
        val notANumber = assertNotNull(resolve(fixture("Fenerbahçe", "Galatasaray", kickoff, lat = Double.NaN, lon = 29.0)))
        assertEquals(ResolvedVenue.Source.HOME_CLUB_STADIUM, notANumber.source)
    }

    @Test
    fun `incomplete or impossible coordinates are ignored`() {
        assertEquals(ResolvedVenue.Source.HOME_CLUB_STADIUM, resolve(fixture(home = "Galatasaray", lat = 41.0, lon = null))?.source)
        assertEquals(ResolvedVenue.Source.HOME_CLUB_STADIUM, resolve(fixture(home = "Galatasaray", lat = null, lon = 29.0))?.source)
        assertEquals(ResolvedVenue.Source.HOME_CLUB_STADIUM, resolve(fixture(home = "Galatasaray", lat = 95.0, lon = 29.0))?.source)
        assertEquals(ResolvedVenue.Source.HOME_CLUB_STADIUM, resolve(fixture(home = "Galatasaray", lat = 41.0, lon = 200.0))?.source)
        assertEquals(
            ResolvedVenue.Source.CATALOG_STADIUM,
            resolve(fixture(home = "Galatasaray", venueName = "RAMS Park", lat = Double.NaN, lon = 29.0))?.source,
        )
    }

    @Test
    fun `a blank venue name is no venue name`() {
        assertEquals(ResolvedVenue.Source.HOME_CLUB_STADIUM, resolve(fixture(home = "Besiktas", venueName = "  "))?.source)
        assertEquals(ResolvedVenue.Source.HOME_CLUB_STADIUM, resolve(fixture(home = "Besiktas", venueName = "FC"))?.source)
    }
}
