package com.pofuduk.core.speech

import com.pofuduk.core.util.TurkishLocale
import com.pofuduk.core.util.secondsSince
import java.time.Instant

/** The word the speech engine just started, as reported by the synthesizer's range callback. */
data class SpokenWordCue(
    val word: String,
    val startedAt: Instant,
    /** Estimated time per letter at the current speech rate (seconds). */
    val secondsPerLetter: Double,
) {
    companion object {
        fun of(word: String, startedAt: Instant, rateMultiplier: Double = 1.0) =
            SpokenWordCue(word, startedAt, DEFAULT_SECONDS_PER_LETTER / maxOf(0.5, rateMultiplier))

        /** At the default rate Turkish TTS speaks roughly 14 letters per second. */
        const val DEFAULT_SECONDS_PER_LETTER = 0.07
    }
}

/** Mouth pose for one moment. `open` 0 = closed … 1 = wide open; `round` 0 = spread … 1 = rounded (o/u). */
data class MouthPose(val open: Double, val round: Double) {
    companion object {
        val REST = MouthPose(open = 0.12, round = 0.0)
    }
}

/**
 * Approximate lip sync from letters (Turkish is written close to how it is spoken).
 * The synthesizer only reports word starts, so the word's time is shared out by sound type:
 * vowels last longer than consonants, a doubled consonant is held, the silent "ğ" lengthens its vowel.
 * The mouth reaches each sound's shape at the middle of that sound and moves smoothly between them;
 * a consonant already takes the rounding and opening of the vowel after it.
 */
object LipSync {
    /** The shape of a letter on its own (before the neighbours' influence). */
    fun pose(letter: Char): MouthPose = when (letter) {
        'a', 'â' -> MouthPose(1.0, 0.0)
        'e' -> MouthPose(0.75, 0.0)
        'ı', 'i', 'î' -> MouthPose(0.45, 0.0)
        'o' -> MouthPose(0.85, 1.0)
        'ö' -> MouthPose(0.7, 0.9)
        'u', 'û' -> MouthPose(0.5, 1.0)
        'ü' -> MouthPose(0.45, 1.0)
        'm', 'b', 'p' -> MouthPose(0.0, 0.0)
        'f', 'v' -> MouthPose(0.12, 0.0)
        't', 'd', 'n', 'l', 's', 'z', 'r' -> MouthPose(0.2, 0.0) // teeth nearly together
        'y' -> MouthPose(0.35, 0.0)
        'ş', 'ç', 'c', 'j' -> MouthPose(0.25, 0.5)
        else -> MouthPose(0.3, 0.0)
    }

    /** Pose at [at]: the mouth passes through each sound's shape and closes to rest after the word. */
    fun pose(cue: SpokenWordCue, at: Instant): MouthPose {
        val letters = letters(cue.word)
        if (letters.isEmpty() || cue.secondsPerLetter <= 0) return MouthPose.REST
        val elapsed = at.secondsSince(cue.startedAt)
        if (elapsed < 0) return MouthPose.REST
        val sounds = segments(letters)
        if (sounds.isEmpty()) return MouthPose.REST // e.g. a lone "ğ"
        val keys = keyframes(sounds, duration = letters.length * cue.secondsPerLetter, tail = 2 * cue.secondsPerLetter)
        if (elapsed >= keys.last().time) return MouthPose.REST
        val index = keys.indexOfLast { it.time <= elapsed }
        val from = keys[index]
        val to = keys[index + 1]
        return blend(from.pose, to.pose, smooth((elapsed - from.time) / (to.time - from.time)))
    }

    // Sounds

    /** One sound of the word: its shape and its share of the word's time. */
    internal data class Segment(val pose: MouthPose, val weight: Double, val isVowel: Boolean)

    /** [time] in seconds from the word start. */
    internal data class Keyframe(val time: Double, val pose: MouthPose)

    private const val VOWELS = "aeıioöuüâîû"
    private const val LIPS_CLOSED = "mbp"
    private const val VOWEL_WEIGHT = 1.5
    private const val CONSONANT_WEIGHT = 0.8

    /** A doubled consonant ("elli") is held this much longer; so is the vowel before a "ğ" ("dağ"). */
    private const val HOLD_WEIGHT = 0.5

    /** Letters of a word (Turkish lower case; digits and punctuation dropped). */
    internal fun letters(word: String): String = word.lowercase(TurkishLocale).filter { it.isLetter() }

    internal fun segments(letters: String): List<Segment> {
        val result = mutableListOf<Segment>()
        val closesLips = mutableListOf<Boolean>()
        var previous: Char? = null
        for (letter in letters) {
            val isVowel = letter in VOWELS
            if (letter == 'ğ' || !isVowel && letter == previous) {
                if (result.isNotEmpty()) result[result.lastIndex] = result.last().let { it.copy(weight = it.weight + HOLD_WEIGHT) }
            } else {
                result += Segment(pose(letter), if (isVowel) VOWEL_WEIGHT else CONSONANT_WEIGHT, isVowel)
                closesLips += letter in LIPS_CLOSED
            }
            previous = letter
        }
        // A consonant right before a vowel already takes that vowel's rounding and a part of its opening.
        for (i in 0 until result.lastIndex) {
            val own = result[i]
            if (own.isVowel || !result[i + 1].isVowel) continue
            val vowel = result[i + 1].pose
            val opens = !closesLips[i] && own.pose.open > 0.1
            result[i] = own.copy(
                pose = MouthPose(
                    open = if (opens) maxOf(own.pose.open, vowel.open * 0.4) else own.pose.open,
                    round = maxOf(own.pose.round, vowel.round * 0.6),
                ),
            )
        }
        return result
    }

    /** A half-open lead-in, the middle of each sound, the word's end (the mouth already closing) and rest after the tail. */
    internal fun keyframes(segments: List<Segment>, duration: Double, tail: Double): List<Keyframe> {
        val total = segments.sumOf { it.weight }
        val keys = mutableListOf(Keyframe(0.0, blend(MouthPose.REST, segments.first().pose, 0.5)))
        var start = 0.0
        for (segment in segments) {
            val length = duration * segment.weight / total
            keys += Keyframe(start + length / 2, segment.pose)
            start += length
        }
        keys += Keyframe(duration, blend(segments.last().pose, MouthPose.REST, 0.4))
        keys += Keyframe(duration + tail, MouthPose.REST)
        return keys
    }

    internal fun blend(a: MouthPose, b: MouthPose, t: Double): MouthPose {
        val k = t.coerceIn(0.0, 1.0)
        return MouthPose(a.open + (b.open - a.open) * k, a.round + (b.round - a.round) * k)
    }

    /** Ease in and out, so the lips do not move at a constant speed. */
    private fun smooth(t: Double): Double {
        val k = t.coerceIn(0.0, 1.0)
        return k * k * (3 - 2 * k)
    }
}
