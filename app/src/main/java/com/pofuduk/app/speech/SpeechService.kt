package com.pofuduk.app.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.pofuduk.core.model.TapReaction
import com.pofuduk.core.model.VoiceTone
import com.pofuduk.core.speech.SpeechTextNormalizer
import com.pofuduk.core.speech.SpokenText
import com.pofuduk.core.speech.SpokenWords
import com.pofuduk.core.speech.TextRange
import com.pofuduk.core.speech.voice.VoiceHealth
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/** Callbacks from the synthesizer. Called on a TextToSpeech binder thread — receivers must be thread-safe. */
interface SpeechListener {
    fun onReady(available: Boolean)
    fun onSentenceStart(index: Int)
    /** Character range [start, end) of the word now being spoken, inside sentence [index]. */
    fun onWord(index: Int, start: Int, end: Int)
    fun onSentenceDone(index: Int)
    fun onStopped()
    /** Neither voice can go on: the text has to do. On the main thread. */
    fun onVoiceLost() = onStopped()
}

/** An installed, offline Turkish voice the user can pick. */
data class VoiceOption(val name: String, val label: String)

/**
 * TextToSpeech (tr-TR) adapter. One utterance per sentence: `onStart` gives exact sentence sync,
 * `onRangeStart` (API 26) gives the word being spoken → subtitles and lip sync use the very strings spoken.
 * No timing estimates.
 *
 * With [realistic] ("Gerçekçi ses") that voice speaks instead whenever it can; the phone's own voice takes over wherever it cannot,
 * with the same callbacks. All screens share the one voice; only one of them speaks at a time.
 */
