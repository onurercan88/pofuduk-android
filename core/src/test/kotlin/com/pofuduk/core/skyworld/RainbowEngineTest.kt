package com.pofuduk.core.skyworld

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The rules of Rainbow Island: four puzzles, four quarters of a rainbow. */
class RainbowEngineTest {
    private fun engine(difficulty: SkyDifficulty, easyControls: Boolean = false, seed: Long = 7L) =
        RainbowEngine(RainbowTuning.make(difficulty, easyControls), seed)

    /** Answers the puzzle on screen correctly. */
    private fun solve(e: RainbowEngine) {
        if (e.phase == RainbowPhase.LOOKING) e.ready()
        while (e.phase == RainbowPhase.PUZZLE) {
            val next = e.nextSlot ?: break
            assertTrue(e.pick(e.target[next]))
        }
        if (e.stage == RainbowStage.CLUES) assertTrue(e.check())
        assertEquals(RainbowPhase.EXPLANATION, e.phase)
    }

    private fun play(e: RainbowEngine, stage: RainbowStage) {
        while (e.stage != stage) {
            solve(e)
            e.next()
        }
    }

    /** A crystal of the tray that does not belong in the next place. */
    private fun wrong(e: RainbowEngine): RainbowColor =
        e.choices.first { it != e.target[e.nextSlot!!] && !e.isPlaced(it) && it !in e.tried }

    @Test
    fun aFlawlessRescueRepairsFourQuartersAndIsRewarded() {
        for (difficulty in SkyDifficulty.entries) {
            val e = engine(difficulty)
            for (stage in RainbowStage.entries) {
                assertEquals(stage, e.stage)
                solve(e)
                e.next()
            }
            assertEquals(RainbowOutcome.COMPLETED, e.outcome)
            assertEquals(4, e.solved)
            assertEquals(4 * RainbowEngine.FIRST_TRY_POINTS + RainbowEngine.FLAWLESS_BONUS, e.score)
            val result = assertNotNull(e.result(difficulty))
            assertEquals(SkyTier.GOLD, result.tier)
            assertEquals(SkyGame.RAINBOW_RESCUE, result.game)
            assertEquals(4, result.metrics.puzzlesSolved)
            assertTrue(SkyDailyTask.RESTORE_RAINBOW.isMet(result))
        }
    }

    @Test
    fun theFirstPuzzleFillsFromTheOutsideInAndAWrongCrystalCostsOnce() {
        val e = engine(SkyDifficulty.ADVENTURE)
        assertEquals(RainbowColor.entries, e.target)
        assertEquals(2, e.given.size)
        assertEquals(e.target.indices.filter { it !in e.given }.map { e.target[it] }.toSet(), e.choices.toSet())
        val next = e.nextSlot!!
        assertEquals(e.slots.indices.first { it !in e.given }, next)
        val other = wrong(e)
        assertFalse(e.pick(other))
        assertFalse(e.pick(other), "tried already")
        assertEquals(2, e.lives)
        assertEquals(1, e.mistakes)
        assertEquals(SkyWorldTexts.rainbowNeighbourHint(e.target[next]), e.hint)
        assertTrue(e.pick(e.target[next]))
        assertTrue(e.tried.isEmpty())
        assertNull(e.hint)
        solve(e)
        assertEquals(RainbowEngine.LATER_TRY_POINTS, e.score)
    }

