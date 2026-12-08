package com.pofuduk.core.minigame

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/** The game's sound effects, made here from sine tones: no audio files in the app. */
enum class WeatherAdventureSound(
    /** (pitch in Hz, seconds) in playing order. */
    private val notes: List<Pair<Double, Double>>,
) {
    TICK(listOf(660.0 to 0.07)),
    START(listOf(523.0 to 0.07, 784.0 to 0.14)),
    STAR(listOf(1047.0 to 0.05, 1568.0 to 0.09)),
    SUN(listOf(784.0 to 0.06, 988.0 to 0.06, 1319.0 to 0.12)),
    SHIELD(listOf(440.0 to 0.08, 659.0 to 0.08, 880.0 to 0.14)),
    HIT(listOf(220.0 to 0.09, 147.0 to 0.16)),
    GAME_OVER(listOf(392.0 to 0.16, 330.0 to 0.16, 262.0 to 0.32)),
    VICTORY(listOf(523.0 to 0.1, 659.0 to 0.1, 784.0 to 0.1, 1047.0 to 0.3));

    /** 16-bit mono samples. */
    fun samples(sampleRate: Int = SAMPLE_RATE): ShortArray {
        val counts = notes.map { (_, duration) -> maxOf(1, (duration * sampleRate).toInt()) }
        val samples = ShortArray(counts.sum())
        var at = 0
        val attack = maxOf(1, sampleRate / 200)
        notes.forEachIndexed { note, (frequency, _) ->
            val count = counts[note]
            for (i in 0 until count) {
                val t = i.toDouble() / sampleRate
                // Soft start and a fade to silence, so the notes don't click.
                val envelope = minOf(1.0, i.toDouble() / attack) * (1 - i.toDouble() / count).pow(1.5)
                val wave = sin(2 * PI * frequency * t) + 0.25 * sin(4 * PI * frequency * t)
                samples[at++] = ((wave * envelope * 0.35).coerceIn(-1.0, 1.0) * 32_000).toInt().toShort()
            }
        }
        return samples
    }

    /** The same samples as a WAV file. */
    fun wavData(sampleRate: Int = SAMPLE_RATE): ByteArray {
        val samples = samples(sampleRate)
        val bytes = samples.size * 2
        val data = ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray())
        data.putInt(36 + bytes)
        data.put("WAVE".toByteArray())
        data.put("fmt ".toByteArray())
        data.putInt(16)
        data.putShort(1) // PCM
        data.putShort(1) // mono
        data.putInt(sampleRate)
        data.putInt(sampleRate * 2) // bytes per second
        data.putShort(2) // bytes per frame
        data.putShort(16) // bits per sample
        data.put("data".toByteArray())
        data.putInt(bytes)
        for (sample in samples) data.putShort(sample)
        return data.array()
    }

    companion object {
        const val SAMPLE_RATE = 22_050
    }
}
