package com.pofuduk.core.quiz

import com.pofuduk.core.quiz.QuizFixtures.at
import com.pofuduk.core.quiz.QuizResult.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class QuizTimerTest {
    private fun game() = QuizGame(QuizFixtures.session())

    @Test fun timeLimitsPerLevel() {
        assertEquals(listOf(30.0, 45.0, 70.0, 90.0, 120.0), QuizDifficulty.entries.map { it.timeLimit })
    }

    @Test fun everyQuestionOfAGameGetsItsLevelsTime() {
        val game = game()
        val limits = (0 until 15).map { i ->
            game.appear(at(i * 5))
            val limit = game.session.timer.limit
            assertEquals(limit.toInt(), game.session.timer.remainingSeconds(at(i * 5)), "question ${i + 1}")
            game.right(at(i * 5 + 2))
            game.advance()
            limit.toInt()
        }
        assertEquals(listOf(30, 30, 30, 45, 45, 45, 45, 70, 70, 70, 70, 90, 90, 90, 120), limits)
    }

    @Test fun countdownStartsOnlyWhenTheQuestionAppears() {
        val game = game()
        assertFalse(game.session.timer.isRunning)
        assertEquals(30, game.session.timer.remainingSeconds(at(500)))
        assertTrue(game.right(at(1)).isEmpty(), "not on screen yet")
        game.appear(at(100))
        assertEquals(20, game.session.timer.remainingSeconds(at(110)))
    }

    @Test fun redrawingDoesNotRestartTheCountdown() {
        val game = game()
        assertEquals(listOf<QuizEvent>(QuizEvent.QuestionShown(game.session.current.id)), game.appear(at(0)))
        assertTrue(game.appear(at(20)).isEmpty())
        assertEquals(5, game.session.timer.remainingSeconds(at(25)))
    }

    @Test fun answeringStopsTheCountdown() {
        val game = game()
        game.appear(at(0))
        game.right(at(12))
        assertFalse(game.session.timer.isRunning)
        assertEquals(18, game.session.timer.remainingSeconds(at(1000)))
        assertTrue(game.tick(at(1000)).isEmpty(), "an answered question cannot time out")
        assertEquals(QuizPhase.Correct(100), game.session.phase)
    }

    @Test fun runningOutOfTimeFailsTheGame() {
        val game = game()
        val id = game.session.current.id
        game.appear(at(0))
        assertTrue(game.tick(at(29.9)).isEmpty())
        assertEquals(QuizEvent.TimedOut(id), game.tick(at(30)).first())
        assertEquals(QuizPhase.Failed, game.session.phase)
        assertEquals(Outcome.TIMED_OUT, game.session.result?.outcome)
        assertEquals(0, game.session.score)
        assertFalse(game.session.expiredWhileAway)
    }

    @Test fun anAnswerAfterTheDeadlineIsATimeout() {
        val game = game()
        game.appear(at(0))
        game.right(at(30.5))
        assertEquals(Outcome.TIMED_OUT, game.session.result?.outcome)
        assertEquals(0, game.session.score)
    }

    @Test fun timeInTheBackgroundCounts() {
        val game = game()
        game.appear(at(0))
        game.leave(at(5))
        assertTrue(game.back(at(20)).isEmpty())
        assertEquals(10, game.session.timer.remainingSeconds(at(20)))
        assertEquals(QuizPhase.Asking, game.session.phase)
    }

    @Test fun expiringInTheBackgroundIsReported() {
        val game = game()
        game.appear(at(0))
        game.leave(at(5))
        assertEquals(QuizEvent.TimedOut(game.session.current.id), game.back(at(600)).first())
        assertTrue(game.session.expiredWhileAway)
        assertEquals(Outcome.TIMED_OUT, game.session.result?.outcome)
        // The game ended at the deadline, not when the player came back.
        assertEquals(30.0, game.session.result?.duration)
    }

    @Test fun theCountdownNoticingFirstStillReportsTheBackground() {
        val game = game()
        game.appear(at(0))
        game.leave(at(5))
        game.tick(at(90))
        assertTrue(game.session.expiredWhileAway)
        // A return in time is not remembered against the next expiry.
        val other = game()
        other.appear(at(0))
        other.leave(at(5))
        other.back(at(10))
        other.tick(at(31))
        assertFalse(other.session.expiredWhileAway)
    }

    @Test fun aQuestionBeingReadWaitsForTheReadingToEnd() {
        val game = game()
        game.startCountdown(at(0))
        assertFalse(game.session.timer.isRunning, "not on screen yet")
        assertEquals(listOf<QuizEvent>(QuizEvent.QuestionShown(game.session.current.id)), game.appear(at(0), beingRead = true))
        assertTrue(game.session.isCountdownWaiting)
        assertTrue(game.tick(at(300)).isEmpty())
        assertEquals(30, game.session.timer.remainingSeconds(at(300)))

        game.startCountdown(at(300))
        game.startCountdown(at(320))
        assertFalse(game.session.isCountdownWaiting)
        assertEquals(5, game.session.timer.remainingSeconds(at(325)), "started once, when the reading ended")
    }

    @Test fun answeringOrTheJokerEndsTheWait() {
        val answered = game()
        answered.appear(at(0), beingRead = true)
        answered.right(at(4))
        assertEquals(QuizPhase.Correct(100), answered.session.phase)
        answered.advance()
        assertFalse(answered.session.isCountdownWaiting, "the next question is not on screen yet")
        answered.appear(at(6), beingRead = true)
        assertTrue(answered.session.isCountdownWaiting)

        val helped = game()
        helped.appear(at(0), beingRead = true)
        assertTrue(helped.session.canUseJoker)
        assertEquals(listOf<QuizEvent>(QuizEvent.JokerUsed), helped.joker(at(8)))
        assertEquals(20, helped.session.timer.remainingSeconds(at(18)))
    }

    /** Otherwise the reading would be free time to look the answer up in another app. */
    @Test fun leavingDuringTheReadingStartsTheCountdown() {
        val game = game()
        game.appear(at(0), beingRead = true)
        game.leave(at(3))
        game.back(at(60))
        assertEquals(Outcome.TIMED_OUT, game.session.result?.outcome)
        assertTrue(game.session.expiredWhileAway)
    }

    @Test fun urgencySteps() {
        val timer = QuizTimerEngine(45.0).start(at(0))
        assertEquals(QuizTimerUrgency.CALM, timer.urgency(at(0)))
        assertEquals(QuizTimerUrgency.HALFWAY, timer.urgency(at(23)))
        assertEquals(QuizTimerUrgency.HALFWAY, timer.urgency(at(34.5)))
        assertEquals(QuizTimerUrgency.ATTENTION, timer.urgency(at(35)))
        assertEquals(QuizTimerUrgency.CRITICAL, timer.urgency(at(40)))
        assertEquals(0.8, timer.fractionRemaining(at(9)), 0.0001)
    }
}
