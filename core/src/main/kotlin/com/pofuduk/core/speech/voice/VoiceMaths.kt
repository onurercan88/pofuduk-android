package com.pofuduk.core.speech.voice

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/** Frames to decode ([from] until [to], with some context on both sides) and the ones whose sound is kept. */
data class VoiceWindow(val from: Int, val to: Int, val keepFrom: Int, val keepTo: Int)

/** The sizes the voice's graphs come in, and how a sentence is fitted into them. */
object VoiceBuckets {
    data class Size(val letters: Int, val frames: Int)

    private val texts = listOf(32, 64, 128, 256)
    private val sounds = listOf(Size(32, 48), Size(64, 96), Size(128, 192), Size(256, 384), Size(256, 512))

    /** Frames per decoding. The model file also has a size of 120, which needs 380 MB more memory for the same sound. */
    const val DECODER = 48
    private const val CONTEXT = 8

    /** Stretch and kernel of the decoder's steps, from frames to samples. */
    private val stages = listOf(8 to 16, 6 to 12, 5 to 10, 2 to 4, 2 to 4, 2 to 4)

    fun text(letters: Int): Int? = texts.firstOrNull { letters <= it }
    fun sound(letters: Int, frames: Int): Size? = sounds.firstOrNull { letters <= it.letters && frames <= it.frames }

    fun windows(frames: Int): List<VoiceWindow> {
        val out = ArrayList<VoiceWindow>()
        var start = 0
        while (start < frames) {
            val from = maxOf(0, start - CONTEXT)
            val to = minOf(frames, from + DECODER)
            val keepTo = if (to == frames) to else to - CONTEXT
            out += VoiceWindow(from, to, start, keepTo)
            start = keepTo
        }
        return out
    }

    /** One mask per decoder step: 1 where there is sound, 0 in the padding. */
    fun masks(frames: Int): List<FloatArray> =
        lengths(DECODER).zip(lengths(frames)) { full, real -> FloatArray(full).also { it.fill(1f, 0, real) } }

    private fun lengths(frames: Int): List<Int> =
        stages.runningFold(frames) { n, (stretch, kernel) -> (n - 1) * stretch - 2 * ((kernel - stretch) / 2) + kernel }
}

/** Normal random numbers, the same as PyTorch's on a CPU: the seed then gives the very take that was listened to and chosen. */
object VoiceNoise {
    /** @param count a multiple of 16. */
    fun normal(seed: Int, count: Int): FloatArray {
        val twister = Twister(seed)
        val out = FloatArray(count) { (twister.next() and 0xFFFFFF) / 16_777_216f }
        for (block in 0 until count - count % 16 step 16) for (j in block until block + 8) {
            val radius = sqrt(-2 * ln(1 - out[j].toDouble()))
            val angle = 2 * Math.PI * out[j + 8]
            out[j] = (radius * cos(angle)).toFloat()
            out[j + 8] = (radius * sin(angle)).toFloat()
        }
        return out
    }

    /** MT19937, on Int with unsigned shifts. */
    private class Twister(seed: Int) {
        private val state = IntArray(624)
        private var index = 624

        init {
            state[0] = seed
            for (i in 1 until 624) state[i] = 1_812_433_253 * (state[i - 1] xor (state[i - 1] ushr 30)) + i
        }

        fun next(): Int {
            if (index == 624) {
                for (i in 0 until 624) {
                    val y = (state[i] and Int.MIN_VALUE) or (state[(i + 1) % 624] and Int.MAX_VALUE)
                    state[i] = state[(i + 397) % 624] xor (y ushr 1) xor (if (y and 1 == 0) 0 else 0x9908B0DF.toInt())
                }
                index = 0
            }
            var y = state[index++]
            y = y xor (y ushr 11)
            y = y xor ((y shl 7) and 0x9D2C5680.toInt())
            y = y xor ((y shl 15) and 0xEFC60000.toInt())
            return y xor (y ushr 18)
        }
    }
}

/** What the step graph needs to know about each of its four steps (`tools/voice/golden.py` of the iOS repository writes the file). */
class VoiceStepTable private constructor(private val values: FloatArray) {
    fun bc(step: Int): FloatArray = part(STEPS + step * BC_SIZE, BC_SIZE)
    fun sg(step: Int): FloatArray = part(STEPS * (1 + BC_SIZE) + step * SG_SIZE, SG_SIZE)
    private fun part(from: Int, count: Int) = values.copyOfRange(from, from + count)

    companion object {
        private const val STEPS = 4
        private const val BC_SIZE = 6 * 224
        private const val SG_SIZE = 2 * 224

        /** null when the data is not the table: little-endian floats, the steps' times, then all bc, then all sg. */
        fun of(data: ByteArray): VoiceStepTable? {
            if (data.size != 4 * STEPS * (1 + BC_SIZE + SG_SIZE)) return null
            val values = FloatArray(data.size / 4).also { ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it) }
            return if (values.copyOf(STEPS).contentEquals(VoiceSampler.times)) VoiceStepTable(values) else null
        }
    }
}

/** From noise to sound in four steps. Follows the sampler of the EMA Lightning host loop (Apache License 2.0, see the notices in the app). */
object VoiceSampler {
    internal val times = floatArrayOf(0f, 0.25f, 0.5f, 0.75f)

    /** @param noise the next step's noise; null at the last step. */
    fun next(x: FloatArray, velocity: FloatArray, step: Int, noise: FloatArray?): FloatArray {
        val left = 1 - times[step]
        if (noise == null) return FloatArray(x.size) { x[it] + left * velocity[it] }
        val t = times[step + 1]
        return FloatArray(x.size) { (1 - t) * noise[it] + t * (x[it] + left * velocity[it]) }
    }
}

/**
 * How the model's sound becomes Pofuduk's: the model reads slowly and the app plays it faster, which lifts pitch and colour
 * together, like a smaller head. The owner chose 1.18 by ear (2026-12-23).
 */
object VoicePlayback {
    const val CHILD_FACTOR = 1.18
    const val PACE = 0.97

    /** 48,000 x [CHILD_FACTOR]. */
    const val PLAYBACK_RATE = 56_640

    /** Seconds of silence between two sentences. */
    const val SENTENCE_PAUSE = 0.35
    internal const val SAMPLES_PER_FRAME = 1_920
    private const val FADE = 283

    /** @param rate the user's speed, 1 = normal. */
    fun modelSpeed(rate: Double): Double = rate.coerceIn(0.8, 1.25) * PACE / CHILD_FACTOR

    /** Louder (the model is quieter than the system voice), soft at the limit, with short fades against clicks. */
    fun samples(audio: FloatArray): ShortArray = ShortArray(audio.size) { i ->
        var x = audio[i] * 1.82f
        if (abs(x) > 0.8f) x = (if (x < 0) -1 else 1) * (0.8f + 0.2f * tanh((abs(x) - 0.8f) / 0.2f))
        val edge = minOf(i, audio.size - 1 - i)
        if (edge < FADE) x *= edge.toFloat() / FADE
        Math.rint((x * 32_767f).toDouble()).toInt().toShort()
    }
}
