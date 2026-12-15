package com.pofuduk.core.skyworld

import kotlin.math.min
import kotlin.math.sign

/**
 * Spoken steering help for the two flying games, for players who cannot see the sky (TalkBack): which way the next open
 * gap lies, and one action that way goes all the way into it. Every round keeps such a gap clear and reachable, so
 * following the words is enough; the player still makes each choice.
 */
object SkyGuide {
    enum class Steer {
        LEFT, RIGHT, STAY;

        val words: String
            get() = when (this) {
                LEFT -> "Sola kay."
                RIGHT -> "Sağa kay."
                STAY -> "Burada kal."
            }

        /** The way an arrow button or swipe goes: -1 left, 1 right. */
        val direction: Int
            get() = when (this) {
                LEFT -> -1
                RIGHT -> 1
                STAY -> 0
            }
    }

    data class Advice(
        /** Which row of hazards it is about (a new row is worth saying again). */
        val row: Int,
        val steer: Steer,
        val gapX: Double,
    )

    /** Close enough to the middle of the gap: less than the clear room every gap has around Pofuduk (0.10 and up). */
    internal const val MARGIN = 0.08

    /** A small step, for an action against the advice. */
    internal const val STEP = 0.22

    internal fun advice(row: Int, x: Double, gapX: Double): Advice {
        val steer = if (gapX - x > MARGIN) Steer.RIGHT else if (x - gapX > MARGIN) Steer.LEFT else Steer.STAY
        return Advice(row, steer, gapX)
    }
}

/** Judged from where he is heading and how high he is; null once the last row is past. */
val StarCatcherEngine.advice: SkyGuide.Advice?
    get() {
        // A row matters until it is below him by more than the widest hazard reaches.
        val reach = StarCatcherPlanner.passage(tuning) * tuning.fallSpeed / 2
        val low = min(playerY, targetY)
        val row = plan.rows.indexOfFirst { height(it.time) + reach > low }
        if (row < 0) return null
        return SkyGuide.advice(row, targetX, plan.rows[row].safeX)
    }

/** `direction` -1 or 1. The advised way goes into the gap. */
fun StarCatcherEngine.guidedNudge(direction: Int) {
    val advice = advice
    if (advice != null && advice.steer.direction == direction.sign) {
        steer(advice.gapX, targetY)
    } else {
        nudge(direction, 0, SkyGuide.STEP)
    }
}

/** Judged from where he is heading; null once the last wave is past. */
val StormEscapeEngine.advice: SkyGuide.Advice?
    get() {
        val row = plan.waves.indexOfFirst { it.time + StormEscapePlanner.TAIL > elapsed }
        if (row < 0) return null
        return SkyGuide.advice(row, targetX, plan.waves[row].safeX)
    }

/** `direction` -1 or 1. The advised way goes into the gap. */
fun StormEscapeEngine.guidedNudge(direction: Int) {
    val advice = advice
    if (advice != null && advice.steer.direction == direction.sign) {
        steer(advice.gapX)
    } else {
        nudge(direction, SkyGuide.STEP)
    }
}
