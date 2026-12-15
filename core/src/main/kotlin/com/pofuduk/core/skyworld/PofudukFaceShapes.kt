package com.pofuduk.core.skyworld

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A point of the flat face design (200×200, y downwards). */
data class FacePoint(val x: Float, val y: Float) {
    operator fun plus(o: FacePoint) = FacePoint(x + o.x, y + o.y)
    operator fun minus(o: FacePoint) = FacePoint(x - o.x, y - o.y)
    operator fun times(k: Float) = FacePoint(x * k, y * k)
    operator fun div(k: Float) = FacePoint(x / k, y / k)
}

/**
 * The home screen Pofuduk's face (the app's face view and sunglasses, drawn in a 200×200 space, y downwards) laid onto
 * the 3D body. Sizes and places are the flat ones, so the two faces are the same; the meshes follow the body's
 * surface, so the face turns with him. A change to the flat face has to be made here as well.
 */
object PofudukFaceShapes {
    private val PI_F = PI.toFloat()

    /** Design points per metre (the eyes are at x = ±0.17). */
    const val UNITS_PER_METRE = 147f

    /** Height of the eyes (design y = 116) on the body. */
    const val EYE_LINE = 0.11f

    val eyeCentres = listOf(FacePoint(75f, 116f), FacePoint(125f, 116f))
    val mouthCentre = FacePoint(100f, 145f)
    val browCentre = FacePoint(100f, 91f)
    val glassesCentre = FacePoint(100f, 111f)

    sealed interface Mouth {
        data object Smile : Mouth
        data object Frown : Mouth
        data object Flat : Mouth
        data object Oh : Mouth
        data object BigSmile : Mouth

        /** Open while talking, 0 (barely) ... `talkOpenness.size - 1` (wide). */
        data class Talking(val level: Int) : Mouth
    }

    internal val talkOpenness = listOf(0.25f, 0.45f, 0.65f, 0.85f)

    // Which face a pose wears

    fun mouth(pose: PofudukPose): Mouth {
        if (pose.smile >= 0.75f && pose.mouthOpen >= 0.3f) return Mouth.BigSmile
        if (pose.mouthOpen > 0.28f) {
            if (pose.smile < 0.2f) return Mouth.Oh
            val level = ((pose.mouthOpen - 0.15f) / 0.2f).toInt()
            return Mouth.Talking(min(max(level, 0), talkOpenness.size - 1))
        }
        if (pose.smile < -0.3f) return Mouth.Frown
        return if (pose.smile < 0.2f) Mouth.Flat else Mouth.Smile
    }

    /** Laughing ∩ eyes, as on the home screen. */
    fun hasHappyEyes(pose: PofudukPose): Boolean = pose.smile >= 0.9f && pose.mouthOpen >= 0.3f
    fun hasWideEyes(pose: PofudukPose): Boolean = pose.smile < 0.05f && pose.mouthOpen > 0.5f
    fun hasWorriedBrows(pose: PofudukPose): Boolean = pose.smile <= -0.5f

    /** The body's surface under a design point, lifted towards the camera. */
    fun surface(point: FacePoint, lift: Float = 0f): SkyVec3 {
        val x = (point.x - 100) / UNITS_PER_METRE
        val y = EYE_LINE + (116 - point.y) / UNITS_PER_METRE
        return SkyVec3(x, y, (PofudukCloudShape.frontZ(x, y) ?: 0.2f) + lift)
    }

    // Pieces (positions are relative to `surface(anchor)`)

    /** An open eye, the 22×30 capsule. `open` squashes it for a blink; `size` 1.18 is the wide eye. Anchor: its centre. */
    fun eye(centre: FacePoint, open: Float = 1f, size: Float = 1f): CloudMesh {
        val capsule = roundedRect(centre, 22 * size, 30 * size, 11 * size)
        val squashed = capsule.map { FacePoint(it.x, centre.y + (it.y - centre.y) * open) }
        return fill(squashed, centre, 0.008f)
    }

    /**
     * The two white glints of one eye. Anchor: the eye's centre. Flat and in front of the whole eye: they move with the
     * look and the blink ([glintShift]), and following the curved body they would slip behind it.
     */
    fun glints(eye: FacePoint): CloudMesh {
        val mesh = fill(ellipse(eye + FacePoint(-4f, -7f), 4.5f, 4.5f, steps = 12), eye, 0f)
        merge(fill(ellipse(eye + FacePoint(4f, 6f), 2f, 2f, steps = 10), eye, 0f), mesh)
        var front = surface(eye).z
        for (dx in -2..2) {
            for (dy in -3..3) front = max(front, surface(eye + FacePoint(dx * 6f, dy * 5f)).z)
        }
        val depth = front + 0.012f - surface(eye).z
        for (index in mesh.positions.indices) mesh.positions[index] = mesh.positions[index].copy(z = depth)
        return mesh
    }

    /** Where the glints go from the eye's centre for a look (-1 ... 1) with the eye this far open. */
    fun glintShift(lookX: Float, lookY: Float, open: Float): SkyVec3 =
        SkyVec3(lookX * 4 / UNITS_PER_METRE, lookY * 5 * open / UNITS_PER_METRE, 0f)

