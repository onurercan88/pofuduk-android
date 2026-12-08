package com.pofuduk.app.quiz

import android.app.Application
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pofuduk.app.graph
import com.pofuduk.app.speech.ScreenVoice
import com.pofuduk.core.quiz.MeteorologyQuestionBank
import com.pofuduk.core.quiz.QuizController

/**
 * Holds the open quiz across configuration changes. The game itself is [QuizController] (core). The quiz speaks with
 * a synthesizer of its own, so it never touches the home screen's subtitles.
 */
class QuizViewModel(application: Application) : AndroidViewModel(application) {
    /** null while the quiz is closed. */
    var controller by mutableStateOf<QuizController?>(null)
        private set

    private var voice: ScreenVoice? = null
    private val bank by lazy { runCatching { MeteorologyQuestionBank.shipped() }.getOrNull() }

    /** One visit: voice and settings are read anew, as on iOS. */
    fun open(soundOn: Boolean) {
        if (controller != null) return
        val graph = getApplication<Application>().graph
        val preferences = graph.userPreferences.load()
        val speaker = ScreenVoice(getApplication())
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
}
