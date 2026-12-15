package com.pofuduk.core.skyworld

import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The crystal's drawn shape and the way the finished one is turned in the hand. */
class SnowflakeGeometryTest {
    private fun points(shapes: List<SnowPolygon>): List<SnowPoint> = shapes.flatten()

    private fun arm(vararg branches: SnowBranch) = SnowArm(branches.toList())

    /** Every point of one set lies on a point of the other (order of the polygons does not matter). */
    private fun assertSamePoints(a: List<SnowPoint>, b: List<SnowPoint>, message: String = "") {
        assertEquals(a.size, b.size, message)
        for (p in a) {
            assertTrue(b.any { hypot(it.x - p.x, it.y - p.y) < 1e-6 }, "$message $p")
        }
    }

    @Test
    fun aCrystalLooksTheSameTurnedBySixtyDegrees() {
        val arms = listOf(
            arm(SnowBranch.SHORT, SnowBranch.LONG),
            arm(SnowBranch.PLATE, SnowBranch.NONE, SnowBranch.SHORT),
            arm(SnowBranch.LONG, SnowBranch.PLATE, SnowBranch.LONG),
        )
        for (a in arms) {
            val shape = points(SnowGeometry.crystal(a))
            assertSamePoints(shape.map { it.turned(60.0) }, shape, a.summary)
        }
    }

    @Test
    fun anArmIsTheSameOnBothSides() {
        val shape = points(SnowGeometry.arm(arm(SnowBranch.LONG, SnowBranch.PLATE, SnowBranch.SHORT)))
        assertSamePoints(shape.map { SnowPoint(-it.x, it.y) }, shape)
    }

    @Test
    fun everyBranchChangesTheDrawing() {
        val plain = points(SnowGeometry.arm(arm(SnowBranch.NONE, SnowBranch.NONE, SnowBranch.NONE)))
        for (ring in 0 until 3) {
            val seen = mutableListOf(plain)
            for (branch in listOf(SnowBranch.SHORT, SnowBranch.LONG, SnowBranch.PLATE)) {
                val branches = MutableList(3) { SnowBranch.NONE }
                branches[ring] = branch
                val shape = points(SnowGeometry.arm(SnowArm(branches)))
                assertFalse(shape in seen, "ring $ring, $branch looks like another one")
                seen += shape
            }
        }
    }

    @Test
    fun turnedRingsOnlyLineUpAfterAWholeSixthOfACircle() {
        val a = arm(SnowBranch.SHORT, SnowBranch.LONG, SnowBranch.PLATE)
        val straight = points(SnowGeometry.crystal(a))
        assertSamePoints(points(SnowGeometry.crystal(a, turns = listOf(SnowGeometry.TURNS_PER_ARM, 0, 0))), straight)
        for (turns in 1 until SnowGeometry.TURNS_PER_ARM) {
            val turned = points(SnowGeometry.crystal(a, turns = listOf(0, turns, 0)))
            assertFalse(turned.all { p -> straight.any { hypot(it.x - p.x, it.y - p.y) < 1e-6 } }, "$turns")
        }
    }

    @Test
    fun theRingsDrawnOneByOneAreTheSameCrystal() {
        val a = arm(SnowBranch.SHORT, SnowBranch.LONG, SnowBranch.PLATE)
        val turns = listOf(1, 0, 3)
        val pieces = SnowGeometry.ringPieces(a, turns)
        assertEquals(3, pieces.size, "one group to a ring")
        assertSamePoints(points(pieces.flatten()), points(SnowGeometry.crystal(a, turns)))
    }

    @Test
    fun aMissingArmLeavesFive() {
        val a = arm(SnowBranch.SHORT, SnowBranch.SHORT)
        val one = SnowGeometry.arm(a).size
        assertEquals(1 + 6 * one, SnowGeometry.crystal(a).size)
        assertEquals(1 + 5 * one, SnowGeometry.crystal(a, missing = 2).size)
    }

    @Test
    fun anArmStaysInsideItsUnit() {
        for (p in points(SnowGeometry.arm(arm(SnowBranch.LONG, SnowBranch.LONG, SnowBranch.PLATE)))) {
            assertTrue(p.x in -0.4..0.4 && p.y in 0.0..1.1, "$p")
        }
    }

    @Test
    fun theArmsPiecesOverlapSoNoHairlineShows() {
        val a = arm(SnowBranch.SHORT, SnowBranch.LONG, SnowBranch.PLATE)
        for (ring in 1 until 3) {
            val inner = SnowGeometry.armPart(a, ring - 1)[0].maxOf { it.y }
            val outer = SnowGeometry.armPart(a, ring)[0].minOf { it.y }
            assertTrue(outer < inner - 0.004, "ring $ring")
        }
    }

    @Test
    fun theArmIsSaidInWords() {
        assertEquals("içte kısa dal, dışta plaka", arm(SnowBranch.SHORT, SnowBranch.PLATE).summary)
        assertEquals(
            "içte dal yok, ortada uzun dal, dışta kısa dal",
            arm(SnowBranch.NONE, SnowBranch.LONG, SnowBranch.SHORT).summary,
        )
        assertEquals(1, arm(SnowBranch.SHORT, SnowBranch.LONG).differences(arm(SnowBranch.SHORT, SnowBranch.PLATE)))
    }

    @Test
    fun thePlateIsTurnedOnlySoFarThatItsFrontStillShows() {
        var pose = SnowPose(yaw = 0.0, pitch = 0.0)
        val front = pose.project(SnowPoint(0.5, 0.25), front = true)
        val back = pose.project(SnowPoint(0.5, 0.25), front = false)
        assertEquals(0.5, front.point.x, 1e-9)
        assertEquals(0.25, front.point.y, 1e-9)
        assertTrue(front.depth > back.depth)
        pose = pose.turned(yawBy = 500.0, pitchBy = -500.0)
        assertEquals(SnowPose.MAX_YAW, pose.yaw)
        assertEquals(-SnowPose.MAX_PITCH, pose.pitch)
        var yaw = -70.0
        while (yaw <= 70.0) {
            var pitch = -60.0
            while (pitch <= 60.0) {
                val p = SnowPose(yaw, pitch)
                assertTrue(
                    p.project(SnowPoint(0.0, 0.0), front = true).depth > p.project(SnowPoint(0.0, 0.0), front = false).depth,
                    "$yaw $pitch",
                )
                pitch += 30.0
            }
            yaw += 35.0
        }
    }
}
