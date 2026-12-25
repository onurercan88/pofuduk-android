package com.pofuduk.core.conversation

/**
 * The time of day in a question. [fromTonight]: "yarın sabaha kadar" starts tonight, so the day asked about is today.
 * [isSpan]: it said from when or until when ("akşama kadar"), so the part asked about before does not go on.
 */
internal data class AskedTime(
    val part: DayPart?,
    val fromTonight: Boolean = false,
    val isSpan: Boolean = false,
    /** What is meant instead once it is over; null when it is tied to today ("bu sabah") or asks about the past. */
    val later: LaterTime? = null,
)

/**
 * Reads the part of the day or the clock hour a question asks about, from its normalized words. A part word moves the
 * hour it belongs to ("akşam saat 8de" is 20.00, "saat 6da sabah koşusu" 06.00) and no other one ("bu akşam yola
 * çıkıyorum, yarın saat 9da"). Greetings and since when it has been raining name no time asked about; a range that is
 * more than one part is answered from the whole day, which tells the hours, or from the night when it runs into it.
 */
internal class TimeOfDayReader(
    private val tokens: List<String>,
    private val date: DateReference?,
    private val isDateWord: (String) -> Boolean,
) {
    private enum class Part {
        MORNING, NOON, AFTERNOON, EVENING, NIGHT, DAWN;

        val isLate: Boolean get() = this == EVENING || this == NIGHT
    }

    /** Words that name no time asked about. */
    private val ignored = BooleanArray(tokens.size)
    /** "8'i 10 geçe" without "saat": the 8 is an hour. */
    private val hoursPast = mutableSetOf<Int>()
    /** "sabaha kadar", "sabaha karşı". */
    private var towardsMorning = false
    /** The evening or the night of the named day was said with it: "yarın gece sabaha kadar". */
    private var nightOfTheDay = false
    private var isSpan = false
    /** Where "akşama kadar" or "saat 5ten sonra" is said: the hour of an earlier clause is not asked about. */
    private var spanEnd: Int? = null
    /** The word of the time that was chosen. */
    private var chosen: Int? = null
    private var isBareHour = false
    /** "Sabah 6ya kadar". */
    private var endsInMorning = false

    fun read(): AskedTime = find().let { it.copy(isSpan = isSpan, later = laterThan(it)) }

    private fun laterThan(time: AskedTime): LaterTime? {
        // "Sabah yağmur yağdı mı?", "Yağmur yağdı mı sabah?", but not "Dün yağdı, sabah da yağar mı?".
        val asksAboutPast = tokens.indices.any { i ->
            isPastVerb(tokens[i]) && (chosen?.let { i > it || it == tokens.lastIndex } ?: true || isQuestion(i + 1))
        }
        if (asksAboutPast) return null
        val isTiedToToday = tokens.any { it.startsWith("bugun") } || tokens.zipWithNext().any { (a, b) -> a == "bu" && b.startsWith("sabah") }
        if (isBareHour) return if (isTiedToToday) LaterTime.EVENING else LaterTime.EVENING_OR_TOMORROW
        if (isTiedToToday) return null
        if (time.part != null) return if (time.part.hours.last < 12) LaterTime.TOMORROW else null
        // "Sabah 9dan akşam 6ya kadar", "Sabah çıkıp akşam döneceğim".
        val first = tokens.indexOfFirst(::isPartWord)
        if (!isSpan || first < 0 || !tokens[first].startsWith("sabah") || tokens[first] == "sabaha") return null
        if (tokens.getOrNull(first - 1) in greetingWords || "beri" in tokens || "beridir" in tokens) return null
        return if (endsInMorning) LaterTime.TONIGHT else LaterTime.TOMORROW
    }

    private fun find(): AskedTime {
        greetings()
        minutesPast()
        spans()
        val between = (1 until tokens.size).firstOrNull {
            (tokens[it] == "arasi" || tokens[it].startsWith("arasin")) &&
                (startsWithDigit(tokens[it - 1]) || isPartWord(tokens[it - 1]) || tokens[it - 1].startsWith("saat"))
        }
        if (between != null) {
            isSpan = true
            endBeforeMidnight(between - 1)
        }
        earlierClauses()
        if (between == null) {
            tokens.indices.firstOrNull(::isClockHour)?.let {
                // "Sabah 8de çıkacağım, akşam 6da döneceğim": the whole day, as for two parts of it.
                val last = tokens.indices.last { i -> part(i) != null || isClockHour(i) }
                if ((it until last).any(::endsClause)) {
                    isSpan = true
                    return AskedTime(null)
                }
                chosen = it
                return AskedTime(clockHour(it))
            }
        }
        if (towardsMorning) {
            return when {
                nightOfTheDay || date == null || date == DateReference.Today -> AskedTime(DayPart.Night)
                date == DateReference.Tomorrow -> AskedTime(DayPart.Night, fromTonight = true)
                else -> AskedTime(null)
            }
        }
        val places = tokens.indices.filter { part(it) != null }
        chosen = places.lastOrNull()
        val named = places.mapNotNull(::part)
        val parts = named.toSet()
        if (isSpan && parts.size > 1) {
            // "akşam 10 ile gece 2 arası", "gece 12 ile sabah 6 arası": the night; anything else is most of the day.
            val runsIntoNight = named.first().isLate && (named.last().isLate || named.last() == Part.MORNING)
            return AskedTime(if (runsIntoNight) DayPart.Night else null)
        }
        // "Sabah ve akşam yağmur var mı?", "Sabah çıkıp akşam döneceğim, yağmur var mı?": the whole day tells both.
        if (parts.size > 1) {
            val areInTwoClauses = (places.first() until places.last()).any(::endsClause)
            if (areInTwoClauses || !parts.all { it.isLate }) {
                isSpan = true
                return AskedTime(if (areInTwoClauses && named.first().isLate && named.last() == Part.MORNING) DayPart.Night else null)
            }
        }
        return AskedTime(
            when {
                Part.AFTERNOON in parts -> DayPart.Afternoon
                Part.NOON in parts -> DayPart.Noon
                Part.MORNING in parts -> DayPart.Morning
                Part.EVENING in parts -> DayPart.Evening
                Part.NIGHT in parts -> DayPart.Night
                else -> null
            },
        )
    }

    // What is not asked about

    /** "İyi akşamlar, yarın hava nasıl?" */
    private fun greetings() {
        for (i in 1 until tokens.size) {
            if (tokens[i - 1] in greetingWords && isPartWord(tokens[i]) && greetingEndings.any { tokens[i].endsWith(it) }) ignored[i] = true
        }
    }

    /** "8'i 10 geçe", "8'i çeyrek geçe": written like "gece" after normalizing. "Ayın 3'ü gece" has no minutes. */
    private fun minutesPast() {
        for (i in tokens.indices) {
            if (tokens[i] != "gece") continue
            var k = i - 1
            while (k >= 0 && (tokens[k] in minuteWords || tokens[k].all { it.isDigit() })) k--
            if (k < 0 || k == i - 1 || !accusativeHour.matches(tokens[k])) continue
            for (j in k + 1..i) ignored[j] = true
            hoursPast += k
        }
    }

    /** Since when ("sabahtan beri"), until when ("akşama kadar") and from when ("saat 5'ten sonra"). */
    private fun spans() {
        for (i in 1 until tokens.size) {
            val token = tokens[i]
            val before = tokens[i - 1]
            when {
                token == "beri" || token == "beridir" -> ignoreTime(i - 1)
                token == "yana" && before == "bu" -> ignoreTime(i - 2)
                (token == "karsi" || token == "dogru") && before == "sabaha" -> {
                    towardsMorning = true
                    if (isNightNamedBefore(i - 1)) nightOfTheDay = true
                    ignored[i - 1] = true
                }
                // "Sıcaklık gece 5e kadar düşer mi?": the 5 is no hour.
                token == "kadar" && startsWithDigit(before) && isTemperatureVerb(tokens.getOrNull(i + 1)) -> ignored[i - 1] = true
                token == "kadar" || token == "dek" -> {
                    // "sabaha kadar", "akşam 10dan sabah 7ye kadar".
                    val isHourOfMorning = startsWithDigit(before) && tokens.getOrNull(i - 2) == "sabah" && isLateWord(tokens[startOfTime(i - 1)])
                    if (before == "sabaha" || isHourOfMorning) {
                        towardsMorning = true
                        if (isNightNamedBefore(if (isHourOfMorning) i - 2 else i - 1)) nightOfTheDay = true
                    }
                    if (startsWithDigit(before) && tokens.getOrNull(i - 2) == "sabah") endsInMorning = true
                    if (isMidnight(i - 1)) {
                        endAtMidnight(i - 1)
                    } else {
                        endSpan(i - 1, keepsLateParts = goesOnInTheNight(i - 1))
                        endBeforeMidnight(i - 1)
                    }
                }
                token.startsWith("once") && isMidnight(i - 1) -> endAtMidnight(i - 1)
                (token.startsWith("sonra") || token.startsWith("once") || token == "itibaren") &&
                    isAblative(before) && !before.startsWith("ogle") -> endSpan(i - 1, keepsLateParts = !token.startsWith("once"))
            }
        }
    }

    /** "gece yarısına kadar", "gece yarısından önce": the word at [i] is "yarısına". */
    private fun isMidnight(i: Int) = tokens[i].startsWith("yarisi") && i > 0 && isNightWord(tokens[i - 1])

    private fun endAtMidnight(i: Int) {
        ignoreTime(i - 1, keepsLateParts = true)
        ignored[i - 1] = true
        isSpan = true
    }

    private fun endSpan(end: Int, keepsLateParts: Boolean) {
        if (!ignoreTime(end, keepsLateParts)) return
        isSpan = true
        spanEnd = end
    }

    /** "akşam 7den gece 12ye", "akşam 8 ile gece 11": the evening, not the night that begins there. [i]: the last hour. */
    private fun endBeforeMidnight(i: Int) {
        if (number(tokens[i])?.first !in 9..12 || i < 1 || !isNightWord(tokens[i - 1])) return
        val evening = tokens.subList(0, i - 1).indexOfLast { it.startsWith("aksam") }
        if (evening < 0) return
        val start = tokens.subList(evening + 1, i - 1).firstNotNullOfOrNull { number(it)?.first } ?: 0
        if (start !in 9..12) ignored[i - 1] = true
    }

    /** "akşam 8den 11e kadar" is in the evening and "gece 2ye kadar" in the night; "akşam 8e kadar" ends there. */
    private fun goesOnInTheNight(end: Int): Boolean {
        val start = startOfTime(end)
        if (!isLateWord(tokens[start])) return false
        val untilSmallHour = isNightWord(tokens[start]) && number(tokens[end])?.first in 1..5
        return untilSmallHour || (start until end).any { startsWithDigit(tokens[it]) && isAblative(tokens[it]) }
    }

    /** Between the day and "sabaha": "yarın gece sabaha kadar", "yarın 22den sabaha kadar". */
    private fun isNightNamedBefore(morning: Int): Boolean {
        if (morning > 0 && startsWithDigit(tokens[morning - 1]) && isAblative(tokens[morning - 1])) return true
        for (k in morning - 1 downTo 0) {
            if (isLateWord(tokens[k]) && !ignored[k]) return true
            if (isDateWord(tokens[k])) return false
        }
        return false
    }

    private fun isTemperatureVerb(token: String?): Boolean {
        if (token == null) return false
        return temperatureVerbs.any { token.startsWith(it) } ||
            (token.startsWith("cik") && tokens.any { it.startsWith("sicakl") || it.startsWith("derece") })
    }

    /**
     * The time of an earlier clause is not asked about: "Sabah 8de yağmur yağdı, akşam da yağar mı?" and "Saat 8de maç var,
     * akşam yağmur yağar mı?" ask about the evening, "Bu akşam yola çıkıyorum, yarın hava nasıl?" about all of tomorrow,
     * and "Sabah 9da çıkıyorum, akşama kadar yağmur yağar mı?" about the hours until then.
     */
    private fun earlierClauses() {
        spanEnd?.let { end ->
            val start = startOfTime(end)
            val isOnePart = partEndingAt(start - 1) != null // "öğleden sonra 3ten sonra"
            (0 until start).filter { isClockHour(it) || (!isOnePart && part(it)?.isLate == false) }.forEach { ignored[it] = true }
        }
        val named = tokens.indices.filter { part(it) != null || isClockHour(it) }
        for ((first, next) in named.zipWithNext()) {
            val between = first + 1 until next
            val asksInNext = between.any(::endsClause) && !isPlan(next, named)
            if (between.any { isPastVerb(tokens[it]) } || (part(next) != null && asksInNext)) {
                named.filter { it <= first }.forEach { ignored[it] = true }
            } else if (asksInNext) {
                // An hour without its own part may still belong to the one before: "Akşam maç var, saat 8de …".
                named.filter { it <= first && isClockHour(it) }.forEach { ignored[it] = true }
            }
        }
        for (i in named.filter { !ignored[it] }) {
            val day = (i + 1 until tokens.size).firstOrNull { isDateWord(tokens[it]) || tokens[it] in otherDayWords } ?: continue
            if ((i + 1 until day).any { isPastVerb(tokens[it]) || endsClause(it) }) ignored[i] = true
        }
    }

    /** "… akşam döneceğim, …": the part at [i] is in a clause that says what happens then, not in the question. */
    private fun isPlan(i: Int, named: List<Int>): Boolean {
        val end = named.firstOrNull { it > i && !isClockHour(it) } ?: tokens.size
        return (i + 1 until end).any(::endsClause)
    }

    /**
     * The time that ends at [end], with what belongs to it: "akşam saat 8den". [keepsLateParts]: the evening and the
     * night are not over with that hour ("akşam 8den sonra"). False when there is no time.
     */
    private fun ignoreTime(end: Int, keepsLateParts: Boolean = false): Boolean {
        if (end < 0 || !(isPartWord(tokens[end]) || startsWithDigit(tokens[end]))) return false
        for (i in startOfTime(end)..end) {
            if (!(keepsLateParts && isLateWord(tokens[i]))) ignored[i] = true
        }
        return true
    }

    private fun startOfTime(end: Int): Int {
        var start = end
        while (start > 0 && tokens[start - 1].let { it == "saat" || isPartWord(it) || startsWithDigit(it) }) start--
        return start
    }

    // Parts of the day

    private fun part(i: Int): Part? {
        val token = tokens.getOrNull(i) ?: return null
        val next = tokens.getOrNull(i + 1).orEmpty()
        return when {
            ignored[i] -> null
            token.startsWith("ogle") && token.endsWith("den") && next.startsWith("sonra") -> Part.AFTERNOON
            token.startsWith("ogle") && token.endsWith("den") && next.startsWith("once") -> Part.MORNING
            token.startsWith("ogle") -> Part.NOON
            token.startsWith("sabah") -> Part.MORNING
            token.startsWith("aksam") -> Part.EVENING
            isNightWord(token) -> Part.NIGHT
            else -> null
        }
    }

    /** The part word that ends at [i]: one word, or two ("öğleden sonra"). */
    private fun partEndingAt(i: Int): Part? {
        part(i)?.let { return it }
        val token = tokens.getOrNull(i) ?: return null
        return when {
            (token == "karsi" || token == "dogru") && tokens.getOrNull(i - 1) == "sabaha" -> Part.DAWN
            token.startsWith("sonra") || token.startsWith("once") -> part(i - 1)?.takeIf { tokens[i - 1].startsWith("ogle") }
            else -> null
        }
    }

    // Clock hours

    private fun isClockHour(i: Int): Boolean {
        val (value, ending) = number(tokens[i]) ?: return false
        if (ignored[i] || value !in 0..24) return false
        if (i in hoursPast || tokens.getOrNull(i - 1) == "saat") return true
        val next = tokens.getOrNull(i + 1).orEmpty()
        if (minutes.matches(next)) return true
        // "gece 2de", "akşam 8 gibi": the part of the day says that the number is an hour.
        return partEndingAt(i - 1) != null && (ending in hourEndings || (ending.isEmpty() && next in hourFollowers))
    }

    private fun clockHour(i: Int): DayPart {
        val value = number(tokens[i])!!.first
        if (value == 24) return DayPart.NightHour(0)
        if (value > 12) return DayPart.Hour(value)
        val part = partOfHour(i, value)
        // "10.00" and "09.00" are written on a 24-hour clock.
        isBareHour = part == null && value in 7..11 && !tokens[i].startsWith("0") && !(value > 9 && minutes.matches(tokens.getOrNull(i + 1).orEmpty()))
        return when (part) {
            Part.MORNING -> DayPart.Hour(value)
            Part.NOON, Part.AFTERNOON -> DayPart.Hour(if (value in 1..6) value + 12 else value)
            Part.EVENING -> if (value % 12 <= 3) DayPart.NightHour(value % 12) else DayPart.Hour(value + 12)
            Part.NIGHT -> when {
                value % 12 in DayPart.SMALL_HOURS -> DayPart.NightHour(value % 12)
                value == 6 -> DayPart.Hour(6)
                else -> DayPart.Hour(value + 12)
            }
            Part.DAWN -> smallHour(value)
            // "02.00" is written on a 24-hour clock; "saat 5te" is the afternoon's.
            null -> if (value == 0 || tokens[i].startsWith("0")) smallHour(value) else DayPart.Hour(if (value <= 6) value + 12 else value)
        }
    }

    /** An hour on the 24-hour clock: of the coming night when no other day is named. */
    private fun smallHour(value: Int): DayPart =
        if (value in DayPart.SMALL_HOURS && (date == null || date == DateReference.Today)) DayPart.NightHour(value) else DayPart.Hour(value)

    /**
     * The part word right before the hour, or an earlier one no other day, hour or finished event separates from it;
     * otherwise the one right after it. "Bu akşam maç var, saat 10da çarşıya çıkacağım": what the speaker does is
     * another matter, only a night goes on into it.
     */
    private fun partOfHour(i: Int, value: Int): Part? {
        val after = partAfterHour(i)
        var isOtherClause = false
        for (k in i - 1 downTo 0) {
            val part = partEndingAt(k)
            if (part != null) {
                val isRightBefore = k == i - 1 || (k == i - 2 && tokens[i - 1] == "saat")
                val isEveningHour = part == Part.EVENING && value in 7..9
                return when {
                    isOtherClause && after != null -> after
                    // "Sabah okula gidiyor, saat 3te çıkıyor"; but who has a match in the evening leaves for it at 19.00.
                    isOtherClause && part == Part.MORNING && value in 1..5 -> null
                    isOtherClause && part != Part.NIGHT && !isEveningHour && tokens.drop(i + 1).any(firstPersonVerb::matches) -> null
                    // Nobody calls these the evening, unless they are said together.
                    part == Part.EVENING && value in 1..3 && !isRightBefore -> after
                    else -> part
                }
            }
            val token = tokens[k]
            if (startsWithDigit(token) || isDateWord(token) || token in otherDayWords || isPastVerb(token)) break
            if (endsClause(k)) isOtherClause = true
        }
        if (after == Part.EVENING && value in 1..3) return null
        return after ?: laterPart(i, value)
    }

    /** "Saat 8de yağmur var mı akşam?"; not "saat 10da çıkıp akşam döneceğim". */
    private fun laterPart(i: Int, value: Int): Part? {
        val k = (i + 2 until tokens.size).firstOrNull { part(it) != null } ?: return null
        if (tokens.getOrNull(k + 1) in setOf("da", "de", "mi", "mu") || (i until tokens.size).any(::endsClause)) return null
        return part(k).takeIf {
            when (it) {
                Part.MORNING, Part.EVENING -> value in 4..11
                Part.NIGHT -> value in 9..12 || value in 1..5
                else -> false
            }
        }
    }

    /** "saat 6da sabah koşusuna"; not "saat 10da, akşam da". */
    private fun partAfterHour(i: Int): Part? {
        var k = i + 1
        while (k < tokens.size && (minutes.matches(tokens[k]) || tokens[k] in hourFollowers)) k++
        if (tokens.getOrNull(k + 1) in setOf("da", "de")) return null
        return part(k) ?: if (tokens.getOrNull(k) == "sabaha") partEndingAt(k + 1) else null
    }

    /** "Bu akşam maç var, …", "çıkıyorum, …", "çıkıp …"; not "var mı". */
    private fun endsClause(i: Int): Boolean {
        if (!clauseEnd.matches(tokens[i]) || isQuestion(i + 1)) return false
        // The verb of the question itself: "Akşam hava nasıl olacak yarın?", "Sabah mı yağacak akşam mı?".
        for (k in i - 1 downTo 0) {
            if (isQuestion(k) || tokens[k] in askingWords) return false
            if (clauseEnd.matches(tokens[k]) || isPastVerb(tokens[k])) break
        }
        return true
    }

    private fun isQuestion(i: Int): Boolean = tokens.getOrNull(i)?.let(questionWord::matches) ?: false

    private fun number(token: String): Pair<Int, String>? {
        val digits = token.takeWhile { it.isDigit() }
        if (digits.isEmpty() || digits.length > 2) return null
        return digits.toInt() to token.substring(digits.length)
    }

    private fun startsWithDigit(token: String) = token.firstOrNull()?.isDigit() == true

    private fun isAblative(token: String) = ablatives.any { token.endsWith(it) }

    private fun isPastVerb(token: String) = token != "alti" && pastVerb.matches(token)

    companion object {
        /** Starts like a part of the day, whatever the word is ("geçecek" too): never a name of a place. */
        fun isPartWord(token: String): Boolean = partStems.any { token.startsWith(it) }

        /** "gece" in any form; not "geçer", "geçecek", "geçen", "geçemez". */
        private fun isNightWord(token: String): Boolean =
            token.startsWith("gece") && (token == "gecenin" || passingStems.none { token.startsWith(it) })

        private fun isLateWord(token: String): Boolean = token.startsWith("aksam") || isNightWord(token)

        private val partStems = listOf("ogle", "sabah", "aksam", "gece")
        private val passingStems = listOf("gecer", "gecec", "gecen", "geceb", "gecemez", "gecemiyor", "gecemey")
        private val greetingWords = setOf("iyi", "hayirli")
        private val greetingEndings = listOf("lar", "ler")
        private val minuteWords = setOf("bes", "on", "yirmi", "yirmibes", "ceyrek")
        private val accusativeHour = Regex("\\d{1,2}(i|u|yi|yu)")
        private val minutes = Regex("(00|15|30|45)(da|de|ta|te|dan|den|tan|ten|a|e|ya|ye|daki|deki|taki|teki)?")
        private val hourEndings = setOf("da", "de", "ta", "te", "daki", "deki", "taki", "teki")
        private val hourFollowers = setOf(
            "gibi", "civari", "civarinda", "civarlari", "civarlarinda", "sulari", "sularinda", "bucuk", "bucukta", "de", "da", "te", "ta",
        )
        private val ablatives = listOf("dan", "den", "tan", "ten")
        private val otherDayWords = setOf("hafta", "haftaya", "haftasonu", "ertesi", "obur")
        private val temperatureVerbs = listOf("dus", "gerile", "yuksel", "ulas", "iner", "inec", "inebil", "inmez")
        /** What people say they do or what the weather did, by its first letters: too many nouns end like a verb ("nöbeti", "feribotu"). */
        private const val VERBS = "yag|ol|git|gid|gel|cik|basla|dur|din|kesil|bit|in|dus|es|gec|kal|don|gor|kalk|uyan|islan|yuru|kos|art|azal|acil|sur|gurle|cak|bastir|al|ayril|unut|giy|usu|var"
        private val pastVerb = Regex(
            "(($VERBS|yok)[aeiu]?|($VERBS)[aeiu]?m[ae])[dt][iu](m|n|k|niz|nuz|lar|ler)?" +
                "|($VERBS)[aeiu]?(m[ae])?m[iu]s(lar|ler)?|.+([iu]yordu|misti|mustu|acakti|ecekti).*" +
                "|(nasil|kac|ney|m[iu]y|soguk|sicak|ilik|serin|guzel|acik|.{3,}y)[dt][iu]",
        )
        private val firstPersonVerb = Regex(".+(acagi|ecegi|[iu]yoru)[mz]|($VERBS)[aeiu]?r[iu][mz]")
        private val clauseEnd = Regex("var|yok|.+(acak|ecek|acag|eceg|iyor|uyor).*|($VERBS)y?[iu]p|($VERBS)[aeiu]?r[iu][mz]")
        private val askingWords = setOf("nasil", "kac", "kacta", "ne")
        private val questionWord = Regex("m[iu](y[iu]m|y[iu]z|s[iu]n|s[iu]n[iu]z|d[iu]r)?")
    }
}
