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

class StormEscapeTest {
    private val step = StormEscapeEngine.TICK

    // Plan

    @Test
    fun plansAreRepeatableForASeedAndDifferAcrossSeeds() {
        val tuning = StormEscapeTuning.make(SkyDifficulty.ADVENTURE)
        assertEquals(StormEscapePlanner.make(tuning, 5), StormEscapePlanner.make(tuning, 5))
        assertNotEquals(StormEscapePlanner.make(tuning, 5), StormEscapePlanner.make(tuning, 6))
    }

    @Test
    fun difficultyShapesTheRound() {
        val easy = StormEscapeTuning.make(SkyDifficulty.EASY)
        val adventure = StormEscapeTuning.make(SkyDifficulty.ADVENTURE)
        val master = StormEscapeTuning.make(SkyDifficulty.MASTER)
        assertNull(easy.lives)
        assertEquals(3, adventure.lives)
        assertEquals(3, master.lives)
        assertTrue(easy.approachTime > adventure.approachTime)
        assertTrue(adventure.approachTime > master.approachTime)
        assertTrue(easy.lightningWarning > master.lightningWarning)
        assertEquals(0.0, easy.windChance, "no gusts in Rahat Keşif")
        assertTrue(easy.assist)
        assertTrue(StormEscapeTuning.make(SkyDifficulty.ADVENTURE, easyControls = true).assist, "the player's own easy-control switch")
        assertFalse(adventure.assist)
        for (tuning in listOf(easy, adventure, master)) assertTrue(tuning.windPush < tuning.playerSpeed * 0.5)
        val planCounts = listOf(easy, adventure, master).map { StormEscapePlanner.make(it, 3).hazards.size }
        assertTrue(planCounts[0] < planCounts[2], "the master round has more to dodge")
    }

    @Test
    fun everyPlanHasObjectsOfEveryKindOverManySeeds() {
        val kinds = mutableSetOf<StormHazardKind>()
        val pickups = mutableSetOf<StormPickupKind>()
        for (seed in 1L..30L) {
            val plan = StormEscapePlanner.make(StormEscapeTuning.make(SkyDifficulty.ADVENTURE), seed)
            assertFalse(plan.waves.isEmpty())
            kinds += plan.hazards.map { it.kind }
            pickups += plan.pickups.map { it.kind }
        }
        assertEquals(setOf(StormHazardKind.LIGHTNING, StormHazardKind.HAIL, StormHazardKind.STORM_CLOUD), kinds)
        assertEquals(setOf(StormPickupKind.STAR, StormPickupKind.SUN, StormPickupKind.SHIELD, StormPickupKind.ENERGY), pickups)
    }

    @Test
    fun theValleyGetsBusierAsHeFliesOn() {
        for (difficulty in SkyDifficulty.entries) {
            var early = 0
            var late = 0
            for (seed in 1L..30L) {
                val plan = StormEscapePlanner.make(StormEscapeTuning.make(difficulty), seed)
                val third = plan.tuning.duration / 3
                early += plan.hazards.count { it.arrival < third }
                late += plan.hazards.count { it.arrival >= 2 * third }
                assertTrue(plan.winds.all { it.start > plan.tuning.firstWave }, "$difficulty $seed")
            }
            assertTrue(late.toDouble() > early.toDouble() * 1.2, "$difficulty")
        }
    }

    // Fairness

    /**
     * A player who knows nothing in advance beyond the open gap, and reacts late: only after the previous row has
     * passed plus the planner's reaction allowance. Even so, nothing may touch him.
     */
    private fun lateBotRun(difficulty: SkyDifficulty, seed: Long): StormEscapeEngine {
        val engine = StormEscapeEngine(StormEscapeTuning.make(difficulty), seed)
        val waves = engine.plan.waves
        var nextWave = 0
        var target = 0.0
        while (engine.outcome == null) {
            if (nextWave < waves.size) {
                val wave = waves[nextWave]
                val start = if (nextWave == 0) StormEscapePlanner.REACTION
                else waves[nextWave - 1].time + StormEscapePlanner.TAIL + StormEscapePlanner.REACTION
                if (engine.elapsed >= start) target = wave.safeX
                if (engine.elapsed > wave.time + StormEscapePlanner.TAIL) nextWave += 1
            }
            engine.steer(target)
            engine.advance(step)
        }
        return engine
    }

    @Test
    fun aLateReactingPlayerIsNeverHitOnAnyDifficulty() {
        for (difficulty in SkyDifficulty.entries) {
            for (seed in 1L..25L) {
                val engine = lateBotRun(difficulty, seed)
                assertEquals(0, engine.hits, "$difficulty seed $seed")
                assertEquals(StormEscapeOutcome.COMPLETED, engine.outcome, "$difficulty seed $seed")
            }
        }
    }

