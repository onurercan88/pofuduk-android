package com.pofuduk.core

import com.pofuduk.core.data.bundled
import com.pofuduk.core.matchday.ClubCatalog
import com.pofuduk.core.skyworld.SkyWorldTexts
import com.pofuduk.core.speech.SpokenWords
import com.pofuduk.core.speech.SpokenWordsText
import com.pofuduk.core.speech.TurkishNumbers
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** [SpokenWords] against the answers of its reference (`tools/voice/spoken_words.py` in the iOS repository, same file there). */
class SpokenWordsTest {
    @Serializable private class Case(val sentence: String, val text: String, val words: List<List<Int>>)

    private fun assertReadable(s: SpokenWordsText) {
        if (s.text.isEmpty()) return assertTrue(s.words.isEmpty(), s.subtitle)
        val problems = listOfNotNull(
            "letters".takeIf { s.text.any { it !in LETTERS } },
            "end".takeIf { s.text.trimEnd('"', '\'', ')').lastOrNull() !in listOf('.', '!', '?') },
            "words".takeIf { s.text.split(' ') != s.words.map { it.text } },
            "a word without a letter".takeIf { s.words.any { w -> w.text.none { it.isLetter() } } },
            "spoken range".takeIf { s.words.any { s.text.substring(it.spoken.location, it.spoken.location + it.spoken.length) != it.text } },
            "subtitle range".takeIf {
                s.words.any { it.subtitle.location < 0 || it.subtitle.length < 1 || it.subtitle.location + it.subtitle.length > s.subtitle.length }
            },
        )
        assertEquals(emptyList(), problems, "${s.subtitle} → ${s.text}")
    }

    @Test fun referenceCases() {
        val json = checkNotNull(javaClass.getResourceAsStream("/voice/spoken-cases.json")).reader().readText()
        val cases = Json.decodeFromString<List<Case>>(json)
        assertTrue(cases.size > 500)
        for (c in cases) {
            val s = SpokenWords.spoken(c.sentence)
            assertEquals(c.text, s.text, c.sentence)
            assertEquals(c.words, s.words.map { listOf(it.subtitle.location, it.subtitle.length) }, c.sentence)
            assertReadable(s)
        }
    }

    @Test fun eachWordPointsAtItsSubtitlePiece() {
        fun pieces(sentence: String) = SpokenWords.spoken(sentence).words.map {
            it.text + "=" + sentence.substring(it.subtitle.location, it.subtitle.location + it.subtitle.length)
        }
        assertEquals(
            listOf("saat=Saat", "yediye=07.00'ye", "kadar=kadar", "ultraviyole=UV", "indeksi=indeksi", "yedi.=7"),
            pieces("Saat 07.00'ye kadar UV indeksi 7."),
        )
        assertEquals(
            listOf("şalke=Schalke", "sıfır=04", "dört=04", "ile=ile", "bodrum=Bodrum", "fe=FK", "ke.=FK"),
            pieces("Schalke 04 ile Bodrum FK"),
        )
        assertEquals("saatte=12 km/sa'ye", pieces("12 km/sa'ye çıkar").first())
    }

    @Test fun emojiAreSilent() {
        assertEquals("iyi günler!", SpokenWords.spoken("İyi günler! \u2600\uFE0F").text)
        assertEquals(SpokenWordsText("\uD83D\uDCA8", "", emptyList()), SpokenWords.spoken("\uD83D\uDCA8"))
        assertEquals("", SpokenWords.spoken("").text)
    }

    @Test fun numbers() {
        assertEquals("bin", TurkishNumbers.cardinal("1000"))
        assertEquals("yüz bir bin bir", TurkishNumbers.cardinal("101001"))
        assertEquals(
            "dokuz yüz doksan dokuz milyar dokuz yüz doksan dokuz milyon dokuz yüz doksan dokuz bin dokuz yüz doksan dokuz",
            TurkishNumbers.cardinal("999999999999"),
        )
        assertEquals("bir" + " sıfır".repeat(12), TurkishNumbers.cardinal("1000000000000"))
        assertEquals("yirmi dördüncü", TurkishNumbers.ordinal("24"))
    }

    /** Everything the app can say, not only the examples: clubs, stadiums and the game world (the quiz texts: the Swift twin). */
    @Test fun appTextsStayReadable() {
        val texts = ClubCatalog.bundled.clubs.flatMap { listOf("${it.name} kendi evinde.", "Stat ${it.stadium.name}.") } + SkyWorldTexts.allSpoken
        assertTrue(texts.size > 1_000)
        for (text in texts) {
            val s = SpokenWords.spoken(text)
            assertTrue(s.text.isNotEmpty(), text)
            assertReadable(s)
        }
    }

    private companion object {
        const val LETTERS = " !\"%&'(),-./:;?abcdefghijklmnopqrstuvwxyzçöüğış"
    }
}
