package com.pofuduk.core.speech.voice

class VoiceException(val kind: Kind) : Exception(kind.name) {
    enum class Kind {
        /** A character the voice does not know, or a word longer than it can read. */
        UNSUPPORTED_TEXT,

        /** More frames than the graphs take. */
        TOO_LONG,
        CANCELLED,

        /** Silence or broken numbers instead of a voice. */
        BAD_OUTPUT,
    }
}

/** The letters the voice was trained on; a letter's id is its place here, after padding (0) and unknown (1). */
object VoiceAlphabet {
    private const val LETTERS = " !\"%&'(),-./:;?abcdefghijklmnopqrstuvwxyzçöüğış"

    /** null when the text has a character outside the alphabet. */
    fun ids(text: String): IntArray? {
        val out = IntArray(text.length) { LETTERS.indexOf(text[it]) + 2 }
        return out.takeIf { ids -> ids.none { it == 1 } }
    }
}

/** A part of a sentence that is rendered in one go. [start] is its place in the text. */
data class VoicePiece(val text: String, val start: Int, val pauseSamples: Int)

/**
 * Cuts a text into pieces of at most about ten seconds: after a sentence, else after a clause, else between words.
 * Follows `chunk` of the EMA Lightning host loop (Apache License 2.0, see the notices in the app).
 */
object VoiceChunker {
    private const val MAX_LETTERS = 250.0
    private const val LETTERS_PER_SECOND = 18.0
    private const val MAX_SECONDS = 10.0
    private const val SENTENCE_PAUSE = 12_000
    private const val CLAUSE_PAUSE = 5_760

    /** Empty when the text cannot be read, also when a single word is too long for a piece. */
    fun pieces(text: String, speed: Double): List<VoicePiece> {
        val limit = minOf(MAX_LETTERS, LETTERS_PER_SECOND * MAX_SECONDS * speed).toInt()
        val out = ArrayList<VoicePiece>()
        var (from, end) = trimmed(text, 0, text.length)
        while (from < end) {
            var cut = end - from
            var pause = 0
            if (cut > limit) {
                val place = cutPlace(text, from, limit) ?: return emptyList()
                cut = place.first
                pause = place.second
            }
            val (a, b) = trimmed(text, from, from + cut)
            val piece = text.substring(a, b)
            if (piece.any { it.isLetter() }) out += VoicePiece(closed(piece), a, pause)
            val rest = trimmed(text, from + cut, end)
            from = rest.first
            end = rest.second
        }
        if (out.isNotEmpty()) out[out.lastIndex] = out.last().copy(pauseSamples = 0)
        return out
    }

    private fun cutPlace(c: String, from: Int, limit: Int): Pair<Int, Int>? {
        val places = (limit downTo 1).filter { c[from + it] == ' ' && c[from + it - 1] != ' ' }
        val sentence = places.firstOrNull { e ->
            var i = from + e - 1
            while (i > from && c[i] in "\"')") i--
            c[i] in ".!?"
        }
        if (sentence != null) return sentence to SENTENCE_PAUSE
        val clause = places.firstOrNull { c[from + it - 1] in ",;:" }
        return (clause ?: places.firstOrNull())?.let { it to CLAUSE_PAUSE }
    }

    private fun trimmed(c: String, from: Int, end: Int): Pair<Int, Int> {
        var a = from
        var b = end
        while (a < b && c[a] == ' ') a++
        while (b > a && c[b - 1] == ' ') b--
        return a to b
    }

    /** Every piece ends like a sentence. */
    private fun closed(piece: String): String {
        val last = piece.trimEnd('"', '\'', ')').lastOrNull()
        return if (last != null && last in ".!?") piece else piece.trimEnd(',', ';', ':', '-', ' ') + "."
    }
}
