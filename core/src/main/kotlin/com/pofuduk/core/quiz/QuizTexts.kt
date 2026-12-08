package com.pofuduk.core.quiz

import com.pofuduk.core.util.roundedInt
import kotlin.math.abs

/** The Turkish words of the quiz. Spoken sentences go through `SpeechTextNormalizer` like all of Pofuduk's. */
object QuizTexts {
    const val CARD_TITLE = "Bilgi Yarışması"
    const val CARD_SUBTITLE = "Ne kadar meteoroloji biliyorsun? Pofuduk ile kendini dene!"
    const val GAME_TITLE = "Pofuduk Meteoroloji Bilgi Yarışması"

    const val TIMEOUT_MESSAGE =
        "Zaman doldu! Bu soruda biraz daha hızlı olmalıydın. Ama üzülme, yeni bir turda yeniden deneyebiliriz!"
    const val WRONG_MESSAGE =
        "Ahh, bu kez olmadı! Doğru cevabı birlikte öğrenelim. Ama dikkat et, bütün turun puanı sıfırlandı!"
    const val JOKER_MESSAGE = "İşte sana küçük bir yardım! İki yanlış seçeneği eledim. Şimdi karar senin!"
    const val SUCCESS_MESSAGE = "İnanılmaz! Sen artık Pofuduk'un Baş Meteoroloğusun!"
    const val CHAMPION_TITLE = "Pofuduk'un Baş Meteoroloğu"
    const val EXPIRED_WHILE_AWAY = "Süre, sen uygulamadan ayrıyken doldu."

    const val JOKER_AVAILABLE = "50/50 Joker – 1 Hak"
    const val JOKER_SPENT = "Joker Kullanıldı"

    val rules = listOf(
        "15 soru: kolaydan zora, sonuncusu Final.",
        "Her sorunun süresi var; süre biterse tur biter.",
        "Tek yanlış, turun bütün puanını sıfırlar.",
        "Bir turda bir kez 50/50 joker kullanabilirsin.",
    )

    /** "A", "B", "C", "D" by position on screen. */
    fun letter(position: Int): String = listOf("A", "B", "C", "D").getOrElse(position) { "?" }

    /** 7100 → "7.100". */
    fun number(value: Int): String {
        val digits = abs(value).toString().reversed().chunked(3).joinToString(".").reversed()
        return if (value < 0) "-$digits" else digits
    }

    fun duration(seconds: Double): String {
        val total = seconds.roundedInt()
        val minutes = total / 60
        val rest = total % 60
        return if (minutes > 0) "$minutes dk $rest sn" else "$rest sn"
    }

    fun correctMessage(points: Int): String = "Doğru! ${number(points)} puan kazandın."

    /** The question read aloud, then the options still on screen. */
    fun spokenQuestion(number: Int, question: QuizQuestion, options: List<QuizAnswer>): List<String> =
        listOf("Soru $number.", question.question) +
            options.mapIndexed { position, option -> "${letter(position)} şıkkı: ${sentence(option.text)}" }

    fun spokenCorrectAnswer(question: QuizQuestion): String = "Doğru cevap: ${sentence(question.correctAnswer?.text.orEmpty())}"

    /** With a full stop, unless the text already ends a sentence. */
    private fun sentence(text: String): String = if (text.isEmpty() || text.last() in ".!?") text else "$text."
}
