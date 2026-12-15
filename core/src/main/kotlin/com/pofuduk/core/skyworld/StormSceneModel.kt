package com.pofuduk.core.skyworld

import com.pofuduk.core.model.CharacterMood
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan

/**
 * The storm valley's field on screen, in points (origin top-left): far things small and high, near ones big and low.
 * The flat drawing and the 3D stage both use these numbers, so they show everything in the same place.
 */
data class StormFieldProjection(val width: Double, val height: Double) {
    val horizon: Double get() = height * 0.30
    val playerY: Double get() = height * 0.66
    val halfWidth: Double get() = width * 0.44
    val centerX: Double get() = width / 2

    /** Pofuduk's side on screen, matched to the hit area (see `StormEscapeTuning.playerHalfWidth`). */
    val playerSide: Double get() = halfWidth * 0.55

    fun scale(depth: Double): Double = 1 - 0.66 * min(1.0, max(0.0, depth))

    data class ScreenPoint(val x: Double, val y: Double)

    fun point(x: Double, depth: Double): ScreenPoint {
        val t = min(1.0, max(0.0, depth)).pow(0.85)
        return ScreenPoint(centerX + x * halfWidth * scale(depth), playerY - (playerY - horizon) * t)
    }

    /** A length of `units` field units at that depth, in points. */
    fun length(units: Double, depth: Double): Double = units * halfWidth * scale(depth)

    /** A finger's horizontal position as a playing position, -1 ... 1. */
    fun lane(screenX: Double): Double {
        if (halfWidth <= 0) return 0.0
        return max(-1.0, min(1.0, (screenX - centerX) / halfWidth))
    }
}

/** One thing in the valley as the 3D stage draws it. */
data class StormDrawn(
    val key: Key,
    val x: Double,
    /**
     * 1 far away ... 0 on Pofuduk's line. It is 0 the whole time the thing can touch him, so whatever hits him is seen
     * exactly where the rules have it.
     */
    val depth: Double,
    val halfWidth: Double,
    val phase: StormHazardView.Phase,
    /** 0 ... 1 through the warning (lightning). */
    val warningProgress: Double,
    /** 1, then down to 0 just after it can no longer touch him. */
    val fade: Double,
) {
    enum class Kind { HAIL, STORM_CLOUD, LIGHTNING, STAR, SUN, SHIELD, ENERGY }

    /** Hazards and pickups are numbered separately; their kinds never overlap. */
    data class Key(val kind: Kind, val id: Int)

    val id: Key get() = key
    val kind: Kind get() = key.kind
}

/** Everything on the field right now, for the 3D stage. */
val StormEscapeEngine.drawnObjects: List<StormDrawn>
    get() {
        val things = mutableListOf<StormDrawn>()
        val approach = tuning.approachTime
        val shrinkTime = 0.25
        for (hazard in visibleHazards) {
            val planned = plan.hazards.firstOrNull { it.id == hazard.id } ?: continue
            val kind: StormDrawn.Kind
            var depth = 0.0
            var fade = max(0.0, 1 - max(0.0, elapsed - planned.contactEnd) / shrinkTime)
            when (hazard.kind) {
                StormHazardKind.LIGHTNING -> {
                    kind = StormDrawn.Kind.LIGHTNING
                    if (hazard.phase == StormHazardView.Phase.PASSED) fade = 0.0
                }
                StormHazardKind.HAIL, StormHazardKind.STORM_CLOUD -> {
                    kind = if (hazard.kind == StormHazardKind.HAIL) StormDrawn.Kind.HAIL else StormDrawn.Kind.STORM_CLOUD
                    val contact = planned.contactDuration / 2 / approach
                    depth = max(0.0, (hazard.depth - contact) / (1 - contact))
                }
            }
            if (fade <= 0) continue
            things += StormDrawn(
                StormDrawn.Key(kind, hazard.id), hazard.x, depth, hazard.halfWidth, hazard.phase,
                hazard.warningProgress, fade,
            )
        }
        for (pickup in visiblePickups) {
            // Pickups can be taken from 0.2 s before their arrival until 0.2 s after it.
            val contact = 0.2 / approach
            val fade = max(0.0, 1 - max(0.0, elapsed - (pickup.arrival + 0.2)) / shrinkTime)
            if (fade <= 0) continue
            val kind = when (pickup.kind) {
                StormPickupKind.STAR -> StormDrawn.Kind.STAR
                StormPickupKind.SUN -> StormDrawn.Kind.SUN
                StormPickupKind.SHIELD -> StormDrawn.Kind.SHIELD
                StormPickupKind.ENERGY -> StormDrawn.Kind.ENERGY
            }
            things += StormDrawn(
                StormDrawn.Key(kind, pickup.id), pickup.x, max(0.0, (depth(pickup) - contact) / (1 - contact)),
                pickup.radius * 1.1, StormHazardView.Phase.APPROACHING, 0.0, fade,
            )
        }
        return things
    }

