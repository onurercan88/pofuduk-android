package com.pofuduk.core.speech

import com.pofuduk.core.util.secondsSince
import java.time.Instant

/**
 * Speech speed (seconds per letter) learned from the synthesizer's own word callbacks, so the mouth keeps pace with the real voice,
 * rate and rhythm instead of one fixed guess. Immutable: every change returns a new one.
 */
data class SpeechPace(
    val secondsPerLetter: Double = SpokenWordCue.DEFAULT_SECONDS_PER_LETTER,
    val rateMultiplier: Double = 1.0,
) {
    /** The speech rate setting changed: what was learned is scaled, not thrown away. */
    fun withRate(rateMultiplier: Double): SpeechPace {
        val rate = maxOf(0.5, rateMultiplier)
        if (rate == this.rateMultiplier) return this
        return SpeechPace((secondsPerLetter * this.rateMultiplier / rate).coerceIn(BOUNDS), rate)
    }

    /** [word] started at [startedAt] and the next word of the same sentence started at [nextStartedAt]. */
    fun observe(word: String, startedAt: Instant, nextStartedAt: Instant): SpeechPace {
        val letters = LipSync.letters(word).length
        val interval = nextStartedAt.secondsSince(startedAt)
        if (letters == 0 || interval <= 0) return this
        // The gap holds the word and the space after it (about one letter of time).
        val sample = interval / (letters + 1)
        val limited = sample.coerceIn(secondsPerLetter * (1 - STEP_LIMIT), secondsPerLetter * (1 + STEP_LIMIT))
        return copy(secondsPerLetter = (secondsPerLetter * (1 - LEARNING_RATE) + limited * LEARNING_RATE).coerceIn(BOUNDS))
    }

    companion object {
        fun of(rateMultiplier: Double) = SpeechPace().withRate(rateMultiplier)

        /** Plausible speed; anything outside is a hiccup, not speech. */
        internal val BOUNDS = 0.035..0.16

        /** One word moves the estimate by at most this share of itself (a comma's pause stays harmless). */
        private const val STEP_LIMIT = 0.4

        /** Weight of a new word against what is already known. */
        private const val LEARNING_RATE = 0.3
    }
}
