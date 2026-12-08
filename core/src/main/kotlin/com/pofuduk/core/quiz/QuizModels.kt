package com.pofuduk.core.quiz

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.URI

/** "Pofuduk Meteoroloji Bilgi Yarışması": the five levels, in the fixed order of a game. */
@Serializable
enum class QuizDifficulty {
    @SerialName("veryEasy") VERY_EASY,
    @SerialName("easy") EASY,
    @SerialName("medium") MEDIUM,
    @SerialName("hard") HARD,
    @SerialName("final") FINAL;

    /** Which questions of a game (1–15) come from this level. */
    val questionNumbers: IntRange
        get() = when (this) {
            VERY_EASY -> 1..3
            EASY -> 4..7
            MEDIUM -> 8..11
            HARD -> 12..14
            FINAL -> 15..15
        }

    val questionsPerGame: Int get() = questionNumbers.count()

    /** How many questions the level's file holds. */
    val poolSize: Int
        get() = when (this) {
            VERY_EASY -> 50
            EASY -> 40
            MEDIUM -> 35
            HARD -> 25
            FINAL -> 15
        }

    /** Seconds to answer. */
    val timeLimit: Double
        get() = when (this) {
            VERY_EASY -> 30.0
            EASY -> 45.0
            MEDIUM -> 70.0
            HARD -> 90.0
            FINAL -> 120.0
        }

    val turkishName: String
        get() = when (this) {
            VERY_EASY -> "Çok basit"
            EASY -> "Basit"
            MEDIUM -> "Biraz zor"
            HARD -> "Zor"
            FINAL -> "Final"
        }

    /** The JSON file of the level, without ".json". */
    val resourceName: String
        get() = when (this) {
            VERY_EASY -> "quiz_very_easy"
            EASY -> "quiz_easy"
            MEDIUM -> "quiz_medium"
            HARD -> "quiz_hard"
            FINAL -> "quiz_final"
        }

    companion object {
        val questionsInGame: Int get() = entries.sumOf { it.questionsPerGame }
        val bankSize: Int get() = entries.sumOf { it.poolSize }
    }
}

/** One of the four options of a question. `id` stays with the text when the options are shuffled. */
@Serializable
data class QuizAnswer(val id: String, val text: String)

@Serializable
data class QuizQuestion(
    val id: String,
    val difficultyLevel: QuizDifficulty,
    val topic: String,
    val question: String,
    val options: List<QuizAnswer>,
    val correctOptionId: String,
    val explanation: String,
    val sourceName: String,
    val sourceURL: String,
) {
    val correctAnswer: QuizAnswer? get() = options.firstOrNull { it.id == correctOptionId }

    /** null for anything that is not a web address. */
    val sourceLink: URI?
        get() = runCatching { URI(sourceURL) }.getOrNull()?.takeIf { it.scheme == "https" && !it.host.isNullOrEmpty() }
}
