package com.pofuduk.core.matchday

import java.time.Instant

/**
 * Shared data of the MatchDay tests: synthetic calendar text and a small club table (five Turkish clubs plus one in London
 * for the clock-change cases). The iOS `MatchDayTestData` (MatchDayTestSupport.swift) holds the same clubs, ids and values;
 * a test that needs other clubs builds its own small catalog, as the tests on both platforms do.
 */
object MatchDayTestData {
    /** An instant written as "2026-12-18T17:00:00Z"; read by java.time, not by the code under test. */
    fun utc(iso: String): Instant = Instant.parse(iso)

    const val istanbul = "Europe/Istanbul"
    const val london = "Europe/London"

    val fenerbahce = Club(
        "fenerbahce", "Fenerbahçe", listOf("Fenerbahce", "Fenerbahçe SK"),
        Stadium("Ülker Stadyumu Şükrü Saracoğlu Spor Kompleksi", 40.9877, 29.0369, istanbul),
    )
    val galatasaray = Club(
        "galatasaray", "Galatasaray", listOf("Galatasaray SK", "Galatasaray A.Ş."),
        Stadium("RAMS Park", 41.1033, 28.9906, istanbul),
    )
    val besiktas = Club(
        "besiktas", "Beşiktaş", listOf("Besiktas", "Beşiktaş JK"),
        Stadium("Beşiktaş Stadyumu", 41.0391, 28.9946, istanbul),
    )
    val trabzonspor = Club(
        "trabzonspor", "Trabzonspor", listOf("Trabzonspor A.Ş."),
        Stadium("Papara Park", 40.9983, 39.7742, istanbul),
    )
    val kasimpasa = Club(
        "kasimpasa", "Kasımpaşa", listOf("Kasimpasa SK"),
        Stadium("Recep Tayyip Erdoğan Stadyumu", 41.0366, 28.9657, istanbul),
    )
    val arsenal = Club(
        "arsenal", "Arsenal", listOf("Arsenal FC"),
        Stadium("Emirates Stadium", 51.5549, -0.1084, london),
    )

    val catalog = ClubCatalog(listOf(fenerbahce, galatasaray, besiktas, trabzonspor, kasimpasa, arsenal))

    /** A club for a test's own small catalog (the stadium does not matter there). */
    fun club(id: String, name: String, aliases: List<String> = emptyList(), stadium: String = "Saha") =
        Club(id, name, aliases, Stadium(stadium, 40.0, 30.0, istanbul))

    /** A calendar file around the given VEVENT blocks (CRLF line ends, as real feeds have). */
    fun calendar(events: List<String>): String =
        (listOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Synthetic test feed//EN") + events + "END:VCALENDAR")
            .joinToString("\r\n") + "\r\n"

    /** One VEVENT block from its property lines. */
    fun event(vararg lines: String): String = (listOf("BEGIN:VEVENT") + lines + "END:VEVENT").joinToString("\r\n")

    /** A fixture with just what the rule and venue tests need. */
    fun fixture(
        home: String = "Kasımpaşa",
        away: String = "Fenerbahçe",
        kickoff: Instant? = null,
        dateOnly: String? = null,
        uefa: Boolean = false,
        venueName: String? = null,
        lat: Double? = null,
        lon: Double? = null,
    ) = MatchFixture(
        id = "t-1", competition = "Süper Lig", isUefa = uefa, home = home, away = away, kickoffUtc = kickoff,
        dateOnly = dateOnly, venueName = venueName, venueLat = lat, venueLon = lon,
    )
}
