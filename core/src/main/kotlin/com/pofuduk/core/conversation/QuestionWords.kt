package com.pofuduk.core.conversation

/**
 * The normalized words of a question and where its clauses end: what somebody says they do, or what the weather did, is
 * not what is asked about. [pauses]: the words right after a comma or a full stop. Speech has none.
 */
internal class QuestionWords private constructor(val tokens: List<String>, val pauses: Set<Int>) {
    private constructor(read: Pair<List<String>, Set<Int>>) : this(read.first, read.second)

    /** [normalized]: small letters, without Turkish ones and without apostrophes. */
    constructor(normalized: String) : this(split(normalized))

    fun token(i: Int): String? = tokens.getOrNull(i)

    /** "4 ten 8 e kadar": the ending written apart from its number, as speech is written down, goes back to it. */
    fun withEndingsJoined(): QuestionWords {
        val joined = mutableListOf<String>()
        val joinedPauses = mutableSetOf<Int>()
        var i = 0
        while (i < tokens.size) {
            if (i in pauses) joinedPauses += joined.size
            val ending = token(i + 1)
            val isEnding = tokens[i].length <= 2 && tokens[i].all { it.isNumber() } && ending in numberEndings &&
                !(ending == "ya" && token(i + 2) in setOf("da", "de"))
            joined += if (isEnding) tokens[i] + ending else tokens[i]
            i += if (isEnding) 2 else 1
        }
        return QuestionWords(joined, joinedPauses)
    }

    // Clauses

    /** "Bu akşam maç var, …", "çıkıyorum, …", "çıkıp …", "evdeyiz, …"; not "var mı". */
    fun endsClause(i: Int): Boolean {
        if (!clauseEnd.matches(tokens[i]) || isQuestion(i + 1) || isNextWeek(i)) return false
        // The verb of the question itself: "Akşam hava nasıl olacak yarın?", "Sabah mı yağacak akşam mı?".
        for (k in i - 1 downTo 0) {
            if (asksAt(k)) return false
            if (clauseEnd.matches(tokens[k]) || isPast(k)) break
        }
        return true
    }

    /** "mı", "miyim" */
    fun isQuestion(i: Int): Boolean = token(i)?.let { questionWord.matches(it) } ?: false

    /** "mı", "ne", "nasıl" */
    fun asksAt(i: Int): Boolean = isQuestion(i) || tokens[i] in askingWords

    /** "yağdı", "yağmış", "soğuktu" */
    fun isPast(i: Int): Boolean = tokens[i] !in notVerbs && pastVerb.matches(tokens[i])

    /** "çıkacağım", "gidiyoruz", "dönerim" */
    fun isFirstPerson(i: Int): Boolean = isFirstPersonVerb(tokens[i])

    fun isFirstPersonVerb(word: String): Boolean = firstPersonVerb.matches(word)

    /** "dışarıdayım", "yoldayız": where the speaker is then. */
    fun isAway(i: Int): Boolean = isFirstPerson(i) || isSomewhere(i)

    fun isSomewhere(i: Int): Boolean = whereabouts.matches(tokens[i])

    /** "Çıkmam lazım", "hazır olmamız gerek"; not "şemsiye lazım mı". */
    fun isDuty(i: Int): Boolean =
        tokens[i] in dutyWords && !isQuestion(i + 1) && token(i - 1)?.let { verbalNoun.matches(it) } == true

    /** The verb of something people are going to do: "cuma gidiyorum", "cuma gidip", "pazar dönecekler", "pazar evdeyiz". */
    fun isPlan(i: Int): Boolean = isFirstPerson(i) || converb.matches(tokens[i]) || isSomewhere(i) || isPlanOfOthers(i)

    /** "Arkadaşlar geliyor", "annemler dönecek": the plan of others. */
    fun isPlanOfOthers(i: Int): Boolean = travelling.matches(tokens[i]) && !isNextWeek(i)

    /** "yağacak", "çıkacağım", "alayım", "giysem": about what is still to come. */
    fun isAhead(i: Int): Boolean = (futureVerb.matches(tokens[i]) || isFirstPerson(i)) && !isNextWeek(i)

    /** "gelecek hafta", "gelecek cuma": no verb. */
    private fun isNextWeek(i: Int): Boolean = tokens[i] == "gelecek" && timesToCome.any { (token(i + 1) ?: "").startsWith(it) }

    /** The clauses, one after the other. A question ends one too: "Cuma yağar mı, Cumartesi pikniğe gideceğiz". */
    val clauses: List<IntRange>
        get() {
            val result = mutableListOf<IntRange>()
            var start = 0
            for (i in tokens.indices) {
                val isQuestionsEnd = isQuestion(i) || (tokens[i] == "nasil" && !(token(i + 1) ?: "").startsWith("ol")) ||
                    (tokens[i].startsWith("ol") && token(i - 1) == "nasil")
                if (!isQuestionsEnd && !((endsClause(i) || isPast(i)) && !isQuestion(i + 1))) continue
                result += start..i
                start = i + 1
            }
            if (start < tokens.size) result += start..tokens.lastIndex
            return result
        }

    fun asks(clause: IntRange): Boolean = clause.any(::asksAt)

