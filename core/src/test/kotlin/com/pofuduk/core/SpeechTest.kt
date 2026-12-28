package com.pofuduk.core

import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.TapReaction
import com.pofuduk.core.model.TapReactionPlayback
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.speech.LipSync
import com.pofuduk.core.speech.MouthPose
import com.pofuduk.core.speech.PlaybackStatus
import com.pofuduk.core.speech.SentenceSegmenter
import com.pofuduk.core.speech.SpeechLoss
import com.pofuduk.core.speech.SpeechPace
import com.pofuduk.core.speech.SpokenWordCue
import com.pofuduk.core.speech.SubtitleTrack
import com.pofuduk.core.speech.TextRange
import com.pofuduk.core.util.plusSeconds
import java.io.File
import java.time.Instant
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LipSyncTest {
    private val start = Instant.ofEpochSecond(1000)

    private fun cue(word: String, rate: Double = 1.0) = SpokenWordCue.of(word, start, rate)

    private fun sounds(word: String) = LipSync.segments(LipSync.letters(word))

    private fun keys(word: String): List<LipSync.Keyframe> {
        val time = cue(word).secondsPerLetter
        return LipSync.keyframes(sounds(word), duration = LipSync.letters(word).length * time, tail = 2 * time)
    }

    private fun poseAt(word: String, seconds: Double): MouthPose = LipSync.pose(cue(word), start.plusSeconds(seconds))

    /** The pose in the middle of the word's [index]-th sound (counting sounds, not letters). */
    private fun poseAtSound(word: String, index: Int): MouthPose = poseAt(word, keys(word)[index + 1].time)

    private fun poseAtLetter(word: String, position: Double): MouthPose = poseAt(word, position * cue(word).secondsPerLetter)

    @Test fun vowelsOpenAndLipConsonantsClose() {
        // "mama": m a m a
        for ((sound, open) in listOf(0.0, 1.0, 0.0, 1.0).withIndex()) assertEquals(open, poseAtSound("mama", sound).open, 1e-9)
    }

    @Test fun roundVowels() {
        assertEquals(1.0, poseAtSound("o", 0).round, 1e-9)
        assertEquals(0.0, poseAtSound("i", 0).round, 1e-9)
        // Turkish lowercasing: "I" is "ı", "İ" is "i" — both spread.
        assertEquals(1.0, poseAtSound("UZUN", 0).round, 1e-9)
        val izmir = poseAtSound("İZMİR", 0)
        assertEquals(LipSync.pose('i').open, izmir.open, 1e-9)
        assertEquals(LipSync.pose('i').round, izmir.round, 1e-9)
    }

    @Test fun mouthClosesAfterTheWord() {
        assertEquals(MouthPose.REST, poseAtLetter("a", 5.0))
        assertTrue(poseAtLetter("a", 1.5).open > MouthPose.REST.open)
    }

    @Test fun mouthMovesSmoothlyBetweenSounds() {
        // "am": a (wide) then m (closed); halfway between their middles it is neither.
        val k = keys("am")
        val open = poseAt("am", (k[1].time + k[2].time) / 2).open
        assertTrue(open < 1 && open > 0)
    }

    @Test fun fasterSpeechMovesFaster() {
        assertTrue(cue("merhaba", rate = 1.25).secondsPerLetter < cue("merhaba").secondsPerLetter)
    }

    @Test fun digitsAndPunctuationAreIgnored() {
        assertEquals(MouthPose.REST, poseAtLetter("12,", 0.0))
        assertEquals(1.0, poseAtSound("a!", 0).open, 1e-9)
    }

    @Test fun vowelsLastLongerThanConsonants() {
        val tam = sounds("tam")
        assertEquals(3, tam.size)
        assertTrue(tam[1].weight > tam[0].weight)
        assertEquals(tam[0].weight, tam[2].weight)
    }

    @Test fun doubledConsonantIsOneHeldSound() {
        val elli = sounds("elli")
        assertEquals(3, elli.size) // e, ll, i
        assertTrue(elli[1].weight > sounds("eli")[1].weight)
    }

    @Test fun silentSoftGLengthensItsVowel() {
        val dag = sounds("dağ")
        val da = sounds("da")
        assertEquals(2, dag.size) // d, a: no sound of its own for ğ
        assertTrue(dag[1].weight > da[1].weight)
        assertEquals(da[1].pose, dag[1].pose)
        // A lone "ğ" has no sound at all and must not crash.
        assertEquals(MouthPose.REST, poseAt("ğ", 0.01))
    }

    @Test fun consonantTakesTheRoundingOfTheNextVowel() {
        assertEquals(0.6, poseAtSound("su", 0).round, 1e-9)
        assertEquals(0.0, poseAtSound("sa", 0).round, 1e-9)
        // Lips pressed together still round for "mu", but stay closed.
        assertEquals(0.6, poseAtSound("mu", 0).round, 1e-9)
        assertEquals(0.0, poseAtSound("mu", 0).open, 1e-9)
    }

    @Test fun consonantOpensForAWideVowelButNotForANarrowOne() {
        assertEquals(0.4, poseAtSound("ta", 0).open, 1e-9)
        assertEquals(0.2, poseAtSound("ti", 0).open, 1e-9)
    }

    @Test fun poseStaysInRangeForTurkishLetters() {
        for (word in listOf("çığlık", "ağaç", "yağmurlu", "şemsiye", "öğle", "büyük", "hafta", "ÜŞÜTTÜ", "âlem")) {
            val duration = LipSync.letters(word).length * 0.07 + 0.2
            for (step in 0..80) {
                val p = poseAt(word, duration * step / 80)
                assertTrue(p.open in 0.0..1.0, "$word open ${p.open}")
                assertTrue(p.round in 0.0..1.0, "$word round ${p.round}")
            }
        }
    }

    @Test fun mouthNeverJumps() {
        // Samples 5 ms apart: no sudden change in the opening, also across the whole word and its tail.
        for (word in listOf("mama", "yağmurlu")) {
            var previous = poseAt(word, 0.0).open
            for (step in 1..((LipSync.letters(word).length * 0.07 + 0.3) / 0.005).toInt()) {
                val open = poseAt(word, step * 0.005).open
                assertTrue(abs(open - previous) < 0.2, "$word at ${step * 0.005}")
                previous = open
            }
        }
    }

    @Test fun cueWithMeasuredPaceKeepsIt() {
        assertEquals(0.1, SpokenWordCue("merhaba", start, 0.1).secondsPerLetter)
    }
}

