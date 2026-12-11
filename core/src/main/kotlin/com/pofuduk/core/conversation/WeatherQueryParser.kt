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
        val province = parseProvince(tokens)
        val (topic, hasTopic) = resolveTopic(tokens, date, ::has)
        val followUpMarker = tokens.firstOrNull()?.let { it in listOf("peki", "ya", "o", "bir", "ayrica") } ?: false
        val isFollowUp = followUpMarker || (date == null && province == null)
        return WeatherIntent(topic, date, dayPart, province, isFollowUp, hasTopic)
    }

    /** DestinationResolver (offline part): the destination province named in free text, if any. */
    fun province(text: String): TurkishProvinces.Province? = parse(text).province

    // Recognition

    /**
     * The topic, and whether the question named one. Nothing matched and nothing else is left over: it is a bare
     * "Peki akşam?" (an overview unless the conversation says otherwise). Something is left over: not understood.
     */
    private fun resolveTopic(
        tokens: List<String>, date: DateReference?, has: (Array<String>) -> Boolean,
    ): Pair<WeatherTopic, Boolean> {
        parseTopic(date, has)?.let { return it to true }
        if (tokens.any { it in weatherWords }) return WeatherTopic.OVERVIEW to true
        if (has(arrayOf("merhaba", "meraba", "selam", "gunaydin", "iyi aksamlar", "iyi gunler", "iyi geceler", "hos geldin"))) {
            return WeatherTopic.GREETING to true
        }
        if (has(arrayOf("tesekkur", "sag ol", "sagol", "eyvallah", "saol"))) return WeatherTopic.THANKS to true
        val bare = tokens.isNotEmpty() && tokens.all(::isStructural)
        return if (bare) WeatherTopic.OVERVIEW to false else WeatherTopic.UNKNOWN to true
    }

    private fun isStructural(token: String): Boolean {
        if (token in structureWords || token.firstOrNull()?.isDigit() == true || month(token) != null) return true
        if (weekdayNames.any { token.startsWith(it) }) return true
        return TurkishProvinces.all.any { province ->
            val name = TurkishProvinces.normalize(province.name)
            token.startsWith(name) && token.substring(name.length) in caseSuffixes
        }
    }

    // Date

    private fun parseDate(tokens: List<String>, has: (Array<String>) -> Boolean): DateReference? {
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

    private fun parseDayPart(tokens: List<String>, has: (Array<String>) -> Boolean): DayPart? {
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

    // Location

    private fun parseProvince(tokens: List<String>): TurkishProvinces.Province? {
        val matches = mutableListOf<Pair<TurkishProvinces.Province, String>>()
        for (token in tokens) {
            for (province in TurkishProvinces.all) {
                val name = TurkishProvinces.normalize(province.name)
                if (!token.startsWith(name)) continue
                val suffix = token.substring(name.length)
                if (suffix in caseSuffixes) matches += province to suffix
            }
        }
        // "İstanbul'dan Ankara'ya" → the destination (dative) wins; otherwise the last mentioned.
        return matches.lastOrNull { it.second in dativeSuffixes }?.first ?: matches.lastOrNull()?.first
    }

    // Topic

    /** null: the question names no topic. */
    private fun parseTopic(date: DateReference?, has: (Array<String>) -> Boolean): WeatherTopic? {
        // Explicit phrases only: "Önümüzdeki günlerde yağmur var mı?" is still a rain question.
        if (has(arrayOf("detayli hava analiz", "detayli analiz", "uzun vadeli", "uzun vade", "onumuzdeki gunlerde hava"))) {
            return WeatherTopic.LONG_RANGE
        }
        val rainWords = has(
            arrayOf(
                "yagmur", "yagis", "yagacak", "yagar", "islan", "saganak", "kar ", "kar yag", "dolu ", "simsek", "yildirim",
                "gok gurult",
            ),
        )
        val rainEnds = has(arrayOf("duracak", "dinecek", "biter", "bitecek", "kesilecek", "durur", "dinmesi", "sona erecek", "sona erer"))
        if (rainWords && (rainEnds || has(arrayOf("kacta", "ne zaman", "saat kac", "ne vakit", "baslayacak", "baslar")))) {
            return WeatherTopic.RAIN_TIMING
        }
        if (has(arrayOf("semsiye"))) return WeatherTopic.UMBRELLA
        // Laundry and the car wash are rain questions.
        if (has(arrayOf("camasir", "araba yika", "arabami yika", "oto yika"))) return WeatherTopic.RAIN
        val clothing = arrayOf(
            "giy", "kiyafet", "mont", "ceket", "kazak", "sweatshirt", "hirka", "mont yeter", "usur", "usuyec", "bunalt", "terle",
        )
        if (has(clothing)) return WeatherTopic.CLOTHING
        val sun = arrayOf(
            "gun dogumu", "gun batimi", "gundogumu", "gunbatimi", "gunes dogacak", "gunes batacak", "gunes dogar", "gunes batar",
            "gunes ne zaman", "gunes kacta", "kararir", "kararacak",
        )
        if (has(sun)) return WeatherTopic.SUN
        if (has(arrayOf("gunes kremi", "krem", "uv"))) return WeatherTopic.UV
        val goingOut = arrayOf(
            "disari", "cikabilir", "yuruyus", "piknik", "piknig", "kosuya", "kosu yap", "kosmak", "bisiklet", "spor ", "gezmek",
            "gezi", "kamp ", "kampa ", "mangal", "denize", "sahil", "bahce",
        )
        if (has(goingOut)) return WeatherTopic.GOING_OUT
        if (rainWords) return WeatherTopic.RAIN
        if (has(arrayOf("ruzgar", "firtina", "esinti"))) return WeatherTopic.WIND
        if (has(arrayOf("sis var", "sisli", "sis olacak", "sis ola", "sis mi"))) return WeatherTopic.FOG
        if (has(arrayOf("hissedil", "hissedecek", "hissettir", "hissi"))) return WeatherTopic.FEELS_LIKE
        if (has(arrayOf("nem"))) return WeatherTopic.HUMIDITY
        if (has(arrayOf("derece", "sicaklik", "soguk", "sicak", "serin", "isi"))) return WeatherTopic.TEMPERATURE
        if (has(arrayOf("gidece", "gidiyor", "gitmek", "gitcem", "yolculuk", "seyahat", "tatil", "ziyaret"))) return WeatherTopic.TRAVEL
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
        private val weatherWords = setOf(
            "hava", "havalar", "havasi", "havanin", "havada", "havayi", "havaya", "havalarin", "havadan",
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
