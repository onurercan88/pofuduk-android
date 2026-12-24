package com.pofuduk.core.conversation

import com.pofuduk.core.data.TurkishProvinces

/**
 * Deterministic Turkish weather-question parser (no LLM). Keyword based on normalized text
 * ("ı→i, ş→s, ğ→g, ü→u, ö→o, ç→c", apostrophes removed).
 */
class WeatherQueryParser {
    fun parse(text: String): WeatherIntent {
        val normalized = TurkishProvinces.normalize(text).replace("'", "").replace("’", "")
        val tokens = normalized.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        val joined = " " + tokens.joinToString(" ") + " "
        fun has(phrases: Array<String>): Boolean = phrases.any { joined.contains(" $it") }

        val date = parseDate(tokens, ::has)
        val dayPart = parseDayPart(tokens, ::has)
        val (province, city, cityPositions) = parseLocation(tokens)
        // "Yıldırım" and "Şimşek" named as a place, not as lightning ("Bursa Yıldırım hava durumu").
        val stormNames = stormWordNames(tokens)
        // A city's name is not a word of the question ("Montreal" is not about a "mont").
        val words = tokens.filterIndexed { i, _ -> i !in cityPositions && i !in stormNames }
        val wording = " " + words.joinToString(" ") + " "
        fun asks(phrases: Array<String>): Boolean = phrases.any { wording.contains(" $it") }
        val (topic, hasTopic) = resolveTopic(words, date, ::asks, namesCity = city != null)
        // A name no offline list knows, but that is written like a place ("Kadıköy'de hava nasıl?").
        val mention = if (province == null && city == null) {
            placeMention(text, topic, stormNames.map { tokens[it] }.toSet())
        } else {
            null
        }
        val followUpMarker = tokens.firstOrNull()?.let { it in listOf("peki", "ya", "o", "bir", "ayrica") } ?: false
        // A name that is only a guess may turn out to be no place at all: it does not end a follow-up.
        val namesPlace = province != null || city != null || mention?.isGuess == false
        val isFollowUp = followUpMarker || (date == null && !namesPlace)
        return WeatherIntent(
            topic, date, dayPart, province, isFollowUp, hasTopic, namedPlace = city?.place, placeMention = mention?.name,
            placeMentionIsGuess = mention?.isGuess ?: false, asksWhen = has(arrayOf("ne zaman", "ne vakit")),
        )
    }

    /** DestinationResolver (offline part): the destination province named in free text, if any. */
    fun province(text: String): TurkishProvinces.Province? = parse(text).province

    // Recognition

    /**
     * The topic, and whether the question named one. Nothing matched and nothing else is left over: it is a bare
     * "Peki akşam?" (an overview unless the conversation says otherwise). Something is left over: not understood.
     */
    internal fun resolveTopic(
        tokens: List<String>, date: DateReference?, has: (Array<String>) -> Boolean, namesCity: Boolean = false,
    ): Pair<WeatherTopic, Boolean> {
        parseTopic(date, has)?.let { return it to true }
        if (tokens.any { it in weatherWords }) return WeatherTopic.OVERVIEW to true
        if (has(arrayOf("merhaba", "meraba", "selam", "gunaydin", "iyi aksamlar", "iyi gunler", "iyi geceler", "hos geldin"))) {
            return WeatherTopic.GREETING to true
        }
        if (has(arrayOf("tesekkur", "sag ol", "sagol", "eyvallah", "saol"))) return WeatherTopic.THANKS to true
        // "Peki Londra?" or "Londra?": the city's words are already taken out.
        val bare = (tokens.isNotEmpty() || namesCity) && tokens.all(::isStructural)
        return if (bare) WeatherTopic.OVERVIEW to false else WeatherTopic.UNKNOWN to true
    }

    internal fun isStructural(token: String): Boolean {
        if (token in structureWords || token.firstOrNull()?.isDigit() == true || month(token) != null) return true
        if (weekdayNames.any { token.startsWith(it) }) return true
        return isProvinceToken(token)
    }

    /** A province's name with a case ending or none ("bursa", "bursada"). */
    private fun isProvinceToken(token: String): Boolean = TurkishProvinces.all.any { province ->
        val name = TurkishProvinces.normalize(province.name)
        token.startsWith(name) && token.substring(name.length) in caseSuffixes
    }

    private fun isDayWord(token: String): Boolean {
        val joined = " $token "
        fun has(phrases: Array<String>) = phrases.any { joined.contains(" $it") }
        return parseDate(listOf(token), ::has) != null || parseDayPart(listOf(token), ::has) != null
    }

