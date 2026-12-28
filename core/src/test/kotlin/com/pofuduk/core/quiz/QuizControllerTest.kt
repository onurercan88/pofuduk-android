@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.pofuduk.core.quiz

import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.speech.SpokenWordCue
import com.pofuduk.core.speech.TextRange
import com.pofuduk.core.store.InMemoryKeyValueStore
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.Instant
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The iOS `QuizViewModelTests`, with the real question files. */
class QuizControllerTest {
    private class Voice(override var isAvailable: Boolean? = true) : QuizVoice {
        val history = mutableListOf<List<String>>()
        var isSpeaking = false
        val said: List<String> get() = history.lastOrNull().orEmpty()
        override fun speak(sentences: List<String>, rate: Double) {
            history += sentences
            isSpeaking = true
        }
        override fun stop() {
            isSpeaking = false
        }
    }

    private var now: Instant = Instant.ofEpochSecond(1_800_000_000)
    private fun advance(seconds: Long) {
        now = now.plusSeconds(seconds)
    }

    private val store = InMemoryQuizHistoryStore()
    private val settings = InMemoryKeyValueStore()
    private val bank = MeteorologyQuestionBank.shipped()

    private fun TestScope.quiz(voice: Voice, soundOn: Boolean = true, screenReader: Boolean = false) = QuizController(
        bank = bank, historyStore = store, voice = voice, settings = settings, scope = backgroundScope, soundOn = soundOn,
        now = { now }, isScreenReaderOn = { screenReader }, random = Random(1),
    )

    private val QuizController.game: QuizSession get() = state.value.session!!

    private fun QuizController.play() {
        startGame()
        questionAppeared()
    }

    @Test fun aQuestionIsReadAnsweredAndRemembered() = runTest {
        val voice = Voice()
        val quiz = quiz(voice)
        quiz.startGame()
        assertEquals(30, quiz.state.value.secondsLeft)
        quiz.questionAppeared()
        val question = quiz.game.current
        assertEquals(listOf("Soru 1.", question.question), voice.said.take(2))
        assertEquals("Soru 1.", quiz.state.value.track.sentences.first())

        advance(4)
        quiz.choose(question.correctOptionId)
        assertEquals(QuizPhase.Correct(100), quiz.game.phase)
        assertEquals(100, quiz.game.score)
        assertEquals("Doğru! 100 puan kazandın.", voice.said.first())
        assertEquals(1, quiz.state.value.history.totalCorrect)
        assertEquals(CharacterMood.CELEBRATING, quiz.state.value.appearance.mood)

        quiz.next()
        assertEquals(2, quiz.game.number)
        assertEquals(30, quiz.state.value.secondsLeft)
        assertFalse(voice.isSpeaking)
    }

    @Test fun theWordBeingReadIsMarkedOnScreen() = runTest {
        val quiz = quiz(Voice())
        quiz.play()
        val option = quiz.game.current.options[0]
        val place = QuizSpokenLine.Place.Option(option.id)

        quiz.onSpeech(QuizSpeechEvent.Started(2))
        assertTrue(quiz.state.value.isReading(place))
        assertFalse(quiz.state.value.isReading(QuizSpokenLine.Place.Question))
        // The first word after "A şıkkı: " is the first word of the option.
        val first = option.text.substringBefore(' ')
        val leadIn = "A şıkkı: ".length
        quiz.onSpeech(QuizSpeechEvent.Word(2, leadIn, leadIn + first.length))
        assertEquals(TextRange(0, first.length), quiz.state.value.mark(option.text, place))
        assertNull(quiz.state.value.mark(quiz.game.current.question, QuizSpokenLine.Place.Question))

        quiz.silence()
        assertFalse(quiz.state.value.isReading(place))
    }

