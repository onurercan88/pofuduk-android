package com.pofuduk.core.skyworld

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Pofuduk's flights between the square and the islands, and the little weather over each island. */
class SkyWorldMotionTest {
    /** A tall phone screen. */
    private val aspect = 390f / 844f

    @Test
    fun onEveryIslandHeIsInViewAboveTheIslandCard() {
        for (island in SkyIsland.entries) {
            val stand = SkyFlight.stand(island)
            val seen = assertNotNull(SkyCameraPlan.shot(island).project(stand.position, aspect), "$island")
            assertTrue(abs(seen.x) < 0.75f, "$island is not cut off at the side")
            assertTrue(seen.y > 0.1f, "$island: the card covers the lower half")
            assertTrue(seen.y < 0.65f, "$island: the top bar covers the top")
        }
    }

    @Test
    fun onEveryIslandHisShadowLiesOnTheDomedTop() {
        assertEquals(SkyVec3(0f, 1f, 0f), SkyFlight.square.up)
        for (island in SkyIsland.entries) {
            val placement = SkyWorldLayout.placement(island)
            val stand = SkyFlight.stand(island)
            val feet = stand.position - SkyVec3(0f, SkyFlight.SHADOW_DROP * stand.scale, 0f) - placement.position
            // On the squashed ball x²+z²+(y/dome)² = r², a hair above it so the flat shadow shows.
            val y = (feet.y - 0.01f) / SkyWorldLayout.ISLAND_DOME
            assertEquals(placement.radius, sqrt(feet.x * feet.x + y * y + feet.z * feet.z), 0.001f, "$island")
            assertEquals(1f, stand.up.distanceTo(SkyVec3(0f, 0f, 0f)), 0.001f, "$island")
            assertTrue(stand.up.z > 0, "$island: the front of the dome leans towards the camera")
            assertTrue(stand.up.y > 0.9f, "$island: a gentle slope")
        }
    }

    @Test
    fun aFlightStartsAndEndsWhereItShouldAndRisesInBetween() {
        val from = SkyFlight.stand(null)
        val to = SkyFlight.stand(SkyIsland.STORM)
        assertEquals(from, SkyFlight.point(from, to, 0f))
        val end = SkyFlight.point(from, to, 1f)
        assertEquals(0f, end.position.distanceTo(to.position), 0.001f)
        assertEquals(to.scale, end.scale, 0.001f)
        val middle = SkyFlight.point(from, to, 0.5f)
        assertTrue(middle.position.y > (from.position.y + to.position.y) / 2 + 0.3f, "an arc, not a straight line")
        assertEquals(0.0, SkyFlight.duration(reduceMotion = true))
        assertEquals(SkyFlight.square, SkyFlight.stand(null))
    }

    @Test
    fun theWeatherStaysOverItsIslandAndNeedsNoMemory() {
        for (island in SkyIsland.entries) {
            val kind = SkyIslandWeather.kind(island)
            val radius = SkyWorldLayout.placement(island).radius
            for (index in 0 until SkyIslandWeather.count(kind)) {
                for (step in 0 until 120) {
                    val p = SkyIslandWeather.particle(kind, index, step * 0.17, radius)
                    assertTrue(sqrt(p.offset.x * p.offset.x + p.offset.z * p.offset.z) <= radius * 1.1f)
                    assertTrue(p.offset.y in (radius * 0.2f)..(radius * 0.24f + 1.5f), "$kind ${p.offset.y}")
                    assertTrue(p.size in 0f..1f)
                }
                assertEquals(
                    SkyIslandWeather.particle(kind, index, 4.2, radius),
                    SkyIslandWeather.particle(kind, index, 4.2, radius),
                )
            }
        }
    }

    @Test
    fun rainAndSnowFallBehindTheNameSigns() {
        // The signs stand at z = 0 and the drops cross their height.
        for ((kind, reach) in listOf(SkyIslandWeather.Kind.RAIN to 0.011f, SkyIslandWeather.Kind.SNOW to 0.042f)) {
            for (index in 0 until SkyIslandWeather.count(kind)) {
                for (step in 0 until 40) {
                    val p = SkyIslandWeather.particle(kind, index, step * 0.17, 1.2f)
                    assertTrue(p.offset.z + reach < 0, "$kind $index")
                }
            }
        }
    }

    @Test
    fun rainFalls() {
        // A drop goes down until it starts again at the top.
        var falls = 0
        for (step in 0 until 20) {
            val a = SkyIslandWeather.particle(SkyIslandWeather.Kind.RAIN, 3, step * 0.05, 1.2f)
            val b = SkyIslandWeather.particle(SkyIslandWeather.Kind.RAIN, 3, step * 0.05 + 0.05, 1.2f)
            if (b.offset.y < a.offset.y) falls += 1
        }
        assertTrue(falls >= 18)
    }

    @Test
    fun theBoltsOnlyBlinkShortly() {
        val samples = (0 until 3600).map { SkyIslandWeather.boltsShow(it * 0.001) }
        assertEquals(0.3 / 3.6, samples.count { !it } / 3600.0, 0.01)
        assertTrue(SkyIslandWeather.boltsShow(0.0))
    }
}