    @Test
    fun theStripNeverOffersAColourItAlreadyShows() {
        data class Shape(val strip: Int, val gaps: Int, val choices: Int)

        val expected = mapOf(
            SkyDifficulty.EASY to Shape(3, 1, 3), SkyDifficulty.ADVENTURE to Shape(4, 2, 4), SkyDifficulty.MASTER to Shape(5, 3, 5),
        )
        for (difficulty in SkyDifficulty.entries) {
            for (seed in 0L until 80L) {
                val e = engine(difficulty, seed = seed)
                play(e, RainbowStage.MISSING)
                val shape = expected.getValue(difficulty)
                assertEquals(shape.strip, e.target.size)
                assertEquals(shape.gaps, e.slots.count { it == null })
                assertEquals(shape.choices, e.choices.size)
                assertEquals(shape.choices, e.choices.toSet().size)
                assertTrue(e.choices.toSet().intersect(e.slots.filterNotNull().toSet()).isEmpty(), "seed $seed")
                val answers = e.target.zip(e.slots).filter { it.second == null }.map { it.first }
                assertTrue(e.choices.containsAll(answers))
                // A piece of a rainbow: neighbours, in one direction or the other.
                val steps = e.target.zip(e.target.drop(1)).map { (a, b) -> b.ordinal - a.ordinal }.toSet()
                assertEquals(setOf(if (difficulty == SkyDifficulty.MASTER) -1 else 1), steps, "seed $seed")
            }
        }
    }

    @Test
    fun onlyTheMasterStripRunsBackwardsLikeTheSecondRainbow() {
        assertFalse(RainbowTuning.make(SkyDifficulty.EASY, easyControls = false).secondBow)
        assertFalse(RainbowTuning.make(SkyDifficulty.ADVENTURE, easyControls = false).secondBow)
        assertTrue(RainbowTuning.make(SkyDifficulty.MASTER, easyControls = false).secondBow)
        val e = engine(SkyDifficulty.EASY)
        play(e, RainbowStage.MISSING)
        assertNull(e.slots[1], "a single gap sits between two colours")
    }

    @Test
    fun theTrayIsNeverAlreadyInTheOrderThatSolvesIt() {
        for (difficulty in SkyDifficulty.entries) {
            for (seed in 0L until 120L) {
                val e = engine(difficulty, seed = seed)
                for (stage in listOf(RainbowStage.ORDER, RainbowStage.MISSING, RainbowStage.CLUES)) {
                    play(e, stage)
                    val answers = e.target.zip(e.slots).filter { it.second == null }.map { it.first }
                    if (answers.size > 1) {
                        assertFalse(e.choices.take(answers.size) == answers, "$difficulty $stage seed $seed")
                    }
                }
            }
        }
    }

    @Test
    fun aRememberedRowIsShownAgainAfterAWrongCrystal() {
        val e = engine(SkyDifficulty.ADVENTURE)
        play(e, RainbowStage.MEMORY)
        assertEquals(RainbowPhase.LOOKING, e.phase)
        assertEquals(5.0, e.lookLeft)
        assertEquals(4, e.target.size)
        assertEquals(4, e.target.toSet().size)
        assertEquals(6, e.choices.size)
        assertTrue(e.choices.containsAll(e.target))
        assertFalse(e.pick(e.target[0]), "not while the row is showing")
        e.tick(6.0)
        assertEquals(RainbowPhase.PUZZLE, e.phase)
        assertTrue(e.pick(e.target[0]))
        assertFalse(e.pick(e.target[0]), "it stands there already")
        assertFalse(e.pick(wrong(e)))
        assertEquals(RainbowPhase.LOOKING, e.phase)
        assertEquals(listOf<RainbowColor?>(null, null, null, null), e.slots, "answering starts again")
        assertEquals(SkyWorldTexts.RAINBOW_MEMORY_HINT, e.hint)
        e.ready()
        assertNull(e.hint)
        solve(e)
    }

