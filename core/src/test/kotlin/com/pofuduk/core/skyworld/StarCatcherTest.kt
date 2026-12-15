package com.pofuduk.core.skyworld

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StarCatcherTest {
    private val step = StarCatcherEngine.TICK

    /** A round with exactly what a test puts into it. */
    private fun engine(
        difficulty: SkyDifficulty = SkyDifficulty.ADVENTURE,
        hazards: List<StarHazard> = emptyList(),
        pickups: List<StarPickup> = emptyList(),
        winds: List<StarGust> = emptyList(),
    ) = StarCatcherEngine(StarCatcherPlan(StarCatcherTuning.make(difficulty), hazards, pickups, winds, rows = emptyList()))

    private fun balloon(id: Int, arrival: Double, x: Double = 0.0) =
        StarHazard(id, StarHazardKind.BALLOON, arrival, x, swing = 0.0, period = 4.0, phase = 0.0)

    private fun pickup(id: Int, kind: StarPickupKind, arrival: Double, x: Double = 0.0) = StarPickup(id, kind, arrival, x)

    // Plan

    @Test
    fun plansAreRepeatableForASeedAndDifferAcrossSeeds() {
        val tuning = StarCatcherTuning.make(SkyDifficulty.ADVENTURE)
        assertEquals(StarCatcherPlanner.make(tuning, 5), StarCatcherPlanner.make(tuning, 5))
        assertNotEquals(StarCatcherPlanner.make(tuning, 5), StarCatcherPlanner.make(tuning, 6))
    }

    @Test
    fun difficultyShapesTheFlight() {
        val easy = StarCatcherTuning.make(SkyDifficulty.EASY)
        val adventure = StarCatcherTuning.make(SkyDifficulty.ADVENTURE)
        val master = StarCatcherTuning.make(SkyDifficulty.MASTER)
        assertNull(easy.lives)
        assertEquals(3, adventure.lives)
        assertEquals(3, master.lives)
        assertTrue(easy.fallSpeed < adventure.fallSpeed)
        assertTrue(adventure.fallSpeed < master.fallSpeed)
        assertTrue(easy.duration > master.duration, "the time goes with the mode")
        assertEquals(0.0, easy.windChance, "no gusts in Rahat Keşif")
        assertTrue(easy.assist)
        assertFalse(adventure.assist)
        assertTrue(StarCatcherTuning.make(SkyDifficulty.ADVENTURE, easyControls = true).assist, "the player's own easy-control switch")
        for (tuning in listOf(easy, adventure, master)) assertTrue(tuning.windPush < tuning.playerSpeed * 0.5)
        val hazards = listOf(easy, adventure, master).map { StarCatcherPlanner.make(it, 3).hazards.size }
        assertTrue(hazards[0] < hazards[2], "the master flight has more to dodge")
    }

    @Test
    fun plansHoldEveryKindAndPlentyOfStarsOverManySeeds() {
        val hazards = mutableSetOf<StarHazardKind>()
        val pickups = mutableSetOf<StarPickupKind>()
        for (seed in 1L..30L) {
            val plan = StarCatcherPlanner.make(StarCatcherTuning.make(SkyDifficulty.ADVENTURE), seed)
            assertTrue(plan.rows.size > 10)
            assertTrue(plan.starCount > 30)
            assertTrue(plan.pickups.all { abs(it.x) <= StarCatcherEngine.X_LIMIT })
            hazards += plan.hazards.map { it.kind }
            pickups += plan.pickups.map { it.kind }
        }
        assertEquals(StarHazardKind.entries.toSet(), hazards)
        assertEquals(StarPickupKind.entries.toSet(), pickups)
    }

    // Fairness

    /**
     * A player who holds one height, knows only the open gap and reacts late: he turns to the next gap only after the
     * row before has drifted past him plus the planner's reaction allowance. Even so, nothing may touch him.
     */
    private fun lateBotRun(difficulty: SkyDifficulty, seed: Long, height: Double): StarCatcherEngine {
        val engine = StarCatcherEngine(StarCatcherTuning.make(difficulty), seed)
        val rows = engine.plan.rows
        val tuning = engine.tuning
        val passage = StarCatcherPlanner.passage(tuning)
        // When a row is level with this player.
        fun level(row: StarRow): Double = row.time - (height - StarCatcherEngine.REFERENCE_Y) / tuning.fallSpeed
        var next = 0
        var target = 0.0
        while (engine.outcome == null) {
            if (next < rows.size) {
                val start = if (next == 0) StarCatcherPlanner.REACTION else level(rows[next - 1]) + passage / 2 + StarCatcherPlanner.REACTION
                if (engine.elapsed >= start) target = rows[next].safeX
                if (engine.elapsed > level(rows[next]) + passage / 2) next += 1
            }
            engine.steer(target, height)
            engine.advance(step)
        }
        return engine
    }

    @Test
    fun aLateReactingPlayerIsNeverHitOnAnyDifficultyAtAnyHeight() {
        for (difficulty in SkyDifficulty.entries) {
            for (height in listOf(0.2, 0.6, 1.1, 1.6)) {
                for (seed in 1L..6L) {
                    val engine = lateBotRun(difficulty, seed, height)
                    assertEquals(0, engine.hits, "$difficulty height $height seed $seed")
                    assertEquals(StarCatcherOutcome.COMPLETED, engine.outcome, "$difficulty height $height seed $seed")
                }
            }
        }
    }

    @Test
    fun theOpenGapIsNeverWithinTheSwingOfAHazard() {
        for (difficulty in SkyDifficulty.entries) {
            for (seed in 1L..20L) {
                val plan = StarCatcherPlanner.make(StarCatcherTuning.make(difficulty), seed)
                for (hazard in plan.hazards) {
                    val row = plan.rows.first { it.time == hazard.arrival }
                    assertTrue(
                        abs(hazard.x - row.safeX) - hazard.swing > hazard.radius + plan.tuning.hitRadius,
                        "$difficulty $seed",
                    )
                }
            }
        }
    }

    @Test
    fun gapsNeverLieFartherApartThanPofudukCanFlyInTime() {
        for (difficulty in SkyDifficulty.entries) {
            val plan = StarCatcherPlanner.make(StarCatcherTuning.make(difficulty), 11)
            for ((a, b) in plan.rows.zip(plan.rows.drop(1))) {
                val seconds = b.time - a.time - StarCatcherPlanner.passage(plan.tuning) - StarCatcherPlanner.REACTION
                assertTrue(seconds > 0, "$difficulty: time left to fly")
                assertTrue(abs(b.safeX - a.safeX) <= plan.tuning.playerSpeed * seconds + 1e-9)
            }
            assertTrue(plan.winds.all { abs(it.push) < plan.tuning.playerSpeed })
        }
    }

    /** The trails are worth following: a player who just heads for the next star can reach gold, and one who never moves cannot. */
    @Test
    fun followingTheStarsIsEnoughForGold() {
        for (difficulty in SkyDifficulty.entries) {
            val follower = StarCatcherEngine(StarCatcherTuning.make(difficulty), 4)
            while (follower.outcome == null) {
                val next = follower.plan.pickups.firstOrNull { follower.height(it.arrival) > follower.playerY - 0.1 }
                follower.steer(next?.x ?: 0.0, StarCatcherEngine.REFERENCE_Y)
                follower.advance(1.0 / 30)
            }
            assertEquals(SkyTier.GOLD, follower.result(difficulty)?.tier, "$difficulty")

            val idle = StarCatcherEngine(StarCatcherTuning.make(difficulty), 4)
            idle.advance(70.0)
            assertTrue((idle.result(difficulty)?.tier ?: SkyTier.NONE) < SkyTier.SILVER, "$difficulty")
        }
    }

    // Lives and easy mode

    @Test
    fun rahatKesifCannotBeLostEvenStandingStill() {
        for (seed in 1L..6L) {
            val engine = StarCatcherEngine(StarCatcherTuning.make(SkyDifficulty.EASY), seed)
            engine.advance(61.0)
            assertEquals(StarCatcherOutcome.COMPLETED, engine.outcome)
            assertNull(engine.lives)
        }
    }

    @Test
    fun aHitCostsOneLifeAndTheGraceTimeSwallowsTheNext() {
        val game = engine(hazards = listOf(balloon(1, 1.0), balloon(2, 1.5)))
        game.advance(3.0)
        assertEquals(2, game.lives)
        assertEquals(1, game.hits)
        assertEquals(listOf<StarEvent>(StarEvent.Hit(livesLeft = 2)), game.drainEvents())
    }

    @Test
    fun threeHitsEndTheFlightWithoutCompletingIt() {
        val game = engine(hazards = listOf(balloon(1, 1.0), balloon(2, 4.0), balloon(3, 7.0)))
        game.advance(10.0)
        assertEquals(StarCatcherOutcome.OUT_OF_LIVES, game.outcome)
        assertEquals(0, game.lives)
        val result = assertNotNull(game.result(SkyDifficulty.ADVENTURE))
        assertFalse(result.completed)
        assertEquals(SkyTier.NONE, result.tier)
        val frozen = game.elapsed
        game.advance(5.0)
        assertEquals(frozen, game.elapsed, "nothing moves after the end")
    }

    @Test
    fun easyControlsShrinkTheHitAreaAndReachFurtherForStars() {
        val normal = StarCatcherTuning.make(SkyDifficulty.ADVENTURE)
        val easy = StarCatcherTuning.make(SkyDifficulty.ADVENTURE, easyControls = true)
        assertTrue(easy.hitRadius < normal.hitRadius)
        assertTrue(easy.pickupReach > normal.pickupReach)
    }

    // Collecting

    @Test
    fun starsSunsAndTheRainbowAddUp() {
        val game = engine(
            pickups = listOf(
                pickup(1, StarPickupKind.STAR, 1.0), pickup(2, StarPickupKind.SUN, 2.0), pickup(3, StarPickupKind.RAINBOW, 3.0),
                pickup(4, StarPickupKind.STAR, 4.0), pickup(5, StarPickupKind.STAR, 11.0),
            ),
        )
        game.advance(3.5)
        assertTrue(game.isRainbowTime)
        game.advance(9.0)
        assertFalse(game.isRainbowTime, "the rainbow fades")
        assertEquals(3, game.stars)
        assertEquals(1, game.suns)
        assertEquals(10 + 25 + 20 + 20 + 10, game.score, "only the star under the rainbow counts double")
        assertEquals(
            listOf(
                StarEvent.StarCollected, StarEvent.SunCollected, StarEvent.RainbowStarted, StarEvent.StarCollected,
                StarEvent.StarCollected,
            ),
            game.drainEvents(),
        )
    }

    @Test
    fun aStarFarFromPofudukIsLeftBehind() {
        val game = engine(pickups = listOf(pickup(1, StarPickupKind.STAR, 1.0, x = 0.7)))
        game.advance(4.0)
        assertEquals(0, game.stars)
    }

    @Test
    fun flyingUpReachesAStarSooner() {
        val game = engine(pickups = listOf(pickup(1, StarPickupKind.STAR, 3.0)))
        game.steer(0.0, StarCatcherEngine.Y_RANGE.endInclusive)
        game.advance(1.9) // it would reach the starting height only at 3 s
        assertEquals(1, game.stars)
    }

    // Steering and time

    @Test
    fun steeringIsLimitedBySpeedAndStaysInTheSky() {
        val game = engine()
        game.steer(9.0, 9.0)
        assertEquals(StarCatcherEngine.X_LIMIT, game.targetX)
        assertEquals(StarCatcherEngine.Y_RANGE.endInclusive, game.targetY)
        game.advance(0.1)
        assertEquals(game.tuning.playerSpeed * 0.1, game.playerX, 1e-6)
        game.advance(2.0)
        assertEquals(StarCatcherEngine.X_LIMIT, game.playerX, 1e-6)
        game.nudge(-1, -1)
        assertEquals(StarCatcherEngine.X_LIMIT - 0.45, game.targetX, 1e-9)
        assertEquals(StarCatcherEngine.Y_RANGE.endInclusive - 0.45, game.targetY, 1e-9)
    }

    @Test
    fun aGustSlowsTheFlightAgainstItButNeverStopsIt() {
        val game = engine(winds = listOf(StarGust(1, 0.0, 5.0, -0.6)))
        game.steer(0.6, 0.6)
        game.advance(0.2)
        assertTrue(game.playerX > 0)
        assertTrue(game.playerX < game.tuning.playerSpeed * 0.2)
        game.advance(2.0)
        assertEquals(0.6 - StarCatcherEngine.WIND_LEAN, game.playerX, 0.02, "carried a little while it blows")
        game.advance(4.0)
        assertEquals(0.6, game.playerX, 0.02, "and there once it has passed")
    }

    @Test
    fun aGustCarriesAPofudukWhoIsNotSteering() {
        val game = engine(winds = listOf(StarGust(1, 1.0, 2.0, 0.6)))
        game.advance(1.9)
        assertEquals(StarCatcherEngine.WIND_LEAN, game.playerX, 0.02)
        assertEquals(0.0, game.targetX, "the place he is heading for does not move")
        assertEquals(game.targetX, game.dragStartX, "a touch in the gust does not move it")
        game.advance(1.0)
        assertEquals(0.0, game.playerX, 0.01)
    }

    @Test
    fun aTouchAgainstTheEdgeInAGustDoesNotMoveWhereHeIsHeading() {
        val game = engine(winds = listOf(StarGust(1, 1.0, 4.0, 0.6)))
        game.steer(StarCatcherEngine.X_LIMIT, 0.6)
        game.advance(2.0)
        assertEquals(StarCatcherEngine.X_LIMIT, game.playerX, 0.01)
        assertEquals(StarCatcherEngine.X_LIMIT, game.dragStartX)
    }

    @Test
    fun onALongerWayADragCountsFromWhereHeIs() {
        val game = engine()
        game.steer(0.7, 0.6)
        game.advance(0.1)
        assertEquals(game.playerX, game.dragStartX)
        assertTrue(game.playerX < 0.6)
    }

    @Test
    fun aGustDoesNotPushHimAsideWhileAnObstacleIsLevelWithHim() {
        val game = engine(hazards = listOf(balloon(1, 3.0, x = 0.6)), winds = listOf(StarGust(2, 2.6, 5.0, 0.6)))
        game.advance(3.0)
        assertEquals(0.0, game.windOffset)
        assertEquals(0.0, game.playerX, 0.01)
        game.advance(1.2)
        assertEquals(StarCatcherEngine.WIND_LEAN, game.playerX, 0.02, "in the clear again it carries him")
    }

    /** The arrows and TalkBack: steer only when the guide says to move ("Burada kal" means leaving him alone). */
    @Test
    fun steeringOnceIntoEachGapIsStillEnoughWhileTheWindBlows() {
        for (difficulty in SkyDifficulty.entries) {
            for (height in listOf(0.2, 0.6, 1.1, 1.6)) {
                for (seed in 1L..25L) {
                    val game = StarCatcherEngine(StarCatcherTuning.make(difficulty), seed)
                    var row = -1
                    while (game.outcome == null) {
                        val advice = game.advice
                        if (advice != null && advice.row != row) {
                            row = advice.row
                            game.steer(if (advice.steer == SkyGuide.Steer.STAY) game.targetX else advice.gapX, height)
                        }
                        game.advance(1.0 / 60)
                    }
                    assertEquals(0, game.hits, "$difficulty height $height seed $seed")
                }
            }
        }
    }

    @Test
    fun timeMovesOnlyThroughAdvanceAndStopsAtTheEnd() {
        val game = engine()
        assertNull(game.result(SkyDifficulty.ADVENTURE))
        assertEquals(50, game.secondsLeft)
        game.advance(0.0)
        assertEquals(0.0, game.elapsed)
        game.advance(80.0)
        assertEquals(StarCatcherOutcome.COMPLETED, game.outcome)
        assertEquals(50.0, game.elapsed, 0.02)
        assertEquals(0, game.secondsLeft)
    }

    @Test
    fun wordsStayLongEnoughToRead() {
        assertEquals(4.0, SkyWorldTexts.captionSeconds(listOf("Kalkanım seni korudu!")))
        assertTrue(SkyWorldTexts.captionSeconds(SkyWorldTexts.stormStart) > 6)
        assertTrue(SkyWorldTexts.captionSeconds(SkyWorldTexts.stormStart) < 8)
    }

    // Result

    @Test
    fun theTierFollowsTheShareOfStarsCollected() {
        val stars = (1..10).map { pickup(it, StarPickupKind.STAR, it.toDouble()) }
        val all = engine(pickups = stars)
        all.advance(60.0)
        assertEquals(SkyTier.GOLD, all.result(SkyDifficulty.ADVENTURE)?.tier)
        assertEquals(100 + 50, all.score, "a flight without a bump earns the bonus")
        assertEquals(10, all.result(SkyDifficulty.ADVENTURE)?.metrics?.starsCollected)

        val none = engine(pickups = stars.map { pickup(it.id, StarPickupKind.STAR, it.arrival, x = 0.8) })
        none.advance(60.0)
        assertEquals(SkyTier.BRONZE, none.result(SkyDifficulty.ADVENTURE)?.tier, "finishing the flight is enough for the badge")
        assertEquals(true, none.result(SkyDifficulty.ADVENTURE)?.completed)

        val half = engine(pickups = stars.map { pickup(it.id, StarPickupKind.STAR, it.arrival, x = if (it.id <= 5) 0.0 else 0.8) })
        half.advance(60.0)
        assertEquals(SkyTier.SILVER, half.result(SkyDifficulty.ADVENTURE)?.tier)
    }

    @Test
    fun theFlightFeedsTheDailyStarTaskAndEarnsTheSunBadge() {
        val game = engine(pickups = (1..5).map { pickup(it, StarPickupKind.STAR, it.toDouble()) })
        game.advance(60.0)
        val applied = SkyRewardEngine.apply(game.result(SkyDifficulty.ADVENTURE)!!, SkyWorldProgress(), "d")
        assertTrue(SkyDailyTask.COLLECT_STARS in applied.outcome.completedTasks)
        assertEquals(listOf(SkyBadge.SUN), applied.outcome.newBadges)
        assertTrue(SkyAccessory.SUNGLASSES in applied.outcome.newAccessories)
    }
}
