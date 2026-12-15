package com.pofuduk.core.skyworld

import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The workshop's rules: the four puzzles in each mode. */
class SnowflakeEngineTest {
    private val seeds = 1L..60L

    private fun engine(difficulty: SkyDifficulty = SkyDifficulty.ADVENTURE, easyControls: Boolean = false, seed: Long = 7L) =
        SnowflakeEngine(SnowflakeTuning.make(difficulty, easyControls), seed)

    private fun right(e: SnowflakeEngine): Int = e.options.indexOf(e.arm)
    private fun wrong(e: SnowflakeEngine): Int = e.options.indices.first { e.options[it] != e.arm && it !in e.ruledOut }

    /** Finishes the puzzle on screen without a miss. */
    private fun solve(e: SnowflakeEngine) {
        when (e.puzzle) {
            SnowPuzzle.MISSING_ARM, SnowPuzzle.MEMORY -> {
                e.ready()
                e.pick(right(e))
            }
            SnowPuzzle.RINGS -> {
                for (ring in e.turns.indices) {
                    while (e.phase == SnowPhase.PUZZLE && e.turns[ring] != 0) e.turnRing(ring)
                }
            }
            SnowPuzzle.SYMMETRY -> {
                for (place in e.draft.indices) {
                    while (e.draft[place] != e.arm.branches[place]) e.cycle(place)
                }
                e.check()
            }
        }
    }

    /** Plays up to the given puzzle. */
    private fun play(e: SnowflakeEngine, puzzle: SnowPuzzle) {
        while (e.puzzle != puzzle) {
            solve(e)
            e.next()
        }
    }

    /** Cycles every place of the draft until it is filled with something other than the right part. */
    private fun fillWrong(e: SnowflakeEngine) {
        for (place in e.draft.indices) {
            do {
                e.cycle(place)
            } while (e.draft[place] == e.arm.branches[place])
        }
    }

    @Test
    fun theModeSetsTheRules() {
        val easy = SnowflakeTuning.make(SkyDifficulty.EASY, easyControls = false)
        assertNull(easy.lives)
        assertNull(easy.timeLimit)
        assertNull(easy.lookSeconds)
        assertEquals(2, easy.latePlaces)
        val adventure = SnowflakeTuning.make(SkyDifficulty.ADVENTURE, easyControls = false)
        assertEquals(3, adventure.lives)
        assertNull(adventure.timeLimit)
        assertEquals(5.0, adventure.lookSeconds)
        assertEquals(listOf(2, 2, 3, 3), SnowPuzzle.entries.map { adventure.places(it) }, "it grows harder")
        val master = SnowflakeTuning.make(SkyDifficulty.MASTER, easyControls = false)
        assertEquals(4, master.optionCount)
        assertEquals(60.0, master.timeLimit)
        assertTrue(master.linksRings)
        assertFalse(master.hints)
        for (gentle in listOf(
            SnowflakeTuning.make(SkyDifficulty.MASTER, easyControls = true),
            SnowflakeTuning.make(SkyDifficulty.MASTER, easyControls = false, timed = false),
        )) {
            assertNull(gentle.timeLimit)
            assertNull(gentle.lookSeconds)
        }
        for (difficulty in SkyDifficulty.entries) {
            val tuning = SnowflakeTuning.make(difficulty, easyControls = false)
            assertTrue(tuning.optionCount <= tuning.kinds.size, "every varied place can differ in every arm")
        }
    }

    @Test
    fun theChoicesCannotBeGuessedByCountingTheMostCommonPart() {
        for (difficulty in SkyDifficulty.entries) {
            for (seed in seeds) {
                val e = engine(difficulty, seed = seed)
                for (puzzle in listOf(SnowPuzzle.MISSING_ARM, SnowPuzzle.MEMORY)) {
                    play(e, puzzle)
                    assertEquals(e.tuning.optionCount, e.options.size)
                    assertEquals(1, e.options.count { it == e.arm })
                    assertEquals(e.options.size, e.options.toSet().size, "${e.options}")
                    assertTrue(e.arm.branches.any { it != SnowBranch.NONE })
                    for (place in e.arm.branches.indices) {
                        val values = e.options.map { it.branches[place] }.toSet()
                        assertTrue(values.size == 1 || values.size == e.options.size, "$difficulty ${e.options}")
                    }
                }
            }
        }
    }

    @Test
    fun aWrongArmIsRuledOutAndCostsALife() {
        val e = engine()
        val index = wrong(e)
        assertFalse(e.pick(index))
        assertEquals(2, e.lives)
        assertEquals(setOf(index), e.ruledOut)
        assertEquals(SkyWorldTexts.SNOW_ARM_HINT, e.hint)
        assertFalse(e.pick(index), "it cannot be chosen twice")
        assertEquals(2, e.lives)
        assertEquals(listOf<SnowEvent>(SnowEvent.Miss(livesLeft = 2)), e.drainEvents())
        assertTrue(e.pick(right(e)))
        assertEquals(SnowflakeEngine.LATER_TRY_POINTS, e.score)
        assertEquals(SnowPhase.EXPLANATION, e.phase)
    }

