package com.pofuduk.app.home

import androidx.compose.ui.text.AnnotatedString
import com.pofuduk.app.ui.theme.LightPalette
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.model.Briefing
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.speech.PlaybackStatus
import com.pofuduk.core.speech.SubtitleTrack
import com.pofuduk.core.speech.TextRange
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * "Pofuduk anlatsın" on a screen of its own, and the speech bar: the cases of the iOS `HomeViewModelTests`, as far as they need no
 * phone ([HomeViewModel] itself needs its voice).
 */
class HomeUiStateTest {
    private val message = briefing("Merhaba.", "Ben Pofuduk.")
    private val laterPart = briefing("Sana öneriler.", "Şemsiyeni al.")

    private fun briefing(vararg sentences: String) = Briefing(sentences.toList(), CharacterMood.HAPPY, WeatherTheme.CLOUDY)

    private fun opened(screen: TellingScreen): HomeUiState = when (screen) {
        TellingScreen.MATCH_DAY -> HomeUiState(showMatchDay = true)
        TellingScreen.LONG_RANGE -> HomeUiState(showLongRange = true)
        TellingScreen.TRAVEL -> HomeUiState(showTravel = true)
        TellingScreen.CLOTHING -> HomeUiState(showClothing = true)
    }

    private fun HomeUiState.isOpen(screen: TellingScreen): Boolean = when (screen) {
        TellingScreen.MATCH_DAY -> showMatchDay
        TellingScreen.LONG_RANGE -> showLongRange
        TellingScreen.TRAVEL -> showTravel
        TellingScreen.CLOTHING -> showClothing
    }

    /** Right after the button was pressed: nothing is heard yet. */
    private fun told(from: TellingScreen, parts: List<Briefing> = emptyList()): HomeUiState =
        opened(from).copy(pendingParts = parts, toldFrom = from).preparing(message, question = null)

    // As the view model does on the voice's callbacks.
    private fun HomeUiState.starting(index: Int) = copy(track = track.didStart(index), isSpeaking = true, isPreparingSpeech = false)
    private fun HomeUiState.saidToTheEnd() = starting(track.sentences.lastIndex).run { copy(track = track.didFinish(track.sentences.lastIndex)) }
    private fun HomeUiState.silent() = withoutNarration().copy(track = track.didStop(), isSpeaking = false, isPreparingSpeech = false)

    @Test
    fun aScreenStaysOpenWhileHeIsHeard() = TellingScreen.entries.forEach { screen ->
        val preparing = told(screen)
        assertTrue(preparing.isOpen(screen) && preparing.isTelling, "$screen: about to begin")
        val speaking = preparing.starting(0)
        assertTrue(speaking.isOpen(screen) && speaking.isTelling, "$screen")
        val stopped = speaking.silent()
        assertFalse(stopped.isTelling, "$screen")
        assertTrue(stopped.isOpen(screen), "$screen: \"Durdur\" only ends the telling")
    }

    /** The sound is off, there is no voice, or it failed after all: the text is on the home screen then. */
    @Test
    fun aScreenClosesWhenHeIsNotHeard() = TellingScreen.entries.forEach { screen ->
        for (state in listOf(told(screen), told(screen).starting(0), told(screen).starting(0).run { copy(track = track.didPause()) })) {
            val silent = state.withTextAtHome()
            assertFalse(silent.isOpen(screen), "$screen")
            assertFalse(silent.isTelling, "$screen")
            assertEquals(PlaybackStatus.FINISHED, silent.track.status)
            assertEquals(message.sentences, silent.track.sentences)
            assertNull(silent.toldFrom)
        }
    }

    /** A report about another place: opened again, the screen is about the home place. */
    @Test
    fun theLongRangeScreenForgetsItsPlaceWhenItCloses() {
        val place = MockWeatherData.istanbul
        val state = told(TellingScreen.LONG_RANGE).copy(longRangePlace = place)
        assertEquals(place, state.starting(0).longRangePlace)
        assertNull(state.withTextAtHome().longRangePlace)
    }