    @Test
    fun theOpenGapNeverLiesWithinReachOfAHazard() {
        for (difficulty in SkyDifficulty.entries) {
            for (seed in 1L..15L) {
                val plan = StormEscapePlanner.make(StormEscapeTuning.make(difficulty), seed)
                for (hazard in plan.hazards) {
                    val wave = plan.waves.first { it.time == hazard.arrival }
                    val nearest = min(
                        abs(hazard.xPosition(hazard.contactStart) - wave.safeX),
                        abs(hazard.xPosition(hazard.contactEnd) - wave.safeX),
                    )
                    assertTrue(nearest > hazard.halfWidth + plan.tuning.effectiveHalfWidth, "$difficulty $seed")
                }
            }
        }
    }

    @Test
    fun gapsNeverLieFartherApartThanPofudukCanFlyInTime() {
        for (difficulty in SkyDifficulty.entries) {
            val plan = StormEscapePlanner.make(StormEscapeTuning.make(difficulty), 11)
            for ((a, b) in plan.waves.zip(plan.waves.drop(1))) {
                val seconds = b.time - a.time - StormEscapePlanner.TAIL - StormEscapePlanner.REACTION - StormEscapePlanner.LEAD
                assertTrue(seconds > 0, "$difficulty: time left to fly")
                assertTrue(abs(b.safeX - a.safeX) <= plan.tuning.playerSpeed * seconds + 1e-9)
            }
            assertTrue(plan.winds.all { abs(it.push) < plan.tuning.playerSpeed })
        }
    }

    // Lives, shield, easy mode

    @Test
    fun rahatKesifCannotBeLostEvenStandingStill() {
        var bumped = 0
        for (seed in 1L..30L) {
            val engine = StormEscapeEngine(StormEscapeTuning.make(SkyDifficulty.EASY), seed)
            engine.advance(45.0)
            assertEquals(StormEscapeOutcome.COMPLETED, engine.outcome, "seed $seed")
            assertNull(engine.lives)
            assertEquals(true, engine.result(SkyDifficulty.EASY)?.completed, "seed $seed")
            if (engine.hits > 0) bumped += 1
        }
        // The open gaps wander, so one round may leave the middle free; but standing still does get bumped.
        println("standing still in Rahat Keşif: bumped in $bumped of 30 rounds")
        assertTrue(bumped >= 25, "standing still in the middle does get bumped ($bumped of 30)")
    }

    @Test
    fun standingStillInMacerasModeLosesTheThreeLives() {
        val engine = StormEscapeEngine(StormEscapeTuning.make(SkyDifficulty.ADVENTURE), 4)
        engine.advance(60.0)
        assertEquals(StormEscapeOutcome.CAUGHT, engine.outcome)
        assertEquals(0, engine.lives)
        val result = engine.result(SkyDifficulty.ADVENTURE)
        assertEquals(false, result?.completed)
        assertEquals(SkyTier.NONE, result?.tier)
        assertTrue(engine.elapsed < 50, "ends as soon as the last life goes")
    }

    private fun engine(
        hazards: List<StormHazard> = emptyList(),
        pickups: List<StormPickup> = emptyList(),
        winds: List<StormWind> = emptyList(),
        difficulty: SkyDifficulty = SkyDifficulty.ADVENTURE,
    ): StormEscapeEngine {
        val tuning = StormEscapeTuning.make(difficulty)
        return StormEscapeEngine(StormEscapePlan(tuning, hazards, winds, pickups, waves = emptyList()))
    }

    private fun hail(id: Int, x: Double, arrival: Double) =
        StormHazard(id, StormHazardKind.HAIL, arrival, x, halfWidth = 0.07, contactDuration = 0.22, drift = 0.0, warning = 0.0)

    @Test
    fun aHitCostsOneLifeAndOneHazardNeverHitsTwice() {
        val e = engine(hazards = listOf(hail(1, 0.0, 1.0)))
        e.advance(1.5)
        assertEquals(2, e.lives)
        assertEquals(1, e.hits)
        assertTrue(StormEvent.Hit(livesLeft = 2) in e.drainEvents())
    }

    /** The drawn Pofuduk is about 0.27 to each side: a hailstone through his body counts, one past his edge does not. */
    @Test
    fun whatCrossesHisBodyCountsAndAGrazeDoesNot() {
        val through = engine(hazards = listOf(hail(1, 0.2, 1.0)))
        through.advance(1.5)
        assertEquals(1, through.hits)
        val graze = engine(hazards = listOf(hail(1, 0.3, 1.0)))
        graze.advance(1.5)
        assertEquals(0, graze.hits)
    }

