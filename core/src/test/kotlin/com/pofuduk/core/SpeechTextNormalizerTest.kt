package com.pofuduk.core

import com.pofuduk.core.engine.CharacterPersonalityEngine
import com.pofuduk.core.engine.WeatherSummaryEngine
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.model.BriefingLength
import com.pofuduk.core.model.PersonalityStyle
import com.pofuduk.core.model.SubtitleSize
import com.pofuduk.core.model.UserPreferences
import com.pofuduk.core.model.UserPreferencesStore
import com.pofuduk.core.model.VoiceTone
import com.pofuduk.core.speech.SpeechTextNormalizer
import com.pofuduk.core.speech.TextRange
import com.pofuduk.core.store.InMemoryKeyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpeechTextNormalizerTest {
    private fun range(word: String, text: String) = TextRange(text.indexOf(word), word.length)

    @Test fun clockTimesAreSpokenAsHours() {
        assertEquals(
            "Saat 14 civarında yağmur başlaması bekleniyor.",
            SpeechTextNormalizer.spoken("Saat 14.00 civarında yağmur başlaması bekleniyor.").text,
        )
        assertEquals("Saat 9 30 sonrasında kar yağışı ihtimali.", SpeechTextNormalizer.spoken("Saat 09.30 sonrasında kar ihtimali.").text)
        assertEquals("Yarın saat 7'ye kadar", SpeechTextNormalizer.spoken("Yarın saat 07.00'ye kadar").text)
        // "20 5" would be heard as 25, and a bare "0" as nothing at all.
        assertEquals("Maç bugün, başlama saati 20 sıfır 5", SpeechTextNormalizer.spoken("Maç bugün, başlama saati 20.05.").text)
        assertEquals("Saat sıfır sıfır civarında", SpeechTextNormalizer.spoken("Saat 00.00 civarında").text)
        assertEquals("Saat 0 30 civarında", SpeechTextNormalizer.spoken("Saat 00.30 civarında").text)
    }

    /** Phone report on iOS: "yüzde 96." was read as an ordinal, "yüzde doksan altıncı". */
    @Test fun aNumberThatEndsASentenceIsNotReadAsAnOrdinal() {
        fun said(text: String) = SpeechTextNormalizer.spoken(text).text
        val subtitle = "Yarın yağış bekleniyor, ihtimali yüzde 96."
        assertEquals("Yarın yağış bekleniyor, ihtimali yüzde 96", said(subtitle))
        assertEquals("İhtimali yüzde 40, Şemsiyeni al.", said("İhtimali yüzde 40. Şemsiyeni al."))
        assertEquals("Yağmur saat 21", said("Yağmur saat 21.00."))
        // Real ordinals keep their full stop.
        for (text in listOf("15. soru finaldir.", "8. günden sonrası yalnız eğilimdir.", "Rakip 1. FC Köln.")) assertEquals(text, said(text))
        val spoken = SpeechTextNormalizer.spoken(subtitle)
        assertEquals(range("96", subtitle), spoken.subtitleRange(range("96", spoken.text)))
    }

    @Test fun abbreviations() {
        assertEquals("ultraviyole indeksi 7 seviyesine çıkıyor.", SpeechTextNormalizer.spoken("UV indeksi 7 seviyesine çıkıyor.").text)
        assertEquals(
            "Bölgen için Meteoroloji tarafından uyarı yayımlanmış.",
            SpeechTextNormalizer.spoken("Bölgen için MGM tarafından uyarı yayımlanmış.").text,
        )
        // Only whole words.
        assertEquals("UVA ve MGMX", SpeechTextNormalizer.spoken("UVA ve MGMX").text)
    }

    /** Phone report on iOS: snow was read as "kâr" (profit). */
    @Test fun snowIsSaidWithWordsThatMakeItSnow() {
        fun said(text: String) = SpeechTextNormalizer.spoken(text).text
        assertEquals("Yarın kar yağışı bekleniyor.", said("Yarın kar bekleniyor."))
        assertEquals("Şu sıralar kar yağışı var.", said("Şu sıralar kar var."))
        assertEquals("Şu anki kar yağışı ara verebilir.", said("Şu anki kar ara verebilir."))
        assertEquals("Kar yağışı ve rüzgâr değerleri", said("Kar ve rüzgâr değerleri"))
        assertEquals("; kar yağışı ihtimali var ama kesin değil.", said("; kar ihtimali var ama kesin değil."))
        assertEquals("Kar yağışı beklendiği için bot iyi olur.", said("Kar beklendiği için bot iyi olur."))
        assertEquals("Hava kar yağışlı. Kar yağışlı bir gün.", said("Hava karlı. Karlı bir gün."))
        assertEquals("Kar yağışlı bir gün, dikkat! Ali selam gönderdi!", said("Karlı bir gün, dikkat! Ali selam gönderdi!"))
        assertEquals("Yerde 8 santimetre kar örtüsü gösteriyor.", said("Yerde 8 santimetre kar gösteriyor."))
        // Already clear, or another word.
        for (text in listOf(
            "Kar yağışı bekleniyor.", "Yarın kar yağacak.", "Karla karışık yağmur bekleniyor.",
            "Yağmur mu kar mı olacağı belli değil.", "Karar senin.", "Karışık bir gün var.",
            // A surname, in a clip to share.
            "Merhaba Ali Karlı, ben Pofuduk!", "Canım Karlı Ailesi, merhaba!", "Merhaba Karlı ve Ayşe, ben Pofuduk!",
            "Karlı'nın Annesi selam gönderdi!", "Karlı Hanım sana selam gönderdi!", "Ali Karlı seni çok seviyor!",
        )) {
            assertEquals(text, said(text))
        }
        // The added word keeps the written one highlighted, and what follows stays in step.
        val subtitle = "Şu sıralar kar var."
        val spoken = SpeechTextNormalizer.spoken(subtitle)
        assertEquals(range("kar", subtitle), spoken.subtitleRange(range("yağışı", spoken.text)))
        assertEquals(range("var", subtitle), spoken.subtitleRange(range("var", spoken.text)))
    }

    /** Whatever the app says on a snowy day. */
    @Test fun theSnowyBriefingLeavesNoBareSnowWord() {
        val now = TestClock.date(8)
        val analysis = WeatherSummaryEngine().analyze(MockWeatherData.snapshot(MockWeatherData.Scenario.SNOWY, now), now)
        val sentences = CharacterPersonalityEngine().briefing(analysis).sentences
        val spoken = sentences.joinToString(" ") { SpeechTextNormalizer.spoken(it).text }
        val bare = Regex("""\b[Kk]ar(?:lı)?\b(?!\s+(?:yağ|örtüsü|olarak|mı)\w*)""")
        assertTrue(spoken.contains("kar yağış"), spoken)
        assertNull(bare.find(spoken), spoken)
    }

    @Test fun textWithoutRulesIsUnchanged() {
        val s = "İstanbul'da şu an 15 derece, hava parçalı bulutlu."
        val spoken = SpeechTextNormalizer.spoken(s)
        assertEquals(s, spoken.text)
        assertEquals(range("derece", s), spoken.subtitleRange(range("derece", s)))
    }

    @Test fun spokenWordRangesMapBackToSubtitle() {
        val subtitle = "Saat 14.00 civarında UV indeksi yükseliyor."
        val spoken = SpeechTextNormalizer.spoken(subtitle)
        assertEquals("Saat 14 civarında ultraviyole indeksi yükseliyor.", spoken.text)
        // Words before, inside and after replacements land on the right subtitle words.
        assertEquals(range("Saat", subtitle), spoken.subtitleRange(range("Saat", spoken.text)))
        assertEquals(range("14.00", subtitle), spoken.subtitleRange(range("14", spoken.text)))
        assertEquals(range("civarında", subtitle), spoken.subtitleRange(range("civarında", spoken.text)))
        assertEquals(range("UV", subtitle), spoken.subtitleRange(range("ultraviyole", spoken.text)))
        assertEquals(range("yükseliyor", subtitle), spoken.subtitleRange(range("yükseliyor", spoken.text)))
    }

    @Test fun quizSignsAndUnitsAreWrittenOut() {
        val cases = mapOf(
            "−5 °C ile 12 − 13" to "eksi 5 °C ile 12 eksi 13",
            "500 hPa'da CAPE 1800 J/kg, hız 60 m/s'dir." to
                "500 hektopaskal'da CAPE 1800 jul bölü kilogram, hız 60 metre bölü saniye'dir.",
            "√(2×CAPE) ≈ 5-6 × Δx" to "karekök (2çarpıCAPE) yaklaşık 5-6 çarpı delta x",
            "Birim 10⁻⁵ s⁻¹, θe" to "Birim 10 üzeri eksi 5 bölü saniye, teta e",
        )
        for ((written, said) in cases) assertEquals(said, SpeechTextNormalizer.spoken(written).text)
        val subtitle = "Hava −5 °C olur."
        val spoken = SpeechTextNormalizer.spoken(subtitle)
        assertEquals(range("olur", subtitle), spoken.subtitleRange(range("olur", spoken.text)))
    }

    @Test fun preferencesFromOlderVersionKeepTheirValues() {
        // Saved before `voiceTone` existed.
        val kv = InMemoryKeyValueStore()
        kv.putString(
            "pofuduk.userPreferences",
            """{"style":"PLAYFUL","briefingLength":"SHORT","speechRateMultiplier":1.1,"subtitleSize":"LARGE"}""",
        )
        val store = UserPreferencesStore(kv)
        val p = store.load()
        assertEquals(PersonalityStyle.PLAYFUL, p.style)
        assertEquals(BriefingLength.SHORT, p.briefingLength)
        assertEquals(1.1, p.speechRateMultiplier)
        assertEquals(SubtitleSize.LARGE, p.subtitleSize)
        assertEquals(VoiceTone.POFUDUK, p.voiceTone)
        assertEquals(null, p.favouriteClubId)
        assertEquals(true, p.realisticVoice, "on until the user turns it off")

        val changed = p.copy(voiceTone = VoiceTone.NATURAL, favouriteClubId = "Q6601875", realisticVoice = false)
        store.save(changed)
        assertEquals(changed, store.load())
        assertEquals(1.0f, VoiceTone.NATURAL.pitchMultiplier)
    }
}
