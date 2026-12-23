package com.pofuduk.core.speech.voice

import kotlin.math.abs

/**
 * Which 40 ms frame belongs to which word, from the model's durations. The words' starts are the subtitles' clock: they are the
 * model's own, not estimates. Follows `timeline` of the EMA Lightning host loop (Apache License 2.0, see the notices in the app).
 *
 * @param durations frames per letter at speed 1, at least as many as the text has letters.
 */
class VoiceTimeline(text: String, durations: FloatArray, speed: Double) {
    val frames: Int

    /** Per word, in frames. */
    val wordStarts: IntArray
    val wordFrames: IntArray

    /** Where each letter and each frame is, counted in letters. */
    val letterPositions: FloatArray
    val framePositions: FloatArray
    private val wordOfLetter = IntArray(text.length)
    private val wordOfFrame: IntArray

    init {
        val firstLetter = text.indices.filter { text[it] != ' ' && (it == 0 || text[it - 1] == ' ') }.toIntArray().ifEmpty0()
        firstLetter[0] = 0
        val words = firstLetter.size
        for (w in 0 until words) {
            for (i in firstLetter[w] until (if (w + 1 < words) firstLetter[w + 1] else text.length)) wordOfLetter[i] = w
        }

        val scaled = DoubleArray(text.length) { durations[it].toDouble() / speed }
        val sums = DoubleArray(words)
        for (i in text.indices) sums[wordOfLetter[i]] += scaled[i]
        val counts = IntArray(words) { Math.rint(sums[it]).toInt().coerceIn(1, MAX_WORD_FRAMES) }
        val starts = IntArray(words)
        for (w in 1 until words) starts[w] = starts[w - 1] + counts[w - 1]
        frames = minOf(counts.sum(), MAX_FRAMES)

        // Every letter's middle inside its word (0...1), by the letters' own lengths.
        val c = FloatArray(text.length) { maxOf(scaled[it], 1e-4).toFloat() }
        val done = FloatArray(text.length)
        var running = 0f
        for (i in c.indices) { running += c[i]; done[i] = running }
        val totals = FloatArray(words)
        val length = FloatArray(words)
        for (i in c.indices) { totals[wordOfLetter[i]] += c[i]; length[wordOfLetter[i]] += 1f }
        for (w in 0 until words) length[w] = maxOf(length[w], 1f)
        val offset = FloatArray(words)
        for (w in 1 until words) offset[w] = offset[w - 1] + length[w - 1]
        letterPositions = FloatArray(text.length) { i ->
            val w = wordOfLetter[i]
            val first = firstLetter[w]
            val place = (done[i] - (done[first] - c[first]) - 0.5f * c[i]) / maxOf(totals[w], 1e-8f)
            offset[w] + place.coerceIn(0f, 1f) * length[w]
        }
        wordOfFrame = IntArray(frames)
        var word = 0
        for (f in 0 until frames) {
            while (f >= starts[word] + counts[word]) word++
            wordOfFrame[f] = word
        }
        framePositions = FloatArray(frames) { f ->
            val w = wordOfFrame[f]
            offset[w] + ((f - starts[w]).toDouble() / counts[w]).toFloat() * length[w]
        }
        wordStarts = starts
        wordFrames = counts
    }

    /** 1 where a frame may look at a letter: its own word and the ones next to it. Row by row, one row per frame, padded with 0. */
    fun allow(letters: Int, frames: Int): FloatArray {
        val out = FloatArray(letters * frames)
        for (f in wordOfFrame.indices) for (l in wordOfLetter.indices) {
            if (abs(wordOfLetter[l] - wordOfFrame[f]) <= 1) out[f * letters + l] = 1f
        }
        return out
    }

    private fun IntArray.ifEmpty0() = if (isEmpty()) IntArray(1) else this

    companion object {
        const val MAX_WORD_FRAMES = 250
        const val MAX_FRAMES = 3_000
    }
}
