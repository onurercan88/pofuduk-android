package com.pofuduk.core.quiz

import com.pofuduk.core.store.JsonStore
import com.pofuduk.core.store.KeyValueStore
import com.pofuduk.core.util.InstantSerializer
import kotlinx.serialization.Serializable
import java.time.Instant

/** What is remembered about past games, on this device only. */
@Serializable
data class QuizHistory(
    /** Games that reached an end: successful ones and reset ones. */
    val completedGames: Int = 0,
    val successfulGames: Int = 0,
    /** Ended by a wrong answer or a timeout, score back to 0. */
    val resetGames: Int = 0,
    /** Best score of a successful game. */
    val bestScore: Int = 0,
    val totalCorrect: Int = 0,
    val totalWrong: Int = 0,
    val timedOutQuestions: Int = 0,
    val jokersUsed: Int = 0,
    val bestPercentage: Int = 0,
    @Serializable(with = InstantSerializer::class) val lastPlayedAt: Instant? = null,
    /** Questions answered wrong or not in time, newest first. */
    val missedQuestionIds: List<String> = emptyList(),
    /** Questions already asked, oldest first (used to ask new ones first). */
    val seenQuestionIds: List<String> = emptyList(),
) {
    fun apply(event: QuizEvent, now: Instant): QuizHistory = when (event) {
        is QuizEvent.QuestionShown -> copy(seenQuestionIds = seenQuestionIds - event.id + event.id, lastPlayedAt = now)
        QuizEvent.JokerUsed -> copy(jokersUsed = jokersUsed + 1)
        is QuizEvent.AnsweredCorrectly -> copy(totalCorrect = totalCorrect + 1)
        is QuizEvent.AnsweredWrongly -> copy(totalWrong = totalWrong + 1).miss(event.id)
        is QuizEvent.TimedOut -> copy(timedOutQuestions = timedOutQuestions + 1).miss(event.id)
        is QuizEvent.Finished -> {
            val result = event.result
            copy(
                completedGames = completedGames + 1,
                successfulGames = successfulGames + if (result.isSuccess) 1 else 0,
                resetGames = resetGames + if (result.isSuccess) 0 else 1,
                bestScore = if (result.isSuccess) maxOf(bestScore, result.score) else bestScore,
                bestPercentage = maxOf(bestPercentage, result.percentage),
                lastPlayedAt = now,
            )
        }
    }

    fun forget(ids: Set<String>): QuizHistory = copy(seenQuestionIds = seenQuestionIds.filter { it !in ids })

    private fun miss(id: String): QuizHistory = copy(missedQuestionIds = listOf(id) + missedQuestionIds.filter { it != id })
}

interface QuizHistoryStore {
    fun load(): QuizHistory
    fun save(history: QuizHistory)
    fun clear()
}

class KeyValueQuizHistoryStore(store: KeyValueStore) : QuizHistoryStore {
    private val json = JsonStore(store, "pofuduk.quizHistory", QuizHistory.serializer())

    override fun load(): QuizHistory = json.load() ?: QuizHistory()
    override fun save(history: QuizHistory) = json.save(history)
    override fun clear() = json.clear()
}

/** Keeps the stored history up to date with what happens in a game. */
class QuizHistoryManager(private val store: QuizHistoryStore) {
    val history: QuizHistory get() = store.load()

    fun record(events: List<QuizEvent>, now: Instant) {
        if (events.isEmpty()) return
        store.save(events.fold(store.load()) { history, event -> history.apply(event, now) })
    }

    fun forget(ids: Set<String>) {
        if (ids.isNotEmpty()) store.save(store.load().forget(ids))
    }

    fun reset() = store.clear()
}
