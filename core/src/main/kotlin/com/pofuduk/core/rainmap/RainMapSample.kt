package com.pofuduk.core.rainmap

import com.pofuduk.core.model.Coordinate
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Demo mode: made-up rain, sleet and snow drifting east, so the screen can be seen without a network.
 * The iOS app draws the same (`RainMapSample.swift`).
 */
object RainMapSample {
    /** [peak]: millimetres in an hour, in the middle. */
    private class Shower(val kind: RainMapKind, val longitude: Double, val latitude: Double, val width: Double, val height: Double, val peak: Double)

    private val showers = listOf(
        Shower(RainMapKind.RAIN, 27.2, 40.8, 2.4, 1.1, 3.0),
        Shower(RainMapKind.RAIN, 29.6, 37.2, 1.8, 0.9, 6.0),
        Shower(RainMapKind.RAIN, 33.0, 41.3, 1.6, 0.7, 1.2),
        Shower(RainMapKind.SLEET, 35.6, 39.6, 1.1, 0.8, 1.5),
        Shower(RainMapKind.SNOW, 39.4, 39.6, 2.0, 1.0, 2.4),
    )
    private const val DRIFT_PER_HOUR = 0.09
    private val hourLevels = listOf(0.2, 0.5, 1.0, 2.5, 5.0, 10.0)
    private val periodLevels = listOf(0.2, 1.0, 2.5, 5.0, 10.0, 20.0)
    private val totalLevels = listOf(0.2, 2.5, 5.0, 10.0, 25.0, 50.0)

    fun content(now: Instant): RainMapContent {
        val hour = now.truncatedTo(ChronoUnit.HOURS)
        // Periods begin at 00, 06, 12 and 18 o'clock in Turkey (UTC+3).
        val turkey = 3 * 3600L
        val period = 6 * 3600L
        val first = Instant.ofEpochSecond(Math.floorDiv(now.epochSecond + turkey, period) * period - turkey)
        fun frame(start: Instant, hours: Int, levels: List<Double>): RainMapFrame {
            val middle = Duration.between(hour, start).seconds / 3600.0 + hours / 2.0
            return RainMapFrame(start, hours, areas(middle, hours, levels))
        }
        return RainMapContent(
            publishedAt = now, bounds = RainMap.coverage, attribution = "Örnek veri — gerçek tahmin değil",
            hours = (0 until RainMap.HOURS_SHOWN).map { frame(hour.plusSeconds(it * 3600L), 1, hourLevels) }, hourLevels = hourLevels,
            periods = (0 until RainMap.PERIODS_SHOWN).map { frame(first.plusSeconds(it * period), 6, periodLevels) }, periodLevels = periodLevels,
            total = frame(first, 24, totalLevels), totalLevels = totalLevels,
        )
    }

    private fun areas(hoursOn: Double, hours: Int, levels: List<Double>): List<RainMapArea> {
        // A shower that moves on leaves less at each place, over a wider strip.
        val amount = sqrt(hours.toDouble())
        val stretch = hours * DRIFT_PER_HOUR / 2
        val map = RainMap.coverage
        return showers.flatMap { shower ->
            levels.mapIndexedNotNull { level, millimetres ->
                val part = shower.peak * amount / millimetres
                if (part <= 1) return@mapIndexedNotNull null
                val size = sqrt(ln(part)) * 0.62
                val ring = (0 until 36).map { step ->
                    val angle = step / 36.0 * 2 * PI
                    // Not quite round.
                    val wobble = 1 + 0.12 * sin(3 * angle + shower.longitude) + 0.06 * cos(5 * angle)
                    Coordinate(
                        latitude = (shower.latitude + shower.height * size * wobble * sin(angle)).coerceIn(map.south, map.north),
                        longitude = (shower.longitude + hoursOn * DRIFT_PER_HOUR + (shower.width + stretch) * size * wobble * cos(angle))
                            .coerceIn(map.west, map.east),
                    )
                }
                RainMapArea(shower.kind, level, listOf(listOf(ring)))
            }
        }
    }
}