    @Test
    fun theRowFromCluesCanBeTakenBackAndAWrongOneCostsOnce() {
        val e = engine(SkyDifficulty.ADVENTURE)
        play(e, RainbowStage.CLUES)
        assertEquals(4, e.target.size)
        assertEquals(e.target.toSet(), e.choices.toSet())
        assertFalse(e.check(), "not full yet")
        for (color in e.target.reversed()) assertTrue(e.pick(color), "any crystal may be tried on any platform")
        assertEquals(0, e.mistakes, "judged only when checked")
        assertFalse(e.check())
        assertFalse(e.check(), "the same row again")
        assertEquals(1, e.mistakes)
        assertEquals(2, e.lives)
        val broken = assertNotNull(e.broken)
        assertFalse(broken.holds(e.slots.filterNotNull()))
        for (index in e.slots.indices) assertTrue(e.takeBack(index))
        assertNull(e.broken)
        assertFalse(e.takeBack(0), "empty already")
        for (color in e.target) e.pick(color)
        assertTrue(e.check())
        assertEquals(RainbowPhase.EXPLANATION, e.phase)
    }

    @Test
    fun theEasyModeHasNoLivesAndTheOthersEndWhenTheyRunOut() {
        val easy = engine(SkyDifficulty.EASY)
        repeat(2) { easy.pick(wrong(easy)) }
        assertNull(easy.lives)
        assertNull(easy.outcome)

        val e = engine(SkyDifficulty.ADVENTURE)
        repeat(3) { e.pick(wrong(e)) }
        assertEquals(RainbowOutcome.OUT_OF_LIVES, e.outcome)
        assertEquals(RainbowPhase.FINISHED, e.phase)
        val result = assertNotNull(e.result(SkyDifficulty.ADVENTURE))
        assertFalse(result.completed)
        assertEquals(SkyTier.NONE, result.tier)
        assertFalse(SkyDailyTask.RESTORE_RAINBOW.isMet(result))
    }

    @Test
    fun theMasterClockCostsALifeAndNothingRunsOutWithEasyControls() {
        val e = engine(SkyDifficulty.MASTER)
        assertEquals(60.0, e.timeLeft)
        e.tick(61.0)
        assertEquals(2, e.lives)
        assertEquals(SkyWorldTexts.RAINBOW_TIME_UP, e.hint)
        assertEquals(60.0, e.timeLeft)

        val calm = engine(SkyDifficulty.MASTER, easyControls = true)
        assertNull(calm.timeLeft)
        play(calm, RainbowStage.MEMORY)
        assertNull(calm.lookLeft)
        calm.tick(600.0)
        assertEquals(RainbowPhase.LOOKING, calm.phase)
        assertNull(RainbowTuning.make(SkyDifficulty.ADVENTURE, easyControls = false, timed = false).lookSeconds)
    }

    @Test
    fun hintsSayLessTheHarderTheMode() {
        val easy = engine(SkyDifficulty.EASY)
        val next = easy.nextSlot!!
        easy.pick(wrong(easy))
        assertEquals(SkyWorldTexts.rainbowNameHint(easy.target[next]), easy.hint)
        val master = engine(SkyDifficulty.MASTER)
        master.pick(wrong(master))
        assertEquals(SkyWorldTexts.RAINBOW_THINK_AGAIN, master.hint)
        assertEquals("En dışta kırmızı vardır.", SkyWorldTexts.rainbowNeighbourHint(RainbowColor.RED))
        assertEquals("Turuncudan sonra sarı gelir.", SkyWorldTexts.rainbowNeighbourHint(RainbowColor.YELLOW))
        assertEquals("Sıradaki renk: sarı, yıldız şekli.", SkyWorldTexts.rainbowNameHint(RainbowColor.YELLOW))
    }

    @Test
    fun everyLineCanBeSaid() {
        val lines = SkyWorldTexts.allSpoken
        for (stage in RainbowStage.entries) {
            assertTrue(SkyWorldTexts.rainbowPrompt(stage) in lines)
            assertTrue(SkyWorldTexts.rainbowFactLine(stage) in lines)
        }
        assertEquals(SkyWorldTexts.rainbowInfoCards.last(), SkyWorldTexts.rainbowFact(-1))
        assertTrue(SkyWorldTexts.RAINBOW_STORY.contains(RainbowColor.entries.joinToString(", ") { it.displayName }))
    }
}
