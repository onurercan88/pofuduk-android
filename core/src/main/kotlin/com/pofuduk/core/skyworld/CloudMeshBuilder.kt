package com.pofuduk.core.skyworld

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A rounded lump of the cloud: an ellipsoid with its own centre and radii. */
data class CloudBlob(val center: SkyVec3, val radii: SkyVec3) {
    /** Approximate signed distance to the ellipsoid (negative inside). */
    internal fun distance(p: SkyVec3): Float {
        val q = p - center
        val k0 = SkyVec3(q.x / radii.x, q.y / radii.y, q.z / radii.z).length
        val k1 = SkyVec3(q.x / (radii.x * radii.x), q.y / (radii.y * radii.y), q.z / (radii.z * radii.z)).length
        if (k1 <= 1e-6f) return -min(radii.x, min(radii.y, radii.z))
        return k0 * (k0 - 1) / k1
    }
}

/** Mesh data in plain lists, ready to hand to a renderer (positions, normals, UVs, triangles). */
data class CloudMesh(
    val positions: MutableList<SkyVec3> = mutableListOf(),
    val normals: MutableList<SkyVec3> = mutableListOf(),
    /** u, v pairs (two floats per vertex). */
    val uvs: MutableList<Float> = mutableListOf(),
    val indices: MutableList<Int> = mutableListOf(),
) {
    val vertexCount: Int get() = positions.size
    val triangleCount: Int get() = indices.size / 3

    /**
     * True when every triangle's winding agrees with the normals stored for its corners (a flipped triangle would be
     * invisible or dark in the renderer).
     */
    val windingMatchesNormals: Boolean
        get() {
            var index = 0
            while (index + 2 < indices.size) {
                val a = indices[index]
                val b = indices[index + 1]
                val c = indices[index + 2]
                index += 3
                val face = (positions[b] - positions[a]).cross(positions[c] - positions[a])
                // A pinched triangle at a pole: its corners differ only by float noise (sin(pi) is not exactly 0), so
                // anything this tiny says nothing about its winding. Real triangles here are many orders larger.
                if (face.length <= 1e-7f) continue
                val stored = normals[a] + normals[b] + normals[c]
                if (face.dot(stored) <= 0) return false
            }
            return true
        }
}

/**
 * Builds one soft, closed cloud surface from a few overlapping blobs: the blobs are blended with a smooth minimum (so
 * the lumps flow into each other instead of meeting at hard edges), and a sphere-shaped grid of points is pushed out
 * along rays from the centre to that surface. Normals come from the surface's own gradient, so the lighting is smooth
 * everywhere. Pure maths: the same result in the tests and on the phone.
 */
object CloudMeshBuilder {
    /** Polynomial smooth minimum: like `min(a, b)` but rounded where the two are close (within `k`). */
    internal fun smoothMin(a: Float, b: Float, k: Float): Float {
        val h = max(k - abs(a - b), 0f) / k
        return min(a, b) - h * h * k * 0.25f
    }

    fun distance(blobs: List<CloudBlob>, smoothness: Float, p: SkyVec3): Float {
        var d = blobs.firstOrNull()?.distance(p) ?: return 1f
        for (blob in blobs.drop(1)) d = smoothMin(d, blob.distance(p), smoothness)
        return d
    }

    fun build(
        blobs: List<CloudBlob>,
        smoothness: Float,
        center: SkyVec3 = SkyVec3.ZERO,
        rings: Int = 24,
        segments: Int = 48,
    ): CloudMesh {
        val mesh = CloudMesh()
        if (blobs.isEmpty()) return mesh
        val ringCount = max(4, rings)
        val segmentCount = max(6, segments)
        // The farthest any blob reaches from the centre bounds the search.
        val reach = blobs.maxOf { (it.center - center).length + max(it.radii.x, max(it.radii.y, it.radii.z)) }
        val step = reach / 64
        val eps = 0.004f
        val pi = PI.toFloat()

        for (ring in 0..ringCount) {
            val v = ring.toFloat() / ringCount.toFloat()
            val polar = v * pi
            for (segment in 0..segmentCount) {
                val u = segment.toFloat() / segmentCount.toFloat()
                val azimuth = u * 2 * pi
                val direction = SkyVec3(sin(polar) * cos(azimuth), cos(polar), sin(polar) * sin(azimuth))
                val radius = surfaceRadius(blobs, smoothness, center, direction, reach, step)
                val point = center + direction * radius
                mesh.positions += point
                mesh.normals += normal(blobs, smoothness, point, eps)
                mesh.uvs += u
                mesh.uvs += v
            }
        }
        val row = segmentCount + 1
        for (ring in 0 until ringCount) {
            for (segment in 0 until segmentCount) {
                val a = ring * row + segment
                val b = a + row
                // Counter-clockwise seen from outside.
                mesh.indices += listOf(a, a + 1, b)
                mesh.indices += listOf(a + 1, b + 1, b)
            }
        }
        return mesh
    }

    /**
     * Where the surface is in front of a point (x, y), looking down the -z axis from far in front; null if the ray
     * misses. Face parts are placed on it.
     */
    fun frontSurfaceZ(blobs: List<CloudBlob>, smoothness: Float, x: Float, y: Float): Float? {
        var z = 0.9f
        val step = 0.02f
        while (z > -0.5f) {
            if (distance(blobs, smoothness, SkyVec3(x, y, z)) <= 0) {
                // Refine between this step and the one before it.
                var outside = z + step
                var inside = z
                repeat(10) {
                    val mid = (outside + inside) / 2
                    if (distance(blobs, smoothness, SkyVec3(x, y, mid)) <= 0) inside = mid else outside = mid
                }
                return (outside + inside) / 2
            }
            z -= step
        }
        return null
    }

