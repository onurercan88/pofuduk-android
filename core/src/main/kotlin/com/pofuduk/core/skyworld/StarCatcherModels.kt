package com.pofuduk.core.skyworld

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * "Yıldız Avcısı": every number the flight is played with. One unit is half the width of the sky, across and up alike:
 * `x` runs -1 ... 1 and `y` grows upwards. Pofuduk flies freely in the lower sky while everything else drifts down
 * past him.
 */
data class StarCatcherTuning(
    val duration: Double,
    /** null: no lives to lose (Rahat Keşif) — a bump only dazes Pofuduk for a moment. */
    val lives: Int?,
    /** How fast the sky drifts down, units per second. */
    val fallSpeed: Double,
    /** Pofuduk's fastest speed along each axis, units per second. */
    val playerSpeed: Double,
    val playerRadius: Double = 0.14,
    /** When the first row of hazards reaches the reference height. */
    val firstRow: Double,
    /** Seconds between two rows. */
    val gapRange: ClosedFloatingPointRange<Double>,
    val hazardCount: IntRange,
    /** How much clouds, balloons and kites swing sideways (1 = all of it). */
    val swayScale: Double,
    val windChance: Double,
    /** Sideways push of a gust (units per second), always well below `playerSpeed`. */
    val windPush: Double,
    val sunShare: Double = 0.18,
    val rainbowEarliest: Double = 10.0,
    val rainbowMinimumInterval: Double = 15.0,
    val rainbowChance: Double = 0.35,
    val rainbowDuration: Double = 6.0,
    val invulnerability: Double = 1.4,
    val stunDuration: Double = 0.7,
    /** Easy steering: a smaller hit area and a wider reach for stars. */
    val assist: Boolean = false,
) {
    /** Pofuduk's radius for bumps. */
    val hitRadius: Double get() = playerRadius * (if (assist) 0.7 else 1.0)

    /** Pofuduk's radius for picking things up. */
    val pickupReach: Double get() = playerRadius * (if (assist) 1.6 else 1.1)

    companion object {
        fun make(difficulty: SkyDifficulty, easyControls: Boolean = false): StarCatcherTuning {
            var tuning = when (difficulty) {
                SkyDifficulty.EASY -> StarCatcherTuning(
                    duration = 60.0, lives = null, fallSpeed = 0.45, playerSpeed = 1.8, firstRow = 4.0,
                    gapRange = 3.0..3.6, hazardCount = 1..1, swayScale = 0.4, windChance = 0.0, windPush = 0.0,
                    assist = true,
                )
                SkyDifficulty.ADVENTURE -> StarCatcherTuning(
                    duration = 50.0, lives = 3, fallSpeed = 0.62, playerSpeed = 2.1, firstRow = 3.4,
                    gapRange = 2.2..2.8, hazardCount = 1..2, swayScale = 0.8, windChance = 0.25, windPush = 0.6,
                )
                SkyDifficulty.MASTER -> StarCatcherTuning(
                    duration = 45.0, lives = 3, fallSpeed = 0.8, playerSpeed = 2.5, firstRow = 3.0,
                    gapRange = 1.8..2.3, hazardCount = 2..3, swayScale = 1.0, windChance = 0.4, windPush = 0.85,
                    rainbowChance = 0.25,
                )
            }
            if (easyControls) tuning = tuning.copy(assist = true)
            return tuning
        }
    }
}

enum class StarHazardKind(val raw: String) {
    STORM_CLOUD("stormCloud"), BALLOON("balloon"), KITE("kite");

    val radius: Double
        get() = when (this) {
            STORM_CLOUD -> 0.20
            BALLOON -> 0.17
            KITE -> 0.13
        }

    /** Widest sideways swing and how long one there-and-back takes. */
    data class Swing(val amplitude: Double, val period: Double)

    val swing: Swing
        get() = when (this) {
            STORM_CLOUD -> Swing(0.10, 6.0)
            BALLOON -> Swing(0.20, 4.0)
            KITE -> Swing(0.30, 2.4)
        }
}

data class StarHazard(
    val id: Int,
    val kind: StarHazardKind,
    /** When it reaches the reference height. */
    val arrival: Double,
    /** The middle of its swing. */
    val x: Double,
    val swing: Double,
    val period: Double,
    val phase: Double,
) {
    val radius: Double get() = kind.radius

    fun xPosition(time: Double): Double {
        if (swing <= 0 || period <= 0) return x
        return x + swing * sin(2 * PI * (time - arrival) / period + phase)
    }
}

enum class StarPickupKind(val raw: String) { STAR("star"), SUN("sun"), RAINBOW("rainbow") }

data class StarPickup(val id: Int, val kind: StarPickupKind, val arrival: Double, val x: Double) {
    companion object {
        const val RADIUS = 0.10
    }
}

data class StarGust(
    val id: Int,
    val start: Double,
    val end: Double,
    /** Units per second; positive pushes right. */
    val push: Double,
) {
    fun isBlowing(time: Double): Boolean = time >= start && time < end
}

/** One row of hazards and the gap that is always left open in it. */
data class StarRow(val time: Double, val safeX: Double)

data class StarCatcherPlan(
    val tuning: StarCatcherTuning,
    val hazards: List<StarHazard>,
    val pickups: List<StarPickup>,
    val winds: List<StarGust>,
    val rows: List<StarRow>,
) {
    /** Stars and sun sparks in the whole flight. */
    val starCount: Int get() = pickups.count { it.kind != StarPickupKind.RAINBOW }
}

