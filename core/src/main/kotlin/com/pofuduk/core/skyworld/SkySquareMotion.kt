package com.pofuduk.core.skyworld

import com.pofuduk.core.util.roundedInt
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * How the Sky Square lives while nobody touches it: the islands bob, clouds sway and little puffs cross the sky. The
 * numbers of the iOS scene (`SkyWorldScene.swift`), worked out from the time alone, so nothing is stored while it runs.
 */
object SkySquareMotion {
    /** The most an island moves up or down (metres). */
    const val BOB_HEIGHT = 0.09f

    /** How far above its place an island is. */
    fun bob(placement: SkyIslandPlacement, time: Double): Float =
        BOB_HEIGHT * sin(time * 0.8 + placement.bobPhase).toFloat()

    data class Cloud(
        /** Where it is at time 0. */
        val position: SkyVec3,
        val scale: Float,
        /** For `PofudukCloudShape.backgroundCloudBlobs`. */
        val seed: Int,
        val isPink: Boolean = false,
    )

    /** The large clouds behind the islands: they only sway. */
    val clouds: List<Cloud> = listOf(
        SkyVec3(-4.5f, 1.8f, -3.0f) to 1.1f, SkyVec3(4.6f, 5.2f, -7.0f) to 1.4f,
        SkyVec3(-5.5f, 6.5f, -9.0f) to 1.6f, SkyVec3(2.5f, -2.4f, -1.0f) to 1.0f,
        SkyVec3(-4.0f, 6.8f, -11.0f) to 1.8f, SkyVec3(5.5f, 1.0f, -5.0f) to 1.2f,
        SkyVec3(-3.0f, -2.0f, -4.0f) to 1.3f, SkyVec3(0.5f, 4.8f, -12.0f) to 1.7f,
    ).mapIndexed { index, (position, scale) -> Cloud(position, scale, seed = index % 3, isPink = index % 3 == 1) }

    /** Small quick clouds that cross the sky. */
    val puffs: List<Cloud> = (0 until 10).map { index ->
        Cloud(
            SkyVec3(-7 + index * 1.45f, -1.6f + (index * 7) % 10 * 0.95f, -1.5f - (index * 3) % 7),
            scale = 0.16f + 0.05f * (index % 3), seed = 1,
        )
    }

    /** Where the large cloud [index] is sideways: it sways once in about half a minute. */
    fun cloudX(index: Int, time: Double): Float =
        clouds[index].position.x + (0.75 * (cos(index.toDouble()) - cos(time * 0.2 + index))).toFloat()

    /** A puff leaves on the right at [edge] and comes back on the left (see [puffEdge]). */
    fun puffX(index: Int, time: Double, edge: Float = PUFF_EDGE): Float {
        val gone = puffs[index].position.x + edge + (0.22 + 0.06 * (index % 4)) * time
        return (gone.mod(edge * 2.0) - edge).toFloat()
    }

    /**
     * Where puff [index] turns round, out of sight: the picture shows [halfWidth] metres to each side at its distance. The iOS
     * number is enough for a phone; a tablet or an unfolded phone sees farther.
     */
    fun puffEdge(index: Int, halfWidth: Float): Float = max(PUFF_EDGE, halfWidth + CLOUD_REACH * puffs[index].scale)

    private const val PUFF_EDGE = 7.5f

    /** No cloud of scale 1 is wider to one side (metres). */
    const val CLOUD_REACH = 1.2f

    /** How many of [count] decorations are drawn at an effect density of 0 ... 1. */
    fun shown(count: Int, density: Double): Int = (count * density).roundedInt().coerceIn(0, count)
}
