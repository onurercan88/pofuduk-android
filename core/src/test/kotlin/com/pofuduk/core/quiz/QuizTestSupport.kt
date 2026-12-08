package com.pofuduk.core.quiz

import java.time.Instant
import kotlin.random.Random

object QuizFixtures {
    /** A bank with the real pool sizes and made-up questions; option "b" is always the right one. */
    fun bank() = MeteorologyQuestionBank(QuizDifficulty.entries.flatMap { level -> (1..level.poolSize).map { question(level, it) } })

    fun question(level: QuizDifficulty, n: Int) = QuizQuestion(
        id = "$level-$n", difficultyLevel = level, topic = "Konu", question = "Soru $n?",
        options = listOf("a", "b", "c", "d").map { QuizAnswer(it, "Seçenek $it") },
        correctOptionId = "b", explanation = "Açıklama.", sourceName = "Kaynak", sourceURL = "https://example.org/$n",
    )

    fun session(seed: Int = 1, seen: List<String> = emptyList()): QuizSession =
        QuizSession(MeteorologyQuizEngine(bank()).makeGame(seen, Random(seed)).questions)

    private val start: Instant = Instant.ofEpochSecond(1_800_000_000)
    fun at(seconds: Double): Instant = start.plusNanos((seconds * 1_000_000_000).toLong())
    fun at(seconds: Int): Instant = at(seconds.toDouble())

    /**
     * Answers the first [count] questions right; the next question is on screen with its countdown running.
     * Returns the game and the time (seconds) it is at.
     */
    fun answered(count: Int, seed: Int = 1): Pair<QuizSession, Int> {
        var session = session(seed).questionAppeared(at(0)).session
        var time = 0
        repeat(count) {
            time += 1
            session = session.answer(session.current.correctOptionId, at(time)).session.advance().questionAppeared(at(time)).session
        }
        return session to time
    }

    fun wrongOption(session: QuizSession): String = session.visibleOptions.first { it.id != session.current.correctOptionId }.id
}

/** Plays a game the way the iOS tests do: each move replaces the game and gives back what happened. */
class QuizGame(var session: QuizSession) {
    fun appear(at: Instant, beingRead: Boolean = false) = take(session.questionAppeared(at, beingRead))
    fun answer(option: String, at: Instant) = take(session.answer(option, at))
    fun right(at: Instant) = answer(session.current.correctOptionId, at)
    fun wrong(at: Instant) = answer(QuizFixtures.wrongOption(session), at)
    fun tick(at: Instant) = take(session.tick(at))
    fun joker(at: Instant, random: Random = Random(2)) = take(session.useJoker(at, random))
    fun back(at: Instant) = take(session.appDidReturn(at))
    fun leave(at: Instant) { session = session.appDidLeave(at) }
    fun startCountdown(at: Instant) { session = session.startCountdown(at) }
    fun advance() { session = session.advance() }

    private fun take(step: QuizStep): List<QuizEvent> {
        session = step.session
        return step.events
    }
}

class InMemoryQuizHistoryStore(var history: QuizHistory = QuizHistory()) : QuizHistoryStore {
    override fun load() = history
    override fun save(history: QuizHistory) { this.history = history }
    override fun clear() { history = QuizHistory() }
}