/**
 * Plans a whole flight ahead from a seed. Fairness is by construction: every row leaves a gap that no hazard of the
 * row can swing into, and the next gap is never farther away than Pofuduk can fly while the sky is clear between the
 * two rows — even reacting late and against a gust (the tests play the plan with such a late player). Stars lead from
 * one gap to the next.
 */
object StarCatcherPlanner {
    /** How late a player may react and still be in time. */
    internal const val REACTION = 0.45

    /** Clear room around Pofuduk in the gap. */
    internal const val SLACK = 0.10
    internal const val SAFE_LIMIT = 0.66

    /** How long the widest hazard of a row can touch Pofuduk while it drifts past. */
    internal fun passage(tuning: StarCatcherTuning): Double {
        val widest = StarHazardKind.entries.maxOf { it.radius }
        return 2 * (widest + tuning.hitRadius) / tuning.fallSpeed
    }

    /** How much of the player's speed is left when a gust blows against him. */
    internal fun reachFactor(tuning: StarCatcherTuning): Double =
        max(0.3, 1 - tuning.windPush / tuning.playerSpeed - 0.1)

    fun make(tuning: StarCatcherTuning, seed: Long? = null): StarCatcherPlan {
        val rng = SkyRandom(seed)
        var nextId = 0
        fun id(): Int = nextId++

        val rows = mutableListOf<StarRow>()
        val hazards = mutableListOf<StarHazard>()
        val passage = passage(tuning)
        var time = tuning.firstRow
        var previousTime = 0.0
        var previousSafe = 0.0

        while (time <= tuning.duration - 1.0) {
            // Where the open gap goes: within what Pofuduk can reach from the last one. The first row comes soonest
            // to a Pofuduk who flies high.
            val highest = (StarCatcherEngine.Y_RANGE.endInclusive - StarCatcherEngine.REFERENCE_Y) / tuning.fallSpeed
            val budget = if (rows.isEmpty()) time - highest - passage / 2 - REACTION
            else time - previousTime - passage - REACTION
            val reach = tuning.playerSpeed * reachFactor(tuning) * max(0.0, budget)
            val safe = min(max(previousSafe + rng.uniform(-reach, reach), -SAFE_LIMIT), SAFE_LIMIT)
            rows += StarRow(time, safe)

            val placed = mutableListOf<Pair<Double, Double>>() // x, radius
            repeat(rng.int(tuning.hazardCount)) {
                val roll = rng.uniform(0.0, 1.0)
                val kind = if (roll < 0.4) StarHazardKind.STORM_CLOUD else if (roll < 0.72) StarHazardKind.BALLOON else StarHazardKind.KITE
                val swing = kind.swing.amplitude * tuning.swayScale
                val keepAway = kind.radius + tuning.hitRadius + SLACK + swing
                val phase = rng.uniform(0.0, 2 * PI)
                for (attempt in 0 until 12) {
                    val x = rng.uniform(-0.9, 0.9)
                    if (abs(x - safe) < keepAway) continue
                    if (!placed.all { abs(x - it.first) >= kind.radius + it.second }) continue
                    placed += x to kind.radius
                    hazards += StarHazard(id(), kind, time, x, swing, kind.swing.period, phase)
                    break
                }
            }
            previousTime = time
            previousSafe = safe
            time += rng.uniform(tuning.gapRange.start, tuning.gapRange.endInclusive)
        }

        val pickups = mutableListOf<StarPickup>()
        val winds = mutableListOf<StarGust>()
        var lastRainbow = Double.NEGATIVE_INFINITY
        val path = listOf(StarRow(0.8, 0.0)) + rows
        for ((index, pair) in path.zipWithNext().withIndex()) {
            val (from, to) = pair
            // Three stars that lead from this gap to the next one.
            for (step in 1..3) {
                val part = step / 4.0
                val arrival = from.time + (to.time - from.time) * part
                val eased = part * part * (3 - 2 * part)
                var x = from.safeX + (to.safeX - from.safeX) * eased + rng.uniform(-0.06, 0.06)
                // Now and then the middle one lies off the path: worth a detour, the sky is clear there.
                if (step == 2 && rng.uniform(0.0, 1.0) < 0.3) x = rng.uniform(-0.8, 0.8)
                var kind = if (rng.uniform(0.0, 1.0) < tuning.sunShare) StarPickupKind.SUN else StarPickupKind.STAR
                if (arrival >= tuning.rainbowEarliest && arrival - lastRainbow >= tuning.rainbowMinimumInterval &&
                    rng.uniform(0.0, 1.0) < tuning.rainbowChance
                ) {
                    kind = StarPickupKind.RAINBOW
                    lastRainbow = arrival
                }
                pickups += StarPickup(id(), kind, arrival, min(max(x, -StarCatcherEngine.X_LIMIT), StarCatcherEngine.X_LIMIT))
            }
            // A gust in the clear sky between two rows.
            if (index <= 0 || tuning.windPush <= 0 || rng.uniform(0.0, 1.0) >= tuning.windChance) continue
            val start = from.time + passage / 2 + 0.15
            val stop = to.time - passage / 2 - 0.15
            if (stop - start >= 0.5) {
                val sign = if (rng.uniform(0.0, 1.0) < 0.5) -1.0 else 1.0
                winds += StarGust(id(), start, min(stop, start + 1.2), sign * tuning.windPush)
            }
        }
        return StarCatcherPlan(tuning, hazards, pickups, winds, rows)
    }
}