class SpeechPaceTest {
    private val start = Instant.ofEpochSecond(1000)

    /** "merhaba" (7 letters), [times] times, each followed by the next word after [interval] seconds. */
    private fun SpeechPace.heard(interval: Double, times: Int = 1, word: String = "merhaba"): SpeechPace =
        (1..times).fold(this) { pace, _ -> pace.observe(word, startedAt = start, nextStartedAt = start.plusSeconds(interval)) }

    @Test fun startsFromTheDefaultPaceScaledByRate() {
        assertEquals(SpokenWordCue.DEFAULT_SECONDS_PER_LETTER, SpeechPace().secondsPerLetter, 1e-9)
        assertEquals(SpokenWordCue.DEFAULT_SECONDS_PER_LETTER / 1.25, SpeechPace.of(1.25).secondsPerLetter, 1e-9)
    }

    @Test fun learnsASlowerVoice() {
        // 7 letters + the space, 0.1 s each
        assertEquals(0.1, SpeechPace().heard(8 * 0.1, times = 40).secondsPerLetter, 0.005)
    }

    @Test fun learnsAFasterVoice() {
        assertEquals(0.05, SpeechPace().heard(8 * 0.05, times = 40).secondsPerLetter, 0.005)
    }

    @Test fun aPauseDoesNotThrowTheEstimateOff() {
        val pace = SpeechPace().heard(2.0) // e.g. a long pause after a comma
        assertTrue(pace.secondsPerLetter < 0.08)
        assertTrue(pace.secondsPerLetter >= SpokenWordCue.DEFAULT_SECONDS_PER_LETTER)
    }

    @Test fun ignoresWordsWithoutLettersAndBackwardTime() {
        assertEquals(SpeechPace(), SpeechPace().heard(1.0, word = "12").heard(-1.0).heard(0.0))
    }

