package com.pofuduk.core.quiz

import kotlin.random.Random

/** The questions chosen for one game. */
data class QuizGamePlan(
    /** 15 questions in playing order (easy to final), their options shuffled. */
    val questions: List<QuizQuestion>,
    /** Ids to drop from the "already asked" record, because their level has run out of new questions. */
    val forgottenIds: Set<String>,
)

/** Chooses the questions of a game: random within each level, new ones first. */
class MeteorologyQuizEngine(val bank: MeteorologyQuestionBank) {
    /** @param seen ids already asked in earlier games, oldest first. */
    fun makeGame(seen: List<String>, random: Random = Random.Default): QuizGamePlan {
        val questions = mutableListOf<QuizQuestion>()
        val forgotten = mutableSetOf<String>()
        val asked = seen.toSet()
        for (level in QuizDifficulty.entries) {
            val pool = bank.questions(level)
            val needed = level.questionsPerGame
            val picked = pool.filter { it.id !in asked }.shuffled(random).take(needed).toMutableList()
            if (picked.size < needed) {
                // The level has run out: start it again, but leave out the ones asked most recently.
                val poolIds = pool.map { it.id }.toSet()
                val seenHere = seen.filter { it in poolIds }
                val keep = maxOf(0, minOf(pool.size / 4, pool.size - needed))
                val recent = seenHere.takeLast(keep).toSet()
                val pickedIds = picked.map { it.id }.toSet()
                val again = pool.filter { it.id !in recent && it.id !in pickedIds }
                picked += again.shuffled(random).take(needed - picked.size)
                forgotten += seenHere.toSet() - recent
            }
            questions += picked.map { it.copy(options = it.options.shuffled(random)) }
        }
        return QuizGamePlan(questions, forgotten)
    }
}

/** "Yarı-Yarıya Joker": takes away two wrong options, so the right one and one random wrong one are left. */
object FiftyFiftyJokerEngine {
    fun optionsToRemove(question: QuizQuestion, random: Random = Random.Default): Set<String> =
        question.options.map { it.id }.filter { it != question.correctOptionId }.shuffled(random).take(2).toSet()
}
