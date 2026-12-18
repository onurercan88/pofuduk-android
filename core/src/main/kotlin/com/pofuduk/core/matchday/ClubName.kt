package com.pofuduk.core.matchday

import java.text.Normalizer

/**
 * Club names differ per source ("Genclerbirligi", "Gençlerbirliği SK", TFF's upper-case "GENÇLERBİRLİĞİ A.Ş.", English
 * names from the odds feed). [fold] turns any spelling into one comparable key. Same rules as `ClubName.swift` in iOS.
 */
object ClubName {
    /** Whole words that say what kind of club it is, not which one. "a.ş" folds to the two words "a s". */
    private val legalWords = setOf("fk", "sk", "fc", "as")

    /** Whole-word pairs that are the same legal forms written with dots: A.Ş., S.K., F.K., F.C. */
    private val legalPairs = setOf("a s", "s k", "f k", "f c")

    /**
     * Turkish lower case (İ becomes i, I becomes ı; every other letter is lower-cased on its own, with no look at its
     * neighbours, so a Greek final sigma stays σ), then ı becomes i and every accent mark is removed (ş ğ ç ö ü é ã ...);
     * anything that is not a letter or digit becomes a space, runs of spaces collapse, and the words fk, sk, fc, as and
     * the pairs "a s" (A.Ş.), "s k" (S.K.), "f k" (F.K.), "f c" (F.C.) are dropped when they stand alone.
     * "İstanbul Başakşehir FK" folds to "istanbul basaksehir", "Fenerbahçe S.K." to "fenerbahce". When dropping would
     * leave nothing ("FC", "A.Ş."), the words are kept: "fc", "a s".
     */
    fun fold(name: String): String {
        val lowered = StringBuilder(name.length)
        name.codePoints().forEach { cp ->
            when (cp) {
                0x130 -> lowered.append('i') // İ
                0x49 -> lowered.append('ı') // I
                else -> lowered.appendCodePoint(Character.toLowerCase(cp))
            }
        }
        val decomposed = Normalizer.normalize(lowered, Normalizer.Form.NFD)
        val plain = StringBuilder(decomposed.length)
        decomposed.codePoints().forEach { cp ->
            when {
                cp == 0x131 -> plain.append('i') // ı
                Character.getType(cp) == Character.NON_SPACING_MARK.toInt() -> Unit // the accent of é, the cedilla of ç ...
                Character.isLetterOrDigit(cp) -> plain.appendCodePoint(cp)
                else -> plain.append(' ')
            }
        }
        val words = plain.toString().split(' ').filter { it.isNotEmpty() }
        val kept = ArrayList<String>(words.size)
        var i = 0
        while (i < words.size) {
            when {
                words[i] in legalWords -> i++
                i + 1 < words.size && "${words[i]} ${words[i + 1]}" in legalPairs -> i += 2
                else -> { kept += words[i]; i++ }
            }
        }
        return (if (kept.isEmpty()) words else kept).joinToString(" ")
    }
}
