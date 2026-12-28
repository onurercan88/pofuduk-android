package com.pofuduk.app.speech

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.pofuduk.core.speech.SpokenWords
import com.pofuduk.core.speech.SpokenWordsText
import com.pofuduk.core.speech.TextRange
import com.pofuduk.core.speech.voice.VoiceAlphabet
import com.pofuduk.core.speech.voice.VoiceCache
import com.pofuduk.core.speech.voice.VoiceChunker
import com.pofuduk.core.speech.voice.VoiceException
import com.pofuduk.core.speech.voice.VoiceGraphs
import com.pofuduk.core.speech.voice.VoiceGuard
import com.pofuduk.core.speech.voice.VoiceHealth
import com.pofuduk.core.speech.voice.VoicePlayback
import com.pofuduk.core.speech.voice.VoiceRun
import com.pofuduk.core.speech.voice.VoiceSentence
import com.pofuduk.core.speech.voice.VoiceSynthesizer
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.io.IOException
import java.util.ArrayDeque
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * "Gerçekçi ses": Pofuduk's own voice, made on this phone by the model in `assets/voice`; nothing leaves the phone. One per process:
 * a loaded model takes about 200 MB, so it is let go after a while of silence (not in the middle of a game, see [gameOpened]) and
 * when the app leaves the screen.
 *
 * One thread renders, sentence after sentence, a little ahead of the thread that plays. Whatever goes wrong, [Sink.onFallback] says
 * from which sentence the phone's own voice has to go on.
 */
