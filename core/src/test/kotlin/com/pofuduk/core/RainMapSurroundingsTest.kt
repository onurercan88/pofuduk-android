package com.pofuduk.core

import com.pofuduk.core.conversation.PlaceMention
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.Place
import com.pofuduk.core.rainmap.RainMap
import com.pofuduk.core.rainmap.RainMapArea
import com.pofuduk.core.rainmap.RainMapFrame
import com.pofuduk.core.rainmap.RainMapKind
import com.pofuduk.core.rainmap.RainMapSurroundings
import java.time.Instant
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The dashed circle and the sentences under the map. iOS's `RainMapSurroundingsTests` expects the same words. */
class RainMapSurroundingsTest {
    private val levels = listOf(0.2, 1.0, 2.5, 5.0, 10.0, 20.0)

    /** A Saturday, 12.00 in İstanbul. */
    private val noon: Instant = Instant.parse("2026-12-26T09:00:00Z")
    private val ankara = Place(name = "Ankara", coordinate = Coordinate(40.0, 33.0), timeZoneIdentifier = "Europe/Istanbul", source = LocationSource.MANUAL)

    /** A rectangle around a point so many kilometres east and north of the place. */
    private fun box(east: Double, north: Double, width: Double, height: Double) =
        listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1).map { (x, y) ->
            Coordinate(
                latitude = 40 + (north + y * height / 2) / 111.2,
                longitude = 33 + (east + x * width / 2) / (111.2 * cos(40 * PI / 180)),
            )
        }

    private fun area(kind: RainMapKind, level: Int, vararg rings: List<Coordinate>) = RainMapArea(kind, level, listOf(rings.toList()))

    private fun period(index: Int, vararg areas: RainMapArea) = RainMapFrame(noon.plusSeconds(index * 6 * 3600L), 6, areas.toList())

    private fun text(periods: List<RainMapFrame>, minutes: Long = 30, place: Place = ankara) =
        RainMapSurroundings.text(periods, levels, RainMap.coverage, place, noon.plusSeconds(minutes * 60), TestClock.istanbul)

    @Test fun widestAndHeaviestPeriodsAreTold() {
        val half = box(-200.0, 0.0, 400.0, 400.0) // everything west of the place
        val core = box(-100.0, 0.0, 30.0, 30.0)
        val light = box(0.0, 0.0, 25.0, 25.0)
        val periods = listOf(
            period(0, area(RainMapKind.RAIN, 0, light)),
            period(1, area(RainMapKind.RAIN, 0, half), area(RainMapKind.RAIN, 1, core)),
            period(2, area(RainMapKind.SNOW, 0, core), area(RainMapKind.SNOW, 4, core)),
            period(3),
        )
        assertEquals("Yağış en geniş alana bugün 18.00–00.00 arasında yayılıyor: çemberin içindeki (150 km) " +
            "alanın %48 kadarı yağış alabilir. En yoğun yağış yarın 00.00–06.00 arasında Ankara'dan yaklaşık " +
            "90 km batıda: 10–20 mm kar (su karşılığı).", text(periods))
    }

    @Test fun rainOverThePlaceItself() {
        val here = area(RainMapKind.SLEET, 5, box(0.0, 0.0, 25.0, 25.0))
        assertEquals("Yağış en geniş alana bugün 12.00–18.00 arasında yayılıyor: çemberin içindeki (150 km) alanın %1 kadarı " +
            "yağış alabilir. En yoğun yağış bugün 12.00–18.00 arasında Ankara çevresinde: 20 mm ve üstü karla karışık yağmur.",
            text(listOf(period(0, here), period(1))))
    }

    @Test fun nothingInsideTheCircle() {
        val far = area(RainMapKind.RAIN, 3, box(260.0, 0.0, 200.0, 200.0))
        assertEquals("Önümüzdeki 24 saatte çemberin içinde (150 km) yağış beklenmiyor.", text((0 until 4).map { period(it, far) }))
        assertEquals("Önümüzdeki 19 saatte çemberin içinde (150 km) yağış beklenmiyor.", text((0 until 4).map { period(it) }, minutes = 312))
        assertEquals("", text(emptyList()))
    }

    @Test fun aPartOfTheCircleWithoutDataIsSaid() {
        val missing = " Çemberin bir bölümü harita verisinin dışında kalıyor."
        val place = ankara.copy(name = "Lefkoşa", coordinate = Coordinate(35.19, 33.38)) // the data end at 35° north
        assertEquals("Önümüzdeki 6 saatte çemberin içinde (150 km) yağış beklenmiyor.$missing", text(listOf(period(0)), place = place))
        val everywhere = period(0, area(RainMapKind.RAIN, 2, box(0.0, 0.0, 2000.0, 2000.0)))
        val wet = text(listOf(everywhere), place = place)
        assertTrue("%100 kadarı" in wet, wet)
        assertTrue(wet.endsWith("Lefkoşa çevresinde: 2,5–5 mm yağmur.$missing"), wet)
        assertFalse("dışında" in text(listOf(everywhere)))
        assertEquals(709, RainMapSurroundings.POINTS_IN_CIRCLE)
    }

    @Test fun aPlaceWithoutANameIsWrittenAsPlainWords() {
        val west = listOf(period(0, area(RainMapKind.RAIN, 0, box(-100.0, 0.0, 30.0, 30.0))))
        val here = listOf(period(0, area(RainMapKind.RAIN, 0, box(0.0, 0.0, 25.0, 25.0))))
        val unnamed = ankara.copy(name = PlaceMention.UNNAMED_HERE)
        assertTrue("arasında bulunduğun konumdan yaklaşık 90 km batıda:" in text(west, place = unnamed))
        assertTrue("arasında bulunduğun konum çevresinde:" in text(here, place = unnamed))
        assertTrue("arasında seçilen konumdan yaklaşık 90 km batıda:" in text(west, place = ankara.copy(name = PlaceMention.UNNAMED_PLACE)))
    }

    @Test fun aHoleIsDry() {
        val ring = area(RainMapKind.RAIN, 0, box(0.0, 0.0, 105.0, 105.0), box(0.0, 0.0, 45.0, 45.0))
        val peak = RainMapSurroundings.peak(period(0, ring), RainMapSurroundings.samples(ankara.coordinate, RainMap.coverage))
        assertEquals(11 * 11 - 5 * 5, peak.wet)
        assertEquals(listOf(0, 30), listOf(peak.level, peak.distanceKm))
    }

    @Test fun atTheEdgeOfTheMapOnlyItsInsideCounts() {
        val points = RainMapSurroundings.samples(Coordinate(37.6, 44.6), RainMap.coverage).flatMap { it.points }
        assertEquals(709, RainMapSurroundings.samples(ankara.coordinate, RainMap.coverage).sumOf { it.points.size }) // the 10 km points of a circle of 150 km
        assertTrue(points.size in 709 / 2 until 709)
        assertTrue(points.all { it.longitude <= 45.5 })
    }

    @Test fun directions() {
        val expected = listOf(
            Triple(0, 50, "kuzeyde"), Triple(50, 50, "kuzeydoğuda"), Triple(50, 0, "doğuda"), Triple(50, -50, "güneydoğuda"),
            Triple(0, -50, "güneyde"), Triple(-50, -50, "güneybatıda"), Triple(-50, 0, "batıda"), Triple(-50, 50, "kuzeybatıda"),
            Triple(-10, 50, "kuzeyde"), Triple(50, 10, "doğuda"),
        )
        for ((east, north, name) in expected) assertEquals(name, RainMapSurroundings.direction(east, north))
    }

    @Test fun theCircleIsRoundOnTheGround() {
        val circle = RainMapSurroundings.circle(ankara.coordinate)
        assertEquals(circle.first(), circle.last())
        for (point in circle) {
            val north = (point.latitude - 40) * 111.2
            val east = (point.longitude - 33) * 111.2 * cos(40 * PI / 180)
            assertEquals(150.0, hypot(north, east), 0.01)
        }
    }
}
