package com.pofuduk.core.minigame

import kotlin.math.abs

/** Where things are on a field of a given shape, and whether they touch Pofuduk. */
class WeatherAdventureCollision(
    aspect: Double,
    configuration: WeatherAdventureConfiguration = WeatherAdventureConfiguration(),
) {
    /** Field height divided by field width. */
    val aspect: Double = if (aspect.isFinite()) aspect.coerceIn(0.8, 2.5) else 1.5
    private val playerLine = configuration.playerLine
    private val lightningStrike = configuration.lightningStrike

    /** Half the vertical distance at which an object of this height touches Pofuduk, in field heights. */
    private fun reach(height: Double): Double = (height + playerSize.height) / 2 / (WEATHER_ADVENTURE_LANES * aspect)

    /** How long before and after its arrival an obstacle can hit (used to space the rows fairly). */
    fun dangerWindow(thing: WeatherAdventureObject): DangerWindow {
        if (thing.kind == WeatherAdventureKind.LIGHTNING) return DangerWindow(0.0, lightningStrike)
        val half = reach(thing.size.height) / maxOf(thing.speed, 0.01)
        return DangerWindow(half, half)
    }

    fun touches(thing: WeatherAdventureObject, time: Double, playerX: Double): Boolean {
        val across = abs(thing.x(time, playerLine) - playerX)
        if (across >= (thing.size.width + playerSize.width) / 2) return false
        if (thing.kind == WeatherAdventureKind.LIGHTNING) {
            return time >= thing.arrival && time <= thing.arrival + lightningStrike
        }
        return abs(thing.y(time, playerLine) - playerLine) < reach(thing.size.height)
    }

    data class DangerWindow(val before: Double, val after: Double)

    companion object {
        /** Pofuduk's hit box in lane widths: a little smaller than he is drawn, so a near miss stays a miss. */
        val playerSize = WeatherAdventureSize(0.6, 0.5)
    }
}

/** Turns the game's lanes and fractions into pixels of a field of any size (origin at the top left). */
class WeatherAdventureLayout(width: Double, height: Double) {
    val width: Double = maxOf(width, 1.0)
    val height: Double = maxOf(height, 1.0)

    val aspect: Double get() = height / width
    val laneWidth: Double get() = width / WEATHER_ADVENTURE_LANES

    /** Horizontal centre of a position given in lanes. */
    fun x(lane: Double): Double = laneWidth * (lane + 0.5)

    /** Vertical position for a fraction from the top. */
    fun y(fraction: Double): Double = height * fraction

    fun pixels(lanes: Double): Double = lanes * laneWidth
}
