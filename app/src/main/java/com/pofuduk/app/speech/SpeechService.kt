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
import androidx.core.os.HandlerCompat
import com.pofuduk.core.model.TapReaction
import com.pofuduk.core.model.VoiceTone
import com.pofuduk.core.speech.SpeechLoss
import com.pofuduk.core.speech.SpeechTextNormalizer
import com.pofuduk.core.speech.SpokenText
import com.pofuduk.core.speech.SpokenWords
import com.pofuduk.core.speech.TextRange
import com.pofuduk.core.speech.voice.VoiceHealth
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Callbacks from the synthesizer. Called on a TextToSpeech binder thread — receivers must be thread-safe, and must not wait for the
 * main thread, which may be waiting for the callback to end.
 */
interface SpeechListener {
    fun onReady(available: Boolean)
    fun onSentenceStart(index: Int)
    /** Character range [start, end) of the word now being spoken, inside sentence [index]. */
    fun onWord(index: Int, start: Int, end: Int)
    fun onSentenceDone(index: Int)
    fun onStopped()
    /** The sound was taken away (see [SpokenSound]): he is silent, and nothing goes on by itself. On the main thread. */
    fun onInterrupted() = onStopped()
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
    private val context = context.applicationContext
    private val assets = context.applicationContext.assets
    private val main = Handler(Looper.getMainLooper())
    /** Changes on the main thread; also the lock that keeps a callback of the old one from coming after the change. */
    private val session = AtomicInteger(0)
    private val sound = SpokenSound(context, AudioAttributes.CONTENT_TYPE_SPEECH).apply { onLost = { soundLost() } }
    /** The session [sound] was opened for. */
    private var soundSession = 0
    /** Marks the message of [expect]. */
    private val watchdog = Any()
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

    /** Counts the engines: a late answer of one that was replaced says nothing about the one in use. */
    private var engine = 0
    /** The engine went away, and the one built since then is not ready. */
    private var isLost = false
    private var tts: TextToSpeech = newEngine()

    private fun newEngine(): TextToSpeech {
        val number = ++engine
        ready = false
        isStarted = false
        isTurkishAvailable = false
        return TextToSpeech(context) { status ->
            if (number == engine) {
                ready = status == TextToSpeech.SUCCESS
                isStarted = true
                if (ready) {
                    isLost = false
                    configure()
                }
                reportReady()
            }
        }
    }

    /** Newer Android versions do not connect again to an engine that crashed or was updated: every call only returns ERROR then. */
    private fun renewEngine() {
        isLost = true
        tts.shutdown()
        tts = newEngine()
    }

    /** Back in the app: the engine may have been missing for a moment, in the middle of its update. */
    fun reviveIfLost() { if (isLost) renewEngine() }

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
            override fun onStart(utteranceId: String) = during(utteranceId) { index ->
                expect(index)
                listener.onSentenceStart(index)
            }

            override fun onRangeStart(utteranceId: String, start: Int, end: Int, frame: Int) = during(utteranceId) { index ->
                expect(index)
                // The engine reports ranges in the spoken text; map them back to the subtitle sentence.
                val r = spoken.getOrNull(index)?.subtitleRange(TextRange(start, end - start)) ?: TextRange(start, end - start)
                listener.onWord(index, r.location, r.location + r.length)
            }

            override fun onDone(utteranceId: String) = during(utteranceId) { index ->
                expect(index + 1, isNext = true)
                listener.onSentenceDone(index)
                if (index == spoken.lastIndex) sound.closeSoon()
            }