/**
 * Places the 3D stage's things so that they appear exactly where the flat drawing has them: a camera at the origin
 * looking down -z, and each point of the screen carried out to a depth.
 */
data class StormSceneMapping(
    val projection: StormFieldProjection,
    /** The camera's focal length, in points. */
    val focalLength: Double,
) {
    /** How far ahead of the camera Pofuduk's line is, in metres. */
    val playerViewDepth: Double get() = METRES_PER_LANE_UNIT * focalLength / max(1.0, projection.halfWidth)

    fun viewDepth(depth: Double): Double = playerViewDepth / projection.scale(depth)

    data class Placed(val position: SkyVec3, val shrink: Float)

    /**
     * The scene position seen at (`screenX`, `screenY`) from `viewDepth` metres, moved `towardCamera` metres nearer
     * without moving on screen. Sizes there have to be multiplied by `shrink`.
     */
    fun place(screenX: Double, screenY: Double, viewDepth: Double, towardCamera: Double = 0.0): Placed {
        val x = (screenX - projection.centerX) * viewDepth / focalLength
        val y = (projection.height / 2 - screenY) * viewDepth / focalLength
        val near = max(1.0, viewDepth - towardCamera)
        val shrink = near / viewDepth
        return Placed(SkyVec3((x * shrink).toFloat(), (y * shrink).toFloat(), (-near).toFloat()), shrink.toFloat())
    }

    /** The size in metres that looks `points` long at `viewDepth`. */
    fun metres(points: Double, viewDepth: Double): Float = (points * viewDepth / focalLength).toFloat()

    companion object {
        const val VERTICAL_FIELD_OF_VIEW = 40.0

        /** The 3D Pofuduk is 0.66 m to each side; the rules give him 0.27 field units to each side. */
        const val METRES_PER_LANE_UNIT = 0.66 / 0.27

        /** Hazards and pickups are drawn this much nearer (and smaller to match), so they show in front of him. */
        const val FORWARD_BIAS = 0.7

        fun focalLength(verticalFieldOfView: Double, height: Double): Double =
            height / 2 / tan(verticalFieldOfView * PI / 360)
    }
}

/** How the 3D stage dresses the valley. */
object StormLook {
    /** How many of a kind the stage keeps ready (more than are ever on screen together). */
    fun capacity(kind: StormDrawn.Kind): Int = when (kind) {
        StormDrawn.Kind.HAIL, StormDrawn.Kind.STORM_CLOUD, StormDrawn.Kind.LIGHTNING -> 8
        StormDrawn.Kind.STAR, StormDrawn.Kind.SUN, StormDrawn.Kind.SHIELD, StormDrawn.Kind.ENERGY -> 4
    }

    /** Nothing is drawn smaller than this (half its width, in points), as in the flat drawing. */
    fun minimumHalfPoints(kind: StormDrawn.Kind): Double = when (kind) {
        StormDrawn.Kind.HAIL -> 10.0
        StormDrawn.Kind.STORM_CLOUD -> 14.0
        StormDrawn.Kind.LIGHTNING -> 16.0
        StormDrawn.Kind.STAR, StormDrawn.Kind.SUN, StormDrawn.Kind.SHIELD, StormDrawn.Kind.ENERGY -> 13.0
    }

