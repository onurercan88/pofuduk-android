package com.pofuduk.core.clip

import com.pofuduk.core.util.TurkishLocale
import java.text.Normalizer

// Port of the iOS `ClipName.swift`.

/**
 * A name in a clip: whom Pofuduk greets, or who sends his regards. The only words of a clip that a user writes, so they can be nothing
 * but a name: a few letters and no swear word. Only [check] makes one. Never saved and never sent anywhere.
 */
@JvmInline
value class ClipName private constructor(/** "Ayşe Nur" */ val text: String) {
    /** [message] stands beside the field. */
    enum class Refusal(val message: String) {
        LETTERS("İsimde yalnızca harf olabilir."),
        TOO_SHORT("En az iki harf yazar mısın?"),
        TOO_LONG("Bu isim bana uzun geldi, kısaltır mısın?"),
        UNFIT("Bunu söyleyemem, başka bir isim yazar mısın?"),
    }

    /** Both null: nothing was typed. */
    data class Check(val name: ClipName? = null, val refusal: Refusal? = null)

    companion object {
        internal const val MOST_WORDS = 3
        internal const val MOST_LETTERS = 24
        internal const val FEWEST_LETTERS = 2

        fun check(typed: String): Check {
            if (typed.length > 200) return Check(refusal = Refusal.TOO_LONG)
            val words = tidied(typed) ?: return Check(refusal = Refusal.LETTERS)
            if (words.isEmpty()) return Check()
            val text = words.joinToString(" ")
            return when {
                text.count { !isMark(it) && it != ' ' } < FEWEST_LETTERS -> Check(refusal = Refusal.TOO_SHORT)
                words.size > MOST_WORDS || text.length > MOST_LETTERS -> Check(refusal = Refusal.TOO_LONG)
                isUnfit(text) -> Check(refusal = Refusal.UNFIT)
                else -> Check(name = ClipName(text))
            }
        }

        // Spaces and capitals

        private fun isMark(char: Char) = char == '\'' || char == '-'

        /** null when something else than Latin letters, spaces, hyphens and apostrophes is in it. */
        private fun tidied(typed: String): List<String>? {
            val clean = StringBuilder()
            for (char in Normalizer.normalize(typed, Normalizer.Form.NFC)) {
                when (char) {
                    '\'', '’', '‘', 'ʼ', '`', '´' -> clean.append('\'')
                    '-', '‐', '‑', '–', '—', '−' -> clean.append('-')
                    else -> when (char.category) {
                        CharCategory.FORMAT -> Unit // cannot be seen
                        CharCategory.SPACE_SEPARATOR, CharCategory.CONTROL -> clean.append(' ')
                        else -> clean.append(if (plain(char) == null) return null else char)
                    }
                }
            }
            val words = clean.split(' ').map(::cased).filter { it.isNotEmpty() }
            // "Ayşe ve Ali", though the keyboard begins every word with a capital.
            return words.mapIndexed { i, word -> fold(word).takeIf { i > 0 && (it == "ve" || it == "ile") } ?: word }
        }

        /** "ışıl" → "Işıl", "AYŞE'NİN" → "Ayşe'nin", "o'neill" → "O'Neill". A mark that is not between two letters goes. */
        private fun cased(word: String): String {
            val out = StringBuilder()
            var from = 0
            var before = 0
            while (from < word.length) {
                if (isMark(word[from])) {
                    from++
                    continue
                }
                val part = word.substring(from).takeWhile { !isMark(it) }
                val mark = if (before > 0) word[from - 1] else null
                if (mark != null) out.append(mark)
                out.append(if (mark == '\'' && before > 1) part.lowercase(TurkishLocale) else capitalized(part))
                before = part.length
                from += part.length
            }
            return out.toString()
        }

        private fun capitalized(part: String): String {
            val first = part.take(1)
            val rest = part.drop(1)
            val isMixed = first != first.lowercase(TurkishLocale) && rest != rest.uppercase(TurkishLocale) // "McDonald"
            val capital = first.uppercase(TurkishLocale)
            val made = if (isMixed) part else (if (capital.length == 1) capital else first) + rest.lowercase(TurkishLocale) // "ß"
            return if (made.startsWith("I")) dotted[fold(made)] ?: made else made
        }

        private fun list(words: String): List<String> = words.split(Regex("\\s+")).filter { it.isNotEmpty() }

        // Swear words

        private val special = mapOf(
            "ı" to "i", "ø" to "o", "đ" to "d", "ð" to "d", "þ" to "t", "ß" to "ss", "æ" to "ae", "œ" to "oe", "ł" to "l", "ħ" to "h", "ŋ" to "n", "ə" to "e",
        )

        /** The letter a-z behind a Latin one; null for everything else. */
        private fun plain(char: Char): String? {
            val small = char.toString().lowercase(TurkishLocale)
            special[small]?.let { return it }
            val parts = Normalizer.normalize(small, Normalizer.Form.NFD)
            return parts.take(1).takeIf { it.isNotEmpty() && it[0] in 'a'..'z' && parts.drop(1).all { mark -> mark.category == CharCategory.NON_SPACING_MARK } }
        }

        /** Small letters a-z: "Çağrı" → "cagri". */
        internal fun fold(text: String): String = text.map { plain(it).orEmpty() }.joinToString("")

        /** A keyboard in another language begins these with a capital I, which is the ı of "Işıl". */
        private val dotted = list(
            """
            İbo İbrahim İclal İdil İdris İffet İhsan İkbal İkra İlayda İlda İlhami İlhan İlkay İlke İlker İlkin İlknur İlyas İmge İmran
            İnan İnayet İnci İpek İrem İrfan İsa İsfendiyar İshak İskender İslam İsmail İsmet İzzet
            """,
        ).associateBy(::fold)

        // The lists are the same as in the iOS app: small letters a-z, and no letter twice in a row ("siiik" is "sik").

        /** Words that nobody may be called. */
        private val bare = list(
            """
            am ami amin amina amini amq amck amci amli aminakoy aminakor aminakorum aminakoyum aminakoyam mk aq mq
            anan anani ananin anana ananizi ananizin anasini anasinin anasina bacini bacina avradini ebeni ebenin sulaleni sulalesini ecdadini
            skm sktm skrm skrim sktr siktr oc oclar cuk cuku cukum cukumu dol sokuk sic sicti sictin sicmik ibnetor pezo
            kasar kasarlar kasarli kasarsin kasarim kancik kanciklar kanciksin kancigin kancigim nonos pis pedofil subyanci veledi
            domal yala yalat yalarim atirik bosal otuzbir otuzbirci yobaz yalaka dolandirici zibidi ucube cenabet gavur sisko kiro kro
            zenci cingen cingene ebleh denyo it itler itsin itin mal malsin inek ineksin ayi ayilar ayisin maymun maymunsun sigir dingil
            herif teki gebertirim defol kahrol belani
            katil katiler katilsin hain haini alah tanri seytan iblis azrail olum pk pkli ypg kck feto fetocu isid deas daes nazi
            vajina vagina seks seksi sex sexy porn dildo orgazm orgasm
            fuk fuku fukyu fukyou fukof fuker fuking faku fakyu fakyou fakof fackyou fck fckyou fcuk fvck stfu wtf
            arse shit shits shity shithead shitface bulshit biatch cunt cunts cock cocks cockhead cocksucker dickhead dickface dicksucker mydick bigdick
            suck sucks sucker blowjob handjob whore whores slut sluts sluty bastard bastards fagot fagots fag fags retard retards retarded
            idiot idiots moron morons stupid dumb dumbas jackas wanker twat tits prick loser mofo rapist pedo pedophile satan jerk homo lesbo lezbo
            scum arschloch hurensohn scheise fotze wichser schlampe
            """,
        ).toSet()

        /** The same, but only with their double letter: "As", "Niger" and "Bob" are names. */
        private val doubled = list(
            """
            ass asses asshole assholes sikko yarra yarram yarrami yarramin sittir sittirgit dallama dallamalar mallar pissin piss
            sillik silliklar silligin silliksin nigger niggers nigga niggas boobs
            """,
        ).associateBy(::squeezed)

        /** What is done to somebody's "am". */
        private val verbs = list(
            """
            koyim koyiyim koyayim koyacam koyacagim koyarim koydu koydum koyduk kodu kodum koduk goyim goyiyim goyayim goyarim goydu goydum goyduk
            godum goduk sokim sokiyim sokayim sokarim soktum soktuk cakayim cakarim sicayim sicarim sicam sictim koyum koycam koyucam sokam sokucam
            """,
        )

        /** Words that nobody may be called with an [ending] or a [second] word either: "piçler", "yarrağım", "kahpeoğlu". */
        private val roots = (
            verbs + verbs.map { "amina$it" } + list(
                """
                sik sikelim skim skerim zikeyim zikerim ziktir got gotlek pic bok kic yarak tasak dasak dalyarak penis
                orospu orosbu oruspu orusbu urospu urosbu oropsu orspu orosp ibne ibine ipne gavat gavad kavat godos pust
                pezevenk pezeveng pezevek kahpe kahbe kaltak surtuk fahise kevase yavsak yosma sirfinti asufte
                salak aptal gerizekali gerzek dangalak ahmak embesil budala andaval hiyar manyak lavuk mankafa avanak enayi keriz dumbuk
                durzu deyus sapik tecavuz porno pislik osuruk igrenc hoduk kopek esek okuz domuz hayvan geber
                serefsiz haysiyetsiz cibiliyetsiz namusuz karaktersiz onursuz ahlaksiz edepsiz terbiyesiz soysuz zekasiz beyinsiz kafasiz akilsiz
                alahsiz kitapsiz dinsiz imansiz hirsiz terorist hitler
                """,
            )
            // "yarak", "yarağım"
            ).flatMap { if (it.length > 3 && it.endsWith("k")) listOf(it, it.dropLast(1) + "g") else listOf(it) }.toSet()

        /** Turkish endings, any number of them. */
        private val ending = Regex(
            list(
                """
                lar ler li lu lik luk lig lug siz suz ca ce cik cuk cig cug im um m in un imiz umuz miz muz iniz unuz i u e a yim yum ya ye
                si su sin sun siniz sunuz ni nu nin nun na ne da de dan den ta te tan ten nda nde dir dur tir tur gil os us
                """,
            ).joinToString("|", "^(?:", ")*$"),
        )

        /** "piçoğlu", "ibnenin evladı", "yarrakkafalı" */
        private val second = Regex("^(?:n?[iu]n)?(?:ogl|kafa|surat|kurus|cocu|evlad|dolu)")

        /** What such a word may begin with. */
        private val beginnings = list(
            """
            sikti siker sikey sikiy sikec sikic sikis siksin siksem siksen sikik sikim sikil sikme sikmi sikem sikek sikind sikdi sigtir sihtir sictir sictig
            hasikti hastir sktir sktig skeyi skiyi skice skik amcik amcig amcuk amsalak amk aminogl ananisi ananisk ananinam
            avrad avrat gotver gotogl gotele hiyaraga itogl esog esol eseogl kopogl ayiogl kerhane kerane genelev oldur
            fuck phuck motherf bitch pusy
            """,
        ).toSet()

        /** No name has these in it. */
        private val anywhere = list(
            """
            orospu orospo orospc orospic orosbu oruspu orusbu urospu urosbu oropsu orspu orspc
            siktir siktim siktig sikerim sikeyim sikecem sikicem sikiyim yarak yarag kahpe gavat salak aptal
            aminisik aminiski aminiskm aminako aminago aminake aminaso amnako amunako minakoyi minakoya minakodu minakoydu naziler fuck ashole bitch
            """,
        ).toSet() + roots.filter { it.length >= 6 }

        /** The same for short ones, only with their Turkish letters: "Alipiç", but not "Epic" or "Götürücü". */
        private val written = Regex("piç(?!ak)|puşt|göt[lv]|götü(?![a-lo-z])|amın[aı]|n[ıi]n am[ıi](?: |$)|dölü")

        /** Names, written with their own letters, that only look like one of these words. */
        private val names = setOf(
            "amina", "ami", "amin", "amini", "annan", "boka", "dol", "cuk", "çuk", "ćuk", "kasar", "kassar", "gotti", "nazı", "kiro", "sisko", "ayi",
        )

        /** No swear word is written like this, so none begins here: "Şıklar", "Bökeoğlu", "Öçal", "Kaancığım", "Gül Taş Aksu" (the whole word "taş"). */
        private val harmless = listOf("şık", "bök", "öç", "kaan", "taş ", "ayış", "ay ", "eşe ", "yara ")

        /** The first three letters of all these words, to be done with most names at once. */
        private val starts = (bare + doubled.keys + roots + beginnings + anywhere).map { it.take(3) }.toSet()

        private fun squeezed(word: String): String = word.filterIndexed { i, letter -> i == 0 || letter != word[i - 1] }

        /** The words are looked at as they are written ("aq") and as they sound ("siqtir"). */
        private fun isUnfit(text: String): Boolean {
            val small = text.lowercase(TurkishLocale)
            if (written.containsMatchIn(small)) return true
            val words = small.split(' ', '\'', '-')
            val folded = words.map(::fold)
            val heard = folded.map { it.replace("q", "k").replace("w", "v").replace("x", "ks") }
            return isUnfit(words, folded) || heard != folded && isUnfit(words, heard)
        }

        /** Each word by itself, and joined with those behind it: "s ik", "geri zekalı". */
        internal fun isUnfit(words: List<String>, spelled: List<String>): Boolean = words.indices.any { from ->
            val word = squeezed(spelled[from])
            if ((0..word.length - 4).any { i -> hasBeginning(word.drop(i)) { it in anywhere } }) return true
            // Of a name only what goes on in the next word: "Amina Koyuncu" is fine, "Amina Koydum" is not.
            val name = if (words[from] in names) word.length else 0
            var before = 0
            spelled.drop(from).runningReduce(String::plus).any { typed ->
                val run = squeezed(typed)
                isSwearWord(run, typed, name, before).also { before = run.length }
            } && harmless.none { "${words[from]} ".startsWith(it) }
        }

        /** The first [name] letters of [run] are a name; the first [before] ones stand before its last word. */
        private fun isSwearWord(run: String, typed: String, name: Int, before: Int): Boolean {
            if (run.length <= name) return false
            if (run in bare || doubled[run]?.zipWithNext { a, b -> a == b && "$a$b" in typed }?.any { it } == true) return true
            return hasBeginning(run) { head ->
                if (head.length <= name) return@hasBeginning false
                val rests = mutableListOf(run.drop(head.length))
                // "sikkafa": the last letter counts for both words.
                if (head.takeLast(1).repeat(2) in typed) rests += head.takeLast(1) + rests[0]
                head in beginnings || head in roots && rests.any { rest ->
                    // "Salakın" is no form of "salak", that is "salağın": "Sal Akın" is a name.
                    val isEnding = head.length > before && !(head.length > 3 && head.endsWith("k") && rest.take(1) in vowels)
                    second.containsMatchIn(rest) || isEnding && ending.matches(rest)
                }
            }
        }

        private val vowels = setOf("a", "e", "i", "u")

        private fun hasBeginning(run: String, isWord: (String) -> Boolean): Boolean =
            run.take(3) in starts && (2..run.length).any { isWord(run.take(it)) }
    }
}
