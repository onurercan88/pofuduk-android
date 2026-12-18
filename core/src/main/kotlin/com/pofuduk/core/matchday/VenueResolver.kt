package com.pofuduk.core.matchday

/** Where a match is played, and how sure we are. [timezone] is an IANA id, null when only the fixture's coordinates are known. */
data class ResolvedVenue(
    /** Empty when the source gave coordinates without a name. */
    val name: String,
    val lat: Double,
    val lon: Double,
    val timezone: String?,
    val source: Source,
    /** True only when the home club was found by a prefix of its name, not by the whole name. */
    val approximate: Boolean,
) {
    enum class Source {
        /** The fixture itself carried the coordinates (UEFA rows). */
        FIXTURE_COORDINATES,

        /** The fixture named a ground that is in the catalog. */
        CATALOG_STADIUM,

        /** The ground of the home club in the catalog. */
        HOME_CLUB_STADIUM,
    }
}

object VenueResolver {
    /**
     * The venue of [fixture]: its own coordinates, else a catalog ground it names, else the HOME club's ground, else null.
     * The favourite club is never consulted: Fenerbahçe - Galatasaray is Kadıköy only when Fenerbahçe is listed as home.
     */
    fun resolve(fixture: MatchFixture, catalog: ClubCatalog): ResolvedVenue? {
        val venueName = fixture.venueName?.trimSpacesAndNewlines()?.takeIf { it.isNotEmpty() }
        val named = venueName?.let { catalog.stadium(it) }

        val lat = fixture.venueLat
        val lon = fixture.venueLon
        if (lat != null && lon != null && lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0) {
            return ResolvedVenue(venueName ?: "", lat, lon, named?.timezone, ResolvedVenue.Source.FIXTURE_COORDINATES, approximate = false)
        }
        if (named != null) {
            return ResolvedVenue(named.name, named.lat, named.lon, named.timezone, ResolvedVenue.Source.CATALOG_STADIUM, approximate = false)
        }
        val home = catalog.lookup(fixture.home) ?: return null
        val stadium = home.club.stadium
        return ResolvedVenue(stadium.name, stadium.lat, stadium.lon, stadium.timezone, ResolvedVenue.Source.HOME_CLUB_STADIUM, home.approximate)
    }
}