    @Test fun rateChangeScalesWhatWasLearned() {
        val pace = SpeechPace().heard(8 * 0.1, times = 40)
        assertEquals(pace, pace.withRate(1.0), "same rate: nothing changes")
        assertEquals(pace.secondsPerLetter / 2, pace.withRate(2.0).secondsPerLetter, 1e-9)
        assertEquals(2.0, pace.withRate(2.0).rateMultiplier)
    }

    @Test fun staysInPlausibleBounds() {
        assertTrue(SpeechPace().heard(0.001, times = 80).secondsPerLetter >= SpeechPace.BOUNDS.start)
        assertTrue(SpeechPace().heard(30.0, times = 80).secondsPerLetter <= SpeechPace.BOUNDS.endInclusive)
    }
}

class SubtitleTrackTest {
    @Test fun segmenterKeepsClockTimesAndDecimals() {
        assertEquals(
            listOf("Saat 14.00 civarında yağmur var.", "2.5 mm bekleniyor!", "Hazır mısın?"),
            SentenceSegmenter.split("Saat 14.00 civarında yağmur var. 2.5 mm bekleniyor! Hazır mısın?"),
        )
    }

    @Test fun progressionFollowsCallbacks() {
        var t = SubtitleTrack(listOf("Merhaba.", "Bugün güneşli."))
        assertEquals(PlaybackStatus.IDLE, t.status)
        t = t.didStart(0)
        assertEquals(PlaybackStatus.SPEAKING, t.status)
        assertEquals("Merhaba.", t.currentSentence)
        t = t.willSpeak(TextRange(0, 7), 0)
        assertEquals(TextRange(0, 7), t.wordRange)
        t = t.didFinish(0)
        assertEquals(PlaybackStatus.SPEAKING, t.status)
        t = t.didStart(1)
        assertEquals(2, t.spokenSentences.size)
        t = t.didFinish(1)
        assertEquals(PlaybackStatus.FINISHED, t.status)
        assertEquals("Bugün güneşli.", t.currentSentence, "Last sentence stays visible")
    }

    @Test fun pauseResumeStop() {
        var t = SubtitleTrack(listOf("Bir.", "İki.")).didStart(0)
        t = t.didPause()
        assertEquals(PlaybackStatus.PAUSED, t.status)
        t = t.didResume()
        assertEquals(PlaybackStatus.SPEAKING, t.status)
        t = t.didStop()
        assertEquals(PlaybackStatus.STOPPED, t.status)
        assertEquals("Bir.", t.currentSentence)
        assertEquals("Bir.\nİki.", t.transcript)
    }

    @Test fun invalidRangeIsIgnored() {
        val t = SubtitleTrack(listOf("Kısa.")).didStart(0).willSpeak(TextRange(3, 50), 0)
        assertNull(t.wordRange)
    }

    @Test fun soundDisabledShowsEverything() {
        val t = SubtitleTrack(listOf("Bir.", "İki.")).showAllWithoutAudio()
        assertEquals(PlaybackStatus.FINISHED, t.status)
        assertEquals(listOf("Bir.", "İki."), t.spokenSentences)
    }

    @Test fun losingTheSoundKeepsTheSentence() {
        val speaking = SubtitleTrack(listOf("Bir.", "İki.")).didStart(0).didFinish(0).didStart(1).willSpeak(TextRange(0, 3), 1)
        val paused = speaking.wasInterrupted(moreToCome = false)
        assertEquals(speaking.copy(status = PlaybackStatus.PAUSED), paused)
        assertEquals(paused, paused.wasInterrupted(moreToCome = true), "Lost once more before he went on")
    }

    @Test fun losingTheSoundBeforeTheFirstWordGoesBackToTheBeginning() {
        val t = SubtitleTrack(listOf("Bir.", "İki.")).wasInterrupted(moreToCome = true)
        assertEquals(PlaybackStatus.STOPPED, t.status)
        assertEquals("Bir.", t.currentSentence)
    }

