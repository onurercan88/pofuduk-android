package com.pofuduk.core.speech.voice

import com.pofuduk.core.speech.SpokenWordsText
import com.pofuduk.core.speech.TextRange
import com.pofuduk.core.speech.voice.VoiceException.Kind
import kotlin.math.abs

/** The model's four graphs. Arrays go in padded to the bucket and come out in the bucket's full size. */
interface VoiceGraphs {
    class Read(val features: FloatArray, val durations: FloatArray)

    fun text(ids: IntArray, mask: FloatArray, letters: Int): Read
    fun align(
        features: FloatArray, letterPositions: FloatArray, framePositions: FloatArray, allow: FloatArray, letters: Int, frames: Int,
    ): FloatArray
    fun step(x: FloatArray, condition: FloatArray, bc: FloatArray, sg: FloatArray, bias: FloatArray, frames: Int): FloatArray

    /** @param latents channel by channel. */
    fun decode(latents: FloatArray, masks: List<FloatArray>, frames: Int): FloatArray
}

/** When a subtitle piece is heard: a place in the played samples (seconds = sample / [VoicePlayback.PLAYBACK_RATE]). */
data class VoiceWordTime(val sample: Int, val subtitle: TextRange)

class VoiceSentence(val samples: ShortArray, val words: List<VoiceWordTime>)

/** One spoken sentence from text to samples. Slow: never call it on the main thread, and only from one thread at a time. */
class VoiceSynthesizer(private val graphs: VoiceGraphs, private val table: VoiceStepTable) {
    fun sentence(text: SpokenWordsText, rate: Double, isCancelled: () -> Boolean): VoiceSentence {
        val speed = VoicePlayback.modelSpeed(rate)
        val pieces = VoiceChunker.pieces(text.text, speed)
        if (pieces.isEmpty()) throw VoiceException(Kind.UNSUPPORTED_TEXT)
        val parts = ArrayList<FloatArray>()
        val times = ArrayList<VoiceWordTime>()
        var at = 0
        var word = 0
        for ((i, piece) in pieces.withIndex()) {
            val (sound, starts) = render(piece.text, i, speed, isCancelled)
            if (word + starts.size > text.words.size) throw VoiceException(Kind.BAD_OUTPUT)
            for (start in starts) {
                val subtitle = text.words[word++].subtitle
                if (times.lastOrNull()?.subtitle != subtitle) times += VoiceWordTime(at + start * VoicePlayback.SAMPLES_PER_FRAME, subtitle)
            }
            parts += sound
            parts += FloatArray(piece.pauseSamples)
            at += sound.size + piece.pauseSamples
        }
        val audio = FloatArray(at)
        var to = 0
        for (part in parts) { part.copyInto(audio, to); to += part.size }
        var peak = 0f
        for (x in audio) {
            if (!x.isFinite()) throw VoiceException(Kind.BAD_OUTPUT)
            peak = maxOf(peak, abs(x))
        }
        if (peak < 0.01f) throw VoiceException(Kind.BAD_OUTPUT)
        return VoiceSentence(VoicePlayback.samples(audio), times)
    }

    /** One piece: its sound and the frame each word starts at. */
    private fun render(text: String, seed: Int, speed: Double, isCancelled: () -> Boolean): Pair<FloatArray, IntArray> {
        fun go() { if (isCancelled()) throw VoiceException(Kind.CANCELLED) }
        val ids = VoiceAlphabet.ids(text) ?: throw VoiceException(Kind.UNSUPPORTED_TEXT)
        val letters = ids.size
        val textBucket = VoiceBuckets.text(letters) ?: throw VoiceException(Kind.UNSUPPORTED_TEXT)
        go()
        val read = graphs.text(ids.copyOf(textBucket), FloatArray(textBucket).also { it.fill(1f, 0, letters) }, textBucket)
        if (read.durations.size < letters || (0 until letters).any { !read.durations[it].isFinite() }) throw VoiceException(Kind.BAD_OUTPUT)
        val line = VoiceTimeline(text, read.durations, speed)
        val frames = line.frames
        val size = VoiceBuckets.sound(letters, frames) ?: throw VoiceException(Kind.TOO_LONG)

        go()
        val condition = graphs.align(
            read.features.copyOf(letters * FEATURES).copyOf(size.letters * FEATURES), line.letterPositions.copyOf(size.letters),
            line.framePositions.copyOf(size.frames), line.allow(size.letters, size.frames), size.letters, size.frames,
        )

        val row = frames * LATENT
        val steps = VoiceSampler.times.size
        val all = VoiceNoise.normal(seed, steps * row)
        val noise = List(steps) { all.copyOfRange(it * row, (it + 1) * row).copyOf(size.frames * LATENT) }
        val bias = FloatArray(size.frames).also { it.fill(-10_000f, frames, size.frames) }
        var x = noise[0]
        for (k in 0 until steps) {
            go()
            val velocity = graphs.step(x, condition, table.bc(k), table.sg(k), bias, size.frames)
            x = VoiceSampler.next(x, velocity, k, noise.getOrNull(k + 1))
        }

        val audio = FloatArray(frames * VoicePlayback.SAMPLES_PER_FRAME)
        for (window in VoiceBuckets.windows(frames)) {
            go()
            val n = window.to - window.from
            val bucket = VoiceBuckets.decoder(n)
            val latents = FloatArray(LATENT * bucket)
            for (f in 0 until n) for (channel in 0 until LATENT) {
                latents[channel * bucket + f] = x[(window.from + f) * LATENT + channel]
            }
            val sound = graphs.decode(latents, VoiceBuckets.masks(n, bucket), bucket)
            val from = (window.keepFrom - window.from) * VoicePlayback.SAMPLES_PER_FRAME
            val to = (window.keepTo - window.from) * VoicePlayback.SAMPLES_PER_FRAME
            if (to > sound.size) throw VoiceException(Kind.BAD_OUTPUT)
            sound.copyInto(audio, window.keepFrom * VoicePlayback.SAMPLES_PER_FRAME, from, to)
        }
        return audio to line.wordStarts
    }

    companion object {
        /** Rendered once, unheard, before the first real sentence: about as long as most sentences, so it warms up the same sizes. */
        const val WARM_UP_TEXT = "Merhaba, ben Pofuduk. Bugün hava nasıl, birlikte bakalım mı? Hazırsan hemen başlayalım."
        private const val LATENT = 64
        private const val FEATURES = 224
    }
}
