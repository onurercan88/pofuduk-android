package com.pofuduk.core.skyworld

import kotlin.math.abs
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SkyWorldCharacterAndLayoutTest {
    private companion object {
        val mesh: CloudMesh by lazy { PofudukCloudShape.bodyMesh() }
    }

    private fun near(expected: Float, actual: Float, tolerance: Float, message: String? = null) =
        assertEquals(expected, actual, tolerance, message)

    // Cloud body

    @Test
    fun bodyIsOneClosedGridOfFiniteVertices() {
        assertEquals(25 * 49, mesh.vertexCount)
        assertEquals(mesh.vertexCount, mesh.normals.size)
        assertEquals(mesh.vertexCount * 2, mesh.uvs.size)
        assertEquals(24 * 48 * 2, mesh.triangleCount)
        assertTrue(mesh.indices.all { it < mesh.vertexCount })
        assertTrue(mesh.positions.all { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() })
        assertTrue(mesh.vertexCount < 2_000, "light enough for a phone")
    }

    @Test
    fun everyVertexLiesOnTheBlendedSurface() {
        for (p in mesh.positions) {
            val d = CloudMeshBuilder.distance(PofudukCloudShape.blobs, PofudukCloudShape.SMOOTHNESS, p)
            near(0f, d, 0.005f)
        }
    }

    @Test
    fun bodyHasAWideCloudSilhouette() {
        val xs = mesh.positions.map { it.x }
        val ys = mesh.positions.map { it.y }
        val zs = mesh.positions.map { it.z }
        val width = xs.max() - xs.min()
        val height = ys.max() - ys.min()
        val depth = zs.max() - zs.min()
        assertTrue(width > 1.0f)
        assertTrue(width < 1.5f)
        assertTrue(width > height, "wider than tall, like the 2D cloud")
        assertTrue(depth > 0.6f, "a body, not a flat sheet")
    }

    @Test
    fun normalsAreUnitLengthPointOutwardAndChangeGently() {
        for ((i, n) in mesh.normals.withIndex()) {
            near(1f, n.length, 0.01f)
            assertTrue(n.dot((mesh.positions[i] - SkyVec3(0f, 0.05f, 0f)).normalized) > 0, "points away from the centre")
        }
        // Soft transitions: neighbouring vertices never differ by a hard edge (no 'separate hard spheres').
        val row = 49
        var worst = 1f
        for (ring in 0 until 24) {
            for (segment in 0 until 48) {
                val a = ring * row + segment
                worst = min(worst, min(mesh.normals[a].dot(mesh.normals[a + 1]), mesh.normals[a].dot(mesh.normals[a + row])))
            }
        }
        assertTrue(worst > 0.5f, "neighbouring normals differ by less than 60 degrees")
    }

    @Test
    fun meshIsRepeatableAndBackgroundCloudsDiffer() {
        assertEquals(PofudukCloudShape.bodyMesh(8, 16), PofudukCloudShape.bodyMesh(8, 16))
        assertNotEquals(PofudukCloudShape.backgroundCloudBlobs(1), PofudukCloudShape.backgroundCloudBlobs(2))
        assertEquals(PofudukCloudShape.backgroundCloudBlobs(7), PofudukCloudShape.backgroundCloudBlobs(7), "same seed, same cloud")
        val small = CloudMeshBuilder.build(PofudukCloudShape.backgroundCloudBlobs(3), 0.2f, rings = 10, segments = 20)
        assertEquals(11 * 21, small.vertexCount)
        assertTrue(CloudMeshBuilder.build(emptyList(), 0.2f).positions.isEmpty())
    }

    // Animations

    @Test
    fun thereAreThirteenAnimationsAndEachLoopsSeamlessly() {
        assertEquals(13, PofudukAnimation.entries.size)
        for (animation in PofudukAnimation.entries) {
            assertFalse(animation.title.isEmpty())
            for (step in 0 until 20) {
                val t = step * 0.173
                val a = PofudukPoseSampler.pose(animation, t)
                val b = PofudukPoseSampler.pose(animation, t + animation.period)
                assertTrue(a.allFinite, "$animation")
                near(a.offset.y, b.offset.y, 0.0001f, "$animation loops")
                near(a.roll, b.roll, 0.0001f)
                near(a.mouthOpen, b.mouthOpen, 0.0001f)
                assertTrue(a.eyeOpen in 0f..1f && a.mouthOpen in 0f..1f)
                assertTrue(a.smile in -1f..1f)
            }
        }
    }

    private fun range(animation: PofudukAnimation, value: (PofudukPose) -> Float): ClosedFloatingPointRange<Float> {
        val values = (0 until 200).map { value(PofudukPoseSampler.pose(animation, it / 200.0 * animation.period)) }
        return values.min()..values.max()
    }

    @Test
    fun jumpLeavesTheGroundAndComesBack() {
        val y = range(PofudukAnimation.JUMPING) { it.offset.y }
        assertTrue(y.endInclusive > 0.4f)
        assertTrue(y.start >= -0.001f)
        near(0f, PofudukPoseSampler.pose(PofudukAnimation.JUMPING, 0.0).offset.y, 0.001f)
    }

    @Test
    fun moodsShowOnTheFace() {
        assertTrue(range(PofudukAnimation.SAD) { it.smile }.endInclusive < 0f, "sad never smiles")
        assertTrue(range(PofudukAnimation.HAPPY) { it.smile }.start > 0.9f)
        assertTrue(range(PofudukAnimation.SURPRISED) { it.mouthOpen }.endInclusive > 0.7f)
        assertTrue(range(PofudukAnimation.VICTORY) { it.offset.y }.endInclusive > 0.2f)
        assertTrue(
            PofudukPoseSampler.pose(PofudukAnimation.SAD, 1.0).offset.y < PofudukPoseSampler.pose(PofudukAnimation.IDLE, 1.0).offset.y,
        )
        assertTrue(range(PofudukAnimation.FLYING) { it.pitch }.endInclusive < -0.1f, "leans forward when flying")
        assertTrue(PofudukPoseSampler.pose(PofudukAnimation.THINKING, 1.0).lookY > 0.4f, "looks up and away")
        assertTrue(range(PofudukAnimation.DANCING) { it.roll }.endInclusive > 0.15f)
        assertTrue(range(PofudukAnimation.FLOATING) { it.offset.y }.endInclusive > 0.05f)
        assertTrue(range(PofudukAnimation.WALKING) { it.offset.y }.endInclusive > 0.03f)
        assertTrue(range(PofudukAnimation.EXCITED) { it.mouthOpen }.start > 0.5f)
    }

    @Test
    fun mouthFollowsSpeechEnergyWhileTalking() {
        val quiet = PofudukPoseSampler.pose(PofudukAnimation.TALKING, 0.3, speechEnergy = 0.05).mouthOpen
        val loud = PofudukPoseSampler.pose(PofudukAnimation.TALKING, 0.3, speechEnergy = 1.0).mouthOpen
        assertTrue(loud > quiet + 0.5f)
        assertTrue(PofudukPoseSampler.pose(PofudukAnimation.TALKING, 0.4).mouthOpen > 0.2f, "moves even without word cues")
    }

    @Test
    fun reducedIntensityCalmsTheMovementButNotTheFace() {
        val full = PofudukPoseSampler.pose(PofudukAnimation.JUMPING, 0.45)
        val calm = PofudukPoseSampler.pose(PofudukAnimation.JUMPING, 0.45, intensity = 0.2)
        assertTrue(calm.offset.y < full.offset.y * 0.3f)
        assertEquals(full.smile, calm.smile)
        val none = PofudukPoseSampler.pose(PofudukAnimation.DANCING, 0.4, intensity = 0.0)
        near(0f, none.offset.x, 1e-9f)
        near(0f, none.offset.y, 1e-9f)
        near(0f, none.offset.z, 1e-9f)
        assertEquals(SkyVec3(1f, 1f, 1f), none.scale)
    }

    @Test
    fun blinkClosesBrieflyAndOften() {
        val values = (0 until 720).map { PofudukPoseSampler.blink(it * 0.005) }
        assertEquals(1f, values.max())
        assertTrue(values.min() < 0.2f)
        val closed = values.count { it < 0.9f }
        assertTrue(closed < 100, "a blink is short")
        assertEquals(1f, PofudukPoseSampler.blink(0.0))
    }

    // World layout and camera

    @Test
    fun fiveIslandsAreSpreadOutAtDifferentHeightsWithRoomForTheSquare() {
        val all = SkyWorldLayout.placements
        assertEquals(SkyIsland.entries.toSet(), all.map { it.island }.toSet())
        assertTrue(all.map { (it.position.y * 2).toInt() }.toSet().size >= 4, "different heights")
        for (a in all) {
            assertTrue(
                SkyVec3(a.position.x, 0f, a.position.z).length > SkyWorldLayout.SQUARE_RADIUS + a.radius + 0.3f,
                "${a.island} clear of the square",
            )
            for (b in all) {
                if (a.island == b.island) continue
                assertTrue(a.position.distanceTo(b.position) > a.radius + b.radius + 0.5f, "${a.island} vs ${b.island}")
            }
        }
        assertEquals(5, all.map { it.bobPhase }.toSet().size, "they do not bob in step")
    }

    @Test
    fun eachIslandHasABridgeFromTheSquare() {
        val bridges = SkyWorldLayout.bridges
        assertEquals(SkyIsland.entries.toSet(), bridges.map { it.island }.toSet())
        for (bridge in bridges) {
            assertTrue(SkyVec3(bridge.start.x, 0f, bridge.start.z).length < SkyWorldLayout.SQUARE_RADIUS + 0.01f)
            near(SkyWorldLayout.placement(bridge.island).position.y, bridge.end.y, 0.001f)
            assertTrue(bridge.start.distanceTo(bridge.end) > 0.5f)
        }
    }

    @Test
    fun cameraLooksAtEachIslandFromADistinctPlace() {
        val positions = mutableSetOf<SkyVec3>()
        for (island in SkyIsland.entries) {
            val shot = SkyCameraPlan.shot(island)
            positions += shot.position
            val placement = SkyWorldLayout.placement(island)
            assertTrue(shot.target.distanceTo(placement.position) < 1.5f)
            assertTrue(shot.position.distanceTo(shot.target) > 6f)
            assertTrue(shot.position.distanceTo(shot.target) < 12f)
        }
        assertEquals(5, positions.size)
    }

    @Test
    fun bridgeDecksStayLevelAndArchUpwards() {
        for (bridge in SkyWorldLayout.bridges) {
            val axes = bridge.axes
            near(0f, axes.side.y, 1e-5f, "${bridge.island}: the deck does not roll")
            assertTrue(axes.up.y > 0.5f, "${bridge.island}: the arch bows upwards")
            near(1f, axes.along.length, 1e-4f)
            near(1f, axes.up.length, 1e-4f)
            near(0f, axes.along.dot(axes.up), 1e-4f)
            near(0f, axes.along.cross(axes.up).distanceTo(axes.side), 1e-4f, "a rotation, not a mirror")
        }
    }

    @Test
    fun aFocusedIslandSitsBetweenTheTopBarAndTheCard() {
        for (island in SkyIsland.entries) {
            val placement = SkyWorldLayout.placement(island)
            val shot = SkyCameraPlan.shot(island)
            val ground = assertNotNull(shot.project(placement.position, 0.46f))
            assertTrue(ground.y > 0.1f, "$island is in the upper half")
            // The tallest thing on an island (1.66 m), on the chosen island (drawn 1.1 times bigger) as it bobs.
            val above = assertNotNull(shot.project(placement.position + SkyVec3(0f, 1.66f * 1.1f + 0.09f, 0f), 0.46f))
            assertTrue(above.y < 0.64f, "$island: its sun, cloud or arch stays clear of the top bar")
        }
    }

    @Test
    fun cameraBlendStartsAndEndsExactlyAndNeverOvershoots() {
        val a = SkyCameraPlan.overview
        val b = SkyCameraPlan.shot(SkyIsland.STORM)
        assertEquals(a, SkyCameraPlan.blend(a, b, 0f))
        assertEquals(b, SkyCameraPlan.blend(a, b, 1f))
        assertEquals(b, SkyCameraPlan.blend(a, b, 5f), "clamped")
        var last = a.position.distanceTo(a.position)
        for (step in 1..20) {
            val distance = a.position.distanceTo(SkyCameraPlan.blend(a, b, step / 20f).position)
            assertTrue(distance >= last)
            last = distance
        }
        assertEquals(0.0, SkyCameraPlan.duration(reduceMotion = true), "reduced motion cuts instead of flying")
        assertTrue(SkyCameraPlan.duration(reduceMotion = false) > 0.5)
    }

    @Test
    fun overviewShowsEveryIslandOnATallPhoneScreen() {
        for (aspect in listOf(0.46f, 0.56f, 0.75f)) {
            for (placement in SkyWorldLayout.placements) {
                val p = assertNotNull(SkyCameraPlan.overview.project(placement.position, aspect))
                val reach = placement.radius * p.size
                assertTrue(abs(p.x) + reach / aspect < 0.95f, "${placement.island} fits sideways at $aspect")
                assertTrue(p.y - reach > -0.55f, "${placement.island} is above the island list")
                assertTrue(p.y + reach < 0.85f, "${placement.island} is below the top bar")
                assertTrue(reach > 0.09f, "${placement.island} is big enough to tap")
            }
        }
        val pofuduk = assertNotNull(SkyCameraPlan.overview.project(SkyVec3(0f, 0.9f, 0f), 0.46f))
        assertTrue(pofuduk.size * 0.5f * 1.8f > 0.1f, "Pofuduk, a little bigger in the square, stays the centre of it")
    }

    @Test
    fun focusedIslandSitsInTheUpperHalfAboveTheCard() {
        for (placement in SkyWorldLayout.placements) {
            val shot = SkyCameraPlan.shot(placement.island)
            val p = assertNotNull(shot.project(placement.position, 0.46f))
            assertTrue(p.y > 0.1f, "${placement.island} above the card")
            assertTrue(p.y + placement.radius * p.size < 0.85f)
            assertTrue(abs(p.x) + placement.radius * p.size / 0.46f < 0.95f)
            assertTrue(placement.radius * p.size > 0.25f, "close enough to feel like arriving")
        }
        assertNull(SkyCameraPlan.overview.project(SkyVec3(0f, 3f, 40f), 0.46f), "behind the camera")
    }
}