    @Test fun losingTheSoundAfterTheLastWordMattersOnlyWhenMoreIsToCome() {
        val told = SubtitleTrack(listOf("Bir.", "İki.")).didStart(1).didFinish(1)
        assertEquals(told, told.wasInterrupted(moreToCome = false))
        val waiting = told.wasInterrupted(moreToCome = true)
        assertEquals(PlaybackStatus.PAUSED, waiting.status)
        assertEquals("İki.", waiting.currentSentence)
        val stopped = SubtitleTrack(listOf("Bir.", "İki.")).didStart(0).didStop()
        assertEquals(stopped, stopped.wasInterrupted(moreToCome = true))
    }
}

class SpeechLossTest {
    @Test fun onlyARealLossOfTheSoundEndsHisSpeech() {
        // AudioManager: -1 for good, -2 for a while (a call), -3 may duck (a message sound, TalkBack), 1 to 4 gains, 0 none.
        assertEquals(listOf(-2, -1), (-3..4).filter(SpeechLoss::byFocus))
    }

    @Test fun patienceGrowsWithTheSentence() {
        assertEquals(5_000L, SpeechLoss.patienceMillis(""))
        assertEquals(6_200L, SpeechLoss.patienceMillis("Merhaba!"))
        assertTrue(SpeechLoss.patienceMillis("Bugün hava güneşli.") > SpeechLoss.patienceMillis("Merhaba!"))
    }
}

class TapReactionTest {
    @Test fun reactionFollowsWhatPofudukWears() {
        assertEquals(TapReaction.TOSS_GLASSES, TapReaction.choose(WeatherTheme.SUNNY, CharacterMood.IDLE))
        assertEquals(TapReaction.TWIRL_UMBRELLA, TapReaction.choose(WeatherTheme.RAINY, CharacterMood.IDLE))
        assertEquals(TapReaction.SPIN_UMBRELLA_HAT, TapReaction.choose(WeatherTheme.STORMY, CharacterMood.WARNING))
        for (theme in listOf(WeatherTheme.CLOUDY, WeatherTheme.WINDY, WeatherTheme.SNOWY, WeatherTheme.NIGHT)) {
            assertEquals(TapReaction.DANCE, TapReaction.choose(theme, CharacterMood.IDLE), "$theme")
        }
    }

    @Test fun noGlassesToTossWhileAsleepOrInError() {
        assertEquals(TapReaction.DANCE, TapReaction.choose(WeatherTheme.SUNNY, CharacterMood.SLEEPING))
        assertEquals(TapReaction.DANCE, TapReaction.choose(WeatherTheme.SUNNY, CharacterMood.ERROR))
    }

    @Test fun laughVariesPerTapAndWraps() {
        val n = TapReaction.laughs.size
        assertNotEquals(TapReaction.laugh(0), TapReaction.laugh(1))
        assertEquals(TapReaction.laugh(0), TapReaction.laugh(n))
        assertEquals(TapReaction.laughs[n - 1], TapReaction.laugh(-1))
    }

    @Test fun recordingsFollowTheOrderOfTheLaughs() {
        // The recordings were made from exactly these words (`tools/voice/laughs.py` of the iOS repository).
        assertEquals(listOf("Hihi!", "Ha ha ha!", "Gıdıklanıyorum!", "Hi hi hi, bir daha!", "Vay, ne eğlenceli!"), TapReaction.laughs)
        assertEquals(List(5) { "laugh-$it.m4a" }, TapReaction.laughs.map(TapReaction::recording))
        assertNull(TapReaction.recording("Merhaba!"))
        for (laugh in TapReaction.laughs) assertTrue(File("../app/src/main/assets/voice/${TapReaction.recording(laugh)}").isFile, laugh)
    }

    @Test fun progressOnlyWhilePlaying() {
        val playback = TapReactionPlayback(TapReaction.DANCE, "Hihi!", Instant.ofEpochSecond(1000))
        assertNull(playback.progress(999.0))
        assertEquals(0.0, playback.progress(1000.0))
        assertEquals(0.5, assertNotNull(playback.progress(1000 + TapReaction.DURATION / 2)), 1e-9)
        assertNull(playback.progress(1000 + TapReaction.DURATION + 0.01))
    }
}
