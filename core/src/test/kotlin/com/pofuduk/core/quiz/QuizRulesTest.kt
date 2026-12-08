package com.pofuduk.core.quiz

import com.pofuduk.core.quiz.QuizFixtures.at
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Points, the reset rule and the joker. */
class QuizRulesTest {
    @Test fun pointsPerLevelAndMaximum() {
        assertEquals(listOf(100, 200, 400, 800, 2000), QuizDifficulty.entries.map(QuizScoringEngine::points))
        assertEquals(7100, QuizScoringEngine.maximumScore)
        assertEquals(15, QuizDifficulty.questionsInGame)
        assertEquals(165, QuizDifficulty.bankSize)
        assertEquals((1..15).toList(), QuizDifficulty.entries.flatMap { it.questionNumbers })
    }

    @Test fun aPerfectGameEarns7100AndPointsAreAddedAtOnce() {
        val game = QuizGame(QuizFixtures.session())
        val scores = (0 until 15).map { i ->
            game.appear(at(i * 10))
            game.right(at(i * 10 + 3))
            val score = game.session.score
            game.advance()
            score
        }
        assertEquals(listOf(100, 200, 300, 500, 700, 900, 1100, 1500, 1900, 2300, 2700, 3500, 4300, 5100, 7100), scores)
        assertEquals(QuizPhase.Completed, game.session.phase)
        assertEquals(QuizResult(QuizResult.Outcome.SUCCESS, 7100, 15, 143.0, false, 15), game.session.result)
        assertEquals(100, game.session.result?.percentage)
    }

    @Test fun theJokerDoesNotChangeThePoints() {
        val (session, time) = QuizFixtures.answered(3)
        val game = QuizGame(session)
        game.joker(at(time + 1))
        assertEquals(300, game.session.score)
        game.right(at(time + 2))
        assertEquals(500, game.session.score)
    }

    private fun checkReset(number: Int) {
        val (session, time) = QuizFixtures.answered(number - 1)
        val game = QuizGame(session)
        assertEquals(number, game.session.number)
        game.joker(at(time + 1))
        val id = game.session.current.id
        val events = game.wrong(at(time + 2))

        assertEquals(QuizEvent.AnsweredWrongly(id), events.first())
        assertEquals(QuizPhase.Failed, game.session.phase)
        assertEquals(0, game.session.score)
        assertEquals(0, game.session.result?.score)
        assertEquals(number - 1, game.session.result?.correctCount)
        assertEquals(number, game.session.result?.questionNumber)
        // The game is over: nothing else is accepted.
        assertTrue(game.right(at(time + 3)).isEmpty())
        assertTrue(game.tick(at(time + 999)).isEmpty())
        game.advance()
        assertEquals(QuizPhase.Failed, game.session.phase)
        assertEquals(number, game.session.number)

        // Playing again: question 1, another 15 questions, the joker is back.
        val seen = game.session.questions.take(number).map { it.id }
        val again = QuizFixtures.session(seed = 99, seen = seen)
        assertEquals(1, again.number)
        assertEquals(0, again.score)
        assertFalse(again.jokerUsed)
        assertNotEquals(game.session.questions.map { it.id }, again.questions.map { it.id })
        assertTrue(again.questions.none { it.id in seen })
    }

    @Test fun wrongAnswerOnTheFirstQuestion() = checkReset(1)
    @Test fun wrongAnswerOnTheTenthQuestion() = checkReset(10)
    @Test fun wrongAnswerOnTheFinal() = checkReset(15)

    @Test fun timingOutLaterAlsoClearsTheScore() {
        val (session, time) = QuizFixtures.answered(9)
        assertTrue(session.score > 0)
        val game = QuizGame(session)
        game.tick(at(time + 70))
        assertEquals(0, game.session.score)
        assertEquals(QuizResult.Outcome.TIMED_OUT, game.session.result?.outcome)
    }

    @Test fun percentage() {
        assertEquals(0, QuizScoringEngine.percentage(0))
        assertEquals(47, QuizScoringEngine.percentage(7))
        assertEquals(100, QuizScoringEngine.percentage(15))
    }

    private fun checkJoker(number: Int) {
        val (session, time) = QuizFixtures.answered(number - 1)
        val game = QuizGame(session)
        val random = Random(5)
        assertTrue(game.session.canUseJoker)
        val before = game.session.timer
        assertEquals(listOf<QuizEvent>(QuizEvent.JokerUsed), game.joker(at(time + 4), random))
        assertEquals(2, game.session.removedOptionIds.size)
        assertFalse(game.session.current.correctOptionId in game.session.removedOptionIds)
        assertEquals(2, game.session.visibleOptions.size)
        assertTrue(game.session.visibleOptions.any { it.id == game.session.current.correctOptionId })
        // The countdown neither stops nor gets longer.
        assertEquals(before, game.session.timer)
        assertTrue(game.session.timer.isRunning)
        // Once per game.
        assertFalse(game.session.canUseJoker)
        assertTrue(game.joker(at(time + 5), random).isEmpty())
        // A removed option cannot be chosen.
        assertTrue(game.answer(game.session.removedOptionIds.first(), at(time + 5)).isEmpty())
        assertEquals(QuizPhase.Asking, game.session.phase)
    }

    @Test fun jokerOnTheFirstQuestion() = checkJoker(1)
    @Test fun jokerOnAMiddleQuestion() = checkJoker(8)
    @Test fun jokerOnTheFinal() = checkJoker(15)

    @Test fun bothWrongOptionsCanBeTheOneThatStays() {
        val question = QuizFixtures.question(QuizDifficulty.EASY, 1)
        val kept = (0 until 60).flatMap { seed ->
            val removed = FiftyFiftyJokerEngine.optionsToRemove(question, Random(seed))
            question.options.map { it.id }.filter { it !in removed && it != question.correctOptionId }
        }.toSet()
        assertEquals(setOf("a", "c", "d"), kept)
    }

    @Test fun anUnusedJokerStaysForLaterAndTheRemovedOptionsReturnOnTheNextQuestion() {
        val (session, time) = QuizFixtures.answered(5)
        assertTrue(session.canUseJoker, "still unused after five questions")
        val game = QuizGame(session)
        game.joker(at(time + 1))
        game.right(at(time + 2))
        assertFalse(game.session.canUseJoker)
        game.advance()
        game.appear(at(time + 3))
        assertEquals(4, game.session.visibleOptions.size)
        assertFalse(game.session.canUseJoker)
        assertTrue(game.session.jokerUsed)
    }

    @Test fun noJokerAfterTimeIsUpOrAfterAWrongAnswer() {
        val late = QuizGame(QuizFixtures.session())
        late.appear(at(0))
        assertTrue(late.joker(at(31)).isEmpty(), "time is up, even before the tick")
        late.tick(at(31))
        assertTrue(late.joker(at(31)).isEmpty())
        assertFalse(late.session.jokerUsed)

        val lost = QuizGame(QuizFixtures.session())
        lost.appear(at(0))
        lost.wrong(at(1))
        assertFalse(lost.session.canUseJoker)
        assertTrue(lost.joker(at(2)).isEmpty())
    }
}
