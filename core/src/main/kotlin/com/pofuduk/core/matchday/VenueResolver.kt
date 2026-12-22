package com.pofuduk.core.matchday

/** Where a match is played, and how sure we are. [timezone] is an IANA id, null when only the fixture's coordinates are known. */
data class ResolvedVenue(
    /** Empty when the source gave coordinates without a name. */
    val name: String,
    val lat: Double,
    val lon: Double,
    val timezone: String?,
    val source: Source,
    /**
     * True when the home club's ground is only probable: the club was found by the start of its name, not by its whole name,
     * or the fixture names a ground that the table does not know (another spelling, or neutral ground).
     */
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
        val home = catalog.lookup(fixture.home)
        val named = venueName?.let { name -> catalog.stadium(name) ?: home?.let { ownGround(it.club, name) } }

        val lat = fixture.venueLat
        val lon = fixture.venueLon
        if (lat != null && lon != null && lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0) {
            return ResolvedVenue(venueName ?: "", lat, lon, named?.timezone, ResolvedVenue.Source.FIXTURE_COORDINATES, approximate = false)
        }
        if (named != null) {
            return ResolvedVenue(named.name, named.lat, named.lon, named.timezone, ResolvedVenue.Source.CATALOG_STADIUM, approximate = false)
        }
        val stadium = home?.club?.stadium ?: return null
        return ResolvedVenue(
            stadium.name, stadium.lat, stadium.lon, stadium.timezone, ResolvedVenue.Source.HOME_CLUB_STADIUM,
            approximate = home.approximate || venueName != null,
        )
    }

    /**
     * "RAMS Park, İstanbul": a ground written with its city. Only the home club's own ground is recognised by the part before
     * the comma; the "Central Stadium" of somebody else could be anywhere.
     */
    private fun ownGround(club: Club, name: String): Stadium? {
        val part = ClubName.fold(name.substringBefore(','))
        return club.stadium.takeIf { ground -> (listOf(ground.name) + ground.aliases).any { ClubName.fold(it) == part } }
    }
}
