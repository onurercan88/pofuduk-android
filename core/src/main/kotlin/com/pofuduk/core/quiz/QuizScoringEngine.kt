package com.pofuduk.core.quiz

import com.pofuduk.core.util.roundedInt

/**
 * Points of the quiz. A right answer adds the level's points at once; a wrong answer or running out of time takes
 * the whole round's points away. The joker changes nothing here.
 */
object QuizScoringEngine {
    fun points(level: QuizDifficulty): Int = when (level) {
        QuizDifficulty.VERY_EASY -> 100
        QuizDifficulty.EASY -> 200
        QuizDifficulty.MEDIUM -> 400
        QuizDifficulty.HARD -> 800
        QuizDifficulty.FINAL -> 2000
    }

    /** 7.100: every question of a game answered right. */
    val maximumScore: Int = QuizDifficulty.entries.sumOf { points(it) * it.questionsPerGame }

    fun score(current: Int, afterCorrect: QuizDifficulty): Int = current + points(afterCorrect)

    /** The round's score after a wrong answer or a timeout. */
    const val SCORE_AFTER_FAILURE = 0

    /** Right answers out of the 15 of a game, as a whole percent. */
    fun percentage(correct: Int): Int = (correct.toDouble() / QuizDifficulty.questionsInGame * 100).roundedInt()
}
