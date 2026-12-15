package com.pofuduk.core.skyworld

import kotlin.math.hypot
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WaterCycleTest {
    private fun engine(difficulty: SkyDifficulty = SkyDifficulty.ADVENTURE, seed: Long = 1L) =
        WaterCycleEngine(WaterCycleTuning.make(difficulty), seed)

    private fun wrongOption(engine: WaterCycleEngine): String =
        engine.options.first { !engine.isAnswer(it) && it.id !in engine.ruledOut }.id

    private fun carryAll(engine: WaterCycleEngine) {
        while (true) {
            val move = engine.openMoves.firstOrNull() ?: break
            engine.perform(move.id)
        }
    }

    /** Answers, carries and goes on up to (not including) the ordering. */
    private fun playStages(engine: WaterCycleEngine) {
        while (engine.phase == WaterPhase.QUESTION) {
            engine.choose(engine.question.answer.id)
            carryAll(engine)
            engine.next()
        }
    }

    // The journey

    @Test
    fun theStepsAreInTheOrderOfTheCycle() {
        assertEquals(
            listOf(
                WaterStage.EVAPORATION, WaterStage.RISING, WaterStage.CONDENSATION, WaterStage.CLOUD, WaterStage.RAIN,
                WaterStage.GROUND,
            ),
            WaterStage.entries,
        )
        assertEquals(listOf("Buharlaşma", "Yoğuşma", "Yağış", "Toplanma"), WaterStep.entries.map { it.title })
    }

    @Test
    fun aPerfectJourneyIsCompletedWithGold() {
        val e = engine()
        for (stage in WaterStage.entries) {
            assertEquals(stage, e.stage)
            assertEquals(WaterPhase.QUESTION, e.phase)
            assertTrue(e.choose(stage.question.answer.id))
            assertEquals(WaterPhase.ACTION, e.phase)
            carryAll(e)
            assertEquals(WaterPhase.EXPLANATION, e.phase)
            e.next()
        }
        assertEquals(WaterPhase.ORDERING, e.phase)
        assertNull(e.result(SkyDifficulty.ADVENTURE))
        for (step in WaterStep.entries) assertTrue(e.place(step))
        assertEquals(WaterOutcome.COMPLETED, e.outcome)
        assertEquals(WaterCycleEngine.STEP_COUNT, e.stepsDone)
        assertEquals(6, e.firstTries)
        val moves = WaterStage.entries.sumOf { it.action.required }
        assertEquals(6 * 100 + moves * 10 + 4 * 25 + 100, e.score)
        val result = assertNotNull(e.result(SkyDifficulty.ADVENTURE))
        assertEquals(SkyGame.WATER_CYCLE, result.game)
        assertEquals(SkyTier.GOLD, result.tier)
        assertTrue(result.completed)
        assertEquals(1, result.metrics.puzzlesSolved)
        assertTrue(SkyDailyTask.WATER_CYCLE.isMet(result))
    }

    @Test
    fun finishingTheJourneyEarnsTheCloudStarBadge() {
        val e = engine()
        playStages(e)
        WaterStep.entries.forEach { e.place(it) }
        val applied = SkyRewardEngine.apply(e.result(SkyDifficulty.ADVENTURE)!!, SkyWorldProgress(), "2026-12-12")
        assertEquals(listOf(SkyBadge.CLOUD_STAR), applied.outcome.newBadges)
        assertTrue(SkyAccessory.RAIN_COAT in applied.outcome.newAccessories)
    }

    // Questions

    @Test
    fun everyQuestionHasOneRightAnswerAndThreeDifferentWrongOnes() {
        for (stage in WaterStage.entries) {
            val question = stage.question
            val all = listOf(question.answer) + question.distractors
            assertEquals(4, all.size, stage.title)
            assertEquals(4, all.map { it.id }.toSet().size, stage.title)
            assertEquals(4, all.map { it.text }.toSet().size, stage.title)
            assertTrue(question.prompt.endsWith("?"), stage.title)
        }
    }

    @Test
    fun theModeDecidesHowManyOptionsAndTheAnswerIsAlwaysAmongThem() {
        for ((difficulty, count) in listOf(SkyDifficulty.EASY to 3, SkyDifficulty.ADVENTURE to 3, SkyDifficulty.MASTER to 4)) {
            for (seed in 1L..8L) {
                val e = engine(difficulty, seed)
                assertEquals(count, e.options.size)
                assertEquals(1, e.options.count { e.isAnswer(it) })
            }
        }
    }

    @Test
    fun theSameSeedShufflesTheSameWayAndOtherSeedsDoNot() {
        assertEquals(engine(seed = 7).options, engine(seed = 7).options)
        assertTrue((1L..20L).map { s -> engine(seed = s).options.map { it.id } }.toSet().size > 1)
    }

    @Test
    fun aWrongAnswerGivesAHintRulesItOutAndCostsALife() {
        val e = engine()
        val wrong = wrongOption(e)
        assertFalse(e.choose(wrong))
        assertEquals(WaterPhase.QUESTION, e.phase)
        assertEquals(2, e.lives)
        assertEquals(WaterStage.EVAPORATION.question.hint, e.hint)
        assertTrue(wrong in e.ruledOut)
        assertTrue(WaterEvent.Miss(livesLeft = 2) in e.drainEvents())
        assertFalse(e.choose(wrong), "a ruled out option does nothing")
        assertEquals(2, e.lives)
        assertTrue(e.choose(e.question.answer.id))
        assertEquals(WaterCycleEngine.LATER_TRY_POINTS, e.score)
        assertEquals(0, e.firstTries)
        assertNull(e.hint)
    }

    @Test
    fun anUnknownOptionDoesNothing() {
        val e = engine()
        assertFalse(e.choose("nonsense"))
        assertEquals(0, e.mistakes)
    }

    @Test
    fun inRahatKesifNothingCanBeLost() {
        val e = engine(SkyDifficulty.EASY)
        e.choose(wrongOption(e))
        e.choose(wrongOption(e))
        assertNull(e.lives)
        assertNull(e.outcome)
        assertEquals(1, e.options.size - e.ruledOut.size, "only the right one is left")
        assertNull(e.timeLeft)
    }

    @Test
    fun threeMissesEndAMacerasJourney() {
        val e = engine()
        e.choose(wrongOption(e))
        e.choose(wrongOption(e))
        e.choose(e.question.answer.id)
        carryAll(e)
        e.next()
        e.choose(wrongOption(e))
        assertEquals(WaterOutcome.OUT_OF_LIVES, e.outcome)
        assertEquals(WaterPhase.FINISHED, e.phase)
        assertFalse(e.choose(e.question.answer.id))
        val result = assertNotNull(e.result(SkyDifficulty.ADVENTURE))
        assertFalse(result.completed)
        assertEquals(SkyTier.NONE, result.tier)
        assertFalse(SkyDailyTask.WATER_CYCLE.isMet(result))
    }

    @Test
    fun mistakesLowerTheTier() {
        for ((misses, tier) in listOf(1 to SkyTier.GOLD, 2 to SkyTier.SILVER, 3 to SkyTier.SILVER, 4 to SkyTier.BRONZE)) {
            val e = engine(SkyDifficulty.EASY)
            var left = misses
            while (e.phase == WaterPhase.QUESTION) {
                repeat(min(left, 2)) {
                    e.choose(wrongOption(e))
                    left -= 1
                }
                e.choose(e.question.answer.id)
                carryAll(e)
                e.next()
            }
            WaterStep.entries.forEach { e.place(it) }
            assertEquals(tier, e.result(SkyDifficulty.EASY)?.tier, "$misses misses")
        }
    }

    // Time (Usta)

    @Test
    fun onlyUstaHasAClockAndEasyControlsOrAScreenReaderRemoveIt() {
        assertNull(WaterCycleTuning.make(SkyDifficulty.EASY).timeLimit)
        assertNull(WaterCycleTuning.make(SkyDifficulty.ADVENTURE).timeLimit)
        assertEquals(20.0, WaterCycleTuning.make(SkyDifficulty.MASTER).timeLimit)
        assertNull(WaterCycleTuning.make(SkyDifficulty.MASTER, easyControls = true).timeLimit)
        assertNull(WaterCycleTuning.make(SkyDifficulty.MASTER, timed = false).timeLimit)
        assertTrue(
            WaterCycleTuning.make(SkyDifficulty.ADVENTURE, easyControls = true).dropRadius >
                WaterCycleTuning.make(SkyDifficulty.ADVENTURE).dropRadius,
        )
    }

    @Test
    fun runningOutOfTimeIsAMissAndTheTimeStartsAgain() {
        val e = engine(SkyDifficulty.MASTER)
        e.tick(19.0)
        assertEquals(1.0, e.timeLeft!!, 1e-9)
        assertEquals(0, e.mistakes)
        e.tick(2.0)
        assertEquals(1, e.mistakes)
        assertEquals(2, e.lives)
        assertEquals(SkyWorldTexts.WATER_TIME_UP, e.hint)
        assertEquals(20.0, e.timeLeft)
        e.choose(e.question.answer.id)
        assertEquals(WaterCycleEngine.LATER_TRY_POINTS, e.score, "not the first try any more")
    }

    @Test
    fun theClockStandsStillWhileThePiecesAreCarried() {
        val e = engine(SkyDifficulty.MASTER)
        e.choose(e.question.answer.id)
        assertNull(e.timeLeft)
        e.tick(100.0)
        assertEquals(0, e.mistakes)
    }

    @Test
    fun ustaGivesNoHint() {
        val e = engine(SkyDifficulty.MASTER)
        e.choose(wrongOption(e))
        assertEquals(SkyWorldTexts.WATER_THINK_AGAIN, e.hint)
    }

    // Pieces

    @Test
    fun theClimbGoesOneBubbleAfterTheOther() {
        val e = engine()
        e.choose(e.question.answer.id)
        carryAll(e)
        e.next()
        e.choose(e.question.answer.id)
        assertEquals(listOf(0), e.openMoves.map { it.id })
        assertFalse(e.perform(2))
        assertTrue(e.perform(0))
        assertEquals(listOf(1), e.openMoves.map { it.id })
        assertFalse(e.perform(0))
    }

    @Test
    fun onePlaceIsEnoughAtTheEnd() {
        val e = engine()
        while (e.stage != WaterStage.GROUND) {
            e.choose(e.question.answer.id)
            carryAll(e)
            e.next()
        }
        e.choose(e.question.answer.id)
        assertEquals(3, e.openMoves.size, "river, lake or soil")
        assertTrue(e.perform(2))
        assertEquals(WaterPhase.EXPLANATION, e.phase)
        assertTrue(e.openMoves.isEmpty())
    }

    @Test
    fun nothingCanBeCarriedBeforeTheAnswer() {
        val e = engine()
        assertTrue(e.openMoves.isEmpty())
        assertFalse(e.perform(0))
    }

    @Test
    fun aPieceCountsOnlyWhenLetGoNearItsPlace() {
        val e = engine()
        e.choose(e.question.answer.id)
        val move = e.openMoves[1]
        assertEquals(move.id, e.landing(move.id, move.to, 375.0, 260.0))
        assertEquals(move.id, e.landing(move.id, WaterSpot(move.to.x + 0.15, move.to.y), 375.0, 260.0))
        assertNull(e.landing(move.id, WaterSpot(move.to.x + 0.17, move.to.y), 375.0, 260.0))
        assertNull(e.landing(move.id, move.from, 375.0, 260.0))
        assertNull(e.landing(9, move.to, 375.0, 260.0))
    }

    @Test
    fun theLastDropGoesToWhicheverPlaceItIsLetGoAt() {
        val e = engine()
        while (e.stage != WaterStage.GROUND) {
            e.choose(e.question.answer.id)
            carryAll(e)
            e.next()
        }
        e.choose(e.question.answer.id)
        val lake = e.openMoves[1]
        assertEquals(lake.id, e.landing(0, lake.to, 375.0, 260.0))
        assertNull(e.landing(0, lake.from, 375.0, 260.0))
    }

    /**
     * Every piece and place is inside the scene, clear of Pofuduk's corner, far enough apart to tap, and far enough
     * from its destination that it has to be carried (on a small phone's scene).
     */
    @Test
    fun theScenesCanBePlayedWithAFinger() {
        val width = 375.0
        val height = 260.0
        fun distance(a: WaterSpot, b: WaterSpot): Double = hypot((a.x - b.x) * width, (a.y - b.y) * height)
        val reach = WaterCycleTuning.make(SkyDifficulty.EASY, easyControls = true).dropRadius * width
        for (stage in WaterStage.entries) {
            val moves = stage.action.moves
            for (move in moves) {
                for (spot in listOf(move.from, move.to)) {
                    assertTrue(spot.x in 0.1..0.9 && spot.y in 0.1..0.86, "$stage $spot")
                    assertFalse(spot.x < 0.25 && spot.y > 0.72, "Pofuduk's corner: $stage $spot")
                }
                assertTrue(distance(move.from, move.to) > reach, "$stage move ${move.id}")
            }
            val spots = if (stage.action.isOrdered) moves.map { it.to }
            else if (stage == WaterStage.GROUND) moves.map { it.to } else moves.map { it.from }
            for ((i, a) in spots.withIndex()) {
                for (b in spots.drop(i + 1)) assertTrue(distance(a, b) > 60, "$stage")
            }
        }
    }

    // Ordering

    @Test
    fun theCardsAreShuffledAndAWrongOneIsAMiss() {
        for (seed in 1L..40L) {
            val e = engine(seed = seed)
            playStages(e)
            assertNotEquals(WaterStep.entries, e.orderCards)
            assertEquals(WaterStep.entries.toSet(), e.orderCards.toSet())
        }
        val e = engine()
        playStages(e)
        assertFalse(e.place(WaterStep.PRECIPITATION))
        assertEquals(2, e.lives)
        assertEquals(SkyWorldTexts.WATER_ORDER_HINT, e.hint)
        assertEquals(setOf(WaterStep.PRECIPITATION), e.wrongCards)
        assertFalse(e.place(WaterStep.PRECIPITATION))
        assertEquals(2, e.lives, "the same wrong card again costs nothing")
        assertTrue(e.place(WaterStep.EVAPORATION))
        assertNull(e.hint)
        assertTrue(e.wrongCards.isEmpty(), "every card is open again for the next place")
        assertFalse(e.place(WaterStep.EVAPORATION), "already in place")
        assertEquals(2, e.lives)
    }

    // Texts and clock

    @Test
    fun thePuzzleBeginsWithoutACountdown() {
        val clock = SkyRoundClock()
        clock.startWithoutCountdown()
        assertEquals(SkyRoundStage.PLAYING, clock.stage)
        clock.pause()
        assertEquals(0.0, clock.tick(1.0))
        clock.resume()
        assertEquals(1.0, clock.tick(1.0))
    }

    @Test
    fun everyStepIsShownAndSpoken() {
        for (stage in WaterStage.entries) {
            assertTrue(stage.question.prompt in SkyWorldTexts.allSpoken)
            assertTrue(stage.explanation in SkyWorldTexts.allSpoken)
        }
        assertFalse(SkyWorldTexts.waterResult(completed = false, tier = SkyTier.NONE).isEmpty())
        assertEquals(SkyWorldTexts.waterInfoCards[2], SkyWorldTexts.waterFact(7))
    }
}
