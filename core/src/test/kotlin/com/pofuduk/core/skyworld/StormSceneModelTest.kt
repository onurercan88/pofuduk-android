package com.pofuduk.core.skyworld

import com.pofuduk.core.model.CharacterMood
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class StormSceneModelTest {
    private val screens = listOf(375.0 to 667.0, 390.0 to 844.0, 430.0 to 932.0)

    private data class Seen(val x: Double, val y: Double)

    /** What the 3D camera sees of a placed point, worked out by the independent camera maths of the world. */
    private fun onScreen(point: SkyVec3, width: Double, height: Double): Seen? {
        val shot = SkyCameraShot(SkyVec3(0f, 0f, 0f), SkyVec3(0f, 0f, -1f), StormSceneMapping.VERTICAL_FIELD_OF_VIEW.toFloat())
        val seen = shot.project(point, (width / height).toFloat()) ?: return null
        return Seen((seen.x.toDouble() + 1) / 2 * width, (1 - seen.y.toDouble()) / 2 * height)
    }

    @Test
    fun thingsInTheSceneAppearExactlyWhereTheFlatDrawingHasThem() {
        for ((width, height) in screens) {
            val field = StormFieldProjection(width, height)
            val focal = StormSceneMapping.focalLength(StormSceneMapping.VERTICAL_FIELD_OF_VIEW, height)
            val mapping = StormSceneMapping(field, focal)
            for (x in listOf(-1.0, -0.4, 0.0, 0.55, 1.0)) {
                for (depth in listOf(0.0, 0.25, 0.6, 1.0)) {
                    for (bias in listOf(0.0, StormSceneMapping.FORWARD_BIAS)) {
                        val wanted = field.point(x, depth)
                        val placed = mapping.place(wanted.x, wanted.y, mapping.viewDepth(depth), bias)
                        val seen = onScreen(placed.position, width, height)
                        assertNotNull(seen, "behind the camera")
                        assertEquals(wanted.x, seen.x, 0.5, "$width x $x depth $depth")
                        assertEquals(wanted.y, seen.y, 0.5, "$width x $x depth $depth")
                    }
                }
            }
        }
    }

    /** Straight lanes: a field position keeps the same place across at every depth, and a length the same size. */
    @Test
    fun lanesStayStraightAndSizesStayTheSame() {
        val field = StormFieldProjection(390.0, 844.0)
        val focal = StormSceneMapping.focalLength(40.0, 844.0)
        val mapping = StormSceneMapping(field, focal)
        for (depth in listOf(0.0, 0.5, 1.0)) {
            val at = field.point(0.5, depth)
            val viewDepth = mapping.viewDepth(depth)
            val placed = mapping.place(at.x, at.y, viewDepth)
            assertEquals(0.5 * StormSceneMapping.METRES_PER_LANE_UNIT, placed.position.x.toDouble(), 1e-4)
            val size = mapping.metres(field.length(0.2, depth), viewDepth)
            assertEquals(0.2 * StormSceneMapping.METRES_PER_LANE_UNIT, size.toDouble(), 1e-4)
        }
    }

    @Test
    fun the3DPofudukIsAsWideAsTheRulesSay() {
        val halfWidth = PofudukCloudShape.bodyMesh().positions.maxOf { abs(it.x) }
        assertEquals(0.27, halfWidth.toDouble() / StormSceneMapping.METRES_PER_LANE_UNIT, 0.01)
    }

    @Test
    fun theStormCloudMeshIsAsWideAsTheSceneScalesItBy() {
        val mesh = CloudMeshBuilder.build(
            PofudukCloudShape.stormCloudBlobs, PofudukCloudShape.STORM_CLOUD_SMOOTHNESS, rings = 24, segments = 48,
        )
        assertEquals(0.54f, mesh.positions.maxOf { abs(it.x) }, 0.02f)
        assertNotNull(PofudukCloudShape.stormFrontZ(0.14f, 0.02f))
        assertNotNull(PofudukCloudShape.stormFrontZ(0f, -0.1f))
    }

    @Test
    fun whateverCanTouchHimIsDrawnOnHisLineWhereTheRulesHaveIt() {
        for (difficulty in SkyDifficulty.entries) {
            for (seed in 1L..6L) {
                val engine = StormEscapeEngine(StormEscapeTuning.make(difficulty), seed)
                while (engine.outcome == null) {
                    engine.advance(1.0 / 30)
                    val drawn = engine.drawnObjects
                    for (hazard in engine.plan.hazards) {
                        if (!hazard.isTouching(engine.elapsed)) continue
                        val kinds = listOf(StormDrawn.Kind.HAIL, StormDrawn.Kind.STORM_CLOUD, StormDrawn.Kind.LIGHTNING)
                        val thing = drawn.firstOrNull { it.key.id == hazard.id && it.kind in kinds }
                        assertNotNull(thing, "$difficulty $seed: a hazard that can touch him is not drawn")
                        assertEquals(0.0, thing.depth, 1e-9)
                        assertEquals(hazard.xPosition(engine.elapsed), thing.x, 1e-9)
                        assertEquals(1.0, thing.fade)
                    }
                }
            }
        }
    }

    @Test
    fun thereIsAlwaysRoomForEverythingOnScreen() {
        for (difficulty in SkyDifficulty.entries) {
            for (easy in listOf(false, true)) {
                for (seed in 1L..20L) {
                    val engine = StormEscapeEngine(StormEscapeTuning.make(difficulty, easy), seed)
                    while (engine.outcome == null) {
                        engine.advance(0.1)
                        val drawn = engine.drawnObjects
                        for (kind in StormDrawn.Kind.entries) {
                            assertTrue(drawn.count { it.kind == kind } <= StormLook.capacity(kind), "$difficulty $seed $kind")
                        }
                        assertEquals(drawn.size, drawn.map { it.key }.toSet().size, "keys are unique")
                    }
                }
            }
        }
    }

    @Test
    fun theShowcaseHasOneOfEverythingAndNothingHitsHim() {
        for (difficulty in SkyDifficulty.entries) {
            val engine = StormEscapeEngine(StormEscapePlan.showcase(StormEscapeTuning.make(difficulty)))
            engine.advance(StormEscapePlan.SHOWCASE_TIME)
            val drawn = engine.drawnObjects
            assertEquals(StormDrawn.Kind.entries.toSet(), drawn.map { it.kind }.toSet(), "$difficulty")
            assertTrue(drawn.any { it.kind == StormDrawn.Kind.LIGHTNING && it.phase == StormHazardView.Phase.WARNING }, "$difficulty")
            assertTrue(drawn.any { it.kind == StormDrawn.Kind.LIGHTNING && it.phase == StormHazardView.Phase.ACTIVE }, "$difficulty")
            assertEquals(0, engine.hits, "$difficulty")
            assertTrue(engine.hasShield, "$difficulty")
            assertTrue(engine.isProtected, "$difficulty")
            assertNotEquals(0.0, engine.activeWind, "$difficulty")
        }
    }

    @Test
    fun posesKeepHimOnHisSpot() {
        assertEquals(PofudukAnimation.FLOATING, StormLook.pose(CharacterMood.IDLE, dazed = false))
        assertEquals(PofudukAnimation.HAPPY, StormLook.pose(CharacterMood.CELEBRATING, dazed = false))
        assertEquals(PofudukAnimation.SURPRISED, StormLook.pose(CharacterMood.HAPPY, dazed = true))
        for (mood in CharacterMood.entries) {
            assertTrue(
                StormLook.pose(mood, dazed = false) in
                    listOf(PofudukAnimation.FLOATING, PofudukAnimation.HAPPY, PofudukAnimation.SURPRISED),
            )
        }
    }

    @Test
    fun theBoltEndsOnItsSpotAndTheWindRunsItsWay() {
        val bolt = StormLook.boltPoints()
        assertEquals(0.0, bolt.first().t)
        assertEquals(1.0, bolt.last().t)
        assertEquals(0.0, bolt.last().x)
        val early = StormLook.windStreak(0, 0.1, 1.0, still = false)
        val later = StormLook.windStreak(0, 0.3, 1.0, still = false)
        assertTrue(later.x > early.x)
        assertTrue(StormLook.windStreak(0, 0.3, -1.0, still = false).x < StormLook.windStreak(0, 0.1, -1.0, still = false).x)
        assertEquals(StormLook.windStreak(2, 0.1, 1.0, still = true).x, StormLook.windStreak(2, 7.0, 1.0, still = true).x)
    }
}
