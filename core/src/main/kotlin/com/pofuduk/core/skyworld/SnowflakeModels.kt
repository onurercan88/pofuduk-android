package com.pofuduk.core.skyworld

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** What grows out of one place on a crystal's arm: a pair of twigs (one to each side) or a small six-sided plate. */
enum class SnowBranch {
    NONE, SHORT, LONG, PLATE;

    val displayName: String
        get() = when (this) {
            NONE -> "dal yok"
            SHORT -> "kısa dal"
            LONG -> "uzun dal"
            PLATE -> "plaka"
        }
}

/** One arm, from the centre outwards. All six arms of a crystal are this same arm: that is its sixfold symmetry. */
data class SnowArm(
    /** Inner place first; two or three places. */
    val branches: List<SnowBranch>,
) {
    /** The arm in words, so it can be told without seeing it. */
    val summary: String
        get() = placeNames(branches.size).zip(branches).joinToString(", ") { (place, branch) -> "$place ${branch.displayName}" }

    /** In how many places the two arms differ. */
    fun differences(other: SnowArm): Int = branches.zip(other.branches).count { (a, b) -> a != b }

    companion object {
        /** The places' names, inner first. */
        fun placeNames(count: Int): List<String> =
            if (count <= 2) listOf("içte", "dışta") else listOf("içte", "ortada", "dışta")
    }
}

/** A point of the flat crystal: the centre is (0, 0), up is +y and an arm is one unit long. */
data class SnowPoint(val x: Double, val y: Double) {
    /** Turned counter-clockwise about the centre. */
    fun turned(degrees: Double): SnowPoint {
        val a = degrees * PI / 180
        return SnowPoint(x * cos(a) - y * sin(a), x * sin(a) + y * cos(a))
    }
}

typealias SnowPolygon = List<SnowPoint>

/** The drawn shape of a crystal, shared by the game's pictures and the tests. */
object SnowGeometry {
    const val ARM_COUNT = 6

    /** The centre plate's corners point along the arms. */
    const val CORE_RADIUS = 0.16
    private const val SHAFT_HALF_WIDTH = 0.045
    private const val PIECE_OVERLAP = 0.008
    private const val TWIG_HALF_WIDTH = 0.025
    private const val PLATE_RADIUS = 0.095

    /** A ring turns by this much at a time; four turns bring it back to looking the same (the arms repeat every 60°). */
    const val TURN_DEGREES = 15.0
    const val TURNS_PER_ARM = 4

    val core: SnowPolygon get() = hexagon(SnowPoint(0.0, 0.0), CORE_RADIUS)

    /** Where the places are along an arm. */
    fun places(count: Int): List<Double> = if (count <= 2) listOf(0.44, 0.74) else listOf(0.36, 0.58, 0.80)

    /** Where the arm is cut into rings, from the centre to the tip (one ring for each place). */
    fun ringEdges(count: Int): List<Double> =
        if (count <= 2) listOf(0.12, 0.60, 1.0) else listOf(0.12, 0.47, 0.69, 1.0)

    /** One ring's piece of an arm pointing up: its length of shaft, what grows there, and the tip on the last ring. */
    fun armPart(arm: SnowArm, ring: Int): List<SnowPolygon> {
        val edges = ringEdges(arm.branches.size)
        if (ring < 0 || ring >= arm.branches.size) return emptyList()
        // Each piece starts a little inside the one before it: edges that only touch leave a hairline when drawn.
        val start = edges[ring] - (if (ring > 0) PIECE_OVERLAP else 0.0)
        val shapes = mutableListOf(strip(SnowPoint(0.0, start), SnowPoint(0.0, edges[ring + 1]), SHAFT_HALF_WIDTH))
        shapes += growth(arm.branches[ring], ring, arm.branches.size)
        if (ring == arm.branches.size - 1) shapes += hexagon(SnowPoint(0.0, 1.0), 0.07)
        return shapes
    }

    /** What grows at one place of an arm pointing up (nothing for [SnowBranch.NONE]), without the arm itself. */
    fun growth(branch: SnowBranch, place: Int, count: Int): List<SnowPolygon> {
        val spots = places(count)
        if (place !in spots.indices) return emptyList()
        val base = SnowPoint(0.0, spots[place])
        return when (branch) {
            SnowBranch.NONE -> emptyList()
            SnowBranch.SHORT, SnowBranch.LONG -> {
                val length = if (branch == SnowBranch.SHORT) 0.14 else 0.27
                // Side branches leave the arm at 60°, as on real star-shaped crystals.
                listOf(-60.0, 60.0).map { side ->
                    val offset = SnowPoint(0.0, length).turned(side)
                    strip(base, SnowPoint(base.x + offset.x, base.y + offset.y), TWIG_HALF_WIDTH)
                }
            }
            SnowBranch.PLATE -> listOf(hexagon(base, PLATE_RADIUS))
        }
    }