    /**
     * "Yıldırım" and "Şimşek" are lightning, but also a district of Bursa and a surname. The word after the name (past a
     * day, "için" or a province) decides: lightning asked about ("var mı", "düşer mi", "riski") keeps it a storm
     * question; "hava", "ilçesi" or "Mahallesi" make it a place, as does "hava durumu" before it. Right beside a bare
     * province name ("Bursa Yıldırım yarın kaç derece") it is a place when the rest of the question asks about the
     * weather or any other topic. "Bursa'da yıldırım var mı?" (the province's own ending says where it falls) and
     * "Yıldırım düşer mi?" stay lightning questions. Returns the positions of the words read as names.
     */
    internal fun stormWordNames(tokens: List<String>): Set<Int> {
        val asksWeather = tokens.any { it in weatherWords }
        val positions = mutableSetOf<Int>()
        for ((index, token) in tokens.withIndex()) {
            if (token != "yildirim" && token != "simsek") continue
            var follow = index + 1
            while (follow < tokens.size &&
                (isProvinceToken(tokens[follow]) || tokens[follow] in fillerBeforeFollower || isDayWord(tokens[follow]))
            ) {
                follow++
            }
            val next = tokens.getOrNull(follow)
            if (next != null && (next in lightningFollowerWords || lightningFollowerPrefixes.any { next.startsWith(it) })) continue
            if (next != null && (next in weatherWords || placeFollowerPrefixes.any { next.startsWith(it) })) {
                positions += index
                continue
            }
            val before = tokens.getOrNull(index - 1)
            if (before != null && (before in weatherWords || before == "durumu")) {
                positions += index
                continue
            }
            // Any other topic named ("Yıldırım kaç derece", "Bursa Yıldırım rüzgâr var mı") says it is a look-up.
            val rest = tokens.filterIndexed { i, _ -> i != index }
            val wording = " " + rest.joinToString(" ") + " "
            fun has(phrases: Array<String>) = phrases.any { wording.contains(" $it") }
            val besideProvince = before in bareProvinceNames || tokens.getOrNull(index + 1) in bareProvinceNames
            if (parseTopic(null, ::has) != null || (besideProvince && (asksWeather || next == "nasil"))) positions += index
        }
        return positions
    }

    // Date

    internal fun parseDate(tokens: List<String>, has: (Array<String>) -> Boolean): DateReference? {
        // A date wins over any other word: "26 Aralık Salı akşamı" is the 26th, whatever day of the week that is.
        parseCalendarDay(tokens)?.let { return it }
        if (has(arrayOf("yarindan sonra", "obur gun", "ertesi gun"))) return DateReference.InDays(2)
        if (has(arrayOf("hafta sonu", "haftasonu", "hafta sonunda", "haftasonunda"))) return DateReference.Weekend
        if (has(arrayOf("yarin"))) return DateReference.Tomorrow
        if (has(arrayOf("bugun", "bu aksam", "bu sabah", "bu gece", "simdi", "su an", "bu ogle"))) return DateReference.Today
        // Longest match first so "pazartesi" isn't read as "pazar", "cumartesi" not as "cuma".
        val weekdays = weekdayNames.mapIndexed { index, name -> name to index + 1 }.sortedByDescending { it.first.length }
        for (token in tokens) {
            for ((name, day) in weekdays) if (token.startsWith(name)) return DateReference.Weekday(day)
        }
        val i = tokens.indexOfFirst { it == "gun" || it.startsWith("gun") }
        if (i > 0) {
            val n = tokens[i - 1].toIntOrNull()
            if (n != null && n in 1..14 && tokens.any { it.startsWith("sonra") }) return DateReference.InDays(n)
        }
        return null
    }

    // Calendar date

    private data class Month(val number: Int, val ofTheMonth: Boolean)

    /** The month a token names (1…12), and whether it reads "of the month" ("aralığın"). */
    private fun month(token: String): Month? {
        for ((index, stem) in monthStems.withIndex()) {
            val suffix = when {
                token.startsWith(stem) -> token.substring(stem.length)
                // "ocağın", "aralığın": the k softens only before a vowel.
                stem.endsWith("k") && token.startsWith(stem.dropLast(1) + "g") ->
                    token.substring(stem.length).takeIf { it.isNotEmpty() && it.first() in "aeiu" }
                else -> null
            }
            if (suffix != null && suffix in monthSuffixes) return Month(index + 1, suffix == "in" || suffix == "un")
        }
        return null
    }

