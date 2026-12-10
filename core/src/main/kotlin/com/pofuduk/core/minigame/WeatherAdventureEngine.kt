package com.pofuduk.core.minigame

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The game itself: three lanes, falling things, lives, shield and score. It moves only when [advance] is called, so a
 * pause or the app being away costs no time. Drawing is the screen's job.
 */
class WeatherAdventureEngine(
    val configuration: WeatherAdventureConfiguration = WeatherAdventureConfiguration(),
    aspect: Double,
    seed: Long? = null,
) {
    val collision = WeatherAdventureCollision(aspect, configuration)

    var elapsed = 0.0
        private set
    var lives = maxOf(1, configuration.maxLives)
        private set
    var hasShield = false
        private set
    var shieldsUsed = 0
        private set
    val score = WeatherAdventureScore(configuration)

    /**
     * Where Pofuduk is heading, in lanes (0 left, 1 middle, 2 right). Buttons and gusts move it a whole lane; a
     * finger moves it exactly as far as it goes, so it can lie between lanes.
     */
    var target = 1.0
        private set

    /** Where he is right now, in lanes: slides towards [target]. */
    var playerX = 1.0
        private set

    private val sky = mutableListOf<WeatherAdventureObject>()
    private val gusts = mutableListOf<WeatherAdventureWind>()

    /** Planned and flying things; see [visibleObjects]. */
    val objects: List<WeatherAdventureObject> get() = sky
    val winds: List<WeatherAdventureWind> get() = gusts

    var outcome: WeatherAdventureOutcome? = null
        private set

    private var spawner: WeatherAdventureSpawner? = WeatherAdventureSpawner(configuration, collision, seed)

    /** Obstacles that have already hit: one obstacle never takes a second life. */
    private val spent = mutableSetOf<Int>()
    private val warnedLightning = mutableSetOf<Int>()
    private var invulnerableUntil = -1.0
    private var hitUntil = -1.0
    private var happyUntil = -1.0
    private var dodgeUntil = -1.0
    private var followsFinger = false

    /** The way the finger last went, and for how long that still shows. */
    private var drift = 0.0
    private var driftUntil = -1.0

    init {
        planAhead()
    }

    // State

    val remaining: Double get() = maxOf(0.0, configuration.duration - elapsed)
    val secondsLeft: Int get() = maxOf(0, ceil(remaining - 1e-6).toInt())
    val livesLost: Int get() = maxOf(0, configuration.maxLives - lives)
    val isInvulnerable: Boolean get() = elapsed < invulnerableUntil
    val level: WeatherAdventureLevel get() = configuration.level(elapsed)
    val visibleObjects: List<WeatherAdventureObject> get() = sky.filter { it.appearsAt <= elapsed }

    /** The lane nearest to where he is heading. */
    val lane: Int get() = target.roundToInt()

    /** -1...1: which way and how far he leans, for the drawing. */
    val lean: Double get() = if (elapsed < driftUntil) drift * 0.5 else (target - playerX).coerceIn(-1.0, 1.0)

    val characterState: WeatherAdventureCharacterState
        get() {
            outcome?.let {
                return if (it == WeatherAdventureOutcome.VICTORY) WeatherAdventureCharacterState.VICTORY
                else WeatherAdventureCharacterState.GAME_OVER
            }
            return when {
                elapsed < hitUntil -> WeatherAdventureCharacterState.HIT
                elapsed < happyUntil -> WeatherAdventureCharacterState.HAPPY
                elapsed < dodgeUntil -> WeatherAdventureCharacterState.DODGING
                abs(lean) > 0.01 ->
                    if (lean > 0) WeatherAdventureCharacterState.MOVING_RIGHT
                    else WeatherAdventureCharacterState.MOVING_LEFT
                hasShield -> WeatherAdventureCharacterState.SHIELDED
                else -> WeatherAdventureCharacterState.IDLE
            }
        }

    val result: WeatherAdventureResult?
        get() = outcome?.let {
            WeatherAdventureResult(
                outcome = it, score = score.total, stars = score.stars, suns = score.suns, livesLeft = lives,
                livesLost = livesLost, shieldsUsed = shieldsUsed, survivedSeconds = score.survivedSeconds,
            )
        }

    // Control

    /** To the middle of the next lane to the left (-1) or right (1). False at the edge. */
    fun move(direction: Int): Boolean {
        if (outcome != null || direction == 0) return false
        val next = if (direction > 0) floor(target + 1e-6) + 1 else ceil(target - 1e-6) - 1
        return slideTo(next)
    }

    /** The finger went this far across, in lanes (negative = left): Pofuduk goes with it. False when he can't. */
    fun drag(lanes: Double): Boolean {
        if (outcome != null || !lanes.isFinite() || !headTo(target + lanes)) return false
        followsFinger = true
        drift = if (lanes > 0) 1.0 else -1.0
        driftUntil = elapsed + 0.12
        return true
    }

    /** A button or a gust: he takes the usual time to get there. */
    private fun slideTo(position: Double): Boolean {
        if (!headTo(position)) return false
        followsFinger = false
        driftUntil = -1.0
        return true
    }

    /** A new heading, kept inside the field. False when it changes nothing. */
    private fun headTo(position: Double): Boolean {
        val goal = position.coerceIn(0.0, (WEATHER_ADVENTURE_LANES - 1).toDouble())
        if (abs(goal - target) <= 1e-6) return false
        val leavingDanger = sky.any {
            it.kind.isHazard && inReach(it, target) && !inReach(it, goal) &&
                it.arrival - elapsed > -0.1 && it.arrival - elapsed < 0.7
        }
        if (leavingDanger) dodgeUntil = elapsed + 0.45
        target = goal
        return true
    }

    private fun inReach(thing: WeatherAdventureObject, position: Double): Boolean =
        abs(thing.lane - position) < (thing.size.width + WeatherAdventureCollision.playerSize.width) / 2

    // Time

    fun advance(seconds: Double): List<WeatherAdventureEvent> {
        val events = mutableListOf<WeatherAdventureEvent>()
        var left = if (seconds.isFinite()) maxOf(0.0, seconds) else 0.0
        while (left > 1e-9 && outcome == null) {
            val slice = minOf(left, TICK)
            left -= slice
            step(slice, events)
        }
        return events
    }

    private fun step(seconds: Double, events: MutableList<WeatherAdventureEvent>) {
        val before = elapsed
        elapsed += seconds
        if (configuration.duration - elapsed < 1e-6) elapsed = configuration.duration
        planAhead()

        // Fast behind a finger, but never a jump: nothing can be skipped over between two ticks.
        val perLane = if (followsFinger) configuration.dragFollowDuration else configuration.laneChangeDuration
        val reach = seconds / maxOf(perLane, 0.01)
        playerX = if (abs(target - playerX) <= reach) target else playerX + if (target > playerX) reach else -reach

        for (wind in gusts) {
            val warning = wind.time - configuration.windWarning
            if (before < warning && elapsed >= warning) events += WeatherAdventureEvent.WindWarning(wind.direction)
            if (before < wind.time && elapsed >= wind.time) {
                slideTo(target + wind.direction)
                events += WeatherAdventureEvent.WindPushed(wind.direction)
            }
        }
        for (thing in sky) {
            if (thing.kind == WeatherAdventureKind.LIGHTNING && thing.appearsAt <= elapsed && warnedLightning.add(thing.id)) {
                events += WeatherAdventureEvent.LightningWarning(thing.lane, thing.id)
            }
        }

        collide(events)
        removeGoneObjects()

        score.survive((elapsed + 1e-6).toInt())
        if (lives == 0) {
            outcome = WeatherAdventureOutcome.GAME_OVER
            events += WeatherAdventureEvent.Finished(WeatherAdventureOutcome.GAME_OVER)
        } else if (elapsed >= configuration.duration) {
            outcome = WeatherAdventureOutcome.VICTORY
            events += WeatherAdventureEvent.Finished(WeatherAdventureOutcome.VICTORY)
        }
    }

    private fun collide(events: MutableList<WeatherAdventureEvent>) {
        val taken = mutableSetOf<Int>()
        for (thing in sky) {
            if (thing.appearsAt > elapsed || lives <= 0 || !collision.touches(thing, elapsed, playerX)) continue
            when (thing.kind.category) {
                WeatherAdventureKind.Category.HAZARD -> {
                    if (isInvulnerable || thing.id in spent) continue
                    spent += thing.id
                    invulnerableUntil = elapsed + configuration.invulnerability
                    happyUntil = -1.0
                    hitUntil = elapsed + 0.7
                    if (hasShield) {
                        hasShield = false
                        shieldsUsed++
                        events += WeatherAdventureEvent.ShieldUsed(thing.id)
                    } else {
                        lives--
                        events += WeatherAdventureEvent.Damaged(lives, thing.id)
                    }
                    // The strike stays on screen; everything else bursts.
                    if (thing.kind != WeatherAdventureKind.LIGHTNING) taken += thing.id
                }
                WeatherAdventureKind.Category.REWARD -> {
                    taken += thing.id
                    happyUntil = elapsed + 0.5
                    val points = score.collect(thing.kind)
                    events += WeatherAdventureEvent.Collected(thing.kind, points, thing.id)
                }
                WeatherAdventureKind.Category.SHIELD -> {
                    taken += thing.id
                    // One umbrella at a time.
                    if (!hasShield) {
                        hasShield = true
                        happyUntil = elapsed + 0.5
                        events += WeatherAdventureEvent.ShieldGained(thing.id)
                    }
                }
            }
        }
        if (taken.isNotEmpty()) sky.removeAll { it.id in taken }
    }

    private fun removeGoneObjects() {
        val line = configuration.playerLine
        sky.removeAll {
            if (it.kind == WeatherAdventureKind.LIGHTNING) elapsed > it.arrival + configuration.lightningStrike + 0.15
            else it.y(elapsed, line) > 1.2
        }
        gusts.removeAll { elapsed > it.time + 0.6 }
    }

    private fun planAhead() {
        val planned = spawner?.plan(elapsed + 6) ?: return
        sky += planned.objects
        gusts += planned.winds
    }

    // Tests

    /** An empty sky for tests, which then place exactly what they need. */
    internal fun clearSky() {
        spawner = null
        sky.clear()
        gusts.clear()
    }

    internal fun place(thing: WeatherAdventureObject) {
        sky += thing
    }

    internal fun blow(wind: WeatherAdventureWind) {
        gusts += wind
    }

    companion object {
        const val TICK = 1.0 / 120
    }
}