            override fun onStop(utteranceId: String, interrupted: Boolean) = brokeOff(utteranceId) { stop() }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) = brokeOff(utteranceId) { loseVoice() }

            override fun onError(utteranceId: String, errorCode: Int) = brokeOff(utteranceId) { loseVoice() }
        })
    }

    /** [call] gets the sentence index of an utterance of the current session, which cannot end meanwhile. */
    private fun during(utteranceId: String, call: (Int) -> Unit) {
        synchronized(session) { parse(utteranceId)?.let(call) }
    }

    /** The same for the realistic voice. */
    private fun during(id: Int, call: () -> Unit) {
        synchronized(session) { if (session.get() == id) call() }
    }

    /** The engine itself cut the utterance short: that ends the session, on the main thread, unless something else is being said by then. */
    private fun brokeOff(utteranceId: String, end: () -> Unit) {
        main.post { if (parse(utteranceId) != null) end() }
    }

    /**
     * An engine that dies says nothing about it, so its next word about sentence [index] has to come in time; after the last sentence
     * there is none to wait for. [isNext]: that sentence has yet to start. An engine that is still loading its voice, or reading for
     * another app, says that it is busy, and gets the same time once more.
     */
    private fun expect(index: Int, isNext: Boolean = false) {
        main.removeCallbacksAndMessages(watchdog)
        val sentence = spoken.getOrNull(index) ?: return
        HandlerCompat.postDelayed(
            main, { if (isNext && tts.isSpeaking) expect(index) else loseVoice() }, watchdog, SpeechLoss.patienceMillis(sentence.text),
        )
    }

    /** The phone's voice broke off: the text has to do. */
    private fun loseVoice() {
        silence()
        if (tts.stop() == TextToSpeech.ERROR) renewEngine() // gone; one that only hangs still answers
        sound.closeSoon()
        listener.onVoiceLost()
    }

    /** After [stop] the sound stays open for a moment, and its loss then says nothing any more. */
    private fun soundLost() {
        if (session.get() != soundSession) return
        silence()
        listener.onInterrupted()
    }

    private fun openSound(id: Int) {
        soundSession = id
        sound.open()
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
        val id = silence()
        val voice = usableRealistic() ?: return speakWithPhone(sentences, rate, from, id)
        val texts = sentences.map(SpokenWords::spoken)
        if (!voice.canSpeak(texts, rate)) return speakWithPhone(sentences, rate, from, id)
        val sink = object : RealisticVoice.Sink {
            override val judgesPhone = !isGame
            override fun onLate() { if (isGame) synchronized(health) { health.late() } }
            override fun onTime() { if (isGame) synchronized(health) { health.onTime() } }
            override fun onSentenceStart(index: Int) = during(id) { listener.onSentenceStart(index) }
            override fun onWord(index: Int, range: TextRange) = during(id) {
                listener.onWord(index, range.location, range.location + range.length)
            }
            override fun onSentenceDone(index: Int) = during(id) {
                listener.onSentenceDone(index)
                if (index == texts.lastIndex) sound.closeSoon()
            }
            // On the main thread like every other call, so that nothing starts talking just after stop().
            override fun onFallback(from: Int) {
                main.post { if (session.get() == id && !speakWithPhone(sentences, rate, from, id)) listener.onVoiceLost() }
            }
        }
        this.sink = sink
        openSound(id)
        voice.speak(texts, from.coerceAtLeast(0), rate, sink)
        return true
    }

    /** Whatever is being said ends, without another word to [listener]. The number of the session that begins. */
    private fun silence(): Int {
        val id = synchronized(session) { session.incrementAndGet() }
        main.removeCallbacksAndMessages(watchdog)
        if (ready) tts.stop()
        stopRealistic()
        stopRecording()
        return id
    }

    private fun stopRealistic() {
        sink?.let { realistic?.stop(it) }
        sink = null
    }

    private fun speakWithPhone(sentences: List<String>, rate: Double, from: Int, id: Int): Boolean {
        stopRecording() // may have begun while the realistic voice was giving up
        if (!ready || !isTurkishAvailable) {
            sound.closeSoon()
            return false
        }
        // Subtitles keep the written form; the voice gets the speech-friendly one ("14.00" → "14").
        val texts = sentences.map(SpeechTextNormalizer::spoken)
        spoken = texts
        tts.setSpeechRate(rate.toFloat())
        tts.setPitch(pitch)
        val first = from.coerceAtLeast(0)
        openSound(id)
        expect(first, isNext = true)
        for (i in first until texts.size) {
            if (tts.speak(texts[i].text, TextToSpeech.QUEUE_ADD, Bundle(), "$id:$i") == TextToSpeech.ERROR) {
                silence()
                renewEngine()
                sound.closeSoon()
                return false
            }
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
        silence()
        sound.closeSoon()
        listener.onStopped()
    }

    fun shutdown() {
        silence()
        sound.close()
        engine++ // nobody waits for its answer any more
        ready = false
        tts.shutdown()
    }
}
