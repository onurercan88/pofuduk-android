package com.pofuduk.core.skyworld

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

enum class StormEscapeOutcome {
    /** Pofuduk flew through the whole valley. */
    COMPLETED,

    /** The last life was lost (never happens without lives). */
    CAUGHT,
}

/** What the scene and the sounds react to. */
sealed interface StormEvent {
    data class LightningWarning(val hazard: Int) : StormEvent
    data class LightningStrike(val hazard: Int) : StormEvent
    data class Hit(val livesLeft: Int?) : StormEvent
    data object ShieldBlocked : StormEvent
    data object StarCollected : StormEvent
    data object SunCollected : StormEvent
    data object ShieldGained : StormEvent
    data object EnergyGained : StormEvent
    data class Finished(val outcome: StormEscapeOutcome) : StormEvent
}

/** How a hazard looks to the scene right now. */
data class StormHazardView(
    val id: Int,
    val kind: StormHazardKind,
    val x: Double,
    /** 1 far away ... 0 at Pofuduk's line (hail and clouds); lightning stays at 0 (it strikes down on its spot). */
    val depth: Double,
    val halfWidth: Double,
    val phase: Phase,
    /** 0 ... 1 through the warning (lightning). */
    val warningProgress: Double,
) {
    enum class Phase { APPROACHING, WARNING, ACTIVE, PASSED }
}

/** The round itself. It moves only through [advance], so a pause costs nothing; drawing is the scene's job. */
class StormEscapeEngine(val plan: StormEscapePlan) {
    constructor(tuning: StormEscapeTuning, seed: Long? = null) : this(StormEscapePlanner.make(tuning, seed))

    var elapsed = 0.0
        private set
    var playerX = 0.0
        private set
    var targetX = 0.0
        private set
    var lives: Int? = plan.tuning.lives
        private set
    var hasShield = false
        private set
    var stars = 0
        private set
    var suns = 0
        private set
    var hits = 0
        private set
    var shieldsUsed = 0
        private set
    var outcome: StormEscapeOutcome? = null
        private set

    private var protectedUntil = -1.0
    private var invulnerableUntil = -1.0
    private var stunnedUntil = -1.0
    private val spent = mutableSetOf<Int>()
    private val warned = mutableSetOf<Int>()
    private val struck = mutableSetOf<Int>()
    private val taken = mutableSetOf<Int>()
    private var events = mutableListOf<StormEvent>()

    // State

    val tuning: StormEscapeTuning get() = plan.tuning
    val remaining: Double get() = max(0.0, tuning.duration - elapsed)
    val secondsLeft: Int get() = max(0, ceil(remaining - 1e-6).toInt())
    val progress: Double get() = min(1.0, elapsed / tuning.duration)
    val isProtected: Boolean get() = elapsed < protectedUntil
    val isInvulnerable: Boolean get() = elapsed < invulnerableUntil || isProtected
    val isDazed: Boolean get() = elapsed < stunnedUntil
    val secondsSurvived: Int get() = (elapsed + 1e-6).toInt()

    val score: Int
        get() {
            var points = stars * 10 + suns * 25 + secondsSurvived * 2
            if (outcome == StormEscapeOutcome.COMPLETED && hits == 0) points += 50
            return points
        }

    /** Everything the scene should draw right now: hazards from their appearance until just after contact. */
    val visibleHazards: List<StormHazardView>
        get() = plan.hazards.mapNotNull { hazard ->
            val appears = hazard.arrival - max(tuning.approachTime, hazard.warning)
            if (elapsed < appears || elapsed > hazard.contactEnd + 0.6) return@mapNotNull null
            val phase: StormHazardView.Phase
            var warningProgress = 0.0
            if (hazard.kind == StormHazardKind.LIGHTNING) {
                if (elapsed < hazard.arrival - hazard.warning) phase = StormHazardView.Phase.APPROACHING
                else if (elapsed < hazard.arrival) {
                    phase = StormHazardView.Phase.WARNING
                    warningProgress = if (hazard.warning > 0) (elapsed - (hazard.arrival - hazard.warning)) / hazard.warning else 1.0
                } else if (elapsed <= hazard.contactEnd) phase = StormHazardView.Phase.ACTIVE
                else phase = StormHazardView.Phase.PASSED
            } else {
                phase = if (elapsed < hazard.contactStart) StormHazardView.Phase.APPROACHING
                else if (elapsed <= hazard.contactEnd) StormHazardView.Phase.ACTIVE
                else StormHazardView.Phase.PASSED
            }
            val depth = if (hazard.kind == StormHazardKind.LIGHTNING) 0.0
            else min(1.0, max(0.0, (hazard.arrival - elapsed) / tuning.approachTime))
            StormHazardView(
                hazard.id, hazard.kind, hazard.xPosition(elapsed), depth, hazard.halfWidth, phase,
                min(1.0, max(0.0, warningProgress)),
            )
        }

    val visiblePickups: List<StormPickup>
        get() = plan.pickups.filter {
            it.id !in taken && elapsed >= it.arrival - tuning.approachTime && elapsed <= it.arrival + 0.5
        }

