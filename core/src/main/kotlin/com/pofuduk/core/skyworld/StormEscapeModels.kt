package com.pofuduk.core.skyworld

import com.pofuduk.core.util.roundedInt
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * "Fırtınadan Kaçış": every number the round is played with. The field is `-1 ... 1` across; Pofuduk flies forward and
 * only steers sideways, things come towards him and meet his line at their `arrival` time.
 */
data class StormEscapeTuning(
    val duration: Double,
    /** null: no lives to lose (Rahat Keşif) — a bump only dazes Pofuduk for a moment. */
    val lives: Int?,
    /** How long a hazard is visible before it arrives. */
    val approachTime: Double,
    /** Fastest sideways speed, field units per second. */
    val playerSpeed: Double,
    /** Matched to the drawn Pofuduk (about 0.27 to each side): what crosses most of his body counts, a graze does not. */
    val playerHalfWidth: Double = 0.15,
    val firstWave: Double = 2.6,
    val gapRange: ClosedFloatingPointRange<Double>,
    val hazardCount: IntRange,
    val lightningWarning: Double,
    val strikeDuration: Double = 0.35,
    val cloudDrift: Double,
    val windChance: Double,
    /** Sideways push of a gust (field units per second), always well below `playerSpeed`. */
    val windPush: Double,
    val pickupChance: Double,
    val sunShare: Double = 0.2,
    val shieldEarliest: Double = 8.0,
    val shieldMinimumInterval: Double = 14.0,
    val shieldChance: Double = 0.3,
    val energyEarliest: Double = 15.0,
    val energyChance: Double = 0.12,
    val energyDuration: Double = 3.0,
    val invulnerability: Double = 1.4,
    val stunDuration: Double = 0.8,
    /** Easy steering: a smaller hit area and a wider reach for pickups. */
    val assist: Boolean = false,
) {
    /** Part of Pofuduk's width that counts as hit (1 = all of it). */
    val hitScale: Double get() = if (assist) 0.7 else 1.0
    val effectiveHalfWidth: Double get() = playerHalfWidth * hitScale
    val pickupReachScale: Double get() = if (assist) 1.6 else 1.0

    companion object {
        fun make(difficulty: SkyDifficulty, easyControls: Boolean = false): StormEscapeTuning {
            var tuning = when (difficulty) {
                SkyDifficulty.EASY -> StormEscapeTuning(
                    duration = 40.0, lives = null, approachTime = 2.6, playerSpeed = 2.2,
                    gapRange = 2.8..3.6, hazardCount = 1..2, lightningWarning = 1.6, cloudDrift = 0.15,
                    windChance = 0.0, windPush = 0.0, pickupChance = 0.9, assist = true,
                )
                SkyDifficulty.ADVENTURE -> StormEscapeTuning(
                    duration = 50.0, lives = 3, approachTime = 2.0, playerSpeed = 2.6,
                    gapRange = 2.0..2.8, hazardCount = 2..3, lightningWarning = 1.2, cloudDrift = 0.3,
                    windChance = 0.3, windPush = 0.9, pickupChance = 0.7,
                )
                SkyDifficulty.MASTER -> StormEscapeTuning(
                    duration = 60.0, lives = 3, approachTime = 1.6, playerSpeed = 3.0,
                    gapRange = 1.6..2.2, hazardCount = 3..4, lightningWarning = 0.8, cloudDrift = 0.5,
                    windChance = 0.5, windPush = 1.2, pickupChance = 0.55, shieldChance = 0.2,
                )
            }
            if (easyControls) tuning = tuning.copy(assist = true)
            return tuning
        }
    }
}

enum class StormHazardKind(val raw: String) { LIGHTNING("lightning"), HAIL("hail"), STORM_CLOUD("stormCloud") }

data class StormHazard(
    val id: Int,
    val kind: StormHazardKind,
    /** Lightning: the moment of the strike. Others: when the centre reaches Pofuduk's line. */
    val arrival: Double,
    /** Where it is (field units) at `arrival`. */
    val x: Double,
    val halfWidth: Double,
    /** How long it can touch Pofuduk. */
    val contactDuration: Double,
    /** Storm clouds wander sideways at this speed (field units per second). */
    val drift: Double,
    /** Lightning: how long before the strike the spot lights up. Others: 0. */
    val warning: Double,
) {
    fun xPosition(time: Double): Double = x + drift * (time - arrival)

    val contactStart: Double get() = if (kind == StormHazardKind.LIGHTNING) arrival else arrival - contactDuration / 2
    val contactEnd: Double
        get() = if (kind == StormHazardKind.LIGHTNING) arrival + contactDuration else arrival + contactDuration / 2

    fun isTouching(time: Double): Boolean = time >= contactStart && time <= contactEnd
}

data class StormWind(
    val id: Int,
    val start: Double,
    val end: Double,
    /** Field units per second; positive pushes right. */
    val push: Double,
) {
    fun isBlowing(time: Double): Boolean = time >= start && time < end
}

enum class StormPickupKind(val raw: String) { STAR("star"), SUN("sun"), SHIELD("shield"), ENERGY("energy") }

data class StormPickup(val id: Int, val kind: StormPickupKind, val arrival: Double, val x: Double, val radius: Double)

/** One row of hazards and the gap that is always left open in it. */
data class StormWave(val time: Double, val safeX: Double)

data class StormEscapePlan(
    val tuning: StormEscapeTuning,
    val hazards: List<StormHazard>,
    val winds: List<StormWind>,
    val pickups: List<StormPickup>,
    val waves: List<StormWave>,
) {
    companion object {
        /** The moment the showcase (see `showcase`) is shown at. */
        const val SHOWCASE_TIME = 10.0
    }
}

