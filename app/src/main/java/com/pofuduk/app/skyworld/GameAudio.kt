package com.pofuduk.app.skyworld

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pofuduk.app.minigame.AdventureFeedback
import com.pofuduk.app.speech.ScreenVoice
import com.pofuduk.core.minigame.WeatherAdventureHaptic
import com.pofuduk.core.minigame.WeatherAdventureSound
import com.pofuduk.core.quiz.QuizSpeechEvent
import com.pofuduk.core.speech.PlaybackStatus
import com.pofuduk.core.speech.SubtitleTrack
import com.pofuduk.core.speech.TextRange

/**
 * Everything the Sky World says and plays: Pofuduk's voice, the same as on the home screen (a [ScreenVoice] of its own,
 * made when he first has something to say, so the home screen's subtitles stay untouched), the short effects and the
 * haptics. Every sentence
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

    /** The world is gone: a tap that came with the one on the exit must not make a new voice, which nobody would shut down. */
    private var isClosed = false

    /** The voice was asked to speak and nothing is heard yet (elapsed milliseconds). */
    private var askedAt: Long? = null

    /**
     * He is talking or about to: the realistic voice may need a moment for its first word. The puzzles' clocks wait meanwhile, but
     * not for a voice that never comes.
     */
    val isTalking: Boolean
        get() = track.status == PlaybackStatus.SPEAKING || askedAt?.let { SystemClock.elapsedRealtime() - it < 5_000 } == true

    /** Shows the lines as the caption and says them (silent without sound, without a Turkish voice, or while TalkBack reads). */
    fun say(lines: List<String>) {
        if (isClosed) return
        show(lines)
        if (!isSoundOn() || isScreenReaderOn()) return
        val speaker = voice ?: makeVoice().also {
            it.onEvent = ::onSpeech
            voice = it
        }
        if (speaker.isAvailable != false) askedAt = SystemClock.elapsedRealtime()
        when (speaker.isAvailable) {
            true -> speaker.speak(lines, speechRate())
            null -> pending = lines // the engine is still starting
            false -> Unit
        }
    }

    /** The caption alone, without the voice. */
    fun show(lines: List<String>) {
        stopSpeaking()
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
        askedAt = null
        voice?.stop()
    }

    /** The world closes: the voice and the effects are let go. */
    fun close() {
        isClosed = true
        askedAt = null
        voice?.shutdown()
        voice = null
        feedback.close()
    }

    /** A round begins: the effects, and the voice for what is said at its end. */
    fun prepareEffects() {
        feedback.prepare()
        if (isSoundOn() && !isScreenReaderOn()) voice?.prepare()
    }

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
                if (voice?.isAvailable == true) voice?.speak(lines, speechRate()) else askedAt = null
            }
            is QuizSpeechEvent.Started -> {
                askedAt = null
                track = track.didStart(event.sentence)
            }
            is QuizSpeechEvent.Word -> {
                val sentence = track.sentences.getOrNull(event.sentence)
                if (sentence != null && event.start >= 0 && event.end <= sentence.length && event.start < event.end) {
                    track = track.willSpeak(TextRange(event.start, event.end - event.start), event.sentence)
                }
            }
            is QuizSpeechEvent.Finished -> track = track.didFinish(event.sentence)
            QuizSpeechEvent.Stopped -> {
                askedAt = null
                track = track.didStop()
            }
        }
    }
}
