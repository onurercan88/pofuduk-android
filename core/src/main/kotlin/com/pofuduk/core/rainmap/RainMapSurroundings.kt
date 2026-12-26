package com.pofuduk.core.rainmap

import com.pofuduk.core.conversation.PlaceMention
import com.pofuduk.core.datetime.TurkishGrammar
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.Place
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * What the map shows around the place, in words: the dashed circle and the sentences under the map.
 * Same rules and wording as the iOS app (`RainMapSurroundings.swift`).
 */
object RainMapSurroundings {
    /** The dashed circle around the place. */
    const val RADIUS_KM = 150

    /** The area is read at points this far apart: a little more than the model's cells. */
    private const val STEP_KM = 10
    private const val KM_PER_DEGREE = 111.2

    /** The points of the circle, the first one repeated at the end. */
    fun circle(place: Coordinate): List<Coordinate> = (0..120).map { step ->
        val angle = (step % 120) / 120.0 * 2 * PI
        point(place, east = RADIUS_KM * sin(angle), north = RADIUS_KM * cos(angle))
    }

    /** Where the rain is widest and where it is heaviest inside the circle, over all the periods. */
    fun text(periods: List<RainMapFrame>, levels: List<Double>, bounds: RainMapBounds, place: Place, now: Instant, zone: ZoneId): String {
        val end = periods.lastOrNull()?.end ?: return ""
        val samples = samples(place.coordinate, bounds)
        val count = samples.sumOf { it.points.size }
        // Near the edge of the data (Lefkoşa, Nahçıvan) nothing is known about a part of the circle.
        val missing = if (count < POINTS_IN_CIRCLE * 0.9) " Çemberin bir bölümü harita verisinin dışında kalıyor." else ""
        val found = periods.map { peak(it, samples) }
        val widest = found.indices.maxWith(compareBy<Int> { found[it].wet }.thenByDescending { it })
        if (found[widest].wet == 0) {
            val hours = maxOf(1, (Duration.between(now, end).toMillis() / 3_600_000.0).roundToInt())
            return "Önümüzdeki $hours saatte çemberin içinde ($RADIUS_KM km) yağış beklenmiyor.$missing"
        }
        val deepest = found.maxOf { it.level }
        val heaviest = found.indices.filter { found[it].level == deepest }.minWith(compareBy<Int> { found[it].distanceKm }.thenBy { it })
        val share = maxOf(1, (found[widest].wet.toDouble() / count * 100).roundToInt())
        fun whenIs(index: Int) =
            RainMap.spanLabel(periods[index], now, zone).replace("Bugün", "bugün").replace("Yarın", "yarın") + " arasında"
        val peak = found[heaviest]
        // "Bulunduğun konum" is no name: no capital in the sentence and no apostrophe.
        val named = PlaceMention.hasName(place)
        val name = if (named) place.name else if (place.name == PlaceMention.UNNAMED_HERE) "bulunduğun konum" else "seçilen konum"
        val from = if (named) TurkishGrammar.ablative(name) else "${name}dan"
        val spot = if (peak.distanceKm < STEP_KM) "$name çevresinde" else "$from yaklaşık ${peak.distanceKm} km ${peak.direction}"
        return "Yağış en geniş alana ${whenIs(widest)} yayılıyor: çemberin içindeki ($RADIUS_KM km) alanın %$share kadarı yağış alabilir. " +
            "En yoğun yağış ${whenIs(heaviest)} $spot: ${RainMap.amountText(peak.level, levels)} ${word(peak.kind)}.$missing"
    }

    private fun word(kind: RainMapKind) = when (kind) {
        RainMapKind.RAIN -> "yağmur"
        RainMapKind.SLEET -> "karla karışık yağmur"
        RainMapKind.SNOW -> "kar (su karşılığı)"
    }

    // Reading the areas

    internal data class Sample(val longitude: Double, val east: Int, val north: Int)

    /** Points on one parallel, from west to east, with what lies between them and the place. */
    internal data class Row(val latitude: Double, val points: List<Sample>)

    /** The points of a circle that lies wholly inside the data. */
    internal val POINTS_IN_CIRCLE = (RADIUS_KM / STEP_KM).let { steps ->
        (-steps..steps).sumOf { row -> (-steps..steps).count { row * row + it * it <= steps * steps } }
    }

    internal fun samples(place: Coordinate, bounds: RainMapBounds): List<Row> {
        val steps = RADIUS_KM / STEP_KM
        return (-steps..steps).mapNotNull { row ->
            val points = (-steps..steps).mapNotNull { column ->
                if (row * row + column * column > steps * steps) return@mapNotNull null
                val point = point(place, east = (column * STEP_KM).toDouble(), north = (row * STEP_KM).toDouble())
                if (bounds.contains(point)) Sample(point.longitude, column * STEP_KM, row * STEP_KM) else null
            }
            if (points.isEmpty()) null else Row(point(place, 0.0, (row * STEP_KM).toDouble()).latitude, points)
        }
    }

    /** How many points get anything, and the deepest level among them, at the point nearest to the place. */
    internal data class Peak(
        val wet: Int = 0, val level: Int = -1, val kind: RainMapKind = RainMapKind.RAIN, val distanceKm: Int = 0, val direction: String = "",
    )

    internal fun peak(frame: RainMapFrame, rows: List<Row>): Peak {
        var peak = Peak()
        for (row in rows) {
            val levels = IntArray(row.points.size) { -1 }
            val kinds = Array(row.points.size) { RainMapKind.RAIN }
            for (area in frame.areas) {
                val crossings = crossings(area, row.latitude)
                var passed = 0
                row.points.forEachIndexed { index, point ->
                    while (passed < crossings.size && crossings[passed] <= point.longitude) passed += 1
                    if (passed % 2 == 1 && area.level > levels[index]) {
                        levels[index] = area.level
                        kinds[index] = area.kind
                    }
                }
            }
            row.points.forEachIndexed { index, point ->
                if (levels[index] < 0) return@forEachIndexed
                peak = peak.copy(wet = peak.wet + 1)
                val distance = hypot(point.east.toDouble(), point.north.toDouble()).roundToInt()
                if (levels[index] > peak.level || (levels[index] == peak.level && distance < peak.distanceKm)) {
                    peak = Peak(peak.wet, levels[index], kinds[index], distance, direction(point.east, point.north))
                }
            }
        }
        return peak
    }

    /** Where the outlines and holes cross a parallel, west to east: a point is inside after an odd number of them. */
    private fun crossings(area: RainMapArea, latitude: Double): List<Double> {
        val result = mutableListOf<Double>()
        for (ring in area.shapes.flatten()) {
            var before = ring.last()
            for (point in ring) {
                if ((before.latitude > latitude) != (point.latitude > latitude)) {
                    val part = (latitude - before.latitude) / (point.latitude - before.latitude)
                    result.add(before.longitude + part * (point.longitude - before.longitude))
                }
                before = point
            }
        }
        return result.sorted()
    }

    internal fun direction(east: Int, north: Int): String {
        val names = listOf("kuzeyde", "kuzeydoğuda", "doğuda", "güneydoğuda", "güneyde", "güneybatıda", "batıda", "kuzeybatıda")
        val angle = atan2(east.toDouble(), north.toDouble()) * 180 / PI
        return names[((angle / 45).roundToInt() + 8) % 8]
    }

    private fun point(place: Coordinate, east: Double, north: Double) = Coordinate(
        latitude = place.latitude + north / KM_PER_DEGREE,
        longitude = place.longitude + east / (KM_PER_DEGREE * cos(place.latitude * PI / 180)),
    )
}