/**
 * Plans a whole round ahead from a seed. Fairness is by construction: every wave leaves a gap clear, and the next gap
 * is never farther away than Pofuduk can fly in the time between the waves — even if the player reacts late and a gust
 * is blowing against him (the tests play the plan with such a late player).
 */
object StormEscapePlanner {
    /** A hazard stays active this long after its arrival (lightning strikes last the longest). */
    internal const val TAIL = 0.4

    /** How late a player may react and still be in time. */
    internal const val REACTION = 0.45

    /** The next row's earliest contact before its arrival (a wide cloud). */
    internal const val LEAD = 0.25

    /** Clear room around the player's reach: a few centimetres of slack. */
    internal const val SLACK = 0.12
    internal const val SAFE_LIMIT = 0.78

    fun make(tuning: StormEscapeTuning, seed: Long? = null): StormEscapePlan {
        val rng = SkyRandom(seed)
        val hazards = mutableListOf<StormHazard>()
        val winds = mutableListOf<StormWind>()
        val pickups = mutableListOf<StormPickup>()
        val waves = mutableListOf<StormWave>()
        var nextId = 0
        fun id(): Int = nextId++

        val windRatio = if (tuning.playerSpeed > 0) tuning.windPush / tuning.playerSpeed else 0.0
        val reachFactor = max(0.3, 1 - windRatio - 0.1)
        var time = tuning.firstWave
        var previousTime = 0.0
        var previousSafe = 0.0
        var lastShield = Double.NEGATIVE_INFINITY
        val end = tuning.duration - 1.0

        while (time <= end) {
            // The valley gets busier as he flies on: roomy, calm rows first, the mode's full measure from 60 % of the way.
            val intensity = min(1.0, time / (tuning.duration * 0.6))
            // Where the open gap goes: within what Pofuduk can reach from the last one.
            val budget = max(0.0, (time - previousTime) - (if (waves.isEmpty()) 0.0 else TAIL) - REACTION - LEAD)
            val reach = tuning.playerSpeed * reachFactor * budget
            val safe = min(max(previousSafe + rng.uniform(-reach, reach), -SAFE_LIMIT), SAFE_LIMIT)
            waves += StormWave(time, safe)

            val extra = tuning.hazardCount.last - tuning.hazardCount.first
            val most = tuning.hazardCount.first + (extra * intensity).roundedInt()
            val count = rng.int(tuning.hazardCount.first..most)
            repeat(count) {
                val kindRoll = rng.uniform(0.0, 1.0)
                val kind = if (kindRoll < 0.4) StormHazardKind.LIGHTNING else if (kindRoll < 0.75) StormHazardKind.HAIL else StormHazardKind.STORM_CLOUD
                val halfWidth: Double
                val contact: Double
                var drift = 0.0
                when (kind) {
                    StormHazardKind.LIGHTNING -> { halfWidth = 0.10; contact = tuning.strikeDuration }
                    StormHazardKind.HAIL -> { halfWidth = 0.07; contact = 0.22 }
                    StormHazardKind.STORM_CLOUD -> {
                        halfWidth = 0.20; contact = 0.5
                        drift = rng.uniform(-tuning.cloudDrift, tuning.cloudDrift) * (0.5 + 0.5 * intensity)
                    }
                }
                // Keep the gap clear, also for what a cloud drifts during its contact.
                val keepAway = halfWidth + tuning.effectiveHalfWidth + SLACK + abs(drift) * contact / 2
                var placed: Double? = null
                for (attempt in 0 until 8) {
                    val candidate = rng.uniform(-0.95, 0.95)
                    if (abs(candidate - safe) >= keepAway) { placed = candidate; break }
                }
                val x = placed
                if (x != null) {
                    hazards += StormHazard(
                        id(), kind, time, x, halfWidth, contact, drift,
                        warning = if (kind == StormHazardKind.LIGHTNING) tuning.lightningWarning else 0.0,
                    )
                }
            }

            // The gap to the next row: a gust, and a pickup on the way.
            val gap = rng.uniform(tuning.gapRange.start, tuning.gapRange.endInclusive) * (1 + 0.3 * (1 - intensity))
            val nextTime = time + gap
            val nextSafeGuess = safe
            if (nextTime <= end) {
                if (tuning.windPush > 0 && rng.uniform(0.0, 1.0) < tuning.windChance * intensity) {
                    val start = time + TAIL + 0.15
                    val stop = nextTime - LEAD - REACTION
                    if (stop - start >= 0.5) {
                        val sign = if (rng.uniform(0.0, 1.0) < 0.5) -1.0 else 1.0
                        winds += StormWind(id(), start, min(stop, start + 1.4), sign * tuning.windPush)
                    }
                }
                if (rng.uniform(0.0, 1.0) < tuning.pickupChance) {
                    val mid = time + gap / 2
                    val x = min(max(nextSafeGuess + rng.uniform(-0.25, 0.25), -0.85), 0.85)
                    var kind = if (rng.uniform(0.0, 1.0) < tuning.sunShare) StormPickupKind.SUN else StormPickupKind.STAR
                    if (mid >= tuning.shieldEarliest && mid - lastShield >= tuning.shieldMinimumInterval &&
                        rng.uniform(0.0, 1.0) < tuning.shieldChance
                    ) {
                        kind = StormPickupKind.SHIELD
                        lastShield = mid
                    } else if (mid >= tuning.energyEarliest && rng.uniform(0.0, 1.0) < tuning.energyChance) {
                        kind = StormPickupKind.ENERGY
                    }
                    pickups += StormPickup(id(), kind, mid, x, 0.13)
                }
            }
            previousTime = time
            previousSafe = safe
            time = nextTime
        }
        return StormEscapePlan(tuning, hazards, winds, pickups, waves)
    }
}
