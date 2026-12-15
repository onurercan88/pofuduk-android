package com.pofuduk.core.skyworld

import kotlin.math.abs
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SkyShapeMeshTest {
    private fun assertSound(mesh: CloudMesh, name: String) {
        assertTrue(mesh.triangleCount > 0, name)
        assertEquals(mesh.positions.size, mesh.normals.size, name)
        assertEquals(mesh.positions.size * 2, mesh.uvs.size, name)
        assertTrue(mesh.indices.all { it < mesh.positions.size }, name)
        assertTrue(mesh.positions.all { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() }, name)
        assertTrue(mesh.normals.all { abs(it.length - 1) < 0.01f }, "$name: unit normals")
        assertTrue(mesh.windingMatchesNormals, "$name: winding agrees with the normals")
    }

    @Test
    fun everyShapeIsSoundAndFacesOutward() {
        assertSound(SkyShapeMeshes.star(outerRadius = 0.2f, innerRadius = 0.09f, thickness = 0.06f), "star")
        assertSound(SkyShapeMeshes.cone(radius = 0.5f, height = 1f), "cone")
        assertSound(SkyShapeMeshes.arch(radius = 2f, width = 0.2f, depth = 0.15f), "arch")
        assertSound(SkyShapeMeshes.crescent(width = 0.1f, thickness = 0.012f, curve = 0.6f), "smile")
        assertSound(SkyShapeMeshes.crescent(width = 0.1f, thickness = 0.012f, curve = -0.6f), "frown")
        assertSound(PofudukCloudShape.bodyMesh(12, 24), "cloud body")
    }

    @Test
    fun aCoatLiesJustOutsideTheLowerBodyWithAStraightHem() {
        val body = PofudukCloudShape.bodyMesh()
        val coat = SkyShapeMeshes.layer(body, top = -0.17f, lift = 0.015f)
        assertSound(coat, "coat")
        assertTrue(coat.positions.all { it.y <= -0.17f + 0.015f + 1e-5f }, "nothing above the hem")
        assertTrue(coat.positions.any { it.y > -0.18f }, "it reaches the hem")
        // Outside the true surface almost everywhere; where a flat triangle cuts a tight curve, only a hair inside.
        val heights = coat.positions.map { CloudMeshBuilder.distance(PofudukCloudShape.blobs, PofudukCloudShape.SMOOTHNESS, it) }
        assertTrue((heights.minOrNull() ?: -1f) > -0.004f, "it does not sink into him")
        assertTrue(heights.count { it > 0.008f } > heights.size * 9 / 10, "it lies over him")
    }

    @Test
    fun starHasFivePointsAndPuffsOutOnBothSides() {
        val star = SkyShapeMeshes.star(outerRadius = 0.2f, innerRadius = 0.09f, thickness = 0.06f)
        assertEquals(20, star.triangleCount, "10 rim edges x front and back")
        assertEquals(0.06f, star.positions.maxOf { it.z }, 1e-6f)
        assertEquals(-0.06f, star.positions.minOf { it.z }, 1e-6f)
        assertEquals(0.2f, star.positions.maxOf { it.y }, 1e-6f, "one point straight up")
        assertTrue(SkyShapeMeshes.star(points = 6, outerRadius = 1f, innerRadius = 0.5f, thickness = 0.1f).triangleCount > 20)
    }

    @Test
    fun coneStandsOnTheGroundWithItsTipUp() {
        val cone = SkyShapeMeshes.cone(radius = 0.5f, height = 1f)
        assertEquals(0f, cone.positions.minOf { it.y }, 1e-6f)
        assertEquals(1f, cone.positions.maxOf { it.y }, 1e-6f)
        assertEquals(0.5f, cone.positions.maxOf { it.x }, 1e-5f)
    }

    @Test
    fun archSpansTheRainbowFootToFoot() {
        val arch = SkyShapeMeshes.arch(radius = 2f, width = 0.2f, depth = 0.15f)
        assertEquals(-2.1f, arch.positions.minOf { it.x }, 1e-4f)
        assertEquals(2.1f, arch.positions.maxOf { it.x }, 1e-4f)
        assertEquals(2.1f, arch.positions.maxOf { it.y }, 1e-4f)
        assertTrue(arch.positions.minOf { it.y } >= -1e-4f, "an upper half only")
    }

    @Test
    fun smileTurnsUpAndFrownTurnsDown() {
        val smile = SkyShapeMeshes.crescent(width = 0.1f, thickness = 0.01f, curve = 0.8f)
        val frown = SkyShapeMeshes.crescent(width = 0.1f, thickness = 0.01f, curve = -0.8f)

        fun edgeAboveMiddle(m: CloudMesh): Float {
            val endPoints = m.positions.filter { abs(it.x) > 0.045f }
            val middlePoints = m.positions.filter { abs(it.x) < 0.01f }
            val ends = endPoints.sumOf { it.y.toDouble() }.toFloat() / max(1, endPoints.size).toFloat()
            val middle = middlePoints.sumOf { it.y.toDouble() }.toFloat() / max(1, middlePoints.size).toFloat()
            return ends - middle
        }
        assertTrue(edgeAboveMiddle(smile) > 0.01f)
        assertTrue(edgeAboveMiddle(frown) < -0.01f)
    }

    @Test
    fun faceFindsTheBodySurfaceInFront() {
        val eye = PofudukCloudShape.frontZ(0.17f, 0.08f)
        val mouth = PofudukCloudShape.frontZ(0f, -0.07f)
        assertNotNull(eye)
        assertNotNull(mouth)
        assertTrue(eye > 0.25f)
        assertTrue(eye < 0.6f)
        val d = CloudMeshBuilder.distance(PofudukCloudShape.blobs, PofudukCloudShape.SMOOTHNESS, SkyVec3(0.17f, 0.08f, eye))
        assertEquals(0f, d, 0.005f)
        assertNull(PofudukCloudShape.frontZ(3f, 3f), "a ray that misses the body")
        // The 3D scarf is a row of balls on the surface at this height, from one side of him to the other.
        for (step in -14..14) {
            assertNotNull(PofudukCloudShape.frontZ(step * 0.04f, -0.2f), "scarf ball $step")
        }
    }
}