    @Test
    fun theRingsStartOutOfLineAndTheFewestTurnsBringThemHome() {
        for (difficulty in SkyDifficulty.entries) {
            for (seed in seeds) {
                val e = engine(difficulty, seed = seed)
                play(e, SnowPuzzle.RINGS)
                assertEquals(e.arm.branches.size, e.turns.size)
                assertFalse(0 in e.turns)
                assertTrue(e.turns.toSet().size > 1, "turned alike it would look like a whole crystal")
                assertFalse(SnowBranch.NONE in e.arm.branches)
                val fewest = e.fewestTurns(e.turns)
                var taps = 0
                e.drainEvents()
                for (ring in e.turns.indices) {
                    while (e.phase == SnowPhase.PUZZLE && e.turns[ring] != 0) {
                        e.turnRing(ring)
                        taps += 1
                    }
                }
                assertEquals(SnowPhase.EXPLANATION, e.phase, "$difficulty $seed")
                assertEquals(fewest, taps, "$difficulty $seed")
                assertEquals(difficulty.lives, e.lives, "turning never costs a life")
            }
        }
    }

    @Test
    fun aLinkedRingTakesTheNextOneWithIt() {
        val e = engine(SkyDifficulty.MASTER)
        play(e, SnowPuzzle.RINGS)
        val before = e.turns
        e.turnRing(0)
        assertEquals((before[0] + 1) % 4, e.turns[0])
        assertEquals((before[1] + 1) % 4, e.turns[1])
        assertEquals(before[2], e.turns[2])
    }

    @Test
    fun aRingCanBeTurnedBack() {
        val e = engine(SkyDifficulty.MASTER)
        play(e, SnowPuzzle.RINGS)
        val before = e.turns
        e.turnRing(0)
        e.turnRing(0, step = -1)
        assertEquals(before, e.turns)
        assertFalse(e.turnRing(0, step = 2), "one step at a time")
    }

    @Test
    fun theBrokenCrystalIsToldInWords() {
        for (difficulty in SkyDifficulty.entries) {
            val e = engine(difficulty)
            play(e, SnowPuzzle.SYMMETRY)
            val words = e.brokenSummary
            for ((place, name) in SnowArm.placeNames(e.arm.branches.size).withIndex()) {
                assertTrue(words.contains("$name ${e.arm.branches[place].displayName}"), "$difficulty: $words")
            }
            assertTrue(words.contains("kırık"))
        }
    }

    @Test
    fun turningFarTooOftenStillSolvesButIsNotAFirstTry() {
        val e = engine()
        play(e, SnowPuzzle.RINGS)
        val firstTries = e.firstTries
        val score = e.score
        repeat(SnowGeometry.TURNS_PER_ARM) { e.turnRing(0) }
        solve(e)
        assertEquals(firstTries, e.firstTries)
        assertEquals(score + SnowflakeEngine.LATER_TRY_POINTS, e.score)
    }

    @Test
    fun theBrokenCrystalStillHoldsEveryPart() {
        for (difficulty in SkyDifficulty.entries) {
            for (seed in seeds) {
                val e = engine(difficulty, seed = seed)
                play(e, SnowPuzzle.SYMMETRY)
                val places = e.arm.branches.size
                assertEquals(SnowGeometry.ARM_COUNT, e.survives.size)
                for (place in 0 until places) {
                    val arms = e.survives.count { it[place] }
                    assertEquals(max(1, e.tuning.clueArms), arms, "$difficulty place $place")
                }
                val whole = e.survives.count { false !in it }
                assertEquals(if (e.tuning.clueArms == 0) 1 else 0, whole, "$difficulty")
                assertEquals(places, e.draft.size)
                assertFalse(e.isDraftFilled)
            }
        }
    }

    @Test
    fun checkingNeedsEveryPlaceAndAWrongOneIsAMiss() {
        val e = engine()
        play(e, SnowPuzzle.SYMMETRY)
        e.drainEvents()
        assertFalse(e.check(), "nothing is chosen yet")
        assertEquals(3, e.lives)
        fillWrong(e)
        assertTrue(e.isDraftFilled)
        assertFalse(e.check())
        assertEquals(2, e.lives)
        assertEquals(SkyWorldTexts.snowSymmetryHint("içte"), e.hint)
        assertTrue(e.checked)
        assertFalse(e.check(), "the same answer again, as with a double tap")
        assertEquals(2, e.lives)
        assertEquals(1, e.mistakes)
        e.cycle(0)
        assertFalse(e.checked)
        solve(e)
        assertEquals(SnowPhase.EXPLANATION, e.phase)
    }

