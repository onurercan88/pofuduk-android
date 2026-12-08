package com.pofuduk.core.minigame

import com.pofuduk.core.quiz.QuizSpeechEvent
import com.pofuduk.core.speech.PlaybackStatus
import com.pofuduk.core.speech.TextRange
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The mini game on the home screen: invitation, clock, voice, effects, best score. */
@OptIn(ExperimentalCoroutinesApi::class)
class WeatherAdventureControllerTest {
    private class Voice(override var isAvailable: Boolean? = true) : WeatherAdventureVoice {
        override var onEvent: (QuizSpeechEvent) -> Unit = {}
        var spoken: List<String> = emptyList()
        var shutdowns = 0
        override fun speak(sentences: List<String>, rate: Double) {
            spoken = sentences
        }

        override fun stop() {
            spoken = emptyList()
        }

        override fun shutdown() {
            shutdowns++
        }
    }

    private class Feedback : WeatherAdventureFeedback {
        var prepared = 0
        var closed = 0
        val sounds = mutableListOf<WeatherAdventureSound>()
        val haptics = mutableListOf<WeatherAdventureHaptic>()
        val announced = mutableListOf<String>()
        override fun prepare() {
            prepared++
        }

        override fun play(sound: WeatherAdventureSound) {
            sounds += sound
        }

        override fun haptic(haptic: WeatherAdventureHaptic) {
            haptics += haptic
        }

        override fun announce(words: String) {
            announced += words
        }

        override fun close() {
            closed++
        }
    }

    private val scores = MemoryScoreStore()
    private val voice = Voice()
    private val feedback = Feedback()
    private var voicesMade = 0

    /** A two second game: nothing reaches Pofuduk that soon, so it is won with 10 points. */
    private fun TestScope.game(soundOn: Boolean = true, screenReader: Boolean = false) = WeatherAdventureController(
        scoreStore = scores,
        makeVoice = {
            voicesMade++
            voice
        },
        feedback = feedback,
        scope = this,
        isSoundOn = { soundOn },
        isScreenReaderOn = { screenReader },
        configuration = WeatherAdventureConfiguration(duration = 2.0),
        seed = 7,
        resultSpeechDelay = 0,
    )

    private fun start(game: WeatherAdventureController) {
        game.invite()
        game.accept(rate = 1.0)
        game.play()
        game.advance(3.1)
    }

    @Test fun acceptingOpensTheStartScreenAndReadsIt() = runTest {
        val game = game()
        assertTrue(game.invite())
        assertEquals(0, voicesMade, "the voice is made only when the game opens")
        game.accept(rate = 1.0)
        assertEquals(WeatherAdventureStage.GAME_READY, game.state.value.stage)
        assertEquals(WeatherAdventureTexts.ready, voice.spoken)
        assertEquals(3, game.state.value.lives)
        assertEquals(2, game.state.value.secondsLeft)
        assertEquals(0, game.state.value.score)
    }

    @Test fun theWordBeingReadIsMarkedAndAVoiceStillStartingReadsOnceReady() = runTest {
        voice.isAvailable = null
        val game = game()
        game.invite()
        game.accept(rate = 1.0)
        assertTrue(voice.spoken.isEmpty())
        voice.isAvailable = true
        voice.onEvent(QuizSpeechEvent.Ready)
        assertEquals(WeatherAdventureTexts.ready, voice.spoken)
        voice.onEvent(QuizSpeechEvent.Started(0))
        voice.onEvent(QuizSpeechEvent.Word(0, 0, 6))
        assertTrue(game.state.value.isSpeaking)
        assertEquals(TextRange(0, 6), game.state.value.track.wordRange)
        game.play()
        assertFalse(game.state.value.isSpeaking, "the countdown is not talked over")
        assertTrue(voice.spoken.isEmpty())
    }

    @Test fun theVoiceIsMadeOnceAndReleasedOnLeaving() = runTest {
        val game = game()
        start(game)
        game.accept(rate = 1.0)
        game.play()
        assertEquals(WeatherAdventureStage.PLAYING, game.stage)
        game.quit()
        assertEquals(1, voicesMade)
        assertEquals(1, voice.shutdowns)
        assertEquals(1, feedback.closed)
        assertEquals(WeatherAdventureStage.NORMAL_HOME, game.state.value.stage)
    }