    companion object {
        /** The number whose last word is at [i]: "3", "üç", "on beş". */
        fun count(tokens: List<String>, i: Int): Int? {
            val word = tokens.getOrNull(i) ?: return null
            val value = numerals[word] ?: return word.toIntOrNull()
            val tens = if (value < 10) numerals[tokens.getOrNull(i - 1)] ?: 0 else 0
            return if (tens >= 10) tens + value else value
        }

        /** "ayın 14'ünde", "13'ünden", "sabahın 3'üne" */
        val possessiveEndings = setOf(
            "inda", "inde", "unda", "unde", "sinda", "sinde", "ina", "ine", "una", "une", "sina", "sine", "indan", "inden", "undan", "unden",
            "sindan", "sinden",
        )

        private val numerals = mapOf(
            "bir" to 1, "iki" to 2, "uc" to 3, "dort" to 4, "bes" to 5, "alti" to 6, "yedi" to 7, "sekiz" to 8, "dokuz" to 9, "on" to 10,
            "yirmi" to 20, "otuz" to 30, "kirk" to 40,
        )
        private val dutyWords = setOf("lazim", "gerek", "gerekiyor")

        private fun split(normalized: String): Pair<List<String>, Set<Int>> {
            val tokens = mutableListOf<String>()
            val pauses = mutableSetOf<Int>()
            val word = StringBuilder()
            var isPause = false
            fun close() {
                if (word.isEmpty()) return
                tokens += word.toString()
                word.clear()
            }
            var before = ' '
            for (character in normalized) {
                if (character.isLetter() || character.isNumber()) {
                    if (word.isEmpty() && isPause) pauses += tokens.size
                    word.append(character)
                    isPause = false
                } else {
                    close()
                    // Not the point of "10.00".
                    if (character.isWhitespace() && before in ",.;:!?") isPause = true
                }
                before = character
            }
            close()
            return tokens to pauses
        }

        private val numberEndings = possessiveEndings + setOf(
            "da", "de", "ta", "te", "dan", "den", "tan", "ten", "a", "e", "ya", "ye", "i", "u", "yi", "yu", "daki", "deki", "taki", "teki",
        )

        /**
         * What people say they do or what the weather did, by its first letters: too many nouns end like a verb ("nöbeti",
         * "feribotu").
         */
        private const val VERBS = "yag|ol|git|gid|gel|cik|basla|dur|din|kesil|bit|in|dus|es|gec|kal|don|gor|kalk|uyan|islan|yuru|kos|art|azal|" +
            "acil|sur|gurle|cak|bastir|al|ayril|unut|giy|usu|var|yap|gotur|as|bin|birak"

        /** Places and things that look like the past of a verb. */
        private val notVerbs = setOf("alti", "altin", "kalamis", "artemis", "almus", "oltu", "gelemis")
        private val pastVerb = Regex(
            "(($VERBS|yok)[aeiu]?|($VERBS)[aeiu]?m[ae])[dt][iu](m|n|k|niz|nuz|lar|ler)?" +
                "|($VERBS)[aeiu]?(m[ae])?m[iu]s(lar|ler)?|.+([iu]yordu|misti|mustu|acakti|ecekti).*" +
                "|(nasil|kac|ney|m[iu]y|soguk|sicak|ilik|serin|guzel|acik|.{3,}y)[dt][iu]",
        )

        /** "çıkıcam", "gitcez" as people say and write them. */
        private const val SPOKEN_FUTURE = ".+[iu]c[ae][mz]|($VERBS)c[ae][mz]"
        private val firstPersonVerb = Regex(".+(acagi|ecegi|[iu]yoru|[iu]yo)[mz]|($VERBS)[aeiu]?r[iu][mz]|$SPOKEN_FUTURE")
        private val futureVerb = Regex(
            ".+(acak|ecek)(lar|ler|s[iu]n.*)?|.+(acag|eceg).+|($VERBS)[iu]?c[ae]k|($VERBS)[aeiu]?([ae]y[iu]m|[ae]l[iu]m|s[ae][mk])",
        )
        private const val AT_A_PLACE = ".+[dt][ae]y[iu][mz]"
        private val whereabouts = Regex(AT_A_PLACE)
        private val travelling = Regex("(git|gid|gel|don|cik|kal|ayril).*([iu]yor?|[aei]c[ae][kg]|[aei]rl[ae]r)(l[ae]r)?")
        private val verbalNoun = Regex(".+m[ae]m([iu]z)?")
        private val converb = Regex("($VERBS)y?[iu]p")
        private val clauseEnd = Regex(
            "var|yok|biter|baslar|(soguk|sicak|ilik|serin|guzel|acik|kapali|yagisli|gunesli|bulutlu)m[iu]s|" +
                ".+(acak|ecek|acag|eceg|iyor|uyor).*|.+[iu]yo([mnz]|nuz|lar)?|($VERBS)y?[iu]c[ae]k(l[ae]r)?|($VERBS)y?[iu]p|" +
                "($VERBS)[aeiu]?r[iu][mz]|$SPOKEN_FUTURE|$AT_A_PLACE",
        )
        private val askingWords = setOf("nasil", "kac", "kacta", "ne")
        private val timesToCome = listOf("hafta", "ay", "pazar", "sali", "carsamba", "persembe", "cuma")
        private val questionWord = Regex("m[iu](y[iu]m|y[iu]z|s[iu]n|s[iu]n[iu]z|d[iu]r)?")
    }
}

/** A digit, or a sign like "²" or "½". */
internal fun Char.isNumber(): Boolean =
    category == CharCategory.DECIMAL_DIGIT_NUMBER || category == CharCategory.LETTER_NUMBER || category == CharCategory.OTHER_NUMBER
