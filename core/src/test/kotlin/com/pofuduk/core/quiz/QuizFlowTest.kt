package com.pofuduk.core.quiz

import com.pofuduk.core.quiz.QuizFixtures.at
import com.pofuduk.core.speech.TextRange
import com.pofuduk.core.store.InMemoryKeyValueStore
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Choosing the questions, the order of a game, what is remembered about it and what is read out. */
class QuizFlowTest {
    private val engine = MeteorologyQuizEngine(QuizFixtures.bank())

    @Test fun aGameHasFifteenDifferentQuestionsInLevelOrder() {
        val levels = QuizDifficulty.entries.flatMap { level -> List(level.questionsPerGame) { level } }
        for (seed in 0 until 50) {
            val questions = engine.makeGame(emptyList(), Random(seed)).questions
            assertEquals(15, questions.size)
            assertEquals(15, questions.map { it.id }.toSet().size)
            assertEquals(levels, questions.map { it.difficultyLevel })
        }
    }

    @Test fun optionsAreShuffledAndTheRightOneStaysRight() {
        val positions = mutableSetOf<Int>()
        for (seed in 0 until 40) {
            for (question in engine.makeGame(emptyList(), Random(seed)).questions) {
                assertEquals(setOf("a", "b", "c", "d"), question.options.map { it.id }.toSet())
                assertEquals("Seçenek b", question.correctAnswer?.text)
                positions += question.options.indexOfFirst { it.id == question.correctOptionId }
            }
        }
        assertEquals(setOf(0, 1, 2, 3), positions)
    }

    @Test fun questionsAskedBeforeDoNotComeBackWhileThereAreNewOnes() {
        val seen = mutableListOf<String>()
        val random = Random(11)
        // 8 games: the most every level can fill without repeating (medium 35 / 4, hard 25 / 3).
        for (game in 1..8) {
            val plan = engine.makeGame(seen, random)
            assertTrue(plan.forgottenIds.isEmpty(), "game $game")
            assertTrue(plan.questions.none { it.id in seen }, "game $game")
            seen += plan.questions.map { it.id }
        }
    }

    @Test fun anExhaustedLevelStartsAgainWithoutTheLatestOnes() {
        val seen = mutableListOf<String>()
        val random = Random(12)
        val finals = (1..60).map {
            val plan = engine.makeGame(seen, random)
            assertEquals(15, plan.questions.map { q -> q.id }.toSet().size)
            seen.removeAll(plan.forgottenIds)
            for (question in plan.questions) {
                seen.remove(question.id)
                seen += question.id
            }
            plan.questions[14].id
        }
        assertEquals(15, finals.take(15).toSet().size)
        // No final question returns within the next three games.
        for (i in 3 until finals.size) assertTrue(finals[i] !in finals.subList(i - 3, i), "game ${i + 1}")
    }

    @Test fun theLastUnseenQuestionIsUsedBeforeALevelStartsAgain() {
        val finals = engine.bank.questions(QuizDifficulty.FINAL).map { it.id }
        val plan = engine.makeGame(finals.dropLast(1), Random(13))
        assertEquals(finals.last(), plan.questions[14].id)
        assertTrue(plan.forgottenIds.isEmpty())
    }

    @Test fun anAnswerCountsOnlyOnce() {
        val game = QuizGame(QuizFixtures.session())
        game.appear(at(0))
        assertTrue(game.right(at(1)).isNotEmpty())
        assertTrue(game.right(at(1)).isEmpty())
        assertTrue(game.answer("a", at(2)).isEmpty())
        assertEquals(100, game.session.score)
        assertEquals(1, game.session.correctCount)
        assertEquals(QuizPhase.Correct(100), game.session.phase, "the explanation comes before the next question")
        assertEquals(1, game.session.number)
    }