    /** The laughing eye. Anchor: the eye's centre. */
    fun happyEye(centre: FacePoint): CloudMesh {
        val arc = curve(centre + FacePoint(-12f, 5.5f), centre + FacePoint(0f, -16.5f), centre + FacePoint(12f, 5.5f))
        return stroke(arc, 4.5f, centre, 0.008f)
    }

    /** Worried brows. Anchor: [browCentre]. */
    fun brows(): CloudMesh {
        val mesh = stroke(listOf(FacePoint(62f, 94f), FacePoint(84f, 88f)), 4f, browCentre, 0.008f)
        merge(stroke(listOf(FacePoint(138f, 94f), FacePoint(116f, 88f)), 4f, browCentre, 0.008f), mesh)
        return mesh
    }

    /** Both cheeks as one mesh. Anchor: [mouthCentre]. */
    fun cheeks(rx: Float, ry: Float, lift: Float): CloudMesh {
        val mesh = fill(ellipse(FacePoint(54f, 138f), rx, ry), mouthCentre, lift)
        merge(fill(ellipse(FacePoint(146f, 138f), rx, ry), mouthCentre, lift), mesh)
        return mesh
    }

    /** Anchor: [mouthCentre]. */
    fun lips(mouth: Mouth): CloudMesh {
        val c = mouthCentre
        val lift = 0.008f
        return when (mouth) {
            Mouth.Smile -> stroke(curve(c + FacePoint(-13f, -5f), c + FacePoint(0f, 15f), c + FacePoint(13f, -5f)), 4f, c, lift)
            Mouth.Frown -> stroke(curve(c + FacePoint(-11f, 4f), c + FacePoint(0f, -12f), c + FacePoint(11f, 4f)), 4f, c, lift)
            Mouth.Flat -> fill(roundedRect(c, 20f, 4f, 2f), c, lift)
            Mouth.Oh -> fill(ellipse(c, 5.5f, 6.5f), c, lift)
            // The D shape: this curve, closed by the straight top edge.
            Mouth.BigSmile -> fill(curve(c + FacePoint(15f, -8f), c + FacePoint(0f, 22.4f), c + FacePoint(-15f, -8f)), c, lift)
            is Mouth.Talking -> fill(ellipse(c, 12f, (3 + 17 * openness(mouth.level)) / 2), c, lift)
        }
    }

    /** The tongue of the two open mouths, cut to the mouth's outline. Anchor: [mouthCentre]. */
    fun tongue(mouth: Mouth): CloudMesh? {
        val c = mouthCentre
        val outline: List<FacePoint> = when (mouth) {
            Mouth.BigSmile -> ellipse(c + FacePoint(0f, 5f), 7f, 3f).map { p ->
                val k = (p.x - c.x) / 15
                FacePoint(p.x, min(p.y, c.y + 7.2f - 15.2f * k * k))
            }
            is Mouth.Talking -> {
                val open = openness(mouth.level)
                val half = (3 + 17 * open) / 2
                ellipse(c + FacePoint(0f, 5 * open), 6f, max(2f, 6 * open) / 2).map { p ->
                    val k = (p.x - c.x) / 12
                    val edge = half * sqrt(max(0f, 1 - k * k))
                    FacePoint(p.x, min(max(p.y, c.y - edge), c.y + edge))
                }
            }
            else -> return null
        }
        return fill(outline, c, 0.01f)
    }

    /** The three flat parts of the sunglasses. Anchor of all three: [glassesCentre]. */
    data class Sunglasses(val lenses: CloudMesh, val bridge: CloudMesh, val glints: CloudMesh)

    /** The flat sunglasses: lenses, bridge, glints. */
    fun sunglasses(): Sunglasses {
        val lenses = CloudMesh()
        val glints = CloudMesh()
        val angle = -20 * PI_F / 180
        for (x in listOf(75f, 125f)) {
            val lens = FacePoint(x, 117f)
            merge(fill(roundedRect(lens, 38f, 28f, 12f), glassesCentre, 0.016f), lenses)
            val centre = lens + FacePoint(-6f, -6f)
            val tilted = roundedRect(centre, 14f, 4f, 2f).map { p ->
                val d = p - centre
                FacePoint(centre.x + d.x * cos(angle) - d.y * sin(angle), centre.y + d.x * sin(angle) + d.y * cos(angle))
            }
            merge(fill(tilted, glassesCentre, 0.02f), glints)
        }
        val bridge = fill(roundedRect(glassesCentre, 16f, 4f, 2f), glassesCentre, 0.017f)
        return Sunglasses(lenses, bridge, glints)
    }

    // Outlines

    private fun openness(level: Int): Float = talkOpenness[min(max(level, 0), talkOpenness.size - 1)]

    private fun ellipse(centre: FacePoint, rx: Float, ry: Float, steps: Int = 24): List<FacePoint> =
        (0 until steps).map { i ->
            val a = i.toFloat() / steps.toFloat() * 2 * PI_F
            FacePoint(centre.x + rx * cos(a), centre.y + ry * sin(a))
        }

