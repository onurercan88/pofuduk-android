package com.pofuduk.core.skyworld

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** What moves over the Sky Square: Pofuduk's clips, the bobbing islands, the drifting clouds. */
class SkySquareLifeTest {
    // Pofuduk's clips

    @Test
    fun aClipForAMomentFallsBackToTheRestingOne() {
        val player = PofudukClipPlayer()
        assertEquals(PofudukAnimation.IDLE, player.current)
        player.play(PofudukAnimation.HAPPY, 1.8, time = 10.0)
        player.update(11.7)
        assertEquals(PofudukAnimation.HAPPY, player.current)
        player.update(11.8)
        assertEquals(PofudukAnimation.IDLE, player.current)
    }

    @Test
    fun twoClipsFollowEachOther() {
        val player = PofudukClipPlayer()
        player.play(PofudukAnimation.VICTORY, 2.6, PofudukAnimation.DANCING, 1.8, time = 0.0)
        player.update(2.5)
        assertEquals(PofudukAnimation.VICTORY, player.current)
        player.update(2.6)
        assertEquals(PofudukAnimation.DANCING, player.current)
        // The second clip starts at its own beginning.
        assertEquals(PofudukPoseSampler.pose(PofudukAnimation.DANCING, 0.4), player.pose(3.0))
        player.update(4.4)
        assertEquals(PofudukAnimation.IDLE, player.current)
    }

    @Test
    fun aNewClipDropsWhatShouldHaveFollowed() {
        val player = PofudukClipPlayer()
        player.play(PofudukAnimation.FLYING, 1.4, PofudukAnimation.HAPPY, 1.2, time = 0.0)
        player.play(PofudukAnimation.SURPRISED, 1.8, time = 0.5)
        player.update(2.3)
        assertEquals(PofudukAnimation.IDLE, player.current)
    }

    @Test
    fun theVoiceChangesTheRestingClipWithoutCuttingAnotherOne() {
        val player = PofudukClipPlayer()
        player.rest(PofudukAnimation.TALKING, time = 1.0)
        assertEquals(PofudukAnimation.TALKING, player.current)
        player.play(PofudukAnimation.JUMPING, 1.8, time = 2.0)
        player.rest(PofudukAnimation.IDLE, time = 3.0)
        assertEquals(PofudukAnimation.JUMPING, player.current)
        player.update(3.8)
        assertEquals(PofudukAnimation.IDLE, player.current)
    }

    // The square

    @Test
    fun theIslandsBobGentlyAndNotAllTogether() {
        for (placement in SkyWorldLayout.placements) {
            val heights = (0 until 80).map { SkySquareMotion.bob(placement, it * 0.1) }
            assertTrue(heights.all { abs(it) <= SkySquareMotion.BOB_HEIGHT }, "${placement.island}")
            assertTrue(heights.max() > 0.08f && heights.min() < -0.08f, "${placement.island} goes up and down")
        }
        val together = SkyWorldLayout.placements.map { SkySquareMotion.bob(it, 5.0) }
        assertEquals(together.size, together.toSet().size)
    }

    @Test
    fun theCloudsStartAtTheirPlacesAndStayNearThem() {
        for ((index, cloud) in SkySquareMotion.clouds.withIndex()) {
            assertEquals(cloud.position.x, SkySquareMotion.cloudX(index, 0.0), 0.001f)
            for (step in 0 until 400) assertTrue(abs(SkySquareMotion.cloudX(index, step * 0.5) - cloud.position.x) <= 1.5f)
        }
        for ((index, puff) in SkySquareMotion.puffs.withIndex()) {
            assertEquals(puff.position.x, SkySquareMotion.puffX(index, 0.0), 0.001f)
        }
    }

    @Test
    fun thePuffsCrossTheSkyAndComeBack() {
        for (index in SkySquareMotion.puffs.indices) {
            var turns = 0
            for (step in 0 until 1000) {
                val a = SkySquareMotion.puffX(index, step * 0.1)
                val b = SkySquareMotion.puffX(index, step * 0.1 + 0.1)
                assertTrue(a in -7.5f..7.5f)
                if (b < a) turns += 1
            }
            assertTrue(turns in 1..3, "$index crosses in 38 to 68 seconds")
        }
        assertNotEquals(SkySquareMotion.puffX(0, 0.0), SkySquareMotion.puffX(0, 1.0))
    }

    /** A phone, an unfolded one and a tablet on its side: no puff may vanish or appear in the open sky. */
    @Test
    fun thePuffsTurnRoundOutOfSightOnEveryScreen() {
        for (aspect in listOf(0.45f, 0.83f, 1.6f)) {
            for ((index, puff) in SkySquareMotion.puffs.withIndex()) {
                fun seenAt(x: Float) = assertNotNull(SkyCameraPlan.overview.project(puff.position.copy(x = x), aspect))
                val edge = SkySquareMotion.puffEdge(index, halfWidth = aspect / seenAt(0f).size)
                val reach = SkySquareMotion.CLOUD_REACH * puff.scale
                assertTrue(seenAt(edge - reach).x >= 0.999f, "$index leaves the picture at $aspect")
                assertTrue(seenAt(reach - edge).x <= -0.999f, "$index comes from outside at $aspect")
                if (aspect < 0.5f) assertEquals(7.5f, edge, "as on iOS")
                assertEquals(puff.position.x, SkySquareMotion.puffX(index, 0.0, edge), 0.001f)
                assertTrue((0 until 1000).all { SkySquareMotion.puffX(index, it * 0.3, edge) in -edge..edge })
            }
        }
    }

    @Test
    fun fewerDecorationsAtALowerDensity() {
        assertEquals(16, SkySquareMotion.shown(16, SkyGraphicsQuality.HIGH.effectDensity(false)))
        assertEquals(13, SkySquareMotion.shown(16, SkyGraphicsQuality.AUTOMATIC.effectDensity(false)))
        assertEquals(6, SkySquareMotion.shown(16, SkyGraphicsQuality.AUTOMATIC.effectDensity(true)))
    }
}
