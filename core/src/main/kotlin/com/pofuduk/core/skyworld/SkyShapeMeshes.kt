package com.pofuduk.core.skyworld

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Small hand-made shapes for the Sky World (stars, cones, arches, mouths), as plain mesh data like the cloud. Winding is
 * counter-clockwise seen from outside and every normal points outward (the tests check both).
 */
object SkyShapeMeshes {
    private val PI_F = PI.toFloat()

    private class Builder {
        val mesh = CloudMesh()

        fun triangle(a: SkyVec3, b: SkyVec3, c: SkyVec3) {
            val n = (b - a).cross(c - a).normalized
            val base = mesh.positions.size
            mesh.positions += listOf(a, b, c)
            mesh.normals += listOf(n, n, n)
            mesh.uvs += listOf(0f, 0f, 1f, 0f, 0.5f, 1f)
            mesh.indices += listOf(base, base + 1, base + 2)
        }

        /** A quad with four corners in counter-clockwise order seen from outside, flat shaded. */
        fun quad(a: SkyVec3, b: SkyVec3, c: SkyVec3, d: SkyVec3) {
            triangle(a, b, c)
            triangle(a, c, d)
        }

        /** A quad with its own smooth normals at the four corners. */
        fun smoothQuad(p: List<SkyVec3>, n: List<SkyVec3>) {
            val base = mesh.positions.size
            mesh.positions += p
            mesh.normals += n
            mesh.uvs += listOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
            mesh.indices += listOf(base, base + 1, base + 2, base, base + 2, base + 3)
        }
    }

    /**
     * A puffy five-pointed star: both faces rise to a point in the middle, so light shades it like a crystal. In the xy
     * plane, thickness along z.
     */
    fun star(points: Int = 5, outerRadius: Float, innerRadius: Float, thickness: Float): CloudMesh {
        val b = Builder()
        val n = max(3, points) * 2
        fun rim(i: Int): SkyVec3 {
            val angle = PI_F / 2 + (i % n).toFloat() * 2 * PI_F / n.toFloat()
            val r = if (i % 2 == 0) outerRadius else innerRadius
            return SkyVec3(r * cos(angle), r * sin(angle), 0f)
        }
        val front = SkyVec3(0f, 0f, thickness)
        val back = SkyVec3(0f, 0f, -thickness)
        for (i in 0 until n) {
            b.triangle(rim(i), rim(i + 1), front)
            b.triangle(rim(i + 1), rim(i), back)
        }
        return b.mesh
    }

    /** A cone standing on y = 0 with its tip at y = height. Smooth sides, flat base. */
    fun cone(radius: Float, height: Float, segments: Int = 16): CloudMesh {
        val b = Builder()
        val n = max(3, segments)
        val slope = SkyVec3(height, radius, 0f).length
        for (i in 0 until n) {
            val a0 = i.toFloat() * 2 * PI_F / n.toFloat()
            val a1 = (i + 1).toFloat() * 2 * PI_F / n.toFloat()
            val p0 = SkyVec3(radius * cos(a0), 0f, radius * sin(a0))
            val p1 = SkyVec3(radius * cos(a1), 0f, radius * sin(a1))
            val tip = SkyVec3(0f, height, 0f)
            fun side(a: Float): SkyVec3 = SkyVec3(height * cos(a) / slope, radius / slope, height * sin(a) / slope)
            val mid = (a0 + a1) / 2
            val base = b.mesh.positions.size
            b.mesh.positions += listOf(p1, p0, tip)
            b.mesh.normals += listOf(side(a1), side(a0), side(mid))
            b.mesh.uvs += listOf(1f, 0f, 0f, 0f, 0.5f, 1f)
            b.mesh.indices += listOf(base, base + 1, base + 2)
            b.triangle(p0, p1, SkyVec3(0f, 0f, 0f))
        }
        return b.mesh
    }