    @Test fun theFinalAndTheSuccessScreen() {
        val (session, time) = QuizFixtures.answered(14)
        assertTrue(session.isFinalQuestion)
        assertEquals(120.0, session.timer.limit)
        val game = QuizGame(session)
        val events = game.right(at(time + 30))
        assertEquals(QuizPhase.Correct(2000), game.session.phase, "the final is celebrated before the result")
        val result = (events.last() as QuizEvent.Finished).result
        assertTrue(result.isSuccess)
        game.advance()
        assertEquals(QuizPhase.Completed, game.session.phase)

        val screen = QuizResultViewModel(result)
        assertEquals("Pofuduk'un Baş Meteoroloğu", screen.title)
        assertEquals("İnanılmaz! Sen artık Pofuduk'un Baş Meteoroloğusun!", screen.message)
        assertEquals(listOf("7.100 / 7.100", "15 / 15", "%100", "44 sn", "Kullanılmadı"), screen.rows.map { it.value })
    }

    @Test fun theFailureScreensShowZeroPoints() {
        val (session, time) = QuizFixtures.answered(6)
        val lost = QuizGame(session)
        lost.wrong(at(time + 1))
        val wrong = QuizResultViewModel(lost.session.result!!)
        assertEquals("0", wrong.scoreText)
        assertEquals(
            "Ahh, bu kez olmadı! Doğru cevabı birlikte öğrenelim. Ama dikkat et, bütün turun puanı sıfırlandı!",
            wrong.message,
        )
        assertEquals("6 / 15", wrong.rows[1].value)

        val late = QuizGame(QuizFixtures.session())
        late.appear(at(0))
        late.tick(at(60))
        val timeout = QuizResultViewModel(late.session.result!!)
        assertEquals("0", timeout.scoreText)
        assertEquals(
            "Zaman doldu! Bu soruda biraz daha hızlı olmalıydın. Ama üzülme, yeni bir turda yeniden deneyebiliriz!",
            timeout.message,
        )
    }

    @Test fun historyKeepsTheCounts() {
        val manager = QuizHistoryManager(InMemoryQuizHistoryStore())

        // A won game with the joker.
        val won = QuizGame(QuizFixtures.session(seed = 20))
        for (i in 0 until 15) {
            val t = i * 10
            manager.record(won.appear(at(t)), at(t))
            if (i == 4) manager.record(won.joker(at(t + 1), Random(6)), at(t + 1))
            manager.record(won.right(at(t + 2)), at(t + 2))
            won.advance()
        }
        // A game lost on question 2, then one that ran out of time.
        val lost = QuizGame(QuizFixtures.session(seed = 21))
        manager.record(lost.appear(at(200)), at(200))
        manager.record(lost.right(at(201)), at(201))
        lost.advance()
        manager.record(lost.appear(at(202)), at(202))
        val wrongId = lost.session.current.id
        manager.record(lost.wrong(at(203)), at(203))
        val late = QuizGame(QuizFixtures.session(seed = 22))
        manager.record(late.appear(at(300)), at(300))
        val lateId = late.session.current.id
        manager.record(late.tick(at(330)), at(330))

        val history = manager.history
        assertEquals(3, history.completedGames)
        assertEquals(1, history.successfulGames)
        assertEquals(2, history.resetGames)
        assertEquals(7100, history.bestScore)
        assertEquals(16, history.totalCorrect)
        assertEquals(1, history.totalWrong)
        assertEquals(1, history.timedOutQuestions)
        assertEquals(1, history.jokersUsed)
        assertEquals(100, history.bestPercentage)
        assertEquals(at(330), history.lastPlayedAt)
        assertEquals(listOf(lateId, wrongId), history.missedQuestionIds)
        assertEquals(lateId, history.seenQuestionIds.last())

        manager.reset()
        assertEquals(QuizHistory(), manager.history)
    }

    @Test fun historyIsStoredOnTheDevice() {
        val store = InMemoryKeyValueStore()
        val manager = QuizHistoryManager(KeyValueQuizHistoryStore(store))
        manager.record(listOf(QuizEvent.QuestionShown("x"), QuizEvent.AnsweredWrongly("x")), at(0))
        val reloaded = QuizHistoryManager(KeyValueQuizHistoryStore(store)).history
        assertEquals(1, reloaded.totalWrong)
        assertEquals(listOf("x"), reloaded.missedQuestionIds)
        assertEquals(at(0), reloaded.lastPlayedAt)
        manager.forget(setOf("x"))
        assertTrue(manager.history.seenQuestionIds.isEmpty())
        manager.reset()
        assertEquals(QuizHistory(), manager.history)
    }

