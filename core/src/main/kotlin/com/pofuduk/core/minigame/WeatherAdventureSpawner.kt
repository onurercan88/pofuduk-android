package com.pofuduk.core.minigame

import kotlin.math.abs
import kotlin.random.Random

/** What the spawner has added to the sky. */
data class WeatherAdventurePlan(val objects: List<WeatherAdventureObject>, val winds: List<WeatherAdventureWind>)

/**
 * Plans the sky ahead of time, by when things reach Pofuduk. Fairness rules:
 * obstacles come in rows that never block all three lanes; two rows are far enough apart to react and get from
 * any gap of the first to a gap of the second; a gust never blows while an obstacle is passing; rewards only lie
 * in a gap of the row they come with, so they never lure Pofuduk into danger.
 */
internal class WeatherAdventureSpawner(
    private val configuration: WeatherAdventureConfiguration,
    private val collision: WeatherAdventureCollision,
    seed: Long?,
) {
    private val random: Random = if (seed != null) Random(seed) else Random(Random.Default.nextLong())
    private var nextId = 0
    private var previousArrival = 0.0

    /** Until when the previous row (or gust) can still do something. */
    private var previousEnd = 0.0

    /** Lanes Pofuduk can be in once the previous row has passed. */
    private var openLanes = ALL_LANES
    private var nextWindAt = 0.0
    private var lastShieldAt: Double? = null

    /** Everything arriving up to about [horizon]. */
    fun plan(horizon: Double): WeatherAdventurePlan {
        val objects = mutableListOf<WeatherAdventureObject>()
        val winds = mutableListOf<WeatherAdventureWind>()
        val end = minOf(horizon, configuration.duration + 1)
        while (previousArrival < end) addRow(objects, winds)
        return WeatherAdventurePlan(objects, winds)
    }

    private class Draft(
        val kind: WeatherAdventureKind,
        val isLarge: Boolean,
        val lane: Int,
        val startLane: Int,
        val speed: Double,
    )

    private fun addRow(objects: MutableList<WeatherAdventureObject>, winds: MutableList<WeatherAdventureWind>) {
        val difficulty = configuration.difficulty(previousArrival)

        val interval = difficulty.windInterval
        if (interval != null && previousArrival >= nextWindAt) {
            val time = maxOf(previousEnd + 0.3, previousArrival + configuration.windWarning / 2)
            winds += WeatherAdventureWind(takeId(), if (chance(0.5)) 1 else -1, time)
            previousEnd = time
            openLanes = ALL_LANES // the gust may leave Pofuduk anywhere
            nextWindAt = time + interval
        }

        val blockedCount = if (chance(difficulty.doubleLaneChance)) 2 else 1
        val blocked = ALL_LANES.shuffled(random).take(blockedCount).sorted()
        val free = ALL_LANES.filter { it !in blocked }
        val drafts = blocked.map { hazard(it, difficulty) }

        val worstMove = openLanes.maxOf { from -> free.minOf { abs(it - from) } }
        val windows = drafts.map { collision.dangerWindow(thing(it, id = 0, arrival = 0.0)) }
        val before = windows.maxOf { it.before }
        val earliest = previousEnd + configuration.reactionTime + worstMove * configuration.laneChangeDuration + before
        val travel = drafts.maxOf { travelTime(it.kind, it.speed) }
        val arrival = maxOf(previousArrival + difficulty.rowInterval, earliest, configuration.firstArrival, travel)
        val clearFrom = previousEnd

        for (draft in drafts) objects += thing(draft, takeId(), arrival)
        addReward(free, arrival, difficulty, allowsShield = true, objects)

        // A star half way through the quiet stretch before this row, in one of its gaps.
        val quietEnd = arrival - before
        if (quietEnd - clearFrom > 0.5 && chance(configuration.betweenRewardChance)) {
            addReward(free, (clearFrom + quietEnd) / 2, difficulty, allowsShield = false, objects)
        }

        previousArrival = arrival
        previousEnd = arrival + windows.maxOf { it.after }
        openLanes = free
    }

    private fun hazard(lane: Int, difficulty: WeatherAdventureDifficulty): Draft {
        val weights = listOf(
            WeatherAdventureKind.LIGHTNING to difficulty.lightning, WeatherAdventureKind.HAIL to difficulty.hail,
            WeatherAdventureKind.STORM_CLOUD to difficulty.stormCloud, WeatherAdventureKind.ICE to difficulty.ice,
        )
        var pick = random.nextDouble(maxOf(weights.sumOf { it.second }, 0.001))
        var kind = WeatherAdventureKind.HAIL
        for ((candidate, weight) in weights) {
            if (pick < weight) {
                kind = candidate
                break
            }
            pick -= weight
        }
        val isLarge = kind != WeatherAdventureKind.LIGHTNING && chance(0.4)
        var startLane = lane
        if (kind == WeatherAdventureKind.ICE) {
            startLane = listOf(lane - 1, lane + 1).filter { it in 0 until WEATHER_ADVENTURE_LANES }.random(random)
        }
        return Draft(kind, isLarge, lane, startLane, difficulty.fallSpeed * kind.speedFactor(isLarge))
    }

    private fun addReward(
        free: List<Int>,
        arrival: Double,
        difficulty: WeatherAdventureDifficulty,
        allowsShield: Boolean,
        objects: MutableList<WeatherAdventureObject>,
    ) {
        val lane = free.randomOrNull(random) ?: return
        val shieldDue = allowsShield && arrival >= configuration.shieldEarliest &&
            (lastShieldAt?.let { arrival - it >= configuration.shieldMinimumInterval } ?: true)
        val kind = when {
            shieldDue && chance(configuration.shieldChance) -> WeatherAdventureKind.UMBRELLA
            !allowsShield || chance(configuration.rowRewardChance) ->
                if (chance(configuration.sunShare)) WeatherAdventureKind.SUN else WeatherAdventureKind.STAR
            else -> return
        }
        val speed = difficulty.fallSpeed * kind.speedFactor(false)
        // Nothing may appear half way down the screen at the very start.
        if (arrival < travelTime(kind, speed)) return
        if (kind == WeatherAdventureKind.UMBRELLA) lastShieldAt = arrival
        objects += thing(Draft(kind, false, lane, lane, speed), takeId(), arrival)
    }

    private fun travelTime(kind: WeatherAdventureKind, speed: Double): Double =
        if (kind == WeatherAdventureKind.LIGHTNING) configuration.lightningWarning
        else (configuration.playerLine - configuration.spawnLine) / maxOf(speed, 0.01)

    private fun thing(draft: Draft, id: Int, arrival: Double) = WeatherAdventureObject(
        id = id, kind = draft.kind, lane = draft.lane, arrival = arrival, speed = draft.speed,
        appearsAt = arrival - travelTime(draft.kind, draft.speed), isLarge = draft.isLarge, startLane = draft.startLane,
    )

    private fun chance(probability: Double): Boolean = random.nextDouble() < probability

    private fun takeId(): Int = ++nextId

    private companion object {
        val ALL_LANES = (0 until WEATHER_ADVENTURE_LANES).toList()
    }
}