    /** A later part of the long report that cannot be said: what is left of it is on the home screen. */
    @Test
    fun theLongRangeScreenClosesWhenALaterPartFails() {
        val lastPart = briefing("Kendine iyi bak.")
        val between = told(TellingScreen.LONG_RANGE, parts = listOf(laterPart, lastPart)).saidToTheEnd()
        val next = between.copy(pendingParts = listOf(lastPart)).preparing(laterPart, question = null)
        assertTrue(next.isOpen(TellingScreen.LONG_RANGE) && next.isTelling)
        val silent = next.withTextAtHome()
        assertFalse(silent.isOpen(TellingScreen.LONG_RANGE))
        assertFalse(silent.isTelling)
        assertEquals(laterPart.sentences + lastPart.sentences, silent.track.sentences)
        assertEquals(silent.track.sentences, silent.message.sentences)
    }

    @Test
    fun anOpenScreenStaysWhenSomethingElseGoesSilent() = TellingScreen.entries.forEach { screen ->
        val other = opened(screen).preparing(message, question = null)
        assertTrue(other.withTextAtHome().isOpen(screen), "$screen: not started there")
        val replaced = told(screen).withoutNarration().preparing(laterPart, question = null)
        assertTrue(replaced.withTextAtHome().isOpen(screen), "$screen: something else took its place")
        val muted = told(screen, parts = listOf(laterPart)).starting(0).withoutAudio()
        assertTrue(muted.isOpen(screen), "$screen: the user turned the sound off")
        assertFalse(muted.isTelling, "$screen")
        assertEquals(message.sentences + laterPart.sentences, muted.track.sentences)
    }

    @Test
    fun onlyTheScreenThatAskedCloses() {
        val both = told(TellingScreen.TRAVEL).copy(showClothing = true).withTextAtHome()
        assertFalse(both.showTravel)
        assertTrue(both.showClothing)
    }

    @Test
    fun theSpeechBarFollowsTheTelling() {
        assertFalse(HomeUiState().isTelling)
        val preparing = told(TellingScreen.LONG_RANGE, parts = listOf(laterPart))
        assertTrue(preparing.isTelling, "about to begin")
        assertFalse(preparing.silent().isTelling, "stopped before the first word")

        val speaking = preparing.starting(0)
        assertTrue(speaking.isTelling)
        val paused = speaking.copy(track = speaking.track.didPause(), isSpeaking = false)
        assertTrue(paused.isTelling, "paused")
        val between = speaking.saidToTheEnd()
        assertEquals(PlaybackStatus.FINISHED, between.track.status)
        assertTrue(between.isTelling, "a breath before the next part")
        assertFalse(between.silent().isTelling, "no further part")

        val last = between.copy(pendingParts = emptyList()).preparing(laterPart, question = null)
        assertTrue(last.isTelling)
        assertFalse(last.saidToTheEnd().isTelling, "told to the end")
    }

    /** A call, or the app was left: "Devam et" is in the bar then, unless nothing was heard yet. */
    @Test
    fun theSpeechBarWaitsAfterAnInterruption() {
        fun HomeUiState.interrupted() =
            copy(track = track.wasInterrupted(moreToCome = pendingParts.isNotEmpty()), isSpeaking = false, isPreparingSpeech = false)

        val preparing = told(TellingScreen.LONG_RANGE, parts = listOf(laterPart))
        for (state in listOf(preparing.starting(0), preparing.saidToTheEnd())) {
            assertEquals(PlaybackStatus.PAUSED, state.interrupted().track.status)
            assertTrue(state.interrupted().isTelling)
        }
        assertFalse(preparing.interrupted().isTelling)
    }

    @Test
    fun theBarAndTheCardShowTheSameSentence() {
        val track = SubtitleTrack.load(message.sentences)
        assertNull(SubtitleTrack().shownSentence)
        assertEquals("Merhaba.", track.shownSentence, "to be read while the voice is still getting ready")
        val speaking = track.didStart(1).willSpeak(TextRange(4, 7), 1)
        assertEquals("Ben Pofuduk.", speaking.shownSentence)

        assertEquals(AnnotatedString("Merhaba."), highlighted("Merhaba.", track, LightPalette))
        val marked = highlighted("Ben Pofuduk.", speaking, LightPalette)
        assertEquals("Ben Pofuduk.", marked.text)
        val word = marked.spanStyles.single()
        assertEquals("Pofuduk", marked.text.substring(word.start, word.end))
        assertEquals(LightPalette.spokenMark, word.item.background)
    }
}
