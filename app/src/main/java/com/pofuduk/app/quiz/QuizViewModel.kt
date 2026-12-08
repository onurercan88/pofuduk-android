package com.pofuduk.app.quiz

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pofuduk.app.graph
import com.pofuduk.app.speech.SpeechListener
import com.pofuduk.app.speech.SpeechService
import com.pofuduk.core.quiz.MeteorologyQuestionBank
import com.pofuduk.core.quiz.QuizController
import com.pofuduk.core.quiz.QuizSpeechEvent
import com.pofuduk.core.quiz.QuizVoice

/**
 * Holds the open quiz across configuration changes. The game itself is [QuizController] (core). The quiz speaks with
 * a synthesizer of its own, so it never touches the home screen's subtitles.
 */
class QuizViewModel(application: Application) : AndroidViewModel(application) {
    /** null while the quiz is closed. */
    var controller by mutableStateOf<QuizController?>(null)
        private set

    private var voice: Voice? = null
    private val bank by lazy { runCatching { MeteorologyQuestionBank.shipped() }.getOrNull() }

    /** One visit: voice and settings are read anew, as on iOS. */
    fun open(soundOn: Boolean) {
        if (controller != null) return
        val graph = getApplication<Application>().graph
        val preferences = graph.userPreferences.load()
        val speaker = Voice()
        val quiz = QuizController(
            bank = bank, historyStore = graph.quizHistory, voice = speaker, settings = graph.keyValue,
            scope = viewModelScope, soundOn = soundOn, speechRate = preferences.clampedSpeechRate,
            isScreenReaderOn = ::isScreenReaderOn,
        )
        speaker.onEvent = quiz::onSpeech
        speaker.start(preferences.voiceName, preferences.voiceTone.pitchMultiplier)
        voice = speaker
        controller = quiz
    }

    fun close() {
        controller?.backToStart()
        controller = null
        voice?.shutdown()
        voice = null
    }

    fun appDidLeave() {
        controller?.appDidLeave()
    }

    fun appDidReturn() {
        controller?.appDidReturn()
    }

    private fun isScreenReaderOn(): Boolean {
        val manager = getApplication<Application>().getSystemService(AccessibilityManager::class.java) ?: return false
        return manager.isEnabled && manager.isTouchExplorationEnabled
    }

    override fun onCleared() {
        voice?.shutdown()
    }

    /**
     * [SpeechService] as the quiz's voice. Its callbacks come on a binder thread: they are handed to the main thread,
     * and anything about an utterance replaced or stopped meanwhile is dropped.
     */
    private inner class Voice : QuizVoice, SpeechListener {
        var onEvent: (QuizSpeechEvent) -> Unit = {}
        private val main = Handler(Looper.getMainLooper())
        private var service: SpeechService? = null

        @Volatile private var generation = 0
        @Volatile override var isAvailable: Boolean? = null
            private set

        fun start(voiceName: String?, pitch: Float) {
            service = SpeechService(getApplication(), this, voiceName, pitch)
        }

        override fun speak(sentences: List<String>, rate: Double) {
            generation++
            if (service?.speak(sentences, rate) != true) deliver(QuizSpeechEvent.Stopped)
        }

        override fun stop() {
            // The service reports its own stop right away; the quiz asked for it, so it is dropped.
            generation++
            service?.stop()
            generation++
        }

        fun shutdown() {
            generation++
            service?.shutdown()
            service = null
        }

        private fun deliver(event: QuizSpeechEvent) {
            val of = generation
            main.post { if (of == generation) onEvent(event) }
        }

        override fun onReady(available: Boolean) {
            isAvailable = available
            // Not tied to an utterance: it must reach the quiz even if something was stopped meanwhile.
            main.post { onEvent(QuizSpeechEvent.Ready) }
        }

        override fun onSentenceStart(index: Int) = deliver(QuizSpeechEvent.Started(index))
        override fun onWord(index: Int, start: Int, end: Int) = deliver(QuizSpeechEvent.Word(index, start, end))
        override fun onSentenceDone(index: Int) = deliver(QuizSpeechEvent.Finished(index))
        override fun onStopped() = deliver(QuizSpeechEvent.Stopped)
    }
}