    private fun roundedRect(centre: FacePoint, width: Float, height: Float, radius: Float): List<FacePoint> {
        val r = min(radius, min(width, height) / 2)
        val dx = width / 2 - r
        val dy = height / 2 - r
        val corners = listOf(FacePoint(dx, dy), FacePoint(-dx, dy), FacePoint(-dx, -dy), FacePoint(dx, -dy))
        val points = mutableListOf<FacePoint>()
        for ((quarter, corner) in corners.withIndex()) {
            for (step in 0..6) {
                val a = (quarter.toFloat() + step.toFloat() / 6) * PI_F / 2
                val middle = centre + corner
                points += FacePoint(middle.x + r * cos(a), middle.y + r * sin(a))
            }
        }
        return points
    }

    /** A quadratic curve, as the flat drawing's quad curve. */
    private fun curve(a: FacePoint, control: FacePoint, b: FacePoint): List<FacePoint> =
        (0..16).map { i ->
            val t = i.toFloat() / 16
            val u = 1 - t
            a * (u * u) + control * (2 * u * t) + b * (t * t)
        }

    /** Cuts long straight edges up, so a flat piece never sinks into the round body. */
    private fun densified(points: List<FacePoint>, closed: Boolean): List<FacePoint> {
        if (points.size <= 1) return points
        val result = mutableListOf<FacePoint>()
        val edges = if (closed) points.size else points.size - 1
        for (i in 0 until edges) {
            val a = points[i]
            val d = points[(i + 1) % points.size] - a
            val length = sqrt(d.x * d.x + d.y * d.y)
            val pieces = max(1, ceil(length / 4).toInt())
            for (step in 0 until pieces) result += a + d * (step.toFloat() / pieces.toFloat())
        }
        if (!closed) result += points.last()
        return result
    }

    // Meshes

    /** A filled convex (or star-shaped) outline: rings from its middle outwards. */
    private fun fill(outline: List<FacePoint>, anchor: FacePoint, lift: Float): CloudMesh {
        val mesh = CloudMesh()
        val rim = densified(outline, closed = true)
        val count = rim.size
        if (count < 3) return mesh
        var middle = FacePoint(0f, 0f)
        for (p in rim) middle += p
        middle /= count.toFloat()
        val origin = surface(anchor)
        val rings = 4
        add(middle, mesh, origin, lift)
        for (ring in 1..rings) {
            val k = ring.toFloat() / rings.toFloat()
            for (p in rim) add(middle + (p - middle) * k, mesh, origin, lift)
        }
        for (i in 0 until count) {
            val j = (i + 1) % count
            triangle(mesh, 0, 1 + i, 1 + j)
            for (ring in 1 until rings) {
                val inner = 1 + (ring - 1) * count
                val outer = 1 + ring * count
                triangle(mesh, inner + i, outer + i, outer + j)
                triangle(mesh, inner + i, outer + j, inner + j)
            }
        }
        return mesh
    }

    /** A line with round ends, like the flat drawing's round line cap. */
    private fun stroke(line: List<FacePoint>, width: Float, anchor: FacePoint, lift: Float): CloudMesh {
        val mesh = CloudMesh()
        val path = densified(line, closed = false)
        if (path.size <= 1) return mesh
        val origin = surface(anchor)
        for (i in path.indices) {
            val along = path[min(i + 1, path.size - 1)] - path[max(i - 1, 0)]
            val length = max(0.0001f, sqrt(along.x * along.x + along.y * along.y))
            val side = FacePoint(-along.y, along.x) * (width / 2 / length)
            add(path[i] - side, mesh, origin, lift)
            add(path[i], mesh, origin, lift)
            add(path[i] + side, mesh, origin, lift)
        }
        for (i in 0 until path.size - 1) {
            for (column in 0 until 2) {
                val a = i * 3 + column
                val b = a + 3
                triangle(mesh, a, b, b + 1)
                triangle(mesh, a, b + 1, a + 1)
            }
        }
        for (end in listOf(path.first(), path.last())) {
            merge(fill(ellipse(end, width / 2, width / 2, steps = 10), anchor, lift), mesh)
        }
        return mesh
    }

    private fun add(point: FacePoint, mesh: CloudMesh, origin: SkyVec3, lift: Float) {
        mesh.positions += surface(point, lift) - origin
        mesh.normals += SkyVec3(0f, 0f, 1f)
        mesh.uvs += 0f
        mesh.uvs += 0f
    }

    /** Every triangle faces the camera (+z), whichever way its corners were given. */
    private fun triangle(mesh: CloudMesh, a: Int, b: Int, c: Int) {
        val p = mesh.positions[a]
        val q = mesh.positions[b]
        val r = mesh.positions[c]
        val turn = (q.x - p.x) * (r.y - p.y) - (q.y - p.y) * (r.x - p.x)
        mesh.indices += a
        mesh.indices += if (turn >= 0) b else c
        mesh.indices += if (turn >= 0) c else b
    }

    private fun merge(other: CloudMesh, into: CloudMesh) {
        val base = into.positions.size
        into.positions += other.positions
        into.normals += other.normals
        into.uvs += other.uvs
        into.indices += other.indices.map { it + base }
    }
}
