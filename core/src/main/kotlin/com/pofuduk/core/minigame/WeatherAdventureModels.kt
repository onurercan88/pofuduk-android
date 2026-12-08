package com.pofuduk.core.minigame

import com.pofuduk.core.model.CharacterMood
import kotlin.math.sin

/** What falls from the sky. Everything in the game is made up: none of it is a forecast or a warning. */
enum class WeatherAdventureKind {
    LIGHTNING, HAIL, STORM_CLOUD, ICE,
    STAR, SUN, UMBRELLA;

    /** Collision categories: what touching it does. */
    enum class Category { HAZARD, REWARD, SHIELD }

    val category: Category
        get() = when (this) {
            LIGHTNING, HAIL, STORM_CLOUD, ICE -> Category.HAZARD
            STAR, SUN -> Category.REWARD
            UMBRELLA -> Category.SHIELD
        }

    val isHazard: Boolean get() = category == Category.HAZARD

    /** Width and height in lane widths: used both to draw it and to detect a collision. */
    fun size(isLarge: Boolean): WeatherAdventureSize = when (this) {
        LIGHTNING -> WeatherAdventureSize(0.55, 0.9)
        HAIL -> if (isLarge) WeatherAdventureSize(0.52, 0.52) else WeatherAdventureSize(0.34, 0.34)
        STORM_CLOUD -> if (isLarge) WeatherAdventureSize(0.86, 0.58) else WeatherAdventureSize(0.68, 0.45)
        ICE -> if (isLarge) WeatherAdventureSize(0.56, 0.56) else WeatherAdventureSize(0.44, 0.44)
        STAR -> WeatherAdventureSize(0.44, 0.44)
        SUN -> WeatherAdventureSize(0.54, 0.54)
        UMBRELLA -> WeatherAdventureSize(0.6, 0.6)
    }

    /** How fast it falls compared with the level's average. Lightning does not fall: it strikes. */
    internal fun speedFactor(isLarge: Boolean): Double = when (this) {
        LIGHTNING -> 1.0
        HAIL -> if (isLarge) 1.08 else 1.2
        STORM_CLOUD -> if (isLarge) 0.75 else 0.85
        ICE -> 1.0
        STAR -> 0.95
        SUN -> 0.9
        UMBRELLA -> 0.85
    }
}

data class WeatherAdventureSize(val width: Double, val height: Double)

/** One thing in the sky. Where it is follows from the time alone, so a pause or a slow frame changes nothing. */
data class WeatherAdventureObject(
    val id: Int,
    val kind: WeatherAdventureKind,
    /** The lane it passes Pofuduk's line in. */
    val lane: Int,
    /** When it reaches Pofuduk's line (lightning: when it strikes); seconds. */
    val arrival: Double,
    /** Field heights per second. */
    val speed: Double,
    /** When it first shows (lightning: when its warning does). */
    val appearsAt: Double,
    val isLarge: Boolean = false,
    /** Ice slides in from a neighbouring lane high up; everything else starts in [lane]. */
    val startLane: Int = lane,
) {
    val size: WeatherAdventureSize get() = kind.size(isLarge)

    /** Centre, as a fraction of the field's height from the top. */
    fun y(time: Double, playerLine: Double): Double =
        if (kind == WeatherAdventureKind.LIGHTNING) playerLine else playerLine - speed * (arrival - time)

    /** Centre, in lanes (0 = middle of the left lane). */
    fun x(time: Double, playerLine: Double): Double = when {
        kind == WeatherAdventureKind.ICE && startLane != lane -> {
            // Slides across between 12 % and 42 % of the way down: done long before it reaches Pofuduk.
            val p = ((y(time, playerLine) - 0.12) / 0.30).coerceIn(0.0, 1.0)
            val smooth = p * p * (3 - 2 * p)
            startLane + (lane - startLane) * smooth
        }
        kind == WeatherAdventureKind.STORM_CLOUD -> lane + 0.07 * sin((time - arrival) * 2.4)
        else -> lane.toDouble()
    }
}

/** A gust that pushes Pofuduk one lane to the side. The controls keep working. */
data class WeatherAdventureWind(
    val id: Int,
    /** -1 = to the left, 1 = to the right. */
    val direction: Int,
    /** When it pushes; announced `windWarning` earlier. */
    val time: Double,
)

enum class WeatherAdventureOutcome { VICTORY, GAME_OVER }

/** What Pofuduk is doing, for his look. */
enum class WeatherAdventureCharacterState {
    IDLE, READY, MOVING_LEFT, MOVING_RIGHT, DODGING, HIT, SHIELDED, HAPPY, GAME_OVER, VICTORY;

    /** The face of the existing character that goes with it. */
    val mood: CharacterMood
        get() = when (this) {
            IDLE, MOVING_LEFT, MOVING_RIGHT, DODGING, SHIELDED -> CharacterMood.IDLE
            READY, HAPPY -> CharacterMood.HAPPY
            HIT -> CharacterMood.SURPRISED
            GAME_OVER -> CharacterMood.SAD
            VICTORY -> CharacterMood.CELEBRATING
        }
}

sealed interface WeatherAdventureEvent {
    data class Countdown(val label: String) : WeatherAdventureEvent
    data object Started : WeatherAdventureEvent
    data class LightningWarning(val lane: Int, val id: Int) : WeatherAdventureEvent
    data class WindWarning(val direction: Int) : WeatherAdventureEvent
    data class WindPushed(val direction: Int) : WeatherAdventureEvent
    data class Collected(val kind: WeatherAdventureKind, val points: Int, val id: Int) : WeatherAdventureEvent
    data class ShieldGained(val id: Int) : WeatherAdventureEvent

    /** The umbrella took the blow: no life lost. */
    data class ShieldUsed(val id: Int) : WeatherAdventureEvent
    data class Damaged(val livesLeft: Int, val id: Int) : WeatherAdventureEvent
    data class Finished(val outcome: WeatherAdventureOutcome) : WeatherAdventureEvent
}