    /** The day number a token starts with, and whether it carries an ending ("26sinda"). */
    private fun dayNumber(token: String): Pair<Int, Boolean>? {
        val digits = token.takeWhile { it.isDigit() }
        val ending = token.substring(digits.length)
        val day = digits.toIntOrNull() ?: return null
        if (day !in 1..31 || ending !in dayEndings) return null
        return day to ending.isNotEmpty()
    }

    /** "26 Aralık", "Aralığın 26'sında", "ayın 3'ünde". */
    private fun parseCalendarDay(tokens: List<String>): DateReference? {
        for ((previous, token) in tokens.zipWithNext()) {
            val named = month(token)
            val before = dayNumber(previous)
            if (named != null && before != null && before.first <= monthLengths[named.number - 1]) {
                return DateReference.CalendarDay(named.number, before.first)
            }
            val (day, suffixed) = dayNumber(token) ?: continue
            if (previous == "ayin" && suffixed) return DateReference.CalendarDay(null, day)
            val month = month(previous) ?: continue
            if ((month.ofTheMonth || suffixed) && day <= monthLengths[month.number - 1]) {
                return DateReference.CalendarDay(month.number, day)
            }
        }
        return null
    }

    // Time of day

    internal fun parseDayPart(tokens: List<String>, has: (Array<String>) -> Boolean): DayPart? {
        parseHour(tokens, morning = has(arrayOf("sabah")), night = has(arrayOf("gece")))?.let { return DayPart.Hour(it) }
        if (has(arrayOf("ogleden sonra"))) return DayPart.Afternoon
        if (has(arrayOf("ogle", "oglen"))) return DayPart.Noon
        if (has(arrayOf("sabah"))) return DayPart.Morning
        if (has(arrayOf("aksam"))) return DayPart.Evening
        if (has(arrayOf("gece"))) return DayPart.Night
        return null
    }

    /** "saat 17", "17.00", "17:30", "saat 5te" (1–6 without "sabah"/"gece" means afternoon). */
    private fun parseHour(tokens: List<String>, morning: Boolean, night: Boolean): Int? {
        for ((i, token) in tokens.withIndex()) {
            val digits = token.takeWhile { it.isDigit() }
            val value = digits.toIntOrNull() ?: continue
            if (value !in 0..24) continue
            val afterSaat = i > 0 && tokens[i - 1] == "saat"
            val clockStyle = i + 1 < tokens.size && tokens[i + 1] in listOf("00", "30", "15", "45")
            if (!afterSaat && !clockStyle) continue
            if (value in 1..6 && !morning && !night) return value + 12
            return value % 24
        }
        return null
    }

    // Topic

