package com.pofuduk.core.skyworld

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

enum class StarCatcherOutcome {
    /** Pofuduk flew the whole time. */
    COMPLETED,

    /** The last life was lost (never happens without lives). */
    OUT_OF_LIVES,
}

/** What the scene and the sounds react to. */
sealed interface StarEvent {
    data class Hit(val livesLeft: Int?) : StarEvent
    data object StarCollected : StarEvent
    data object SunCollected : StarEvent
    data object RainbowStarted : StarEvent
    data class Finished(val outcome: StarCatcherOutcome) : StarEvent
}

data class StarHazardView(val id: Int, val kind: StarHazardKind, val x: Double, val y: Double, val radius: Double)

data class StarPickupView(val id: Int, val kind: StarPickupKind, val x: Double, val y: Double)

/** The flight itself. It moves only through [advance], so a pause costs nothing; drawing is the scene's job. */
class StarCatcherEngine(val plan: StarCatcherPlan) {
    constructor(tuning: StarCatcherTuning, seed: Long? = null) : this(StarCatcherPlanner.make(tuning, seed))

    var elapsed = 0.0
        private set
    var playerX = 0.0
        private set
    var playerY = REFERENCE_Y
        private set
    var targetX = 0.0
        private set
    var targetY = REFERENCE_Y
        private set
    var lives: Int? = plan.tuning.lives
        private set
    var stars = 0
        private set
    var suns = 0
        private set
    var hits = 0
        private set
    var outcome: StarCatcherOutcome? = null
        private set

    private var points = 0
    private var invulnerableUntil = -1.0
    private var stunnedUntil = -1.0
    private var rainbowUntil = -1.0
    private val spent = mutableSetOf<Int>()
    private val taken = mutableSetOf<Int>()
    private var events = mutableListOf<StarEvent>()

    // State

    val tuning: StarCatcherTuning get() = plan.tuning
    val remaining: Double get() = max(0.0, tuning.duration - elapsed)
    val secondsLeft: Int get() = max(0, ceil(remaining - 1e-6).toInt())
    val progress: Double get() = min(1.0, elapsed / tuning.duration)
    val isInvulnerable: Boolean get() = elapsed < invulnerableUntil
    val isDazed: Boolean get() = elapsed < stunnedUntil

    /** Everything collected counts double. */
    val isRainbowTime: Boolean get() = elapsed < rainbowUntil
    val secondsSurvived: Int get() = (elapsed + 1e-6).toInt()

    val score: Int get() = points + (if (outcome == StarCatcherOutcome.COMPLETED && hits == 0) 50 else 0)

    /** Where something that reaches the reference height at `arrival` is now. */
    fun height(ofArrival: Double): Double = REFERENCE_Y + tuning.fallSpeed * (ofArrival - elapsed)

    val visibleHazards: List<StarHazardView>
        get() = plan.hazards.mapNotNull { hazard ->
            val y = height(hazard.arrival)
            if (y !in VISIBLE_RANGE) null
            else StarHazardView(hazard.id, hazard.kind, hazard.xPosition(elapsed), y, hazard.radius)
        }

    val visiblePickups: List<StarPickupView>
        get() = plan.pickups.mapNotNull { pickup ->
            val y = height(pickup.arrival)
            if (pickup.id in taken || y !in VISIBLE_RANGE) null else StarPickupView(pickup.id, pickup.kind, pickup.x, y)
        }

    val activeWind: Double get() = plan.winds.filter { it.isBlowing(elapsed) }.sumOf { it.push }

    // Control

    /** Where Pofuduk is heading (a finger, a button). */
    fun steer(toX: Double, y: Double) {
        targetX = min(X_LIMIT, max(-X_LIMIT, toX))
        targetY = min(Y_RANGE.endInclusive, max(Y_RANGE.start, y))
    }

    /** An arrow button: one step left or right (`dx`), down or up (`dy`). */
    fun nudge(dx: Int, dy: Int, step: Double = 0.45) {
        steer(targetX + dx.sign * step, targetY + dy.sign * step)
    }

    fun drainEvents(): List<StarEvent> {
        val drained = events
        events = mutableListOf()
        return drained
    }

    // Time

    /**
     * How far the gust holds him from the place he is heading for. Only in clear sky: with an obstacle level with him
     * the wind may slow or speed him, which the plan allows for, but never push him aside into it.
     */
    internal val windOffset: Double
        get() {
            val wind = activeWind
            if (wind == 0.0) return 0.0
            // The margin the planner keeps between a row and a gust: time enough to be back before the row arrives.
            val near = (StarCatcherPlanner.passage(tuning) / 2 + 0.15) * tuning.fallSpeed
            if (plan.hazards.any { abs(height(it.arrival) - playerY) < near }) return 0.0
            return if (wind > 0) WIND_LEAN else -WIND_LEAN
        }

