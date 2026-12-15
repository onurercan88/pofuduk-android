package com.pofuduk.core.skyworld

import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/** Where one island floats, and how big it is. */
data class SkyIslandPlacement(
    val island: SkyIsland,
    /** Centre of the island's top surface. */
    val position: SkyVec3,
    val radius: Float,
    /** Starts the island's gentle bobbing at a different moment from its neighbours. */
    val bobPhase: Float,
)

/** A rainbow bridge from the square to an island. */
data class SkyBridge(val island: SkyIsland, val start: SkyVec3, val end: SkyVec3) {
    /** The bridge's own axes: along the deck, up (the arch bows this way) and across the deck, which stays level. */
    data class Axes(val along: SkyVec3, val up: SkyVec3, val side: SkyVec3)

    val axes: Axes
        get() {
            val along = (end - start).normalized
            val side = along.cross(SkyVec3(0f, 1f, 0f)).normalized
            return Axes(along, side.cross(along), side)
        }
}

/**
 * The Sky Square: Pofuduk's platform in the middle, five islands around it at different heights and distances (the
 * camera looks from +z towards -z, so the island at the back is the farthest and the highest).
 */
object SkyWorldLayout {
    const val SQUARE_RADIUS = 1.0f
    val squarePosition = SkyVec3(0f, 0f, 0f)

    /** An island's top is a ball of its radius, squashed to this much of its height. */
    const val ISLAND_DOME = 0.24f

    /** Laid out for a tall phone screen: the islands climb upwards and away instead of spreading sideways. */
    val placements = listOf(
        SkyIslandPlacement(SkyIsland.SUN, SkyVec3(-2.35f, 0.1f, -1.4f), 1.2f, 0.0f),
        SkyIslandPlacement(SkyIsland.RAINFOREST, SkyVec3(2.4f, -1.0f, -2.0f), 1.2f, 1.3f),
        SkyIslandPlacement(SkyIsland.SNOW, SkyVec3(-1.9f, 3.3f, -4.8f), 1.2f, 2.4f),
        SkyIslandPlacement(SkyIsland.STORM, SkyVec3(1.9f, 3.9f, -6.0f), 1.2f, 3.5f),
        SkyIslandPlacement(SkyIsland.RAINBOW, SkyVec3(0.0f, 6.35f, -8.6f), 1.4f, 4.6f),
    )

    fun placement(island: SkyIsland): SkyIslandPlacement =
        // The table holds every island (checked by tests), so the fallback is never used.
        placements.firstOrNull { it.island == island } ?: placements[0]

    /** One rainbow bridge per island, from the rim of the square to the rim of the island. */
    val bridges: List<SkyBridge>
        get() = placements.map { placement ->
            val direction = SkyVec3(placement.position.x, 0f, placement.position.z).normalized
            val startRim = squarePosition + direction * (SQUARE_RADIUS * 0.9f)
            val toSquare = SkyVec3(-direction.x, 0f, -direction.z)
            val end = (placement.position + toSquare * (placement.radius * 0.9f)).copy(y = placement.position.y)
            SkyBridge(placement.island, startRim, end)
        }
}

/** Where the camera is and what it looks at. */
data class SkyCameraShot(
    val position: SkyVec3,
    val target: SkyVec3,
    /** Vertical field of view in degrees. */
    val fieldOfView: Float = 50f,
) {
    data class Projected(val x: Float, val y: Float, val size: Float)

    /**
     * Where a point lands on the screen: x and y from -1 to 1 (y up), `size` is how much of the screen's half height
     * one metre covers there. null when the point is behind the camera. `aspect` = width / height.
     */
    fun project(point: SkyVec3, aspect: Float): Projected? {
        val forward = (target - position).normalized
        val right = forward.cross(SkyVec3(0f, 1f, 0f)).normalized
        val up = right.cross(forward)
        val rel = point - position
        val depth = rel.dot(forward)
        if (depth <= 0.01f) return null
        val t = tan(fieldOfView * Math.PI.toFloat() / 360f)
        return Projected(rel.dot(right) / (depth * t * aspect), rel.dot(up) / (depth * t), 1 / (depth * t))
    }
}

/** Camera positions for the square and the islands, and the blend between two of them. */
object SkyCameraPlan {
    /** All five islands in view on a tall phone screen, Pofuduk in the lower middle. */
    val overview = SkyCameraShot(SkyVec3(0f, 3.8f, 12.5f), SkyVec3(0f, 0.9f, -3f), 62f)

    /** Where the camera starts when the world opens: high above the clouds, then it comes down to Pofuduk. */
    val arrival = SkyCameraShot(SkyVec3(0f, 13f, 19f), SkyVec3(0f, 2f, 0f), 56f)

    /** Close to Pofuduk (the invitation, the welcome, the characters screen). */
    val character = SkyCameraShot(SkyVec3(0f, 1.6f, 5.2f), SkyVec3(0f, 0.7f, 0f), 50f)

    /**
     * Looking at an island from the front, a little above, with the island in the upper half of the screen (the island
     * card covers the lower part). From the square's side the near islands hid behind Pofuduk and the square.
     */
    fun shot(island: SkyIsland): SkyCameraShot {
        val placement = SkyWorldLayout.placement(island)
        val target = placement.position + SkyVec3(0f, -0.9f, 0f) // room above for what stands on the island
        val position = target + SkyVec3(0f, 2.0f, 10.6f) // far enough that the tallest one fits
        return SkyCameraShot(position, target, 46f)
    }

    /** Smooth start and stop (smoothstep), `t` clamped to 0 ... 1. */
    fun ease(t: Float): Float {
        val x = min(max(t, 0f), 1f)
        return x * x * (3 - 2 * x)
    }

    fun blend(a: SkyCameraShot, b: SkyCameraShot, t: Float): SkyCameraShot {
        val e = ease(t)
        return SkyCameraShot(
            SkyVec3.lerp(a.position, b.position, e), SkyVec3.lerp(a.target, b.target, e),
            a.fieldOfView + (b.fieldOfView - a.fieldOfView) * e,
        )
    }

    /** Seconds for a camera move. With reduced motion (or the player's own switch) the camera cuts at once. */
    fun duration(reduceMotion: Boolean): Double = if (reduceMotion) 0.0 else 1.4
}
