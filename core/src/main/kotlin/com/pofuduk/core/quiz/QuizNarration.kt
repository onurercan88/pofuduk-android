package com.pofuduk.core.quiz

import com.pofuduk.core.speech.SentenceSegmenter
import com.pofuduk.core.speech.TextRange

/**
 * A sentence Pofuduk says in the quiz, and where the same words stand on screen, so that they are marked there
 * instead of being written a second time.
 */
data class QuizSpokenLine(
    val text: String,
    val place: Place = Place.Nowhere,
    /**
     * Where [text] begins in the words on screen (UTF-16). Negative: it starts with words that are not there
     * ("A şıkkı: ").
     */
    val offset: Int = 0,
) {
    sealed interface Place {
        /** Only said: the screen already shows it in another way ("Soru 1.", "Doğru! 100 puan kazandın."). */
        data object Nowhere : Place
        data object Question : Place
        data class Option(val id: String) : Place

        /** What Pofuduk has to say: the joker's, the lost round's or the champion's message. */
        data object Message : Place
        data object Explanation : Place
    }

    /** The part of [shown] to mark while [word] (a range in [text]) is being said; null = nothing to mark. */
    fun mark(word: TextRange, shown: String): TextRange? {
        val start = maxOf(0, word.location + offset)
        val end = minOf(shown.length, word.location + word.length + offset)
        return if (start < end) TextRange(start, end - start) else null
    }
}

/** What Pofuduk reads out in each moment of the quiz. */
object QuizNarration {
    val joker = listOf(QuizSpokenLine(QuizTexts.JOKER_MESSAGE, QuizSpokenLine.Place.Message))

    /** The question, then the options on screen. */
    fun question(number: Int, question: QuizQuestion, options: List<QuizAnswer>): List<QuizSpokenLine> =
        QuizTexts.spokenQuestion(number, question, options).mapIndexed { index, text ->
            when (index) {
                0 -> QuizSpokenLine(text)
                1 -> QuizSpokenLine(text, QuizSpokenLine.Place.Question)
                else -> {
                    val leadIn = "${QuizTexts.letter(index - 2)} şıkkı: ".length
                    QuizSpokenLine(text, QuizSpokenLine.Place.Option(options[index - 2].id), -leadIn)
                }
            }
        }

    fun correct(points: Int, isChampion: Boolean, question: QuizQuestion): List<QuizSpokenLine> {
        val cheer = if (isChampion) {
            QuizSpokenLine(QuizTexts.SUCCESS_MESSAGE, QuizSpokenLine.Place.Message)
        } else {
            QuizSpokenLine(QuizTexts.correctMessage(points))
        }
        return listOf(cheer) + paragraph(question.explanation, QuizSpokenLine.Place.Explanation)
    }

    /** A lost round: Pofuduk's words, the right answer and why. */
    fun failure(message: String, question: QuizQuestion): List<QuizSpokenLine> {
        val answer = QuizSpokenLine(
            QuizTexts.spokenCorrectAnswer(question), QuizSpokenLine.Place.Option(question.correctOptionId),
            -"Doğru cevap: ".length,
        )
        return paragraph(message, QuizSpokenLine.Place.Message) + answer +
            paragraph(question.explanation, QuizSpokenLine.Place.Explanation)
    }

    /** A text shown whole on screen and said sentence by sentence. */
    private fun paragraph(text: String, place: QuizSpokenLine.Place): List<QuizSpokenLine> {
        var from = 0
        return SentenceSegmenter.split(text).map { sentence ->
            val found = text.indexOf(sentence, from)
            if (found < 0) {
                QuizSpokenLine(sentence)
            } else {
                from = found + sentence.length
                QuizSpokenLine(sentence, place, found)
            }
        }
    }
}