    @Test
    fun theCrystalToRememberIsShownThenHiddenAndShownAgainAfterAMiss() {
        val e = engine()
        play(e, SnowPuzzle.MEMORY)
        assertEquals(SnowPhase.LOOKING, e.phase)
        assertFalse(e.pick(0), "not while it is on screen")
        e.tick(4.9)
        assertEquals(SnowPhase.LOOKING, e.phase)
        e.tick(0.2)
        assertEquals(SnowPhase.PUZZLE, e.phase)
        e.pick(wrong(e))
        assertEquals(SnowPhase.LOOKING, e.phase)
        e.ready()
        assertTrue(e.pick(right(e)))
    }

    @Test
    fun lookingAgainTakesItsHintAway() {
        val e = engine()
        play(e, SnowPuzzle.MEMORY)
        e.ready()
        e.pick(wrong(e))
        assertEquals(SkyWorldTexts.SNOW_MEMORY_HINT, e.hint)
        e.ready()
        assertNull(e.hint, "the crystal is hidden again, so there is nothing left to look at")
    }

    @Test
    fun withoutATimerTheCrystalWaitsForThePlayer() {
        val e = engine(SkyDifficulty.EASY)
        play(e, SnowPuzzle.MEMORY)
        e.tick(1000.0)
        assertEquals(SnowPhase.LOOKING, e.phase)
        e.ready()
        assertEquals(SnowPhase.PUZZLE, e.phase)
    }

    @Test
    fun theTimeRunsOnlyWhileAnswering() {
        val e = engine(SkyDifficulty.MASTER)
        e.tick(30.0)
        assertEquals(30.0, e.timeLeft)
        e.tick(31.0)
        assertEquals(2, e.lives)
        assertEquals(60.0, e.timeLeft)
        assertEquals(SkyWorldTexts.SNOW_TIME_UP, e.hint)
        solve(e)
        assertNull(e.timeLeft)
        e.tick(100.0)
        assertEquals(2, e.lives, "the explanation waits")
        e.next()
        play(e, SnowPuzzle.MEMORY)
        assertNull(e.timeLeft, "looking is not answering")
        e.ready()
        assertEquals(60.0, e.timeLeft)
    }

    @Test
    fun aWholeRoundWithoutAMissEarnsTheBadge() {
        for (difficulty in SkyDifficulty.entries) {
            val e = engine(difficulty)
            repeat(SnowPuzzle.entries.size) {
                solve(e)
                assertNull(e.result(difficulty))
                e.next()
            }
            assertEquals(SnowOutcome.COMPLETED, e.outcome)
            val result = assertNotNull(e.result(difficulty))
            assertEquals(SkyGame.SNOWFLAKE_WORKSHOP, result.game)
            assertTrue(result.completed)
            assertEquals(SkyTier.GOLD, result.tier)
            assertEquals(4 * SnowflakeEngine.FIRST_TRY_POINTS + SnowflakeEngine.FLAWLESS_BONUS, result.score)
            assertEquals(4, result.metrics.puzzlesSolved)
            val reward = SkyRewardEngine.apply(result, SkyWorldProgress(), "2026-12-13").outcome
            assertEquals(listOf(SkyBadge.SNOW_CRYSTAL), reward.newBadges)
            assertTrue(SkyAccessory.SCARF in reward.newAccessories)
            assertEquals(listOf(SkyDailyTask.SNOWFLAKE), reward.completedTasks)
        }
    }

    @Test
    fun losingEveryLifeEndsTheRoundButKeepsTheFinishedCrystals() {
        val e = engine()
        play(e, SnowPuzzle.SYMMETRY)
        fillWrong(e)
        repeat(3) {
            e.check()
            // Another wrong choice at the first place, so the next check counts.
            do {
                e.cycle(0)
            } while (e.draft[0] == e.arm.branches[0])
        }
        assertEquals(SnowOutcome.OUT_OF_LIVES, e.outcome)
        assertEquals(SnowPhase.FINISHED, e.phase)
        assertFalse(e.check())
        val result = assertNotNull(e.result(SkyDifficulty.ADVENTURE))
        assertFalse(result.completed)
        assertEquals(SkyTier.NONE, result.tier)
        assertEquals(2, result.metrics.puzzlesSolved)
        assertTrue(SkyDailyTask.SNOWFLAKE.isMet(result))
    }

    @Test
    fun anEasyRoundCannotBeLost() {
        val e = engine(SkyDifficulty.EASY)
        play(e, SnowPuzzle.SYMMETRY)
        fillWrong(e)
        repeat(20) { e.check() }
        assertNull(e.outcome)
        assertNull(e.lives)
    }

    @Test
    fun everyLineCanBeSaid() {
        val lines = SkyWorldTexts.allSpoken
        for (puzzle in SnowPuzzle.entries) {
            assertTrue(SkyWorldTexts.snowPrompt(puzzle) in lines)
            assertTrue(SkyWorldTexts.snowFactLine(puzzle) in lines)
        }
        assertFalse(lines.any { it.contains("benzersiz") }, "no flat claim that no two are alike")
        assertEquals(SkyWorldTexts.snowInfoCards.last(), SkyWorldTexts.snowFact(-1))
    }
}