    @Test fun brokenQuestionsAreRefused() {
        val noRight = QuizFixtures.question(QuizDifficulty.FINAL, 1).copy(correctOptionId = "z", sourceURL = "ftp://x")
        val problems = MeteorologyQuestionBank.problems(listOf(noRight, noRight))
        assertTrue(problems.any { it.endsWith("duplicate id") })
        assertTrue(problems.any { it.endsWith("needs exactly one correct option") })
        assertTrue(problems.any { it.endsWith("source is not a web address") })
        assertFailsWith<MeteorologyQuestionBank.LoadException> { MeteorologyQuestionBank(listOf(noRight)) }
    }

    @Test fun texts() {
        assertEquals("100", QuizTexts.number(100))
        assertEquals("2.000", QuizTexts.number(2000))
        assertEquals("7.100", QuizTexts.number(7100))
        assertEquals("4 dk 12 sn", QuizTexts.duration(252.0))
        assertEquals(
            listOf("Soru 4.", "Soru 1?", "A şıkkı: Sis."),
            QuizTexts.spokenQuestion(4, QuizFixtures.question(QuizDifficulty.EASY, 1), listOf(QuizAnswer("a", "Sis"))),
        )
    }

    // What is read aloud is marked on the words already on screen.

    private val fog = QuizQuestion(
        id = "q", difficultyLevel = QuizDifficulty.EASY, topic = "Bulutlar", question = "Sis nedir?",
        options = listOf(QuizAnswer("a", "Yere yakın bulut"), QuizAnswer("b", "Duman")), correctOptionId = "a",
        explanation = "Sis bir buluttur. Yere değer.", sourceName = "WMO", sourceURL = "https://wmo.int",
    )

    private fun marked(line: QuizSpokenLine, word: String, shown: String): String? {
        val found = line.text.indexOf(word)
        if (found < 0) return null
        val range = line.mark(TextRange(found, word.length), shown) ?: return null
        return shown.substring(range.location, range.location + range.length)
    }

    @Test fun optionWordsAreMarkedInTheOption() {
        val lines = QuizNarration.question(1, fog, fog.options)
        assertEquals(
            listOf(
                QuizSpokenLine.Place.Nowhere, QuizSpokenLine.Place.Question, QuizSpokenLine.Place.Option("a"),
                QuizSpokenLine.Place.Option("b"),
            ),
            lines.map { it.place },
        )
        assertEquals("nedir?", marked(lines[1], "nedir?", fog.question))
        assertNull(marked(lines[2], "şıkkı:", "Yere yakın bulut"), "the lead-in is not on screen")
        assertEquals("Yere", marked(lines[2], "Yere", "Yere yakın bulut"))
        assertEquals("bulut", marked(lines[2], "bulut.", "Yere yakın bulut"), "without the added full stop")
    }

    @Test fun aLostRoundMarksMessageAnswerAndExplanation() {
        val message = QuizTexts.TIMEOUT_MESSAGE
        val lines = QuizNarration.failure(message, fog)
        val m = QuizSpokenLine.Place.Message
        val e = QuizSpokenLine.Place.Explanation
        assertEquals(listOf(m, m, m, QuizSpokenLine.Place.Option("a"), e, e), lines.map { it.place })
        assertEquals("üzülme,", marked(lines[2], "üzülme,", message))
        assertEquals("yakın", marked(lines[3], "yakın", "Yere yakın bulut"))
        assertEquals("değer.", marked(lines[5], "değer.", fog.explanation))
    }

    @Test fun aRightAnswerMarksTheExplanation() {
        val e = QuizSpokenLine.Place.Explanation
        val lines = QuizNarration.correct(200, isChampion = false, question = fog)
        assertEquals(listOf(QuizSpokenLine.Place.Nowhere, e, e), lines.map { it.place })
        val champion = QuizNarration.correct(2000, isChampion = true, question = fog)
        assertEquals(QuizSpokenLine(QuizTexts.SUCCESS_MESSAGE, QuizSpokenLine.Place.Message), champion.first())
    }
}
