package com.pofuduk.app.skyworld

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pofuduk.app.minigame.AdventureFeedback
import com.pofuduk.app.speech.ScreenVoice
import com.pofuduk.core.minigame.WeatherAdventureHaptic
import com.pofuduk.core.minigame.WeatherAdventureSound
import com.pofuduk.core.quiz.QuizSpeechEvent
import com.pofuduk.core.speech.SubtitleTrack
import com.pofuduk.core.speech.TextRange

/**
 * Everything the Sky World says and plays: Pofuduk's Turkish voice (a synthesizer of its own, made when he first has
 * something to say, so the home screen's subtitles stay untouched), the short effects and the haptics. Every sentence
 * he says is also kept as the caption, so the world can be played with the sound off. Port of the iOS
 * `GameAudioManager`.
 */
class GameAudio(
    private val feedback: AdventureFeedback,
    private val makeVoice: () -> ScreenVoice,
    private val isSoundOn: () -> Boolean,
    private val isScreenReaderOn: () -> Boolean,
    private val speechRate: () -> Double,
) {
    /** What the voice has reached in [captionLines] (word marking). */
    var track by mutableStateOf(SubtitleTrack())
        private set
    var captionLines by mutableStateOf<List<String>>(emptyList())
        private set

    /** Goes up with every new caption, also when the words are the same as before (a second "try again"). */
    var captionCount by mutableIntStateOf(0)
        private set

    /** The flying games say the way aloud then. */
    val usesScreenReader: Boolean get() = isScreenReaderOn()

    private var voice: ScreenVoice? = null
    private var pending: List<String>? = null

    /** Shows the lines as the caption and says them (silent without sound, without a Turkish voice, or while TalkBack reads). */
    fun say(lines: List<String>) {
        show(lines)
        if (!isSoundOn() || isScreenReaderOn()) return
        val speaker = voice ?: makeVoice().also {
            it.onEvent = ::onSpeech
            voice = it
        }
        when (speaker.isAvailable) {
            true -> speaker.speak(lines, speechRate())
            null -> pending = lines // the engine is still starting
            false -> Unit
        }
    }

    /** The caption alone, without the voice. */
    fun show(lines: List<String>) {
        pending = null
        voice?.stop()
        captionLines = lines
        captionCount += 1
        track = SubtitleTrack.load(lines)
    }

    fun clearCaption() {
        captionLines = emptyList()
        track = SubtitleTrack.load(emptyList())
    }

    fun stopSpeaking() {
        pending = null
        voice?.stop()
    }

    /** The world closes: the voice and the effects are let go. */
    fun close() {
        voice?.shutdown()
        voice = null
        feedback.close()
    }

    fun prepareEffects() = feedback.prepare()

    fun play(sound: WeatherAdventureSound) {
        if (isSoundOn()) feedback.play(sound)
    }

    fun haptic(haptic: WeatherAdventureHaptic) = feedback.haptic(haptic)

    /** What TalkBack reads for the caption on the square (Pofuduk's voice stays quiet while it runs). */
    fun announceCaption(words: String) = feedback.announce(words)

    /** A line for TalkBack alone (the way in the flying games). */
    fun announce(words: String) = feedback.announce(words)

    private fun onSpeech(event: QuizSpeechEvent) {
        when (event) {
            QuizSpeechEvent.Ready -> {
                val lines = pending ?: return
                pending = null
                if (voice?.isAvailable == true) voice?.speak(lines, speechRate())
            }
            is QuizSpeechEvent.Started -> track = track.didStart(event.sentence)
            is QuizSpeechEvent.Word -> {
                val sentence = track.sentences.getOrNull(event.sentence)
                if (sentence != null && event.start >= 0 && event.end <= sentence.length && event.start < event.end) {
                    track = track.willSpeak(TextRange(event.start, event.end - event.start), event.sentence)
                }
            }
            is QuizSpeechEvent.Finished -> track = track.didFinish(event.sentence)
            QuizSpeechEvent.Stopped -> track = track.didStop()
        }
    }
}
