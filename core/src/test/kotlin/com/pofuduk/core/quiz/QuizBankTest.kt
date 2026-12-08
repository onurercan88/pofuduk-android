package com.pofuduk.core.quiz

import com.pofuduk.core.speech.SpeechTextNormalizer
import com.pofuduk.core.speech.TextRange
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The question files that ship with the app (copied unchanged from iOS). */
class QuizBankTest {
    private val bank = MeteorologyQuestionBank.shipped()
    private val all = QuizDifficulty.entries.flatMap { bank.questions(it) }

    @Test fun poolSizes() {
        assertEquals(listOf(50, 40, 35, 25, 15), QuizDifficulty.entries.map { bank.questions(it).size })
        assertEquals(165, bank.count)
    }

    @Test fun everyQuestionIsComplete() {
        assertEquals(emptyList<String>(), MeteorologyQuestionBank.problems(all))
        assertEquals(165, all.map { it.id }.toSet().size)
        assertEquals(165, all.map { it.question }.toSet().size, "no question is asked twice")
        for (q in all) {
            assertEquals(4, q.options.size, q.id)
            assertEquals(4, q.options.map { it.id }.toSet().size, q.id)
            assertEquals(1, q.options.count { it.id == q.correctOptionId }, q.id)
            assertFalse(q.explanation.isEmpty() || q.sourceName.isEmpty() || q.topic.isEmpty(), q.id)
        }
    }

    @Test fun sourcesAreOnTheAgreedSites() {
        val sites = listOf(
            "wmo.int", "noaa.gov", "weather.gov", "nasa.gov", "ucar.edu", "metoffice.gov.uk", "mgm.gov.tr", "ecmwf.int",
            "eumetsat.int",
        )
        for (q in all) {
            val host = assertNotNull(q.sourceLink?.host, q.id)
            assertTrue(sites.any { host == it || host.endsWith(".$it") }, "${q.id}: $host")
        }
    }

    /** The iOS voice reads a bare "kar" (snow) as "kâr" (profit): the quiz never leaves one bare. */
    @Test fun snowIsNeverSaidAsProfit() {
        val texts = mutableListOf(
            QuizTexts.CARD_SUBTITLE, QuizTexts.TIMEOUT_MESSAGE, QuizTexts.WRONG_MESSAGE, QuizTexts.JOKER_MESSAGE,
            QuizTexts.SUCCESS_MESSAGE,
        )
        for (q in all) {
            texts += QuizTexts.spokenQuestion(1, q, q.options)
            texts += listOf(QuizTexts.spokenCorrectAnswer(q), q.explanation)
        }
        val bare = Regex("""(?<!\p{L})[Kk]ar(?!\p{L})(?:\s+(\p{L}+))?""")
        val inflected = Regex("""(?<!\p{L})[Kk](?:arın|arı|arla|arda|ardan|arlar|arları|arların|arlarla|âr)(?!\p{L})""")
        val snowWords = listOf("yağ", "tane", "kristal", "örtü", "fırtına", "suyu")
        for (text in texts) {
            val spoken = SpeechTextNormalizer.spoken(text).text
            for (match in bare.findAll(spoken)) {
                val next = match.groups[1]?.value.orEmpty()
                assertTrue(snowWords.any { next.startsWith(it) }, "bare 'kar' in: $text")
            }
            assertFalse(inflected.containsMatchIn(spoken), "snow form the voice may misread: $text")
        }
    }

    /** Every shipped question: each sentence placed on screen really is there, at its offset. */
    @Test fun everyShippedSentenceIsFoundOnScreen() {
        for (q in all) {
            val lines = QuizNarration.question(1, q, q.options) + QuizNarration.failure(QuizTexts.WRONG_MESSAGE, q)
            for (line in lines) {
                val shown = when (val place = line.place) {
                    QuizSpokenLine.Place.Nowhere -> continue
                    QuizSpokenLine.Place.Question -> q.question
                    is QuizSpokenLine.Place.Option -> q.options.first { it.id == place.id }.text
                    QuizSpokenLine.Place.Message -> QuizTexts.WRONG_MESSAGE
                    QuizSpokenLine.Place.Explanation -> q.explanation
                }
                val range = assertNotNull(line.mark(TextRange(0, line.text.length), shown), q.id)
                val there = shown.substring(range.location, range.location + range.length)
                assertTrue(line.text.contains(there), "${q.id}: ${line.text} / $there")
                assertTrue(
                    range.length >= line.text.length + minOf(0, line.offset) - 1,
                    "${q.id}: the whole sentence is marked, but for an added full stop",
                )
            }
        }
    }
}