    /** Distance of a pickup from Pofuduk's line, 1 far ... 0 here. */
    fun depth(pickup: StormPickup): Double = min(1.0, max(0.0, (pickup.arrival - elapsed) / tuning.approachTime))

    val activeWind: Double get() = plan.winds.filter { it.isBlowing(elapsed) }.sumOf { it.push }

    // Control

    /** Where Pofuduk is heading (a finger, a lane button). */
    fun steer(to: Double) { targetX = min(X_LIMIT, max(-X_LIMIT, to)) }

    /** An arrow button: a step to the left (-1) or right (+1). */
    fun nudge(direction: Int, step: Double = 0.5) { steer(targetX + direction.sign * step) }

    fun drainEvents(): List<StormEvent> {
        val drained = events
        events = mutableListOf()
        return drained
    }

    // Time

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
        warnAndStrike()
        collide()
        collect()
        if (outcome == null && elapsed >= tuning.duration) {
            outcome = StormEscapeOutcome.COMPLETED
            events += StormEvent.Finished(StormEscapeOutcome.COMPLETED)
        }
    }

    private fun move(dt: Double) {
        val speed = tuning.playerSpeed * (if (isDazed) 0.4 else 1.0)
        // The target stays where it was put, so the advice and the arrow steps do not move with the wind.
        val wind = activeWind
        val lean = if (wind > 0) WIND_LEAN else if (wind < 0) -WIND_LEAN else 0.0
        val gap = min(X_LIMIT, max(-X_LIMIT, targetX + lean)) - playerX
        val slide = min(abs(gap), speed * dt) * (if (gap < 0) -1 else 1)
        playerX = min(X_LIMIT, max(-X_LIMIT, playerX + slide + wind * dt))
    }

    private fun warnAndStrike() {
        for (hazard in plan.hazards) {
            if (hazard.kind != StormHazardKind.LIGHTNING) continue
            if (hazard.id !in warned && elapsed >= hazard.arrival - hazard.warning) {
                warned += hazard.id
                events += StormEvent.LightningWarning(hazard.id)
            }
            if (hazard.id !in struck && elapsed >= hazard.arrival) {
                struck += hazard.id
                events += StormEvent.LightningStrike(hazard.id)
            }
        }
    }

    private fun collide() {
        if (outcome != null) return
        val reach = tuning.effectiveHalfWidth
        for (hazard in plan.hazards) {
            if (hazard.id in spent || !hazard.isTouching(elapsed)) continue
            if (abs(hazard.xPosition(elapsed) - playerX) >= hazard.halfWidth + reach) continue
            spent += hazard.id
            if (isInvulnerable) continue
            if (hasShield) {
                hasShield = false
                shieldsUsed += 1
                invulnerableUntil = elapsed + 0.8
                events += StormEvent.ShieldBlocked
                continue
            }
            hits += 1
            invulnerableUntil = elapsed + tuning.invulnerability
            stunnedUntil = elapsed + tuning.stunDuration
            val current = lives
            if (current != null) {
                lives = current - 1
                events += StormEvent.Hit(lives)
                if (lives == 0) {
                    outcome = StormEscapeOutcome.CAUGHT
                    events += StormEvent.Finished(StormEscapeOutcome.CAUGHT)
                    return
                }
            } else {
                events += StormEvent.Hit(null)
            }
        }
    }

    private fun collect() {
        val reach = tuning.effectiveHalfWidth * tuning.pickupReachScale
        for (pickup in plan.pickups) {
            if (pickup.id in taken || abs(elapsed - pickup.arrival) > 0.2) continue
            if (abs(pickup.x - playerX) > pickup.radius + reach) continue
            taken += pickup.id
            when (pickup.kind) {
                StormPickupKind.STAR -> { stars += 1; events += StormEvent.StarCollected }
                StormPickupKind.SUN -> { suns += 1; events += StormEvent.SunCollected }
                StormPickupKind.SHIELD -> { hasShield = true; events += StormEvent.ShieldGained }
                StormPickupKind.ENERGY -> { protectedUntil = elapsed + tuning.energyDuration; events += StormEvent.EnergyGained }
            }
        }
    }

    // Result

    /** What the central reward system gets. Needs the round to be over. */
    fun result(difficulty: SkyDifficulty): SkyGameResult? {
        val outcome = outcome ?: return null
        val completed = outcome == StormEscapeOutcome.COMPLETED
        val tier = if (!completed) SkyTier.NONE else if (hits == 0) SkyTier.GOLD else if (hits <= 2) SkyTier.SILVER else SkyTier.BRONZE
        return SkyGameResult.of(
            game = SkyGame.STORM_ESCAPE, difficulty = difficulty, score = score, completed = completed, tier = tier,
            metrics = SkyGameMetrics(starsCollected = stars + suns, secondsSurvived = secondsSurvived),
        )
    }

    companion object {
        const val TICK = 1.0 / 120

        /** How far Pofuduk can go to either side (the field is -1 ... 1): a little short of the edge, so he stays on screen. */
        const val X_LIMIT = 0.88

        /**
         * How far a gust carries him past the place he is heading for. Gusts are planned between the rows, never over
         * a hazard's contact, so he is back before the next one arrives.
         */
        internal const val WIND_LEAN = 0.18
    }
}
