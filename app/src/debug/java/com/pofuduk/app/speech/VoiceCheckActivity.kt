package com.pofuduk.app.speech

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import com.pofuduk.core.speech.SpokenWords
import com.pofuduk.core.speech.TextRange
import com.pofuduk.core.speech.voice.VoiceGraphs
import com.pofuduk.core.speech.voice.VoiceSynthesizer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.log10

/**
 * Debug builds only, for a phone or an emulator:
 *
 *     adb shell am start -W -n com.pofuduk.app/.speech.VoiceCheckActivity ; adb logcat -s VoiceCheck
 *
 * Renders sentences with the shipped model files and logs how close the sound is to the reference (`tools/voice/golden.py` in the
 * iOS repository), how long it takes and how much memory it needs. Then speaks through [RealisticVoice] with graphs that are slow
 * or broken, and checks where the phone's own voice would take over. Every line that starts with "WRONG" is a failure.
 */
class VoiceCheckActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        thread(name = "voice-check") {
            runCatching { check(); speakAndBreak() }.onFailure { Log.e(TAG, "WRONG: failed", it) }
            Log.i(TAG, "done")
            finish()
        }
    }

    // The model on this phone

    private fun check() {
        val folder = File(codeCacheDir, "voice-check").apply { mkdirs() }
        val table = checkNotNull(LiteRtVoiceGraphs.stepTable(assets))
        val threads = minOf(4, Runtime.getRuntime().availableProcessors())
        log("before, $threads threads")
        LiteRtVoiceGraphs(assets, folder, threads).use { graphs ->
            log("loaded")
            val voice = VoiceSynthesizer(graphs, table)
            fun say(text: String) = voice.sentence(SpokenWords.spoken(text), 1.0) { false }
            val own = say("Ankara'da şu an 6 derece, hava bulutlu.").samples
            log("first sentence")
            val bytes = assets.open("voice-check/voice-sentence.bin").use { it.readBytes() }
            val reference = ShortArray(bytes.size / 2).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
            check(own.size == reference.size) { "${own.size} samples instead of ${reference.size}" }
            var signal = 0.0
            var error = 0.0
            for (i in own.indices) {
                signal += reference[i].toDouble() * reference[i]
                error += (own[i] - reference[i]).toDouble().let { it * it }
            }
            val snr = 10 * log10(signal / maxOf(error, 1.0))
            Log.i(TAG, "%sSNR %.1f dB".format(if (snr < 30) "WRONG: " else "", snr))
            for (text in TEXTS) { say(text); log("${text.length} letters") }
            for (text in TEXTS) { say(text); log("again") }
        }
        log("closed")
        folder.deleteRecursively()
    }

    private var last = System.nanoTime()
    private fun log(what: String) {
        val now = System.nanoTime()
        val memory = Debug.MemoryInfo().also(Debug::getMemoryInfo)
        Log.i(TAG, "$what: ${(now - last) / 1_000_000} ms, PSS ${memory.totalPss / 1024} MB")
        last = System.nanoTime()
    }

    // What RealisticVoice does when something goes wrong

    /** Passes everything on to the real graphs, after [before] with the number of the sentence (1, 2, …). */
    private class Meddling(private val graphs: LiteRtVoiceGraphs, private val before: (Int) -> Unit) :
        VoiceGraphs by graphs, AutoCloseable by graphs {
        private var sentence = 0
        override fun text(ids: IntArray, mask: FloatArray, letters: Int): VoiceGraphs.Read {
            before(++sentence)
            return graphs.text(ids, mask, letters)
        }
    }

    private class Heard(override val judgesPhone: Boolean = true) : RealisticVoice.Sink {
        val calls = StringBuilder()
        val at = ArrayList<Long>()
        val end = CountDownLatch(1)
        var lastIndex = 0
        private var words = 0
        private fun add(call: String) = synchronized(this) { calls.append(call).append(' '); at += SystemClock.elapsedRealtime(); Unit }
        override fun onSentenceStart(index: Int) { words = 0; add("start$index") }
        override fun onWord(index: Int, range: TextRange) { words++ }
        override fun onSentenceDone(index: Int) { add("done$index/$words"); if (index == lastIndex) end.countDown() }
        override fun onFallback(from: Int) { add("fallback$from"); end.countDown() }
    }

    private fun speakAndBreak() {
        // Its own files, so that the app's voice does not remember these faults.
        val own = object : ContextWrapper(this) {
            override fun getCodeCacheDir() = File(super.getCodeCacheDir(), "voice-check").apply { mkdirs() }
            override fun getNoBackupFilesDir() = File(super.getNoBackupFilesDir(), "voice-check").apply { mkdirs() }
        }
        val sentences = listOf("Merhaba, ben Pofuduk.", "Ankara'da şu an 6 derece.", "Yarın görüşürüz!")

        fun case(
            name: String, expected: String, usable: Boolean, before: (Int) -> Unit = {}, loading: Long = 0, inGame: Boolean = false,
            act: (RealisticVoice, Heard) -> Unit = { _, _ -> },
        ) {
            File(own.noBackupFilesDir, "voice-guard").delete()
            val voice = RealisticVoice(own) { c: Context, packed ->
                Thread.sleep(loading)
                Meddling(LiteRtVoiceGraphs(c.assets, packed, 4), before)
            }
            val heard = Heard(judgesPhone = !inGame).also { it.lastIndex = sentences.lastIndex }
            val started = SystemClock.elapsedRealtime()
            voice.speak(sentences.map(SpokenWords::spoken), 0, 1.0, heard)
            act(voice, heard)
            heard.end.await(20, TimeUnit.SECONDS)
            Thread.sleep(150)
            val calls = heard.calls.toString().trim()
            val isRight = calls == expected && voice.isUsable == usable && !voice.isSpeaking
            Log.i(TAG, "${if (isRight) "" else "WRONG: "}$name: $calls, usable ${voice.isUsable}, ms ${heard.at.map { it - started }}")
            voice.remove()
            Thread.sleep(100)
        }

        case("all well", "start0 done0/3 start1 done1/5 start2 done2/2", usable = true)
        // Opening the app: he waits for his own voice instead of greeting in the phone's.
        case("slow loading", "start0 done0/3 start1 done1/5 start2 done2/2", usable = true, loading = 4_000)
        case("slow loading in a game", "fallback0", usable = true, loading = 4_000, inGame = true)
        case("loading without end", "fallback0", usable = true, loading = 9_000)
        case("slow start", "fallback0", usable = true, before = { Thread.sleep(3_500) })
        case("slow second sentence", "start0 done0/3 fallback1", usable = true, before = { if (it == 2) Thread.sleep(6_000) })
        case("error in the first sentence", "fallback0", usable = false, before = { error("broken") })
        case("error in the third sentence", "start0 done0/3 start1 done1/5 fallback2", usable = false, before = { if (it == 3) error("broken") })
        case("stopped", "start0", usable = true) { voice, heard ->
            while (heard.at.isEmpty()) Thread.sleep(5)
            Thread.sleep(300)
            voice.stop(heard)
            Thread.sleep(1_500)
            heard.end.countDown()
        }
        // "Duraklat", the app is left (the model goes), "Devam et": the same sentence goes on, nothing is said twice.
        case("paused in the first sentence", "start0 done0/3 start1 done1/5 start2 done2/2", usable = true) { voice, heard ->
            while (heard.at.isEmpty()) Thread.sleep(5)
            Thread.sleep(300)
            val isPaused = voice.pause(heard)
            val before = heard.calls.toString()
            voice.release()
            Thread.sleep(4_000)
            val isSilent = heard.calls.toString() == before
            if (!isPaused || !isSilent || !voice.resume(heard)) Log.e(TAG, "WRONG: paused $isPaused, silent $isSilent")
        }
        case("said again at once", "start0 done0/3 start1 done1/5 start2 done2/2", usable = true) { voice, heard ->
            val first = Heard()
            repeat(5) { voice.speak(sentences.map(SpokenWords::spoken), 0, 1.0, first); Thread.sleep(40) }
            synchronized(heard) { heard.calls.clear() }
            voice.speak(sentences.map(SpokenWords::spoken), 0, 1.0, heard)
        }
    }

    private companion object {
        const val TAG = "VoiceCheck"
        val TEXTS = listOf(
            "Merhaba!", VoiceSynthesizer.WARM_UP_TEXT, "Kadıköy'de yarın kar bekleniyor, ihtimal yüzde 96.",
            "Sıradaki maç Fenerbahçe ile Villarreal arasında. Maç 20 Ocak Çarşamba günü, başlama saati 20.45.",
        )
    }
}