    @Test
    fun anotherHitDuringTheGraceTimeIsIgnored() {
        val e = engine(hazards = listOf(hail(1, 0.0, 1.0), hail(2, 0.0, 1.4)))
        e.advance(2.0)
        assertEquals(1, e.hits, "1.4 s of grace after a hit")
    }

    @Test
    fun theUmbrellaShieldTakesOneHitInsteadOfALife() {
        val e = engine(
            hazards = listOf(hail(1, 0.0, 3.0)),
            pickups = listOf(StormPickup(9, StormPickupKind.SHIELD, 1.0, 0.0, 0.13)),
        )
        e.advance(1.1)
        assertTrue(e.hasShield)
        e.advance(2.5)
        assertFalse(e.hasShield)
        assertEquals(3, e.lives)
        assertEquals(1, e.shieldsUsed)
        val events = e.drainEvents()
        assertTrue(StormEvent.ShieldGained in events && StormEvent.ShieldBlocked in events)
        assertFalse(StormEvent.Hit(livesLeft = 2) in events)
    }

    @Test
    fun energyProtectsForAFewSeconds() {
        val e = engine(
            hazards = listOf(hail(1, 0.0, 2.0), hail(2, 0.0, 8.0)),
            pickups = listOf(StormPickup(9, StormPickupKind.ENERGY, 1.0, 0.0, 0.13)),
        )
        e.advance(2.5)
        assertEquals(0, e.hits)
        assertTrue(e.isProtected)
        e.advance(6.0)
        assertEquals(1, e.hits, "after the energy ran out (3 s)")
    }

    @Test
    fun stepsAsideAndStarsAddUpTheScore() {
        val e = engine(
            hazards = listOf(hail(1, 0.0, 1.0)),
            pickups = listOf(
                StormPickup(5, StormPickupKind.STAR, 0.6, 0.5, 0.13),
                StormPickup(6, StormPickupKind.SUN, 1.4, 0.5, 0.13),
            ),
        )
        e.steer(0.5)
        e.advance(2.0)
        assertEquals(0, e.hits)
        assertEquals(1, e.stars)
        assertEquals(1, e.suns)
        assertEquals(10 + 25 + 2 * 2, e.score)
        assertTrue(e.visiblePickups.isEmpty())
    }

    @Test
    fun aPickupFarFromPofudukIsLeftBehind() {
        val e = engine(pickups = listOf(StormPickup(5, StormPickupKind.STAR, 1.0, 0.9, 0.13)))
        e.advance(2.0)
        assertEquals(0, e.stars)
    }

    @Test
    fun easyControlsShrinkTheHitAreaAndReachFurtherForPickups() {
        val normal = StormEscapeTuning.make(SkyDifficulty.ADVENTURE)
        val assisted = StormEscapeTuning.make(SkyDifficulty.ADVENTURE, easyControls = true)
        assertTrue(assisted.effectiveHalfWidth < normal.effectiveHalfWidth)
        assertTrue(assisted.pickupReachScale > normal.pickupReachScale)
    }

    // Lightning, wind, steering

    @Test
    fun lightningLightsItsSpotBeforeItStrikes() {
        val bolt = StormHazard(1, StormHazardKind.LIGHTNING, 3.0, 0.6, 0.1, 0.35, 0.0, 1.2)
        val e = engine(hazards = listOf(bolt))
        e.advance(1.7)
        assertEquals(StormHazardView.Phase.APPROACHING, e.visibleHazards.firstOrNull()?.phase)
        e.advance(0.3)
        assertEquals(StormHazardView.Phase.WARNING, e.visibleHazards.firstOrNull()?.phase)
        assertTrue(StormEvent.LightningWarning(hazard = 1) in e.drainEvents())
        e.advance(1.2)
        assertEquals(StormHazardView.Phase.ACTIVE, e.visibleHazards.firstOrNull()?.phase)
        assertTrue(StormEvent.LightningStrike(hazard = 1) in e.drainEvents())
        assertEquals(0, e.hits, "it struck somewhere else")
    }

    @Test
    fun standingOnTheMarkedSpotIsAHit() {
        val bolt = StormHazard(1, StormHazardKind.LIGHTNING, 1.0, 0.0, 0.1, 0.35, 0.0, 1.0)
        val e = engine(hazards = listOf(bolt))
        e.advance(1.1)
        assertEquals(1, e.hits)
    }