    @Test fun winningKeepsTheRecordAndSaysSo() = runTest {
        val game = game()
        start(game)
        game.advance(3.0)
        assertEquals(WeatherAdventureStage.VICTORY, game.stage)
        assertEquals(10, game.state.value.result?.score)
        assertEquals(true, game.state.value.result?.isNewRecord)
        assertEquals(10, scores.best)
        assertEquals(10, game.state.value.bestScore)
        assertTrue(WeatherAdventureSound.VICTORY in feedback.sounds)
        assertEquals(WeatherAdventureHaptic.SUCCESS, feedback.haptics.last())
        runCurrent()
        assertEquals(WeatherAdventureTexts.victory, voice.spoken)

        game.play() // "Tekrar Oyna"
        assertEquals(WeatherAdventureStage.COUNTDOWN, game.stage)
        assertNull(game.state.value.result)
        assertEquals(0, game.state.value.score)
        assertEquals(2, game.state.value.secondsLeft)
    }

    @Test fun leavingBeforeTheResultIsReadKeepsItUnsaid() = runTest {
        val game = game()
        start(game)
        game.advance(3.0)
        game.quit()
        advanceTimeBy(5_000)
        runCurrent()
        assertTrue(voice.spoken.isEmpty())
        assertEquals(PlaybackStatus.IDLE, game.state.value.track.status)
    }

    @Test fun leavingTheAppPausesAndCostsNoTime() = runTest {
        val game = game()
        start(game)
        game.advance(0.5)
        game.appBecameInactive()
        assertEquals(WeatherAdventureStage.PAUSED, game.stage)
        val left = game.state.value.secondsLeft
        game.advance(600.0)
        assertEquals(left, game.state.value.secondsLeft)
        assertEquals(WeatherAdventureStage.PAUSED, game.stage)
        game.resume()
        assertEquals(WeatherAdventureStage.COUNTDOWN, game.stage)
        assertEquals("3", game.state.value.countdownLabel)
        game.advance(3.1)
        assertEquals(WeatherAdventureStage.PLAYING, game.stage)
    }

    @Test fun aLongGapBetweenFramesIsOneShortStep() = runTest {
        val game = game()
        game.invite()
        game.accept(rate = 1.0)
        game.play()
        game.frame(100.0)
        game.frame(700.0)
        assertEquals(WeatherAdventureStage.COUNTDOWN, game.stage)
        assertEquals("3", game.state.value.countdownLabel)
    }

    @Test fun withTheSoundOffTheGameIsSilentButStillFelt() = runTest {
        val game = game(soundOn = false)
        start(game)
        game.advance(3.0)
        runCurrent()
        assertEquals(WeatherAdventureStage.VICTORY, game.stage)
        assertTrue(feedback.sounds.isEmpty())
        assertEquals(0, voicesMade)
        assertEquals(listOf(WeatherAdventureHaptic.SUCCESS), feedback.haptics)
    }

    @Test fun theScreenReaderIsNotTalkedOverAndHearsTheCountdown() = runTest {
        val game = game(screenReader = true)
        game.invite()
        game.accept(rate = 1.0)
        assertEquals(0, voicesMade)
        game.play()
        assertEquals(listOf("3"), feedback.announced)
    }

    @Test fun theScreenIsToldWhatHappened() = runTest {
        val game = game()
        val seen = mutableListOf<WeatherAdventureEvent>()
        var resets = 0
        game.onEvents = { seen += it }
        game.onReset = { resets++ }
        start(game)
        assertEquals(2, resets) // opening and "Başla"
        assertEquals(WeatherAdventureEvent.Countdown("3"), seen.first())
        assertTrue(WeatherAdventureEvent.Started in seen)
    }

    @Test fun deletedDataTakesTheRecordAway() = runTest {
        scores.best = 480
        val game = game()
        assertEquals(480, game.state.value.bestScore)
        scores.clear()
        game.reloadBestScore()
        assertEquals(0, game.state.value.bestScore)
    }
}
