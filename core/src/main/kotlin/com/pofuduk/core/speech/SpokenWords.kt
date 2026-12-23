package com.pofuduk.core.speech

import java.text.Normalizer

/** One spoken word: its place in [SpokenWordsText.text] and the piece of the subtitle it stands for. */
data class SpokenWord(val text: String, val spoken: TextRange, val subtitle: TextRange)

/**
 * A sentence spelled out for the on-device voice: small letters and . , ! ? : ; ( ) " ' only, single spaces, every word with a
 * letter in it, and . ! ? at the end. Empty when there is nothing to say. Ranges are UTF-16 offsets.
 */
data class SpokenWordsText(val subtitle: String, val text: String, val words: List<SpokenWord>)

/**
 * Second step after [SpeechTextNormalizer], for the on-device voice only: that voice knows letters, not digits, units,
 * abbreviations or foreign letters. The scanner follows `tools/voice/spoken_words.py` of the iOS repository line by line (and so
 * does the Swift twin): change the three together, `spoken-cases.json` holds them to the same answers. No regular expressions,
 * because the two platforms' engines disagree about word borders.
 */
object SpokenWords {
    fun spoken(sentence: String): SpokenWordsText {
        val first = SpeechTextNormalizer.spoken(sentence)
        val words = ArrayList<SpokenWord>()
        val text = StringBuilder()
        for (piece in SpokenWordsScanner(first.text).run()) {
            val a = first.subtitleRange(TextRange(piece.start, 1))
            val b = first.subtitleRange(TextRange(piece.end - 1, 1))
            val from = minOf(a.location, b.location)
            val subtitle = TextRange(from, maxOf(a.location + a.length, b.location + b.length) - from)
            for (word in piece.text.split(' ')) {
                if (words.isNotEmpty()) text.append(' ')
                words += SpokenWord(word, TextRange(text.length, word.length), subtitle)
                text.append(word)
            }
        }
        return SpokenWordsText(sentence, text.toString(), words)
    }
}

/** Turkish number words, from digit strings of any length. */
internal object TurkishNumbers {
    private val ones = listOf("sıfır", "bir", "iki", "üç", "dört", "beş", "altı", "yedi", "sekiz", "dokuz")
    private val tens = listOf("", "on", "yirmi", "otuz", "kırk", "elli", "altmış", "yetmiş", "seksen", "doksan")
    private val scale = listOf("", "bin", "milyon", "milyar")
    private val ordinals = mapOf(
        "sıfır" to "sıfırıncı", "bir" to "birinci", "iki" to "ikinci", "üç" to "üçüncü", "dört" to "dördüncü", "beş" to "beşinci",
        "altı" to "altıncı", "yedi" to "yedinci", "sekiz" to "sekizinci", "dokuz" to "dokuzuncu", "on" to "onuncu",
        "yirmi" to "yirminci", "otuz" to "otuzuncu", "kırk" to "kırkıncı", "elli" to "ellinci", "altmış" to "altmışıncı",
        "yetmiş" to "yetmişinci", "seksen" to "sekseninci", "doksan" to "doksanıncı", "yüz" to "yüzüncü", "bin" to "bininci",
        "milyon" to "milyonuncu", "milyar" to "milyarıncı",
    )

    /** Leading zeros are spoken ("04" → "sıfır dört"); a number too long to name is read digit by digit. */
    fun cardinal(digits: String): String {
        val all = digits.map { it - '0' }
        val zeros = all.takeWhile { it == 0 }.size
        if (zeros == all.size || all.size - zeros > 12) return all.joinToString(" ") { ones[it] }
        val out = MutableList(zeros) { ones[0] }
        val rest = all.drop(zeros)
        val d = List((3 - rest.size % 3) % 3) { 0 } + rest
        val groups = d.size / 3
        for (g in 0 until groups) {
            val (h, t, o) = d.subList(3 * g, 3 * g + 3)
            val name = scale[groups - 1 - g]
            if (h == 0 && t == 0 && o == 0) continue
            if (h > 0) { if (h > 1) out += ones[h]; out += "yüz" }
            if (t > 0) out += tens[t]
            if (o > 0 && !(name == "bin" && o == 1 && h == 0 && t == 0)) out += ones[o]
            if (name.isNotEmpty()) out += name
        }
        return out.joinToString(" ")
    }

    fun ordinal(digits: String): String {
        val words = cardinal(digits).split(' ')
        return (words.dropLast(1) + (ordinals[words.last()] ?: words.last())).joinToString(" ")
    }
}

