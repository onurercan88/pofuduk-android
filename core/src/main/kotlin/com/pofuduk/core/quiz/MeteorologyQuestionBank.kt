package com.pofuduk.core.quiz

import com.pofuduk.core.store.CoreJson
import kotlinx.serialization.builtins.ListSerializer

/** All questions of the quiz, by level. Built from the five JSON files in `resources/quiz` (same files as iOS). */
class MeteorologyQuestionBank(questions: List<QuizQuestion>) {
    class LoadException(val problems: List<String>) : Exception(problems.joinToString("; "))

    private val pools: Map<QuizDifficulty, List<QuizQuestion>>

    init {
        val problems = problems(questions)
        if (problems.isNotEmpty()) throw LoadException(problems)
        pools = questions.groupBy { it.difficultyLevel }
    }

    fun questions(level: QuizDifficulty): List<QuizQuestion> = pools[level].orEmpty()
    val count: Int get() = pools.values.sumOf { it.size }

    fun question(id: String): QuizQuestion? =
        QuizDifficulty.entries.firstNotNullOfOrNull { level -> questions(level).firstOrNull { it.id == id } }

    companion object {
        /** @param text the contents of a level's file ([QuizDifficulty.resourceName] + ".json"). */
        fun load(text: (QuizDifficulty) -> String): MeteorologyQuestionBank {
            val all = mutableListOf<QuizQuestion>()
            for (level in QuizDifficulty.entries) {
                val questions = CoreJson.decodeFromString(ListSerializer(QuizQuestion.serializer()), text(level))
                val strays = questions.filter { it.difficultyLevel != level }.map { "${it.id}: wrong file for its level" }
                if (strays.isNotEmpty()) throw LoadException(strays)
                all += questions
            }
            return MeteorologyQuestionBank(all)
        }

        /** The questions that ship with the app. No network. */
        fun shipped(): MeteorologyQuestionBank = load { level ->
            val path = "/quiz/${level.resourceName}.json"
            val stream = MeteorologyQuestionBank::class.java.getResourceAsStream(path) ?: throw LoadException(listOf("$path: missing"))
            stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }

        /** What makes a set of questions unplayable. The exact pool sizes are checked by the tests. */
        fun problems(questions: List<QuizQuestion>): List<String> {
            val problems = mutableListOf<String>()
            val ids = mutableSetOf<String>()
            for (q in questions) {
                fun bad(text: String) {
                    problems += "${q.id}: $text"
                }
                if (!ids.add(q.id)) bad("duplicate id")
                if (q.options.size != 4) bad("needs 4 options")
                if (q.options.map { it.id }.toSet().size != q.options.size) bad("option ids repeat")
                if (q.options.map { it.text }.toSet().size != q.options.size) bad("option texts repeat")
                if (q.options.count { it.id == q.correctOptionId } != 1) bad("needs exactly one correct option")
                if (listOf(q.topic, q.question, q.explanation, q.sourceName).any { it.isEmpty() } ||
                    q.options.any { it.text.isEmpty() }
                ) {
                    bad("empty text")
                }
                if (q.sourceLink == null) bad("source is not a web address")
            }
            for (level in QuizDifficulty.entries) {
                if (questions.count { it.difficultyLevel == level } < level.questionsPerGame) {
                    problems += "$level: not enough questions for one game"
                }
            }
            return problems
        }
    }
}