class SpeechService(
    context: Context,
    private val listener: SpeechListener,
    preferredVoice: String? = null,
    @Volatile private var pitch: Float = VoiceTone.POFUDUK.pitchMultiplier,
    private val realistic: RealisticVoice? = null,
    private var isRealisticOn: Boolean = false,
    /** Two voices at once are hard to follow: with TalkBack on, everything stays with the phone's own. */
    private val isScreenReaderOn: () -> Boolean = { false },
    /** The quiz and the games: they keep the phone busy, so a late voice counts for this screen only, not for the phone. */
    private val isGame: Boolean = false,
) {
    /** Of the realistic voice in this game. */
    private val health = VoiceHealth()
    private val assets = context.applicationContext.assets
    private val main = Handler(Looper.getMainLooper())
    private val session = AtomicInteger(0)
    @Volatile private var preferredVoice: String? = preferredVoice
    /** Spoken forms of the current session's sentences (subtitle ↔ spoken word ranges). */
    @Volatile private var spoken: List<SpokenText> = emptyList()
    /** What the realistic voice is saying for this screen. */
    private var sink: RealisticVoice.Sink? = null
    /** A giggle in the realistic voice. */
    private var recording: MediaPlayer? = null
    @Volatile private var ready = false
    /** TextToSpeech has answered, with a voice or without one. */
    @Volatile private var isStarted = false
    @Volatile var isTurkishAvailable = false
        private set

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        isStarted = true
        if (ready) configure()
        reportReady()
    }

    /** Again whenever the answer may have changed: the realistic voice also speaks on a phone without a Turkish one. */
    fun reportReady() {
        if (isStarted) listener.onReady(isTurkishAvailable || usableRealistic() != null) // before that nobody knows
    }

    private fun usableRealistic(): RealisticVoice? = realistic?.takeIf {
        isRealisticOn && it.isUsable && !isScreenReaderOn() && synchronized(health) { health.isUsable }
    }

    /** There will be something to say soon. */
    fun prepare() { usableRealistic()?.prepare() }

    /** The user's switch. Turning it on tries again whatever went wrong before; turning it off removes its files. */
    fun setRealistic(on: Boolean) {
        if (realistic == null || on == isRealisticOn) return
        isRealisticOn = on
        if (on) realistic.retry() else realistic.remove()
        reportReady()
    }

    private fun configure() {
        val turkish = Locale.forLanguageTag("tr-TR")
        val result = tts.setLanguage(turkish)
        isTurkishAvailable = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
        applyVoice()
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {
                parse(utteranceId)?.let { listener.onSentenceStart(it) }
            }

            override fun onRangeStart(utteranceId: String, start: Int, end: Int, frame: Int) {
                val index = parse(utteranceId) ?: return
                // The engine reports ranges in the spoken text; map them back to the subtitle sentence.
                val r = spoken.getOrNull(index)?.subtitleRange(TextRange(start, end - start)) ?: TextRange(start, end - start)
                listener.onWord(index, r.location, r.location + r.length)
            }

            override fun onDone(utteranceId: String) {
                parse(utteranceId)?.let { listener.onSentenceDone(it) }
            }

            override fun onStop(utteranceId: String, interrupted: Boolean) {
                if (parse(utteranceId) != null) listener.onStopped()
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) {
                if (parse(utteranceId) != null) listener.onStopped()
            }

            override fun onError(utteranceId: String, errorCode: Int) {
                if (parse(utteranceId) != null) listener.onStopped()
            }
        })
    }

    /** Installed, offline Turkish voices only (no network voice → nothing leaves the device). */
    private fun turkishVoices(): List<Voice> = runCatching {
        tts.voices.orEmpty().filter {
            it.locale.language == "tr" && !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
        }.sortedByDescending { it.quality }
    }.getOrDefault(emptyList())

    /** Voices for the settings picker ("Ses 1 · Çok iyi kalite"…; engine names are not user-friendly). */
    fun availableVoices(): List<VoiceOption> {
        if (!ready || !isTurkishAvailable) return emptyList()
        return turkishVoices().mapIndexed { i, v ->
            val quality = when {
                v.quality >= Voice.QUALITY_VERY_HIGH -> "çok yüksek kalite"
                v.quality >= Voice.QUALITY_HIGH -> "yüksek kalite"
                else -> "normal kalite"
            }
            VoiceOption(v.name, "Ses ${i + 1} · $quality")
        }
    }

    /** null = best installed Turkish voice. */
    fun setVoice(name: String?) {
        preferredVoice = name
        if (ready) applyVoice()
    }

    private fun applyVoice() {
        val voices = turkishVoices()
        (voices.firstOrNull { it.name == preferredVoice } ?: voices.firstOrNull())?.let { tts.voice = it }
    }

    /** Briefing/answer pitch ([com.pofuduk.core.model.VoiceTone.pitchMultiplier]). */
    fun setPitch(pitch: Float) {
        this.pitch = pitch
    }

    /**
     * True when the voice in use is an installed Turkish voice below "high" quality: Settings then explains how to
     * get a more natural one from the TTS engine's voice data.
     */
    fun canImproveVoice(): Boolean {
        if (!ready || !isTurkishAvailable) return false
        val active = runCatching { tts.voice }.getOrNull() ?: return false
        val installed = turkishVoices().firstOrNull { it.name == active.name } ?: return false
        return installed.quality < Voice.QUALITY_HIGH
    }

    /** Sentence index for utterances of the current session; null for stale or foreign utterances. */
    private fun parse(utteranceId: String): Int? {
        val parts = utteranceId.split(':')
        if (parts.size != 2 || parts[0].toIntOrNull() != session.get()) return null
        return parts[1].toIntOrNull()
    }

    /**
     * Speaks [sentences] in order, starting at [from] (callbacks keep the index in [sentences]). [rate] 1.0 = normal.
     * Returns false when speech is unavailable.
     */
    fun speak(sentences: List<String>, rate: Double, from: Int = 0): Boolean {
        val id = session.incrementAndGet()
        if (ready) tts.stop()
        stopRealistic()
        stopRecording()
        val voice = usableRealistic() ?: return speakWithPhone(sentences, rate, from, id)
        val texts = sentences.map(SpokenWords::spoken)
        if (!voice.canSpeak(texts, rate)) return speakWithPhone(sentences, rate, from, id)
        val sink = object : RealisticVoice.Sink {
            override val judgesPhone = !isGame
            override fun onLate() { if (isGame) synchronized(health) { health.late() } }
            override fun onTime() { if (isGame) synchronized(health) { health.onTime() } }
            override fun onSentenceStart(index: Int) { if (session.get() == id) listener.onSentenceStart(index) }
            override fun onWord(index: Int, range: TextRange) {
                if (session.get() == id) listener.onWord(index, range.location, range.location + range.length)
            }
            override fun onSentenceDone(index: Int) { if (session.get() == id) listener.onSentenceDone(index) }
            // On the main thread like every other call, so that nothing starts talking just after stop().
            override fun onFallback(from: Int) {
                main.post { if (session.get() == id && !speakWithPhone(sentences, rate, from, id)) listener.onVoiceLost() }
            }
        }
        this.sink = sink
        voice.speak(texts, from.coerceAtLeast(0), rate, sink)
        return true
    }

    private fun stopRealistic() {
        sink?.let { realistic?.stop(it) }
        sink = null
    }

    private fun speakWithPhone(sentences: List<String>, rate: Double, from: Int, id: Int): Boolean {
        stopRecording() // may have begun while the realistic voice was giving up
        if (!ready || !isTurkishAvailable) return false
        // Subtitles keep the written form; the voice gets the speech-friendly one ("14.00" → "14").
        val texts = sentences.map(SpeechTextNormalizer::spoken)
        spoken = texts
        tts.setSpeechRate(rate.toFloat())
        tts.setPitch(pitch)
        for (i in from.coerceAtLeast(0) until texts.size) {
            tts.speak(texts[i].text, TextToSpeech.QUEUE_ADD, Bundle(), "$id:$i")
        }
        return true
    }

    /** A short sound that is not part of a briefing (e.g. a giggle). Never interrupts a briefing. */
    fun speakAside(text: String, rate: Double) {
        if (realistic?.isSpeaking == true || (ready && tts.isSpeaking)) return
        stopRecording()
        if (usableRealistic() != null && playRecording(text)) return
        if (!ready || !isTurkishAvailable) return
        tts.setSpeechRate(rate.toFloat())
        tts.setPitch(pitch)
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), "aside")
    }

    /** Recorded, so it is heard at once, whether the model is loaded or not. False: there is no recording of [text]. */
    private fun playRecording(text: String): Boolean {
        val name = TapReaction.recording(text) ?: return false
        val player = MediaPlayer().also { recording = it }
        return runCatching {
            player.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            assets.openFd("voice/$name").use { player.setDataSource(it) }
            player.setOnPreparedListener { it.start() }
            player.setOnCompletionListener { if (recording === it) stopRecording() }
            player.prepareAsync()
        }.onFailure { stopRecording() }.isSuccess
    }

    private fun stopRecording() {
        recording?.release()
        recording = null
    }

    fun stop() {
        session.incrementAndGet()
        if (ready) tts.stop()
        stopRealistic()
        stopRecording()
        listener.onStopped()
    }

    fun shutdown() {
        session.incrementAndGet()
        stopRealistic()
        stopRecording()
        tts.stop()
        tts.shutdown()
    }
}