private class SpokenWordsScanner(private val raw: String) {
    class Piece(var text: String, val start: Int, var end: Int)
    private class Number(val whole: String, val part: String?, val end: Int)

    private val pieces = ArrayList<Piece>()
    private val c = CharArray(raw.length) { clean[raw[it]] ?: raw[it] }
    private var pre = ""

    // Looking ahead. A surrogate is neither a letter nor a digit, so emoji go.

    private fun at(i: Int): Char = if (i in c.indices) c[i] else ' '
    private fun digit(i: Int) = isDigit(at(i))
    private fun letter(i: Int) = at(i).isLetter()
    private fun capital(i: Int) = isCapital(at(i))
    private fun alnum(i: Int) = isAlnum(at(i))
    private fun text(from: Int, to: Int) = String(c, from, to - from)
    private fun starts(key: String, i: Int) = i >= 0 && i + key.length <= c.size && key.indices.all { c[i + it] == key[it] }

    private fun put(text: String, start: Int, end: Int) {
        if (text.none { it.isLetter() }) return
        pieces += Piece(pre + text, start, end)
        pre = ""
    }

    private fun tail(mark: Char) {
        val last = pieces.lastOrNull() ?: return
        if (mark in ".!?" && last.text.last() in ",;:") last.text = last.text.dropLast(1)
        last.text += mark
    }

    /** Digits with Turkish thousand points: "7.100" → "7100". */
    private fun digits(i: Int): Pair<String, Int> {
        var j = i
        while (digit(j)) j++
        if (j - i in 1..3) while (at(j) == '.' && digit(j + 1) && digit(j + 2) && digit(j + 3) && !digit(j + 4)) j += 4
        return text(i, j).replace(".", "") to j
    }

    /** "'ye" → ("ye", end) */
    private fun ending(i: Int): Pair<String, Int> {
        if (at(i) != '\'' || !letter(i + 1)) return "" to i
        var j = i + 1
        while (letter(j)) j++
        return text(i + 1, j).map(::fold).joinToString("") to j
    }

    private fun number(i: Int): Number {
        val (whole, j) = digits(i)
        if (at(j) != ',' || !digit(j + 1)) return Number(whole, null, j)
        var k = j + 1
        while (digit(k)) k++
        return Number(whole, text(j + 1, k), k)
    }

    private fun say(n: Number, suffix: String, percent: Boolean): String {
        if (n.part == null || n.part.all { it == '0' }) return glue(TurkishNumbers.cardinal(n.whole), suffix)
        if (n.part == "5" && suffix.isEmpty() && !percent) {
            return if (n.whole.all { it == '0' }) "yarım" else TurkishNumbers.cardinal(n.whole) + " buçuk"
        }
        return glue(TurkishNumbers.cardinal(n.whole) + " virgül " + TurkishNumbers.cardinal(n.part), suffix)
    }

    /** The full stop of "5. gün" and "1. FC". */
    private fun isOrdinalDot(j: Int): Boolean {
        if (at(j) != '.' || at(j + 1) != ' ') return false
        var k = j + 1
        while (k < c.size && at(k) == ' ') k++
        return k < c.size && letter(k) && (!capital(k) || at(k) == 'F' && at(k + 1) == 'C' && !alnum(k + 2))
    }

    /** The dash of a range between two numbers, spaces allowed: the place of the second number. */
    private fun rangeDash(j: Int): Int? {
        var k = if (at(j) == ' ') j + 1 else j
        if (at(k) != '-') return null
        k += if (at(k + 1) == ' ') 2 else 1
        return k.takeIf { digit(it) }
    }

    private fun unit(i: Int): Pair<String, Int>? =
        units.firstOrNull { (key, _) -> starts(key, i) && !alnum(i + key.length) && at(i + key.length) != '/' }
            ?.let { (key, spoken) -> spoken to i + key.length }

    // The scan

    fun run(): List<Piece> {
        var i = 0
        while (i < c.size) {
            if (at(i) == ' ') {
                if (at(i + 1) == '-' && at(i + 2) == ' ') {
                    if (pieces.isNotEmpty() && pieces.last().text.last() !in ",.;:!?") tail(',')
                    i += 2
                } else {
                    i++
                }
                continue
            }
            val next = phrase(i) ?: signedNumber(i) ?: sign(i) ?: letters(i)
            if (next == null) mark(i)
            i = next ?: (i + 1)
        }
        val last = pieces.lastOrNull() ?: return pieces
        if (last.text.trimEnd('"', '\'', ')').lastOrNull() !in listOf('.', '!', '?')) {
            last.text = last.text.trimEnd(',', ';', ':', '-', ' ') + "."
        }
        return pieces
    }