    /**
     * A rainbow arch in the xy plane: the upper half of a ring, from the left foot (-radius, 0) over the top to the
     * right foot (radius, 0). `width` is how thick the band is (radially), `depth` its thickness along z.
     */
    fun arch(radius: Float, width: Float, depth: Float, segments: Int = 24): CloudMesh {
        val b = Builder()
        val n = max(4, segments)
        val outer = radius + width / 2
        val inner = radius - width / 2
        val h = depth / 2
        for (i in 0 until n) {
            val a0 = PI_F * (1 - i.toFloat() / n.toFloat())
            val a1 = PI_F * (1 - (i + 1).toFloat() / n.toFloat())
            val d0 = SkyVec3(cos(a0), sin(a0), 0f)
            val d1 = SkyVec3(cos(a1), sin(a1), 0f)
            val z = SkyVec3(0f, 0f, 1f)
            // Outer face (corners front-left, front-right, back-right, back-left: counter-clockwise from outside).
            b.smoothQuad(listOf(d0 * outer + z * h, d1 * outer + z * h, d1 * outer - z * h, d0 * outer - z * h), listOf(d0, d1, d1, d0))
            // Inner face looks towards the middle.
            b.smoothQuad(
                listOf(d0 * inner - z * h, d1 * inner - z * h, d1 * inner + z * h, d0 * inner + z * h),
                listOf(d0 * -1f, d1 * -1f, d1 * -1f, d0 * -1f),
            )
            // Front and back faces (flat).
            b.quad(d0 * inner + z * h, d1 * inner + z * h, d1 * outer + z * h, d0 * outer + z * h)
            b.quad(d0 * outer - z * h, d1 * outer - z * h, d1 * inner - z * h, d0 * inner - z * h)
        }
        return b.mesh
    }

    /** A thin smile/frown ribbon in the xy plane facing +z. `curve` > 0 turns the ends up (a smile), < 0 down. */
    fun crescent(width: Float, thickness: Float, curve: Float, segments: Int = 10): CloudMesh {
        val b = Builder()
        val n = max(2, segments)
        fun y(t: Float): Float = curve * width * 0.5f * (2 * t - 1) * (2 * t - 1) - curve * width * 0.25f
        for (i in 0 until n) {
            val t0 = i.toFloat() / n.toFloat()
            val t1 = (i + 1).toFloat() / n.toFloat()
            val x0 = (t0 - 0.5f) * width
            val x1 = (t1 - 0.5f) * width
            // Thinner towards the ends so the line looks drawn.
            val k0 = thicknessScale(t0)
            val k1 = thicknessScale(t1)
            val a = SkyVec3(x0, y(t0) - thickness * k0 / 2, 0f)
            val bb = SkyVec3(x1, y(t1) - thickness * k1 / 2, 0f)
            val c = SkyVec3(x1, y(t1) + thickness * k1 / 2, 0f)
            val d = SkyVec3(x0, y(t0) + thickness * k0 / 2, 0f)
            b.quad(a, bb, c, d)
        }
        return b.mesh
    }

    private data class Corner(val position: SkyVec3, val normal: SkyVec3)

    /**
     * A thin layer over the part of `mesh` below the height `top`, lifted off along its normals: a coat that follows
     * the body. Triangles that cross the line are cut on it, so the hem is straight.
     */
    fun layer(mesh: CloudMesh, top: Float, lift: Float): CloudMesh {
        val result = CloudMesh()
        var index = 0
        while (index + 2 < mesh.indices.size) {
            val corners = (0 until 3).map { offset ->
                val vertex = mesh.indices[index + offset]
                Corner(mesh.positions[vertex], mesh.normals[vertex])
            }
            index += 3
            val kept = mutableListOf<Corner>()
            for ((n, corner) in corners.withIndex()) {
                val next = corners[(n + 1) % 3]
                val inside = corner.position.y <= top
                if (inside) kept += corner
                if (inside != (next.position.y <= top)) {
                    val t = (top - corner.position.y) / (next.position.y - corner.position.y)
                    kept += Corner(
                        SkyVec3.lerp(corner.position, next.position, t),
                        SkyVec3.lerp(corner.normal, next.normal, t).normalized,
                    )
                }
            }
            if (kept.size < 3) continue
            val base = result.positions.size
            for (vertex in kept) {
                result.positions += vertex.position + vertex.normal * lift
                result.normals += vertex.normal
                result.uvs += listOf(0f, 0f)
            }
            for (corner in 1 until kept.size - 1) {
                result.indices += listOf(base, base + corner, base + corner + 1)
            }
        }
        return result
    }

    private fun thicknessScale(t: Float): Float = 0.35f + 0.65f * sin(t * PI_F)
}
