package com.pofuduk.app.speech

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.pofuduk.app.graph
import com.pofuduk.core.minigame.WeatherAdventureVoice
import com.pofuduk.core.model.UserPreferences
import com.pofuduk.core.quiz.QuizSpeechEvent

/**
 * [SpeechService] as the voice of a screen with a synthesizer of its own (the quiz, the games), so it never touches the home
 * screen's subtitles. "Gerçekçi ses" speaks here too, as on the home screen. Callbacks come on other threads: they are handed to
 * the main thread, and anything about an utterance replaced or stopped meanwhile is dropped.
 */
class ScreenVoice(context: Context) : WeatherAdventureVoice, SpeechListener {
    private val context = context.applicationContext
    override var onEvent: (QuizSpeechEvent) -> Unit = {}
    private val main = Handler(Looper.getMainLooper())
    private var service: SpeechService? = null

    @Volatile private var generation = 0
    @Volatile override var isAvailable: Boolean? = null
        private set

    /** Starts the synthesizer; [QuizSpeechEvent.Ready] follows on the main thread. "Gerçekçi ses" [isAvailable] at once. */
    fun start(preferences: UserPreferences): ScreenVoice {
        service = SpeechService(
            context, this, preferences.voiceName, preferences.voiceTone.pitchMultiplier,
            context.graph.realisticVoice, preferences.realisticVoice, isGame = true,
        ).also { it.reportReady() }
        return this
    }

    override fun speak(sentences: List<String>, rate: Double) {
        generation++
        if (service?.speak(sentences, rate) != true) deliver(QuizSpeechEvent.Stopped)
    }

    override fun prepare() { service?.prepare() }

    override fun stop() {
        // The service reports its own stop right away; the screen asked for it, so it is dropped.
        generation++
        service?.stop()
        generation++
    }

    override fun shutdown() {
        generation++
        service?.shutdown()
        service = null
    }

    private fun deliver(event: QuizSpeechEvent) {
        val of = generation
        main.post { if (of == generation) onEvent(event) }
    }

    override fun onReady(available: Boolean, hasPhoneVoice: Boolean?) {
        isAvailable = available
        // Not tied to an utterance: it must arrive even if something was stopped meanwhile.
        main.post { onEvent(QuizSpeechEvent.Ready) }
    }

    override fun onSentenceStart(index: Int) = deliver(QuizSpeechEvent.Started(index))
    override fun onWord(index: Int, start: Int, end: Int) = deliver(QuizSpeechEvent.Word(index, start, end))
    override fun onSentenceDone(index: Int) = deliver(QuizSpeechEvent.Finished(index))
    override fun onStopped() = deliver(QuizSpeechEvent.Stopped)
}