    @Test
    fun windSlowsTheFlightAgainstItButNeverStopsIt() {
        val windy = engine(winds = listOf(StormWind(1, 0.0, 10.0, 1.2)), difficulty = SkyDifficulty.MASTER)
        val calm = engine(difficulty = SkyDifficulty.MASTER)
        windy.steer(-1.0)
        calm.steer(-1.0)
        windy.advance(0.25)
        calm.advance(0.25)
        assertEquals(-0.75, calm.playerX, 0.02)
        assertEquals(-0.45, windy.playerX, 0.02, "(speed 3.0 - gust 1.2) x 0.25 s")
        assertTrue(windy.playerX < 0, "the player is stronger than the gust")
        val place = windy.playerX
        windy.steer(place)
        windy.advance(1.0)
        assertEquals(place + StormEscapeEngine.WIND_LEAN, windy.playerX, 0.03, "left alone, he is carried")
        windy.steer(place - StormEscapeEngine.WIND_LEAN)
        windy.advance(1.0)
        assertEquals(place, windy.playerX, 0.03, "holding a place against the gust is possible")
    }

    @Test
    fun aGustCarriesAPofudukWhoIsNotSteering() {
        val game = engine(winds = listOf(StormWind(1, 1.0, 2.0, -0.9)))
        game.advance(1.9)
        assertEquals(-StormEscapeEngine.WIND_LEAN, game.playerX, 0.02)
        assertEquals(0.0, game.targetX, "the place he is heading for does not move")
        game.advance(1.0)
        assertEquals(0.0, game.playerX, 0.01)
    }

    /** The arrows and TalkBack: steer only when the guide says to move ("Burada kal" means leaving him alone). */
    @Test
    fun steeringOnceIntoEachGapIsStillEnoughWhileTheWindBlows() {
        for (difficulty in SkyDifficulty.entries) {
            for (seed in 1L..50L) {
                val game = StormEscapeEngine(StormEscapeTuning.make(difficulty), seed)
                var row = -1
                while (game.outcome == null) {
                    val advice = game.advice
                    if (advice != null && advice.row != row) {
                        row = advice.row
                        if (advice.steer != SkyGuide.Steer.STAY) game.steer(advice.gapX)
                    }
                    game.advance(1.0 / 60)
                }
                assertEquals(0, game.hits, "$difficulty seed $seed")
            }
        }
    }

    @Test
    fun steeringIsLimitedByTheSpeedAndStaysInTheField() {
        val e = engine()
        e.steer(5.0)
        assertEquals(StormEscapeEngine.X_LIMIT, e.targetX)
        e.advance(0.1)
        assertEquals(StormEscapeTuning.make(SkyDifficulty.ADVENTURE).playerSpeed * 0.1, e.playerX, 0.02)
        e.nudge(-1)
        assertEquals(StormEscapeEngine.X_LIMIT - 0.5, e.targetX, 1e-9)
        e.advance(10.0)
        assertTrue(e.playerX <= StormEscapeEngine.X_LIMIT)
    }

    // Time and result

    @Test
    fun timeMovesOnlyThroughAdvanceAndStopsAtTheEnd() {
        val e = engine()
        assertEquals(0.0, e.elapsed)
        e.advance(0.0)
        e.advance(-3.0)
        assertEquals(0.0, e.elapsed)
        e.advance(1000.0)
        assertEquals(e.tuning.duration, e.elapsed, 0.01)
        assertEquals(StormEscapeOutcome.COMPLETED, e.outcome)
        assertEquals(0, e.secondsLeft)
        assertTrue(StormEvent.Finished(StormEscapeOutcome.COMPLETED) in e.drainEvents())
        val frozen = e.elapsed
        e.advance(5.0)
        assertEquals(frozen, e.elapsed)
    }

    @Test
    fun aFlawlessRoundIsGoldAndCountsAs30SecondsSurvived() {
        val e = lateBotRun(SkyDifficulty.ADVENTURE, 2)
        val result = assertNotNull(e.result(SkyDifficulty.ADVENTURE))
        assertEquals(SkyTier.GOLD, result.tier)
        assertTrue(result.completed)
        assertTrue(result.metrics.secondsSurvived >= 30)
        assertTrue(SkyDailyTask.SURVIVE_STORM.isMet(result))
        assertTrue(e.score >= 50 + 2 * 50 - 2, "no-hit bonus and survival points")
    }

    @Test
    fun noResultBeforeTheRoundIsOver() {
        assertNull(engine().result(SkyDifficulty.EASY))
    }
}