    private fun phrase(i: Int): Int? {
        if (alnum(i - 1)) return null
        val (key, spoken) = phrases.firstOrNull { (key, _) ->
            raw.startsWith(key, i) && !(isAlnum(key.last()) && alnum(i + key.length))
        } ?: return null
        val end = i + key.length
        if (key in notLast && end >= c.size) return null
        put(spoken, i, end)
        val (suffix, j) = ending(end)
        if (suffix.isNotEmpty()) {
            pieces.last().text += "'$suffix"
            pieces.last().end = j
        }
        return j
    }

    /** A number with everything that belongs to it: sign, percent, range, ordinal point, suffix and unit. */
    private fun signedNumber(start: Int): Int? {
        var i = start
        var head = ""
        if ((at(i) == '+' || at(i) == '-') && !alnum(i - 1) && at(i - 1) != ')' && (digit(i + 1) || at(i + 1) == '%' && digit(i + 2))) {
            head = if (at(i) == '+') "artı " else "eksi "
            i++
        }
        val percent = at(i) == '%' && digit(i + 1)
        if (percent) { head += "yüzde "; i++ }
        if (!digit(i)) return null
        var n = number(i)
        val k = rangeDash(n.end)
        if (k != null) {
            val second = number(k)
            if (n.part == null && second.part == null && isOrdinalDot(second.end)) {
                put(head + TurkishNumbers.ordinal(n.whole) + " ila " + TurkishNumbers.ordinal(second.whole), start, second.end + 1)
                return second.end + 1
            }
            head += say(n, "", percent) + " ila "
            n = second
        } else if (n.part == null && isOrdinalDot(n.end)) {
            put(head + TurkishNumbers.ordinal(n.whole), start, n.end + 1)
            return n.end + 1
        }
        val e = if (at(n.end) == ' ') n.end + 1 else n.end
        for (key in hourly) {                                                       // 12 km/sa → saatte on iki kilometre
            if (!starts(key, e) || alnum(e + key.length)) continue
            val (suffix, end) = ending(e + key.length)
            put("saatte " + head + say(n, "", percent) + " " + glue("kilometre", suffix), start, end)
            return end
        }
        val (own, end) = ending(n.end)
        put(head + say(n, own, percent), start, end)
        val u = if (at(end) == ' ') end + 1 else end
        val (name, after) = (if (own.isEmpty()) unit(u) else null) ?: return end
        val (suffix, last) = ending(after)
        put(glue(name, suffix), u, last)
        return last
    }

    /** A unit without a number: "°C'de", "(km)". */
    private fun sign(i: Int): Int? {
        val found = unit(i)
        if (at(i) != '°' && !(at(i - 1) == '(' && found != null && at(found.second) == ')')) return null
        val (name, after) = found ?: ("derece" to i + 1)
        val (suffix, end) = ending(after)
        put(glue(name, suffix), i, end)
        return end
    }

    private fun letters(i: Int): Int? {
        if (!letter(i)) return null
        if (capital(i) && at(i + 1) == '.' && capital(i + 2) && at(i + 3) == '.') {  // A.Ş.  J.K.
            var j = i
            val out = ArrayList<String>()
            while (capital(j) && at(j + 1) == '.') { out += word(c[j].toString(), alone = true); j += 2 }
            put(out.joinToString(" "), i, j)
            return j
        }
        var j = i
        while (letter(j)) j++
        if (text(i, j) != TIMES) {                                                   // step 1 glues it: 2çarpıCAPE
            if (starts(TIMES, i) && capital(i + 5)) {
                j = i + 5
            } else {
                val k = (i + 1..j - 5).firstOrNull { starts(TIMES, it) }
                if (k != null && capital(k - 1)) j = k
            }
        }
        for ((key, spoken) in perUnits) {
            if (i + key.length > c.size || alnum(i + key.length) || key.indices.any { plainLow(c[i + it]) != key[it] }) continue
            val (suffix, end) = ending(i + key.length)
            put(glue(spoken, suffix), i, end)
            return end
        }
        val (suffix, after) = ending(j)
        var spoken = word(raw.substring(i, j), alone = suffix.isEmpty())
        if (suffix.isNotEmpty()) spoken = if (spoken in glued) glue(spoken, suffix) else "$spoken'$suffix"
        val initial = j - i == 1 && capital(i) && at(j) == '.' && suffix.isEmpty() && j + 1 < c.size   // "J. Name" ends no sentence
        val end = if (initial) j + 1 else after
        put(spoken, i, end)
        return end
    }