    /** null: the question names no topic. */
    private fun parseTopic(date: DateReference?, has: (Array<String>) -> Boolean): WeatherTopic? {
        // Explicit phrases only: "Önümüzdeki günlerde yağmur var mı?" is still a rain question.
        if (has(arrayOf("detayli hava analiz", "detayli analiz", "uzun vadeli", "uzun vade", "onumuzdeki gunlerde hava"))) {
            return WeatherTopic.LONG_RANGE
        }
        // Hail and thunder: told apart below. For the questions that pass them by, they are rain.
        // "yildirim"/"simsek" as whole words only: "Yıldırım'da" is a district of Bursa, "Şimşek'te" a surname.
        val stormWords = has(arrayOf("dolu ", "simsek ", "simsekler", "yildirim ", "yildirimlar", "gok gurult", "gok gurl"))
        val rainWords = stormWords ||
            has(arrayOf("yagmur", "yagis", "yagacak", "yagar", "islan", "saganak", "kar ", "kar yag"))
        val rainEnds = has(arrayOf("duracak", "dinecek", "biter", "bitecek", "kesilecek", "durur", "dinmesi", "sona erecek", "sona erer"))
        val clothing = arrayOf(
            "giy", "kiyafet", "mont", "ceket", "kazak", "sweatshirt", "hirka", "mont yeter", "usur", "usuyec", "bunalt", "terle",
        )
        val clothingWords = has(clothing)
        val goingOut = has(
            arrayOf(
                "disari", "cikabilir", "yuruyus", "piknik", "piknig", "kosuya", "kosu yap", "kosmak", "bisiklet", "spor ",
                "gezmek", "gezi", "kamp ", "kampa ", "mangal", "denize", "sahil", "bahce",
            ),
        )
        // Sun and clear sky ("Ne zaman güneşli günler olacak?"), first of all: "yağmursuz" would be taken for rain.
        // Not when it asks about rain, going out, what to wear, an umbrella, or sunrise and sunset.
        if (!rainEnds && !clothingWords && !goingOut && (!rainWords || has(arrayOf("yagmursuz"))) &&
            !has(arrayOf("semsiye", "krem", "kacta", "saat kac", "dogacak", "batacak", "dogar", "batar", "dogum", "batim")) &&
            has(sunnyPhrases)
        ) {
            return WeatherTopic.SUNNY
        }
        // "kar" as a whole word: not kara, karar, karışık. Another kind of rain named too: a rain question.
        val snowFocus = has(arrayOf("kar ", "karli ", "karlar ")) &&
            !has(arrayOf("yagmur", "saganak", "islan")) && !stormWords
        // How long a storm lasts ("Gök gürültüsü ne zaman geçecek?") is the rain's ending too.
        val stormEnds = stormWords &&
            has(arrayOf("gececek", "gecer", "gecmesi", "surecek", "surer", "surmesi", "bitmesi", "devam"))
        // Going out is asked in so many words; "dışarıda" or "bahçede" only say where it falls.
        val stormGoingOut = has(
            arrayOf(
                "disari cik", "cikabilir", "yuruyus", "piknik", "piknig", "kosuya", "kosu yap", "kosmak", "bisiklet", "spor ",
                "gezmek", "gezi", "kamp ", "kampa ", "mangal", "denize", "sahil",
            ),
        )
        // Hail or thunder named alone ("Dolu ne zaman yağacak?"): a question of its own, not the rain's. Named with rain
        // or snow ("Dolu ya da kar yağacak mı?") it asks about precipitation in general. Going out, clothes and the
        // umbrella are still those questions; how long it lasts is the rain's ending.
        val stormFocus = stormWords && !rainEnds && !stormEnds && !clothingWords && !stormGoingOut &&
            !has(arrayOf("semsiye")) &&
            !has(arrayOf("yagmur", "yagis ", "saganak", "islan", "kar ", "kar yag", "karli ", "karlar "))
        if (stormFocus) return if (has(arrayOf("dolu "))) WeatherTopic.HAIL else WeatherTopic.THUNDER
        if (rainWords && !(snowFocus && !rainEnds) &&
            (rainEnds || stormEnds || has(arrayOf("kacta", "ne zaman", "saat kac", "ne vakit", "baslayacak", "baslar")))
        ) {
            return WeatherTopic.RAIN_TIMING
        }
        if (has(arrayOf("semsiye"))) return WeatherTopic.UMBRELLA
        // Laundry and the car wash are rain questions.
        if (has(arrayOf("camasir", "araba yika", "arabami yika", "oto yika"))) return WeatherTopic.RAIN
        if (clothingWords) return WeatherTopic.CLOTHING
        val sun = arrayOf(
            "gun dogumu", "gun batimi", "gundogumu", "gunbatimi", "gunes dogacak", "gunes batacak", "gunes dogar", "gunes batar",
            "gunes ne zaman", "gunes kacta", "kararir", "kararacak",
        )
        if (has(sun)) return WeatherTopic.SUN
        if (has(arrayOf("gunes kremi", "krem", "uv"))) return WeatherTopic.UV
        if (goingOut) return WeatherTopic.GOING_OUT
        if (snowFocus) return WeatherTopic.SNOW
        if (rainWords) return WeatherTopic.RAIN
        if (has(arrayOf("ruzgar", "firtina", "esinti"))) return WeatherTopic.WIND
        if (has(arrayOf("sis var", "sisli", "sis olacak", "sis ola", "sis mi"))) return WeatherTopic.FOG
        if (has(arrayOf("hissedil", "hissedecek", "hissettir", "hissi"))) return WeatherTopic.FEELS_LIKE
        if (has(arrayOf("nem"))) return WeatherTopic.HUMIDITY
        if (has(arrayOf("derece", "sicaklik", "soguk", "sicak", "serin", "isi"))) return WeatherTopic.TEMPERATURE
        if (has(arrayOf("gidece", "gidiyor", "gitmek", "gitcem", "yolcu", "yola cik", "seyahat", "tatil", "ziyaret"))) {
            return WeatherTopic.TRAVEL
        }
        // Last, so a question about rain this week stays a rain question. Pressure is only in that report.
        val longRange = arrayOf(
            "bu hafta", "haftalik", "hafta boyunca", "onumuzdeki hafta", "haftaya", "gelecek hafta", "onumuzdeki gunler", "basinc",
        )
        if (date != DateReference.Weekend && has(longRange)) return WeatherTopic.LONG_RANGE
        return null
    }