    /**
     * Where a drag counts from. Close to the place he is heading for it is that place, so a touch in a gust (or just
     * after one, or against the edge) does not move it; on a longer way it is where he is now.
     */
    val dragStartX: Double
        get() = if (abs(playerX - targetX) <= WIND_LEAN + 0.01) targetX else playerX - windOffset

    fun advance(dt: Double) {
        if (dt <= 0 || outcome != null) return
        var left = dt
        while (left > 1e-9 && outcome == null) {
            val step = min(left, TICK)
            left -= step
            tickOnce(step)
        }
    }

    private fun tickOnce(dt: Double) {
        elapsed += dt
        move(dt)
        collide()
        collect()
        if (outcome == null && elapsed >= tuning.duration) {
            outcome = StarCatcherOutcome.COMPLETED
            events += StarEvent.Finished(StarCatcherOutcome.COMPLETED)
        }
    }

    private fun move(dt: Double) {
        val reach = tuning.playerSpeed * (if (isDazed) 0.4 else 1.0) * dt
        fun slide(from: Double, to: Double): Double = from + max(-reach, min(reach, to - from))
        // The target stays where it was put, so the advice and the arrow steps do not move with the wind.
        val rest = min(X_LIMIT, max(-X_LIMIT, targetX + windOffset))
        playerX = min(X_LIMIT, max(-X_LIMIT, slide(playerX, rest) + activeWind * dt))
        playerY = slide(playerY, targetY)
    }

    private fun collide() {
        for (hazard in plan.hazards) {
            if (hazard.id in spent) continue
            val reach = hazard.radius + tuning.hitRadius
            val dy = height(hazard.arrival) - playerY
            if (abs(dy) >= reach) continue
            val dx = hazard.xPosition(elapsed) - playerX
            if (dx * dx + dy * dy >= reach * reach) continue
            spent += hazard.id
            if (isInvulnerable) continue
            hits += 1
            invulnerableUntil = elapsed + tuning.invulnerability
            stunnedUntil = elapsed + tuning.stunDuration
            val current = lives
            if (current != null) {
                lives = current - 1
                events += StarEvent.Hit(lives)
                if (lives == 0) {
                    outcome = StarCatcherOutcome.OUT_OF_LIVES
                    events += StarEvent.Finished(StarCatcherOutcome.OUT_OF_LIVES)
                    return
                }
            } else {
                events += StarEvent.Hit(null)
            }
        }
    }

    private fun collect() {
        if (outcome != null) return
        val reach = StarPickup.RADIUS + tuning.pickupReach
        for (pickup in plan.pickups) {
            if (pickup.id in taken) continue
            val dy = height(pickup.arrival) - playerY
            if (abs(dy) >= reach) continue
            val dx = pickup.x - playerX
            if (dx * dx + dy * dy >= reach * reach) continue
            taken += pickup.id
            val worth = if (isRainbowTime) 2 else 1
            when (pickup.kind) {
                StarPickupKind.STAR -> {
                    stars += 1
                    points += 10 * worth
                    events += StarEvent.StarCollected
                }
                StarPickupKind.SUN -> {
                    suns += 1
                    points += 25 * worth
                    events += StarEvent.SunCollected
                }
                StarPickupKind.RAINBOW -> {
                    points += 20
                    rainbowUntil = elapsed + tuning.rainbowDuration
                    events += StarEvent.RainbowStarted
                }
            }
        }
    }

    // Result

    /** What the central reward system gets. Needs the flight to be over. */
    fun result(difficulty: SkyDifficulty): SkyGameResult? {
        val outcome = outcome ?: return null
        val completed = outcome == StarCatcherOutcome.COMPLETED
        val share = if (plan.starCount > 0) (stars + suns).toDouble() / plan.starCount else 0.0
        val tier = if (!completed) SkyTier.NONE else if (share >= 0.7) SkyTier.GOLD else if (share >= 0.4) SkyTier.SILVER else SkyTier.BRONZE
        return SkyGameResult.of(
            game = SkyGame.STAR_CATCHER, difficulty = difficulty, score = score, completed = completed, tier = tier,
            metrics = SkyGameMetrics(starsCollected = stars + suns, secondsSurvived = secondsSurvived),
        )
    }

    companion object {
        const val TICK = 1.0 / 120

        /** How far Pofuduk can go to either side. */
        const val X_LIMIT = 0.76

        /** How far a gust carries him past the place he is heading for. */
        internal const val WIND_LEAN = 0.09

        /** The part of the sky Pofuduk flies in. */
        val Y_RANGE: ClosedFloatingPointRange<Double> = 0.2..1.6

        /** The height every `arrival` in a plan is measured at (and where Pofuduk starts). */
        const val REFERENCE_Y = 0.6

        /** The part of the sky the scene may have to draw. */
        internal val VISIBLE_RANGE: ClosedFloatingPointRange<Double> = -0.5..4.5
    }
}