    private fun mark(i: Int) {
        val ch = at(i)
        when {
            ch == '=' -> put("eşittir", i, i + 1)
            ch == '+' -> put("artı", i, i + 1)
            ch == '&' -> put("ve", i, i + 1)
            ch == '%' -> put("yüzde", i, i + 1)
            ch == '.' && (digit(i - 1) && digit(i + 1) || letter(i - 1) && isSmall(at(i + 1))) -> put("nokta", i, i + 1)
            ch == ':' && digit(i - 1) && digit(i + 1) -> Unit
            ch == '(' || ch == '"' && (at(i - 1) == ' ' || at(i - 1) == '(') && at(i + 1) != ' ' -> pre += ch
            ch in ",.!?:;)\"" -> tail(ch)
        }
    }

    private companion object {
        val names = mapOf(
            'a' to "a", 'b' to "be", 'c' to "ce", 'ç' to "çe", 'd' to "de", 'e' to "e", 'f' to "fe", 'g' to "ge", 'ğ' to "ğe",
            'h' to "he", 'ı' to "ı", 'i' to "i", 'j' to "je", 'k' to "ke", 'l' to "le", 'm' to "me", 'n' to "ne", 'o' to "o",
            'ö' to "ö", 'p' to "pe", 'r' to "re", 's' to "se", 'ş' to "şe", 't' to "te", 'u' to "u", 'ü' to "ü", 'v' to "ve",
            'y' to "ye", 'z' to "ze", 'q' to "kü", 'w' to "ve", 'x' to "iks",
        )
        val phrases = listOf(
            "Paris Saint-Germain" to "pari sen jermen", "Bayern Munich" to "bayern münih", "Los Angeles" to "los anceles",
            "Omonia 29M" to "omonia yirmi dokuz mayıs", "MAC³PARK" to "mak park", "Manchester" to "mançester",
            "Washington" to "vaşington", "Liverpool" to "liverpul", "sweatshirt" to "svetşört", "Sweatshirt" to "svetşört",
            "Naxçıvan" to "nahçıvan", "New York" to "niv york", "Chelsea" to "çelsi", "Leipzig" to "laypzig", "Schalke" to "şalke",
            "Chicago" to "şikago", "St Joseph" to "sent cozef", "Dr." to "doktor", "St." to "sankt", "St" to "sent", "D." to "dom",
        ).sortedByDescending { it.first.length }

        /** Phrases that mean something else at the end of the text. */
        val notLast = setOf("St", "D.", "St.")
        val capitals = mapOf(
            "FC" to "fe ce", "FK" to "fe ke", "SK" to "se ke", "SFK" to "se fe ke", "UEFA" to "uefa", "NOAA" to "noa", "ICON" to "ikon",
            "GEM" to "gem", "CAPE" to "keyp", "CIN" to "sin", "CSKA" to "ceska", "ETO" to "eto", "UNA" to "una", "UTA" to "uta",
            "ADO" to "ado", "OFI" to "ofi", "NEC" to "nek", "PEC" to "pek", "DAC" to "dats", "MOL" to "mol", "JYSK" to "yusk",
            "GAIS" to "gais", "II" to "iki", "III" to "üç", "ENSO" to "enso",
        )

        /** Names whose first letter is a foreign I (dotted), not the Turkish ı. */
        val foreign = listOf("istra", "ivan", "ibrox", "iduna", "ion", "iraklis", "idrottsparken", "illovszky", "imps", "innsbruck")

        /** Longest first. */
        val units = listOf(
            "°C/km" to "derece bölü kilometre", "°C" to "derece", "°" to "derece", "mm" to "milimetre", "cm" to "santimetre",
            "km" to "kilometre", "m" to "metre", "K" to "kelvin",
        )
        val hourly = listOf("km/saat", "km/sa")
        val perUnits = listOf(
            "km/saat" to "kilometre bölü saat", "km/sa" to "kilometre bölü saat", "kilometre/saat" to "kilometre bölü saat",
            "metre/saniye" to "metre bölü saniye",
        )

        /** Words written out from a sign: their suffix joins them ("°C'de" → "derecede"), a name keeps its apostrophe. */
        val glued = setOf(
            "hektopaskal", "kilogram", "saniye", "derece", "metre", "kilometre", "milimetre", "santimetre", "kelvin", "sıfır", "delta",
        )
        val folds = mapOf(
            'â' to "a", 'î' to "i", 'û' to "u", 'ø' to "ö", 'ő' to "ö", 'œ' to "ö", 'ű' to "ü", 'ä' to "e", 'æ' to "e", 'å' to "o",
            'š' to "ş", 'ș' to "ş", 'ś' to "s", 'č' to "ç", 'ć' to "ç", 'ž' to "j", 'ż' to "j", 'ź' to "z", 'ñ' to "ny", 'ț' to "ts",
            'ţ' to "ts", 'ł' to "l", 'đ' to "c", 'ð' to "d", 'þ' to "t", 'ß' to "ss", 'ə' to "e", 'ħ' to "h", 'ŋ' to "n", 'w' to "v", 'q' to "k",
            'x' to "ks",
        )
        val clean = mapOf(
            '’' to '\'', '‘' to '\'', 'ʼ' to '\'', '´' to '\'', '`' to '\'', '“' to '"', '”' to '"', '„' to '"', '«' to '"', '»' to '"',
            '–' to '-', '—' to '-', '−' to '-', '…' to '.', '\u00a0' to ' ', '\t' to ' ', '\n' to ' ', '\r' to ' ',
        )
        const val VOWELS = "aeıioöuü"
        const val TIMES = "çarpı"

        fun isDigit(ch: Char) = ch in '0'..'9'
        fun isCapital(ch: Char) = ch.category == CharCategory.UPPERCASE_LETTER
        fun isSmall(ch: Char) = ch.category == CharCategory.LOWERCASE_LETTER
        fun isAlnum(ch: Char) = isDigit(ch) || ch.isLetter()

        fun low(ch: Char): Char = when (ch) { 'İ' -> 'i'; 'I' -> 'ı'; else -> plainLow(ch) }

        /** Lower case without the Turkish i/ı rule. */
        fun plainLow(ch: Char): Char = ch.lowercase().first()

        /** One letter in the voice's alphabet; "" when it has no counterpart there. */
        fun fold(letter: Char): String {
            val s = low(letter)
            if (s in "çğıöşü" || s in 'a'..'z' && s !in "wqx") return s.toString()
            folds[s]?.let { return it }
            return Normalizer.normalize(s.toString(), Normalizer.Form.NFKD).filter { it in 'a'..'z' }
                .map { folds[it] ?: it.toString() }.joinToString("")
        }

        fun glue(word: String, suffix: String): String = when {
            suffix.isEmpty() -> word
            word.endsWith("dört") && suffix[0] in VOWELS -> word.dropLast(1) + "d" + suffix
            else -> word + suffix
        }

        /** One run of letters as spoken words. [alone]: no suffix follows. */
        fun word(w: String, alone: Boolean): String {
            capitals[w]?.let { return it }
            if (w.all(::isCapital)) {
                if (w.length == 1) {
                    val letter = when (w) { "I" -> "ı"; "Q" -> "q"; "W" -> "w"; "X" -> "x"; else -> fold(w[0]) }
                    return letter.singleOrNull()?.let { names[it] } ?: fold(w[0])
                }
                if (w.length <= 5) {
                    val base = w.map { capital ->
                        val s = if (capital == 'I') 'i' else low(capital)
                        if (s in "wqx") s else fold(s).firstOrNull() ?: 'x'
                    }
                    val v = base.map { it in VOWELS }
                    var run = 0
                    var longest = 0
                    for (isVowel in v) { run = if (isVowel) 0 else run + 1; longest = maxOf(longest, run) }
                    if (w.length <= 3 || v.none { it } || !(v[0] || v[1]) || longest >= 3) {
                        return base.joinToString(" ") { names[it] ?: it.toString() }
                    }
                }
            }
            if (alone && w.length == 1 && low(w[0]) !in VOWELS) names[low(w[0])]?.let { return it }
            val out = StringBuilder()
            for ((i, s) in w.withIndex()) {
                if (s != 'I') { out.append(fold(s)); continue }
                // A capital I is Turkish ı ("ISPARTA"), except inside a mixed word ("TransINVEST") or at the start of a foreign name.
                val next = Normalizer.normalize(w.substring(i + 1), Normalizer.Form.NFD).map(::low).firstOrNull { it in VOWELS }
                val inner = i > 0 && w.any(::isSmall)
                val small = w.map(::plainLow).joinToString("")
                val start = i == 0 && (next != null && next in "eiöü" && !(w.length > 1 && isCapital(w[1])) || foreign.any(small::startsWith))
                out.append(if (inner || start) 'i' else 'ı')
            }
            return out.toString()
        }
    }
}