    companion object {
        val caseSuffixes = setOf(
            "", "da", "de", "ta", "te", "a", "e", "ya", "ye", "dan", "den", "tan", "ten", "nin", "in", "un", "nun", "daki", "deki",
        )
        val dativeSuffixes = setOf("a", "e", "ya", "ye")

        /** Words that only say *when*, *where* or that it is a question; they carry no topic of their own. */
        private val structureWords = setOf(
            "peki", "ya", "ayrica", "bir", "o", "bu", "su", "an", "ve", "ne", "nasil", "olacak", "olur", "mi", "mu", "var", "yok",
            "kac", "icin", "de", "da", "te", "ta", "saat", "yarin", "yarindan", "bugun", "simdi", "aksam", "sabah", "gece", "ogle",
            "oglen", "ogleden", "sonra", "obur", "gun", "gunu", "gunler", "ertesi", "hafta", "sonu", "sonunda", "haftasonu",
            "haftasonunda", "ayin", "aksami", "sabahi", "gecesi",
        )

        /** "hava" in any case form: a question about "hava" is a weather question. Exact words, so "havale" is not one. */
        internal val weatherWords = setOf(
            "hava", "havalar", "havasi", "havanin", "havada", "havayi", "havaya", "havalarin", "havadan",
        )

        /** What follows lightning asked about ("yıldırım var mı", "düşer", "çakacak", "riski"): the start of the word, or the whole word. */
        private val lightningFollowerPrefixes = listOf(
            "var", "yok", "ol", "dus", "cak", "gorun", "risk", "uyari", "tehlike", "gelir", "geliyor", "vur",
        )
        private val lightningFollowerWords = setOf("mi", "mu", "ne", "nerede", "neden", "nicin")

        /** What a place called Yıldırım is followed by ("Yıldırım Mahallesi", "Yıldırım ilçesi", "Yıldırım Beyazıt"). */
        private val placeFollowerPrefixes = listOf("ilce", "mahalle", "semt", "beyazit", "bayezid")

        /** Little words between the name and what follows it ("Yıldırım için hava", "Yıldırım bu akşam hava nasıl"). */
        private val fillerBeforeFollower = setOf("icin", "bu", "su", "an")
        private val bareProvinceNames: Set<String> by lazy { TurkishProvinces.all.map { TurkishProvinces.normalize(it.name) }.toSet() }

        /** Ways of asking about sun, clear sky and dry weather (normalized). Each is the start of a word or phrase. */
        private val sunnyPhrases = arrayOf(
            "gunesli", "gunes acacak", "gunes acar", "gunes cikacak", "gunes cikar", "gunes gorunecek", "gunes gorunur",
            "gunes ne zaman ac", "gunes ne zaman cik", "gunes ne zaman gorun", "hava acil", "hava ne zaman acil",
            "havalar ne zaman acil", "hava acik", "bulutsuz", "yagmursuz", "hava guzel", "hava ne zaman guzel",
            "havalar ne zaman guzel", "hava duzel", "hava ne zaman duzel", "havalar ne zaman duzel", "guzel gunler ne zaman",
            "ne zaman guzel gun",
        )

        /** Index + 1 is the Foundation weekday (1 = Sunday). */
        private val weekdayNames = listOf("pazar", "pazartesi", "sali", "carsamba", "persembe", "cuma", "cumartesi")

        private val monthStems = listOf(
            "ocak", "subat", "mart", "nisan", "mayis", "haziran", "temmuz", "agustos", "eylul", "ekim", "kasim", "aralik",
        )
        private val monthLengths = listOf(31, 29, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)

        /** Case endings of a month name. Exact endings, so "aralıklı yağış" and "saat 12 aralığında" are not dates. */
        private val monthSuffixes =
            setOf("", "ta", "te", "da", "de", "a", "e", "ya", "ye", "i", "u", "in", "un", "taki", "teki", "daki", "deki")

        /** "3'ü", "26'sında", "9'unda" (apostrophes are already gone). */
        private val dayEndings = setOf(
            "", "i", "u", "si", "su", "inda", "inde", "unda", "unde", "sinda", "sinde", "sunda", "sunde", "ine", "ina",
            "une", "una", "sine", "sina", "sune", "suna",
        )
    }
}