    /** His movement in 3D. None of these carries him away from the spot the rules give him. */
    fun pose(mood: CharacterMood, dazed: Boolean): PofudukAnimation {
        if (dazed || mood == CharacterMood.SURPRISED) return PofudukAnimation.SURPRISED
        if (mood == CharacterMood.HAPPY || mood == CharacterMood.CELEBRATING) return PofudukAnimation.HAPPY
        return PofudukAnimation.FLOATING
    }

    data class BoltPoint(val x: Double, val t: Double)

    /** The bolt's corners from the top of the sky (t = 0) to the spot (t = 1): x in half widths off the spot. */
    fun boltPoints(steps: Int = 7): List<BoltPoint> =
        (0..max(1, steps)).map { step ->
            val t = step.toDouble() / max(1, steps).toDouble()
            val x = if (step == 0 || step == max(1, steps)) 0.0 else if (step % 2 == 0) 0.35 else -0.35
            BoltPoint(x, t)
        }

    data class Streak(val x: Double, val y: Double)

    /** Where wind arrow `index` is, as parts of the field (0 ... 1 across and down). It may start just off screen. */
    fun windStreak(index: Int, time: Double, direction: Double, still: Boolean): Streak {
        val travel = if (still) 0.5 else (time * 0.6 + index * 0.37) % 1.0
        val progress = if (direction > 0) travel else 1 - travel
        return Streak(progress * 1.2 - 0.1, 0.12 + 0.09 * index)
    }

    const val WIND_STREAK_COUNT = 9
}

/** One of everything, to be stopped at [StormEscapePlan.SHOWCASE_TIME] and looked at (pictures of the 3D valley). */
fun StormEscapePlan.Companion.showcase(tuning: StormEscapeTuning): StormEscapePlan {
    fun hazard(id: Int, kind: StormHazardKind, x: Double, arrival: Double, half: Double) = StormHazard(
        id = id, kind = kind, arrival = arrival, x = x, halfWidth = half,
        contactDuration = if (kind == StormHazardKind.LIGHTNING) tuning.strikeDuration else 0.22, drift = 0.0,
        warning = if (kind == StormHazardKind.LIGHTNING) tuning.lightningWarning else 0.0,
    )

    fun pickup(id: Int, kind: StormPickupKind, x: Double, arrival: Double) =
        StormPickup(id = id, kind = kind, arrival = arrival, x = x, radius = 0.09)

    val now = StormEscapePlan.SHOWCASE_TIME
    return StormEscapePlan(
        tuning = tuning,
        hazards = listOf(
            hazard(0, StormHazardKind.HAIL, x = -0.55, arrival = now + 0.8, half = 0.09),
            hazard(1, StormHazardKind.STORM_CLOUD, x = 0.5, arrival = now + 1.2, half = 0.2),
            hazard(2, StormHazardKind.LIGHTNING, x = -0.4, arrival = now + 0.6, half = 0.12),
            hazard(3, StormHazardKind.LIGHTNING, x = 0.75, arrival = now - 0.1, half = 0.12),
        ),
        winds = listOf(StormWind(id = 0, start = now - 1, end = now + 2, push = max(0.5, tuning.windPush))),
        pickups = listOf(
            // These two are collected on the way, so the shield and the protection are both on.
            pickup(0, StormPickupKind.SHIELD, x = 0.0, arrival = now - 2),
            pickup(1, StormPickupKind.ENERGY, x = 0.0, arrival = now - 1),
            pickup(2, StormPickupKind.STAR, x = -0.3, arrival = now + 0.7),
            pickup(3, StormPickupKind.SUN, x = 0.3, arrival = now + 0.9),
            pickup(4, StormPickupKind.SHIELD, x = -0.75, arrival = now + 1.2),
            pickup(5, StormPickupKind.ENERGY, x = 0.8, arrival = now + 1.4),
        ),
        waves = emptyList(),
    )
}