    /** A whole arm pointing up. */
    fun arm(arm: SnowArm): List<SnowPolygon> = arm.branches.indices.flatMap { armPart(arm, it) }

    /** The angle of one of the six arms (0 points up, then every 60° counter-clockwise). */
    fun armAngle(index: Int): Double = index * 60.0

    /**
     * The crystal: the centre plate and six arms. `turns` rotates the rings (in steps of [TURN_DEGREES]); the arm at
     * `missing` is left out.
     */
    fun crystal(arm: SnowArm, turns: List<Int> = emptyList(), missing: Int? = null): List<SnowPolygon> {
        val shapes = mutableListOf(core)
        for (index in 0 until ARM_COUNT) {
            if (index == missing) continue
            for (ring in arm.branches.indices) {
                val turn = if (ring < turns.size) turns[ring] * TURN_DEGREES else 0.0
                val angle = armAngle(index) + turn
                shapes += armPart(arm, ring).map { polygon -> polygon.map { it.turned(angle) } }
            }
        }
        return shapes
    }

    /**
     * The turned crystal ring by ring, the centre plate with the innermost: drawn in this order, every ring keeps its
     * own outline where a long twig reaches into the next one.
     */
    fun ringPieces(arm: SnowArm, turns: List<Int>): List<List<SnowPolygon>> =
        arm.branches.indices.map { ring ->
            val turn = if (ring < turns.size) turns[ring] * TURN_DEGREES else 0.0
            val around = (0 until ARM_COUNT).flatMap { index ->
                armPart(arm, ring).map { polygon -> polygon.map { it.turned(armAngle(index) + turn) } }
            }
            if (ring == 0) listOf(core) + around else around
        }

    internal fun strip(a: SnowPoint, b: SnowPoint, halfWidth: Double): SnowPolygon {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val length = max(sqrt(dx * dx + dy * dy), 1e-9)
        val px = -dy / length * halfWidth
        val py = dx / length * halfWidth
        return listOf(
            SnowPoint(a.x + px, a.y + py), SnowPoint(b.x + px, b.y + py),
            SnowPoint(b.x - px, b.y - py), SnowPoint(a.x - px, a.y - py),
        )
    }

    /** Corners straight up and then every 60°. */
    internal fun hexagon(centre: SnowPoint, radius: Double): SnowPolygon =
        (0 until 6).map { index ->
            val corner = SnowPoint(0.0, radius).turned(index * 60.0)
            SnowPoint(centre.x + corner.x, centre.y + corner.y)
        }
}

/**
 * How the finished crystal is being looked at: turned left or right (yaw) and tipped up or down (pitch), in degrees.
 * It is a thin plate, so it is seen from the front half of the room only.
 */
class SnowPose(yaw: Double = -18.0, pitch: Double = 14.0) {
    val yaw: Double = max(-MAX_YAW, min(MAX_YAW, yaw))
    val pitch: Double = max(-MAX_PITCH, min(MAX_PITCH, pitch))

    fun turned(yawBy: Double, pitchBy: Double): SnowPose = SnowPose(yaw + yawBy, pitch + pitchBy)

    data class Projection(val point: SnowPoint, val depth: Double)

    /**
     * Where a point of the crystal lands on the flat screen (+y still up); `depth` is towards (+) or away from the
     * viewer. `front` picks the face of the plate.
     */
    fun project(point: SnowPoint, front: Boolean): Projection {
        val z = (if (front) 0.5 else -0.5) * THICKNESS
        val a = yaw * PI / 180
        val b = pitch * PI / 180
        val x = point.x * cos(a) + z * sin(a)
        val z1 = -point.x * sin(a) + z * cos(a)
        val y = point.y * cos(b) - z1 * sin(b)
        val depth = point.y * sin(b) + z1 * cos(b)
        return Projection(SnowPoint(x, y), depth)
    }

    override fun equals(other: Any?): Boolean = other is SnowPose && other.yaw == yaw && other.pitch == pitch
    override fun hashCode(): Int = 31 * yaw.hashCode() + pitch.hashCode()

    companion object {
        const val MAX_YAW = 70.0
        const val MAX_PITCH = 60.0

        /** The plate's thickness, in arm lengths. */
        const val THICKNESS = 0.12
    }
}