    @Test fun theMouthLearnsThePaceOfTheVoice() = runTest {
        val quiz = quiz(Voice())
        quiz.play()
        quiz.onSpeech(QuizSpeechEvent.Started(0))
        quiz.onSpeech(QuizSpeechEvent.Word(0, 0, 4)) // "Soru"
        val first = quiz.state.value.speechCue!!
        assertEquals("Soru", first.word)
        assertEquals(now, first.startedAt)
        assertEquals(SpokenWordCue.DEFAULT_SECONDS_PER_LETTER, first.secondsPerLetter, 1e-9)
        advance(1) // a slow voice
        quiz.onSpeech(QuizSpeechEvent.Word(0, 5, 7))
        assertTrue(quiz.state.value.speechCue!!.secondsPerLetter > first.secondsPerLetter)
        quiz.onSpeech(QuizSpeechEvent.Finished(0))
        assertNull(quiz.state.value.speechCue, "the pause between two sentences does not count")
    }

    @Test fun theCountdownWaitsForTheReading() = runTest {
        val voice = Voice()
        val quiz = quiz(voice)
        quiz.play()
        assertTrue(quiz.state.value.isCountdownWaiting)
        advance(20)
        quiz.tick()
        assertEquals(30, quiz.state.value.secondsLeft)

        val last = voice.said.size - 1
        quiz.onSpeech(QuizSpeechEvent.Started(last))
        assertTrue(quiz.state.value.isCountdownWaiting)
        quiz.onSpeech(QuizSpeechEvent.Finished(last))
        assertFalse(quiz.state.value.isCountdownWaiting)
        advance(5)
        quiz.tick()
        assertEquals(25, quiz.state.value.secondsLeft)
    }

    @Test fun aVoiceThatSaysNothingDoesNotHoldTheCountdownForGood() = runTest {
        val quiz = quiz(Voice())
        quiz.play()
        advanceTimeBy(7_400) // 2.5 s for the realistic voice, 5 s for the phone's
        assertTrue(quiz.state.value.isCountdownWaiting)
        advanceTimeBy(200)
        runCurrent()
        assertFalse(quiz.state.value.isCountdownWaiting)
    }

    @Test fun anInterruptedOrSilentQuestionDoesNotHoldTheCountdown() = runTest {
        val interrupted = quiz(Voice())
        interrupted.play()
        interrupted.onSpeech(QuizSpeechEvent.Stopped)
        assertFalse(interrupted.state.value.isCountdownWaiting)

        val silent = quiz(Voice(), soundOn = false)
        silent.play()
        assertFalse(silent.state.value.isCountdownWaiting)

        val voiceless = quiz(Voice(isAvailable = false))
        voiceless.play()
        assertFalse(voiceless.state.value.isCountdownWaiting)
    }

    @Test fun aVoiceStillStartingReadsTheQuestionOnceReady() = runTest {
        val voice = Voice(isAvailable = null)
        val quiz = quiz(voice)
        quiz.play()
        assertTrue(quiz.state.value.isCountdownWaiting)
        assertTrue(voice.history.isEmpty())
        voice.isAvailable = true
        quiz.onSpeech(QuizSpeechEvent.Ready)
        assertEquals("Soru 1.", voice.said.first())
        assertTrue(quiz.state.value.isCountdownWaiting)

        val failing = Voice(isAvailable = null)
        val other = quiz(failing)
        other.play()
        failing.isAvailable = false
        other.onSpeech(QuizSpeechEvent.Ready)
        assertTrue(failing.history.isEmpty())
        assertFalse(other.state.value.isCountdownWaiting)
    }

