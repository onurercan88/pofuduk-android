package com.pofuduk.core.skyworld

import kotlin.math.abs
import kotlin.math.sign
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The spoken steering help: a player who only hears "left" and "right" must get through. */
class SkyGuideTest {
    /** Acts at most once every `pace` seconds (a slow TalkBack double tap) and knows nothing but the advice. */
    private fun stormHits(difficulty: SkyDifficulty, seed: Long, pace: Double): Int {
        val engine = StormEscapeEngine(StormEscapeTuning.make(difficulty), seed)
        var next = pace
        while (engine.outcome == null) {
            engine.advance(0.05)
            engine.drainEvents()
            if (engine.elapsed < next) continue
            val advice = engine.advice ?: continue
            if (advice.steer == SkyGuide.Steer.STAY) continue
            next = engine.elapsed + pace
            engine.guidedNudge(if (advice.steer == SkyGuide.Steer.LEFT) -1 else 1)
        }
        return engine.hits
    }

    private fun starHits(difficulty: SkyDifficulty, seed: Long, pace: Double, height: Int = 0): Int {
        val engine = StarCatcherEngine(StarCatcherTuning.make(difficulty), seed)
        repeat(abs(height)) { engine.nudge(0, height.sign) }
        var next = pace
        while (engine.outcome == null) {
            engine.advance(0.05)
            engine.drainEvents()
            if (engine.elapsed < next) continue
            val advice = engine.advice ?: continue
            if (advice.steer == SkyGuide.Steer.STAY) continue
            next = engine.elapsed + pace
            engine.guidedNudge(if (advice.steer == SkyGuide.Steer.LEFT) -1 else 1)
        }
        return engine.hits
    }

    @Test
    fun followingTheWordsSlowlyGetsThroughAnEasyRoundAlmostUntouched() {
        var storm = 0
        var star = 0
        for (seed in 1L..40L) {
            storm += stormHits(SkyDifficulty.EASY, seed, 1.2)
            star += starHits(SkyDifficulty.EASY, seed, 1.2)
        }
        println("guided hits over 40 easy rounds: storm $storm, star $star")
        assertTrue(storm <= 10, "storm $storm")
        assertTrue(star <= 10, "star $star")
    }

    /** Pofuduk can also be moved up and down; the rows then reach him earlier or later. */
    @Test
    fun theWordsStillWorkAfterMovingDownOrUp() {
        var low = 0
        var high = 0
        for (seed in 1L..40L) {
            low += starHits(SkyDifficulty.EASY, seed, 1.2, height = -1)
            high += starHits(SkyDifficulty.EASY, seed, 1.2, height = 2)
        }
        println("guided star hits over 40 easy rounds: low $low, high $high")
        assertTrue(low <= 10, "low $low")
        assertTrue(high <= 10, "high $high")
    }

    @Test
    fun oneActionTheAdvisedWayLandsInTheGap() {
        for (seed in 1L..20L) {
            val engine = StormEscapeEngine(StormEscapeTuning.make(SkyDifficulty.ADVENTURE), seed)
            val advice = engine.advice ?: continue
            if (advice.steer == SkyGuide.Steer.STAY) continue
            engine.guidedNudge(if (advice.steer == SkyGuide.Steer.LEFT) -1 else 1)
            assertEquals(SkyGuide.Steer.STAY, engine.advice?.steer, "seed $seed")
        }
    }

    @Test
    fun anActionAgainstTheAdviceIsOnlyASmallStep() {
        val engine = StormEscapeEngine(StormEscapeTuning.make(SkyDifficulty.EASY), 3L)
        val advised = engine.advice?.steer
        engine.guidedNudge(if (advised == SkyGuide.Steer.LEFT) 1 else -1)
        assertEquals(SkyGuide.STEP, abs(engine.targetX), 0.001)
    }

    @Test
    fun theWordsPointAtTheGap() {
        assertEquals(SkyGuide.Steer.RIGHT, SkyGuide.advice(0, 0.0, 0.5).steer)
        assertEquals(SkyGuide.Steer.LEFT, SkyGuide.advice(0, 0.5, 0.0).steer)
        assertEquals(SkyGuide.Steer.STAY, SkyGuide.advice(0, 0.3, 0.35).steer)
        assertEquals("Sola kay.", SkyGuide.Steer.LEFT.words)
    }

    @Test
    fun thereIsAdviceFromTheStartAndNoneAfterTheLastRow() {
        val engine = StormEscapeEngine(StormEscapeTuning.make(SkyDifficulty.EASY), 3L)
        assertEquals(0, engine.advice?.row)
        while (engine.outcome == null) engine.advance(0.5)
        assertNull(engine.advice)
    }
}
