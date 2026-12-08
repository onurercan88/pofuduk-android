package com.pofuduk.core.quiz

/** How a game ended. */
data class QuizResult(
    val outcome: Outcome,
    /** 7.100 after a success, 0 otherwise. */
    val score: Int,
    val correctCount: Int,
    /** Seconds from the first question appearing to the last answer. */
    val duration: Double,
    val jokerUsed: Boolean,
    /** The question the game ended on (1–15). */
    val questionNumber: Int,
) {
    enum class Outcome { SUCCESS, WRONG_ANSWER, TIMED_OUT }

    val isSuccess: Boolean get() = outcome == Outcome.SUCCESS
    val percentage: Int get() = QuizScoringEngine.percentage(correctCount)
}

/** What the result screen says. */
data class QuizResultViewModel(val result: QuizResult) {
    data class Row(val title: String, val value: String)

    val title: String
        get() = when (result.outcome) {
            QuizResult.Outcome.SUCCESS -> QuizTexts.CHAMPION_TITLE
            QuizResult.Outcome.WRONG_ANSWER -> "Tur bitti"
            QuizResult.Outcome.TIMED_OUT -> "Zaman doldu"
        }

    val message: String
        get() = when (result.outcome) {
            QuizResult.Outcome.SUCCESS -> QuizTexts.SUCCESS_MESSAGE
            QuizResult.Outcome.WRONG_ANSWER -> QuizTexts.WRONG_MESSAGE
            QuizResult.Outcome.TIMED_OUT -> QuizTexts.TIMEOUT_MESSAGE
        }

    val scoreText: String get() = QuizTexts.number(result.score)

    val rows: List<Row>
        get() = listOf(
            Row("Toplam puan", "$scoreText / ${QuizTexts.number(QuizScoringEngine.maximumScore)}"),
            Row("Doğru cevap", "${result.correctCount} / ${QuizDifficulty.questionsInGame}"),
            Row("Başarı", "%${result.percentage}"),
            Row("Oyun süresi", QuizTexts.duration(result.duration)),
            Row("50/50 Joker", if (result.jokerUsed) "Kullanıldı" else "Kullanılmadı"),
        )
}
