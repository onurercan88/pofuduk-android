package com.pofuduk.core.clip

import com.pofuduk.core.model.CharacterAppearance
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.TapReaction
import com.pofuduk.core.model.TapReactionPlayback
import com.pofuduk.core.speech.SpokenWordCue
import com.pofuduk.core.speech.SpokenWordsText
import com.pofuduk.core.speech.TextRange
import com.pofuduk.core.speech.voice.VoicePlayback
import com.pofuduk.core.speech.voice.VoiceSentence
import java.time.Instant
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

// Port of the iOS `ClipTimeline.swift`.

/** A piece of the subtitle, heard from [from] on; [cue] moves the mouth. */
data class ClipWord(val from: Double, val range: TextRange, val cue: SpokenWordCue)

data class ClipSentence(val text: String, val from: Double, val to: Double, val words: List<ClipWord>)

/** Everything a picture of a clip needs to know about its moment. */
data class ClipMoment(
    val appearance: CharacterAppearance,
    /** What the character's animation clock shows ([ClipTimeline.instant] in seconds). */
    val clock: Double,
    /** On the screen until the next one begins, or the outro. */
    val sentence: ClipSentence?,
    /** Being heard right now. */
    val spoken: TextRange?,
    /** Seconds since [sentence] appeared. */
    val sentenceAge: Double,
    /** Seconds since the app's name appeared; null before. */
    val outroAge: Double?,
)

/**
 * What is heard in a clip and when: a silent smile, the sentences, a giggle, and the name of the app. Times are seconds in the clip.
 *
 * @param laugh the giggle, mono at [RATE].
 */
class ClipTimeline(val clip: WeatherClip, spoken: List<Pair<SpokenWordsText, VoiceSentence>>, laugh: ShortArray) {
    val sentences: List<ClipSentence>
    val laughAt: Double
    val duration: Double

    /** When Pofuduk begins to move in another way. The pictures ease over the jump. */
    val changes: List<Double> get() =
        listOfNotNull(sentences.firstOrNull()?.from, sentences.lastOrNull()?.let { it.to + MOUTH_CLOSES }, laughAt, laughAt + TapReaction.DURATION)

    /** Mono at [RATE], as long as the clip. */
    val samples: ShortArray

    private val playback: TapReactionPlayback

    init {
        require(spoken.isNotEmpty())
        var at = INTRO
        sentences = spoken.map { (text, voice) ->
            val from = at
            val to = from + voice.samples.size.toDouble() / VoicePlayback.PLAYBACK_RATE
            at = to + VoicePlayback.SENTENCE_PAUSE
            ClipSentence(text.subtitle, from, to, words(text, voice, from, to))
        }
        laughAt = sentences.last().to + BEFORE_LAUGH
        duration = laughAt + TapReaction.DURATION + OUTRO
        samples = ShortArray((duration * RATE).toInt())
        for (i in spoken.indices) {
            place(ClipSounds.resampled(spoken[i].second.samples, VoicePlayback.PLAYBACK_RATE, RATE), sentences[i].from)
        }
        place(laugh, laughAt)
        playback = TapReactionPlayback(TapReaction.choose(clip.theme, CharacterMood.HAPPY), clip.laugh, instant(laughAt))
    }

    private fun place(sound: ShortArray, from: Double) {
        val first = (from * RATE).toInt()
        sound.copyInto(samples, first, 0, minOf(sound.size, samples.size - first))
    }

    private fun words(text: SpokenWordsText, voice: VoiceSentence, from: Double, to: Double): List<ClipWord> {
        val starts = voice.words.map { from + it.sample.toDouble() / VoicePlayback.PLAYBACK_RATE }
        return voice.words.mapIndexed { i, word ->
            // "15" is one piece of the subtitle, but the mouth says "on beş".
            val said = text.words.filter { it.subtitle == word.subtitle }.joinToString("") { it.text }
            val letters = maxOf(1, said.count { it.isLetter() })
            val time = (starts.getOrNull(i + 1) ?: to) - starts[i]
            ClipWord(starts[i], word.subtitle, SpokenWordCue(said, instant(starts[i]), (time / letters).coerceIn(FASTEST_LETTER, SLOWEST_LETTER)))
        }
    }

    fun moment(at: Double): ClipMoment {
        val sentence = sentences.lastOrNull { it.from <= at }
        val word = sentence?.words?.lastOrNull { it.from <= at }
        val outro = (at - laughAt - TapReaction.DURATION).takeIf { it >= 0 }
        val mood = when {
            sentence != null && at < sentences.last().to + MOUTH_CLOSES -> CharacterMood.SPEAKING
            outro != null -> CharacterMood.CELEBRATING
            else -> CharacterMood.HAPPY
        }
        return ClipMoment(
            appearance = CharacterAppearance(mood, clip.theme, speechCue = word?.cue, tapReaction = playback),
            clock = CLOCK_START + at,
            sentence = sentence.takeIf { outro == null },
            spoken = word?.range?.takeIf { at < sentence.to },
            sentenceAge = if (sentence == null) 0.0 else at - sentence.from,
            outroAge = outro,
        )
    }

    companion object {
        /** Samples per second; what every phone's AAC encoder takes. */
        const val RATE = 48_000
        const val INTRO = 0.7
        const val BEFORE_LAUGH = 0.25
        const val OUTRO = 1.9
        private const val MOUTH_CLOSES = 0.12
        private const val FASTEST_LETTER = 0.02

        /** Seconds; a word before a pause is not stretched over the pause. */
        private const val SLOWEST_LETTER = 0.09

        /** What the animation clock shows when a clip begins: always the same, so the same clip always looks the same. */
        const val CLOCK_START = 1_000.0

        fun instant(seconds: Double): Instant = Instant.ofEpochSecond(0, ((CLOCK_START + seconds) * 1e9).toLong())
    }
}

object ClipSounds {
    /**
     * [input] at another sample rate, through a windowed sinc: what the new rate cannot hold is gone instead of folding back into what
     * is heard. For rates with a common divisor, like 56 640 and 48 000 (59 : 50).
     */
    fun resampled(input: ShortArray, from: Int, to: Int): ShortArray {
        if (from == to) return input
        val common = commonDivisor(from, to)
        val up = to / common
        val down = from / common
        val cutoff = minOf(1.0, to.toDouble() / from) * 0.94
        val half = ceil(20 / cutoff).toInt()
        val table = Array(up) { phase ->
            val fraction = phase.toDouble() / up
            val taps = DoubleArray(2 * half) { k ->
                val x = k - half + 1 - fraction
                if (abs(x) >= half) return@DoubleArray 0.0
                val window = 0.42 + 0.5 * cos(PI * x / half) + 0.08 * cos(2 * PI * x / half)
                window * if (abs(x) < 1e-9) 1.0 else sin(PI * cutoff * x) / (PI * cutoff * x)
            }
            val sum = taps.sum()
            FloatArray(taps.size) { (taps[it] / sum).toFloat() }
        }
        val padded = ShortArray(input.size + 2 * half)
        input.copyInto(padded, half - 1)
        return ShortArray((input.size.toLong() * up / down).toInt()) { j ->
            val position = j.toLong() * down
            val whole = (position / up).toInt()
            val taps = table[(position % up).toInt()]
            var y = 0f
            for (k in taps.indices) y += taps[k] * padded[whole + k]
            Math.round(y).coerceIn(-32_768, 32_767).toShort()
        }
    }

    private tailrec fun commonDivisor(a: Int, b: Int): Int = if (b == 0) a else commonDivisor(b, a % b)
}