    @Test fun theCountdownEndsTheRound() = runTest {
        val voice = Voice()
        val quiz = quiz(voice)
        quiz.play()
        quiz.onSpeech(QuizSpeechEvent.Stopped) // the reading is cut short: the countdown runs
        advance(21)
        quiz.tick()
        assertEquals(9, quiz.state.value.secondsLeft)
        assertEquals(QuizTimerUrgency.ATTENTION, quiz.state.value.urgency)
        assertEquals(CharacterMood.SURPRISED, quiz.state.value.appearance.mood)
        advance(5)
        quiz.tick()
        assertEquals(QuizTimerUrgency.CRITICAL, quiz.state.value.urgency)
        assertEquals(CharacterMood.WARNING, quiz.state.value.appearance.mood)

        advance(10)
        quiz.tick()
        assertEquals(QuizPhase.Failed, quiz.game.phase)
        assertEquals(QuizResult.Outcome.TIMED_OUT, quiz.game.result?.outcome)
        assertEquals(1, quiz.state.value.history.timedOutQuestions)
        assertEquals(1, quiz.state.value.history.resetGames)
        assertEquals("Zaman doldu!", voice.said.first())

        quiz.startGame()
        assertEquals(1, quiz.game.number)
        assertFalse(quiz.game.jokerUsed)
    }

    @Test fun leavingSilencesTheQuizAndTheTimeGoesOn() = runTest {
        val voice = Voice()
        val quiz = quiz(voice)
        quiz.play()
        quiz.appDidLeave()
        assertFalse(voice.isSpeaking)
        assertFalse(quiz.state.value.isCountdownWaiting)
        advance(600)
        val spokenBefore = voice.history.size
        advanceTimeBy(60_000) // nothing runs in the background
        assertEquals(QuizPhase.Asking, quiz.game.phase)
        assertEquals(spokenBefore, voice.history.size)

        quiz.appDidReturn()
        assertEquals(QuizPhase.Failed, quiz.game.phase)
        assertTrue(quiz.game.expiredWhileAway)
        assertEquals("Zaman doldu!", voice.said.first())
    }

    @Test fun theJokerLeavesTwoOptionsAndSaysSo() = runTest {
        val voice = Voice()
        val quiz = quiz(voice)
        quiz.play()
        quiz.useJoker()
        assertEquals(2, quiz.game.visibleOptions.size)
        assertEquals(listOf(QuizTexts.JOKER_MESSAGE), voice.said)
        assertEquals(CharacterMood.HAPPY, quiz.state.value.appearance.mood)
        assertEquals(1, quiz.state.value.history.jokersUsed)
        assertFalse(quiz.state.value.isCountdownWaiting)
        advanceTimeBy(3_100)
        assertFalse(quiz.state.value.isCheeringJoker)
    }

    @Test fun silentWithTheSoundOffAndWithTheScreenReader() = runTest {
        for ((soundOn, screenReader) in listOf(false to false, true to true)) {
            val voice = Voice()
            val quiz = quiz(voice, soundOn, screenReader)
            quiz.play()
            quiz.choose(quiz.game.current.correctOptionId)
            assertTrue(voice.history.isEmpty(), "sound on $soundOn, screen reader $screenReader")
            assertEquals(100, quiz.game.score, "the game plays the same")
        }
    }

    @Test fun theVoiceSwitchesFollowTheSoundUntilChosenAndAreRemembered() = runTest {
        assertFalse(quiz(Voice(), soundOn = false).state.value.readsQuestions)
        quiz(Voice(), soundOn = false).setReadsQuestions(true)
        val again = quiz(Voice(), soundOn = false).state.value
        assertTrue(again.readsQuestions)
        assertFalse(again.givesVoiceFeedback)
    }

    @Test fun leavingARoundIsAskedOnlyWhileOneIsOpen() = runTest {
        val quiz = quiz(Voice())
        assertFalse(quiz.state.value.isMidGame)
        quiz.play()
        assertTrue(quiz.state.value.isMidGame)
        quiz.choose(quiz.game.visibleOptions.first { it.id != quiz.game.current.correctOptionId }.id)
        assertFalse(quiz.state.value.isMidGame)
        assertEquals(1, quiz.missedQuestions(quiz.state.value.history).size)
        quiz.backToStart()
        assertNull(quiz.state.value.session)
        quiz.resetHistory()
        assertEquals(QuizHistory(), quiz.state.value.history)
    }
}