class RealisticVoice(
    private val context: Context,
    private val open: (Context, File) -> VoiceGraphs = { c, packed ->
        LiteRtVoiceGraphs(c.assets, packed, minOf(4, Runtime.getRuntime().availableProcessors()))
    },
) {
    /** Called on a thread of this class. */
    interface Sink {
        /**
         * A game or the quiz draws a lot meanwhile: coming late there says nothing about the phone, only that screen draws its
         * conclusion. It also goes on meanwhile, so nothing waits there for a model that is still being loaded.
         */
        val judgesPhone: Boolean get() = true

        /** The voice was too slow for [Sink], or the player stood still: at most once in a [speak]. */
        fun onLate() {}
        /** The voice kept up for as long as anyone listened. */
        fun onTime() {}
        fun onSentenceStart(index: Int)
        /** The piece of the subtitle being heard from now on. */
        fun onWord(index: Int, range: TextRange)
        fun onSentenceDone(index: Int)
        fun onFallback(from: Int)
    }

    /** Called on any thread when [isUsable] changes. A set: a second home screen may open before the first one is gone. */
    val usableListeners = CopyOnWriteArraySet<() -> Unit>()

    /** The weights as this phone's processor wants them, 31 MB; the system deletes this folder when the app is updated. */
    private val packed = File(context.codeCacheDir, "voice")
    private val guardFile = File(context.noBackupFilesDir, "voice-guard")
    private val storedGuard = runCatching { guardFile.readText() }.getOrNull()
    private val guard = VoiceGuard(storedGuard, lastExitWasCrash())
    private val health = VoiceHealth()
    private val render by lazy { Handler(HandlerThread("voice-render").apply { start() }.looper) }
    @Volatile private var speaking: Speaking? = null

    /** The render thread has had work, so there may be something to let go. */
    @Volatile private var hasRendered = false
    /** Counts [release]: work that nobody asked for since then stops. */
    private val releases = AtomicInteger()
    private val games = CopyOnWriteArraySet<Any>()

    // The render thread's own.
    @Volatile private var graphs: VoiceGraphs? = null
    private var synthesizer: VoiceSynthesizer? = null
    private var isWarm = false
    private val cache = VoiceCache()
    private val unload = Runnable { unload() }
    private val unloadIdle = Runnable { if (games.isEmpty()) unload() }

    init {
        if (storedGuard != null && guard.stored != storedGuard) {
            // The app died while the voice was working: the prepared weights may be the reason, so they are made again (once).
            if (guard.hasCrashed) packed.deleteRecursively()
            // Written down at once: the system does not remember for long how the app ended.
            saveGuard()
        }
    }

    /** False after an error, or when this phone turned out to be too slow; until [retry]. */
    val isUsable: Boolean get() = synchronized(health) { health.isUsable && guard.isUsable }
    val isSpeaking: Boolean get() = speaking != null

    /** Loads the model, and the first time renders a sentence nobody hears, so that the first real one comes quickly. */
    fun prepare() {
        if (!isUsable) return
        hasRendered = true
        val release = releases.get()
        val isUnwanted = { speaking?.isPaused == false || releases.get() != release }
        render.post {
            if (isUnwanted()) return@post
            try {
                val voice = synthesizer()
                while (!isWarm) {
                    val started = SystemClock.elapsedRealtime()
                    guarded { voice.sentence(SpokenWords.spoken(VoiceSynthesizer.WARM_UP_TEXT), 1.0, isUnwanted) }
                    val measureAgain = changing {
                        val before = health.isUsable
                        health.warmedUp(secondsSince(started)).also { if (before && !health.isUsable) remember { tooSlow() } }
                    }
                    isWarm = !measureAgain
                }
            } catch (e: Throwable) {
                if ((e as? VoiceException)?.kind != VoiceException.Kind.CANCELLED) giveUp(e)
            }
            unloadLater()
        }
    }

    /** Gives the memory back; the next sentence loads the model again. */
    fun release() {
        if (!hasRendered) return
        releases.incrementAndGet()
        render.post { // after a load that is still going on
            if (speaking?.isPaused == false) return@post // the user is back already
            unload()
            cache.clear()
        }
    }

    /**
     * The quiz or a game is open until [gameClosed]: it does not wait for a model that has to be loaded again, so the model stays
     * however long he says nothing. [release] still takes it.
     */
    fun gameOpened(game: Any) { games += game }

    fun gameClosed(game: Any) {
        if (games.remove(game) && games.isEmpty() && hasRendered) render.post(::unloadLater)
    }

    /** The user turned the voice on: whatever went wrong before, it gets another chance. */
    fun retry() {
        changing {
            health.reset()
            guard.reset()
            saveGuard()
        }
        prepare()
    }

    /** The user turned the voice off: its files go too. */
    fun remove() {
        silence()
        render.post {
            unload()
            cache.clear()
            packed.deleteRecursively()
        }
    }

    /** Whether the voice knows every letter of [texts]. */
    fun canSpeak(texts: List<SpokenWordsText>, rate: Double): Boolean = texts.all { text ->
        val pieces = VoiceChunker.pieces(text.text, VoicePlayback.modelSpeed(rate))
        pieces.isNotEmpty() && pieces.all { VoiceAlphabet.ids(it.text) != null }
    }

    /** Speaks [texts] from the one at [from]; replaces whatever is being said. */
    @Synchronized
    fun speak(texts: List<SpokenWordsText>, from: Int, rate: Double, sink: Sink) {
        silence()
        Speaking(texts, from, rate, sink).also { speaking = it }.start()
    }

    /** Silent at once, unless somebody else is speaking by now. [sink] hears nothing more, apart from a call already on its way. */
    @Synchronized
    fun stop(sink: Sink) {
        if (speaking?.sink === sink) silence()
    }

    /** Silent until [resume], which goes on at the same place. False: [sink] is not speaking, or nothing was heard yet. */
    @Synchronized
    fun pause(sink: Sink): Boolean = speaking?.takeIf { it.sink === sink }?.pause() == true

    /** False: there is nothing to go on with. */
    @Synchronized
    fun resume(sink: Sink): Boolean = speaking?.takeIf { it.sink === sink }?.resume() == true

    @Synchronized
    private fun silence() {
        speaking?.cancel()
        speaking = null
    }

    /** [texts] as sound that nobody hears now, for a clip. [onSentence] (a thread of this class) says how many are ready. */
    suspend fun sentences(texts: List<SpokenWordsText>, onSentence: (Int) -> Unit): List<VoiceSentence> = suspendCancellableCoroutine { waiting ->
        hasRendered = true
        render.post {
            try {
                val sentences = texts.mapIndexed { i, text -> rendered(text, 1.0) { !waiting.isActive }.also { onSentence(i + 1) } }
                waiting.resume(sentences)
            } catch (e: Throwable) {
                failed(e)
                waiting.resumeWithException(e)
            }
            unloadLater()
        }
    }

    // Rendering (render thread)

    private fun rendered(text: SpokenWordsText, rate: Double, isCancelled: () -> Boolean): VoiceSentence {
        val sentence = cache.sentence(text.subtitle, rate)
            ?: synthesizer().let { voice -> guarded { voice.sentence(text, rate, isCancelled) } }.also { cache.store(it, text.subtitle, rate) }
        isWarm = true
        return sentence
    }

    private fun failed(error: Throwable) {
        when ((error as? VoiceException)?.kind) {
            VoiceException.Kind.CANCELLED -> {}
            VoiceException.Kind.TOO_LONG, VoiceException.Kind.UNSUPPORTED_TEXT -> Log.i(TAG, "Realistic voice: sentence skipped")
            else -> giveUp(error)
        }
    }

    private fun synthesizer(): VoiceSynthesizer {
        render.removeCallbacks(unloadIdle)
        synthesizer?.let { return it }
        packed.mkdirs()
        // LiteRT ends the whole app when the disk fills up while it writes the weights.
        if (packed.usableSpace < ROOM_FOR_WEIGHTS) throw IOException("no room for the weights")
        return guarded {
            val opened = open(context, packed)
            graphs = opened
            VoiceSynthesizer(opened, checkNotNull(LiteRtVoiceGraphs.stepTable(context.assets))).also { synthesizer = it }
        }
    }

    private fun unload() {
        render.removeCallbacks(unloadIdle)
        synthesizer = null
        (graphs as? AutoCloseable)?.let { runCatching { it.close() } }
        graphs = null
    }

    private fun unloadLater() {
        render.removeCallbacks(unloadIdle)
        render.postDelayed(unloadIdle, IDLE_MILLIS)
    }

    /** Native code cannot be caught: the file says "busy" while it runs, for the next launch to find (see [VoiceGuard]). */
    private fun <T> guarded(work: () -> T): T {
        synchronized(health) { guard.begin(); saveGuard() }
        try {
            return work()
        } finally {
            synchronized(health) { guard.end(); saveGuard() }
        }
    }

    private fun saveGuard() {
        runCatching { guardFile.writeText(guard.stored) }
    }

    /** Never the text, only what kind of error it was. */
    private fun giveUp(error: Throwable) {
        Log.w(TAG, "Realistic voice off: ${(error as? VoiceException)?.kind ?: error.javaClass.simpleName}")
        changing { health.failed() }
        render.post(unload)
    }

    private fun <T> changing(change: () -> T): T {
        val before = isUsable
        val result = synchronized(health) { change() }
        if (isUsable != before) usableListeners.forEach { it() }
        return result
    }

    /** Something the next launches have to know. */
    private fun remember(change: VoiceGuard.() -> Unit) = synchronized(health) {
        val before = guard.stored
        guard.change()
        if (guard.stored != before) saveGuard()
    }

    /** The voice kept up for as long as anyone listened. */
    private fun onTime() = synchronized(health) {
        health.onTime()
        remember { inTime() }
    }

    private fun lastExitWasCrash(): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !guardFile.exists()) return null
        val wroteAt = guardFile.lastModified()
        // Newest first: the oldest one since then is how the app that wrote the file ended.
        val exit = runCatching { context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 0) }
            .getOrDefault(emptyList()).lastOrNull { it.timestamp >= wroteAt } ?: return null
        return when (exit.reason) {
            ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE,
            ApplicationExitInfo.REASON_LOW_MEMORY, ApplicationExitInfo.REASON_SIGNALED,
            -> true
            else -> false
        }
    }

    /** One [speak], until its end, [cancel] or the change to the phone's voice. */
    private inner class Speaking(
        private val texts: List<SpokenWordsText>, private val first: Int, private val rate: Double, val sink: Sink,
    ) {
        /** Being late says something about the phone only when the model was already loaded, and nobody interrupted. */
        private var isFair = graphs != null
        private var wasLate = false
        /** A sentence was not ready in time. */
        private var wasTooSlow = false
        private val lock = Object()
        private val order = VoiceRun(texts.size, first)
        private val rendered = arrayOfNulls<VoiceSentence>(texts.size)
        private var output: AudioTrack? = null
        @Volatile private var isOver = false
        @Volatile var isPaused = false
            private set
        /** [output] was stopped by [pause], and [goOn] has not started it again. */
        @Volatile private var isHeld = false
        /** The first sentence began. */
        private var hasStarted = false
        private var wasPaused = false
        /** [releases] when the user last wanted to hear this. */
        @Volatile private var wantedAt = releases.get()
        /** Nobody waits for another sentence: it is over, or paused and the memory was given back since then (the app was left). */
        private val isUnwanted: Boolean get() = isOver || isPaused && releases.get() != wantedAt

        fun start() {
            val began = SystemClock.elapsedRealtime()
            hasRendered = true
            render.post(::renderNext)
            thread(name = "voice-play") { play(began) }
        }

        fun cancel() = synchronized(lock) {
            isOver = true
            lock.notifyAll()
            output?.let { runCatching { it.pause(); it.flush() } }
            Unit
        }

        /** Nothing more is reported once this returns. */
        fun pause(): Boolean = synchronized(lock) {
            if (isOver || !hasStarted) return false
            isPaused = true
            isHeld = true
            output?.let { runCatching { it.pause() } }
            true
        }

        fun resume(): Boolean = synchronized(lock) {
            if (isOver || !isPaused) return false
            wantedAt = releases.get()
            isPaused = false
            lock.notifyAll()
            render.post(::renderNext)
            true
        }

        /** The next sentence to render (render thread). */
        private var next = first

        /**
         * One sentence at a time, a little ahead of what is being heard: in between the thread is free, so that [release] does not have
         * to wait for the end of a pause.
         */
        private fun renderNext() {
            val i = next
            val isWanted = synchronized(lock) { !isUnwanted && order.mayRender(i) }
            if (!isWanted) return
            try {
                val sentence = rendered(texts[i], rate) { isUnwanted }
                next = i + 1
                synchronized(lock) { rendered[i] = sentence; order.rendered(i); lock.notifyAll() }
                render.post(::renderNext)
            } catch (e: Throwable) {
                // Broken off because the app was left in a pause: [resume] asks for the same sentence again. Finishing it out of sight
                // would look like a crash to [VoiceGuard] if the app is closed meanwhile.
                val comesLater = !isOver && (e as? VoiceException)?.kind == VoiceException.Kind.CANCELLED
                if (!comesLater) {
                    failed(e)
                    next = texts.size // the phone's voice takes over there
                    synchronized(lock) { order.failed(i); lock.notifyAll() }
                }
            }
            unloadLater()
        }

        // Playing (a thread of its own)

        private inner class Event(val at: Long, val happen: () -> Unit)

        private val events = ArrayDeque<Event>()
        private var written = 0L
        private var position = 0L
        private var movedAt = 0L
        /** Up to this [position] the player is still starting. */
        private var startsUntil = STARTED
        private var waitingSince = 0L
        /** The sentence being heard, or the next one. */
        private var current = first

        private fun play(began: Long) {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            val isComplete = try {
                perform(began)
            } catch (e: Throwable) {
                // A player that is gone after a long pause says nothing about the voice.
                if (!isOver && !wasPaused) giveUp(e)
                false
            }
            val wasCancelled = synchronized(lock) {
                val cancelled = isOver
                isOver = true
                lock.notifyAll()
                output?.let { runCatching { it.pause(); it.flush() }; it.release() }
                output = null
                cancelled
            }
            if (wasCancelled) {
                if (position > 0 && !wasLate) keptUp()
                return
            }
            synchronized(this@RealisticVoice) { if (speaking === this) speaking = null }
            if (!isComplete) sink.onFallback(current)
            if (wasTooSlow && sink.judgesPhone) prepare() // the next one comes sooner, or it turns out that this phone is too slow
        }

        /** False: the phone's voice has to go on. */
        private fun perform(began: Long): Boolean {
            waitingSince = began
            while (!isOver) {
                when (val step = synchronized(lock) { order.next(secondsSince(waitingSince), isLoading = sink.judgesPhone && graphs == null) }) {
                    VoiceRun.Step.Wait ->
                        if (written == 0L) synchronized(lock) { if (!isOver) lock.wait(BLOCK_MILLIS) } else if (!silence(BLOCK)) return false
                    is VoiceRun.Step.Play -> {
                        val i = step.index
                        val sentence = synchronized(lock) { checkNotNull(rendered[i]).also { rendered[i] = null } }
                        events += Event(written) {
                            hasStarted = true
                            sink.onSentenceStart(i)
                        }
                        for (word in sentence.words) events += Event(written + word.sample) { sink.onWord(i, word.subtitle) }
                        events += Event(written + sentence.samples.size) {
                            current = i + 1
                            sink.onSentenceDone(i)
                        }
                        if (!write(sentence.samples)) return false
                        synchronized(lock) { order.played(i) }
                        render.post(::renderNext)
                        if (i < texts.lastIndex && !silence(PAUSE)) return false
                        waitingSince = SystemClock.elapsedRealtime()
                    }
                    is VoiceRun.Step.System -> {
                        wasTooSlow = step.late
                        if (step.late) isLate()
                        finish()
                        return false
                    }
                    VoiceRun.Step.Done -> {
                        keptUp()
                        if (!finish()) return false
                        if (!isOver) remember { proven() }
                        return true
                    }
                }
            }
            return true
        }

        private fun isLate() {
            Log.i(TAG, "Realistic voice late")
            // Began while the model was loading: this launch goes on trying; after VoiceGuard's slow launches in a row nothing waits
            // any more.
            if (!isFair && wasTooSlow && position == 0L && sink.judgesPhone) changing { remember { tooSlow() } }
            if (wasLate || !isFair) return
            wasLate = true
            sink.onLate()
            if (!sink.judgesPhone) return
            changing {
                health.late()
                if (wasTooSlow) remember { tooSlow() } // a player that stands still says nothing about the phone's speed
            }
        }

        private fun keptUp() {
            onTime()
            sink.onTime()
        }

        /** Until the last sample was heard. Silence keeps the player going: at the end of its data it would cut the last word short. */
        private fun finish(): Boolean {
            while (events.isNotEmpty() && !isOver) if (!silence(BLOCK)) return false
            return true
        }

        private fun silence(samples: Int): Boolean = write(ShortArray(samples))

        /** What is being heard by now. Under the lock, so that nothing is reported after [pause]. */
        private fun report() = synchronized(lock) {
            while (!isOver && !isPaused && events.isNotEmpty() && events.first().at < position) events.removeFirst().happen()
        }

        /** Waits for the end of the pause, and starts the player again. Neither the waiting nor the start says anything about the phone. */
        private fun goOn() {
            val since = SystemClock.elapsedRealtime()
            if (!wasTooSlow) keptUp() // so far, and the app may not come back
            wasPaused = true
            isFair = false
            startsUntil = position + STARTED
            synchronized(lock) {
                while (isPaused && !isOver) lock.wait()
                isHeld = false
                if (!isOver) output?.play()
            }
            movedAt = SystemClock.elapsedRealtime()
            waitingSince += movedAt - since
        }

        /** False: the player stands still. Never blocks for long, so that [cancel] is heard at once; only for a pause. */
        private fun write(samples: ShortArray): Boolean {
            val track = output ?: newTrack()
            var at = 0
            while (at < samples.size && !isOver) {
                if (isHeld) {
                    goOn()
                    continue
                }
                val count = track.write(samples, at, minOf(BLOCK, samples.size - at), AudioTrack.WRITE_NON_BLOCKING)
                if (count < 0) {
                    if (isOver) break
                    error("AudioTrack.write $count")
                }
                at += count
                written += count
                if (count == 0) Thread.sleep(BLOCK_MILLIS / 2)
                val now = SystemClock.elapsedRealtime()
                val head = track.playbackHeadPosition.toLong() and 0xFFFF_FFFFL
                if (head > position) { position = head; movedAt = now } // back at 0 after [cancel], but it was heard
                report()
                // Starting takes longer than going on (Bluetooth), and the player counts what it took, not what was heard.
                val patience = if (position < startsUntil) VoiceRun.START_PATIENCE else VoiceRun.STALL_PATIENCE
                if (count == 0 && secondsSince(movedAt) > patience) {
                    isLate()
                    return false
                }
            }
            return true
        }

        private fun newTrack(): AudioTrack {
            val format = AudioFormat.Builder().setSampleRate(VoicePlayback.PLAYBACK_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            val smallest = AudioTrack.getMinBufferSize(VoicePlayback.PLAYBACK_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                )
                .setAudioFormat(format).setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(maxOf(smallest, VoicePlayback.PLAYBACK_RATE / 5 * 2)) // 0.2 s
                .build()
            synchronized(lock) { output = track }
            movedAt = SystemClock.elapsedRealtime()
            track.play()
            return track
        }
    }

    companion object {
        private const val TAG = "Pofuduk"
        /** Longer than a round of the flying games: the result is to be told at once. */
        private const val IDLE_MILLIS = 90_000L

        /** Bytes that must be free, twice what the weights take. */
        private const val ROOM_FOR_WEIGHTS = 64_000_000L

        /** Samples written at a time, about 20 ms. */
        private const val BLOCK = VoicePlayback.PLAYBACK_RATE / 50
        private const val BLOCK_MILLIS = 20L

        /** Samples; more than the player takes at once. */
        private const val STARTED = VoicePlayback.PLAYBACK_RATE / 2L

        /** Samples between two sentences. */
        private const val PAUSE = (VoicePlayback.SENTENCE_PAUSE * VoicePlayback.PLAYBACK_RATE).toInt()

        /** Bytes. A "3 GB" phone says about 2.8. */
        private const val SMALLEST_MEMORY = 2_500_000_000L

        private fun secondsSince(millis: Long): Double = (SystemClock.elapsedRealtime() - millis) / 1000.0

        /** Not on 32-bit phones (the model's engine is not in their package) or phones with less than 3 GB of memory. */
        fun isSupported(context: Context): Boolean {
            val manager = context.getSystemService(ActivityManager::class.java) ?: return false
            val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
            return Process.is64Bit() && !manager.isLowRamDevice && memory.totalMem >= SMALLEST_MEMORY
        }
    }
}