    /** First crossing of the surface along the ray from the centre (marching, then bisection). */
    private fun surfaceRadius(
        blobs: List<CloudBlob>,
        smoothness: Float,
        center: SkyVec3,
        direction: SkyVec3,
        reach: Float,
        step: Float,
    ): Float {
        var inside = 0f
        var outside = reach
        var r = step
        while (r <= reach) {
            if (distance(blobs, smoothness, center + direction * r) > 0) {
                outside = r
                break
            }
            inside = r
            r += step
        }
        repeat(18) {
            val mid = (inside + outside) * 0.5f
            if (distance(blobs, smoothness, center + direction * mid) > 0) outside = mid else inside = mid
        }
        return (inside + outside) * 0.5f
    }

    private fun normal(blobs: List<CloudBlob>, smoothness: Float, p: SkyVec3, eps: Float): SkyVec3 {
        fun d(x: Float, y: Float, z: Float): Float = distance(blobs, smoothness, SkyVec3(x, y, z))
        val gradient = SkyVec3(
            d(p.x + eps, p.y, p.z) - d(p.x - eps, p.y, p.z),
            d(p.x, p.y + eps, p.z) - d(p.x, p.y - eps, p.z),
            d(p.x, p.y, p.z + eps) - d(p.x, p.y, p.z - eps),
        )
        return gradient.normalized
    }
}

/**
 * Pofuduk's cloud body, matching the 2D figure: one wide, round body, three puffs on top and two soft shoulders. Units
 * are metres; the body is about 1.1 m wide, which the scene scales to taste.
 */
object PofudukCloudShape {
    /**
     * A round middle with five puffs standing clearly out of it, so it reads as a cloud and not as an egg. The puffs
     * stay joined to the middle all the way from the centre, so one mesh covers them.
     */
    val blobs = listOf(
        CloudBlob(SkyVec3(0f, -0.02f, 0f), SkyVec3(0.46f, 0.33f, 0.37f)),
        CloudBlob(SkyVec3(-0.30f, 0.24f, 0.0f), SkyVec3(0.23f, 0.22f, 0.24f)),
        CloudBlob(SkyVec3(0.01f, 0.37f, 0.0f), SkyVec3(0.28f, 0.27f, 0.27f)),
        CloudBlob(SkyVec3(0.31f, 0.23f, 0.0f), SkyVec3(0.21f, 0.20f, 0.22f)),
        CloudBlob(SkyVec3(-0.46f, -0.05f, 0.02f), SkyVec3(0.20f, 0.19f, 0.21f)),
        CloudBlob(SkyVec3(0.46f, -0.05f, 0.02f), SkyVec3(0.20f, 0.19f, 0.21f)),
    )
    const val SMOOTHNESS = 0.10f

    /** Where Pofuduk's body surface is in front of a point (x, y): the face parts sit on it. */
    fun frontZ(x: Float, y: Float): Float? = CloudMeshBuilder.frontSurfaceZ(blobs, SMOOTHNESS, x, y)

    /** Where the storm cloud's surface is in front of (x, y): its face sits on it. */
    fun stormFrontZ(x: Float, y: Float): Float? = CloudMeshBuilder.frontSurfaceZ(stormCloudBlobs, STORM_CLOUD_SMOOTHNESS, x, y)

    /** Little enough blending that its puffs stay visible and it reads as a cloud; less makes dark creases. */
    const val STORM_CLOUD_SMOOTHNESS = 0.12f

    /** The sulky little storm cloud of Fırtına Vadisi: darker and flatter than Pofuduk. */
    val stormCloudBlobs = listOf(
        CloudBlob(SkyVec3(0f, -0.04f, 0f), SkyVec3(0.44f, 0.23f, 0.32f)),
        CloudBlob(SkyVec3(-0.36f, 0.07f, 0f), SkyVec3(0.18f, 0.18f, 0.22f)),
        CloudBlob(SkyVec3(-0.15f, 0.27f, 0f), SkyVec3(0.19f, 0.19f, 0.24f)),
        CloudBlob(SkyVec3(0.17f, 0.25f, 0f), SkyVec3(0.21f, 0.21f, 0.25f)),
        CloudBlob(SkyVec3(0.38f, 0.03f, 0f), SkyVec3(0.17f, 0.17f, 0.21f)),
    )

    /** The body mesh (about 1 200 vertices); build it once and share it. */
    fun bodyMesh(rings: Int = 24, segments: Int = 48): CloudMesh =
        CloudMeshBuilder.build(blobs, SMOOTHNESS, SkyVec3(0f, 0.05f, 0f), rings, segments)

    /** A smaller, simpler version for background clouds (fewer triangles, same soft look). */
    fun backgroundCloudBlobs(seed: Int): List<CloudBlob> {
        val random = SkyRandom(seed.toLong() * 7919L + 13L)
        fun r(low: Float, high: Float): Float = random.uniform(low.toDouble(), high.toDouble()).toFloat()
        val count = 3 + random.int(0..2)
        return (0 until count).map { i ->
            val x = (i.toFloat() - (count - 1).toFloat() / 2) * 0.34f
            CloudBlob(
                SkyVec3(x, r(-0.04f, 0.10f) + (if (i % 2 == 0) 0f else 0.06f), r(-0.06f, 0.06f)),
                SkyVec3(r(0.26f, 0.36f), r(0.20f, 0.28f), r(0.22f, 0.30f)),
            )
        }
    }
}
