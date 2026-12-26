package com.pofuduk.core.conversation

import com.pofuduk.core.data.TurkishProvinces

/**
 * Deterministic Turkish weather-question parser (no LLM). Keyword based on normalized text
 * ("ı→i, ş→s, ğ→g, ü→u, ö→o, ç→c", apostrophes removed).
 *
 * [weekday]: today's (1 = Sunday … 7 = Saturday), for "yarın akşam ve pazar sabah" and "önümüzdeki cuma"; null: not known.
 * [hour]: the hour it is, for the day "önümüzdeki 36 saat" end on; null: not known.
 */
class WeatherQueryParser(private val weekday: Int? = null, private val hour: Int? = null) {
    fun parse(text: String): WeatherIntent {
        val normalized = withDatesAndTimesRead(withDaysReadAsOne(TurkishProvinces.normalize(text).replace("'", "").replace("’", "")))
        val question = QuestionWords(normalized)
        val tokens = question.tokens
        val joined = " " + tokens.joinToString(" ") + " "
        fun has(phrases: Array<String>): Boolean = phrases.any { joined.contains(" $it") }

        val (namedDate, sharesTime) = parseDate(question)
        var time = TimeOfDayReader(question, namedDate, ::isDateWord).read()
        // "Yarına kadar" starts now, and several days are answered as a whole.
        if (time.part == null && has(arrayOf("yarina kadar", "yarina dek"))) time = AskedTime(DayPart.Span(0, 30), fromNow = true)
        if (namedDate is DateReference.Days || (namedDate is DateReference.Both && !sharesTime)) time = AskedTime(null)
        var date = if (time.fromNow) DateReference.Today else namedDate
        val (province, city, cityPositions) = parseLocation(tokens)
        // "Yıldırım" and "Şimşek" named as a place, not as lightning ("Bursa Yıldırım hava durumu").
        val stormNames = stormWordNames(tokens)
        // A city's name is not a word of the question ("Montreal" is not about a "mont").
        val words = tokens.filterIndexed { i, _ -> i !in cityPositions && i !in stormNames }
        val wording = " " + words.joinToString(" ") + " "
        fun asks(phrases: Array<String>): Boolean = phrases.any { wording.contains(" $it") }
        val (topic, hasTopic) = resolveTopic(words, date, ::asks, namesCity = city != null)
        if (date == null && time.part == null && topic != WeatherTopic.LONG_RANGE && !topic.isSmallTalk) {
            date = parsePeriod(question, topic) ?: daysToCome(question)
        }
        // A name no offline list knows, but that is written like a place ("Kadıköy'de hava nasıl?").
        val mention = if (province == null && city == null) {
            placeMention(text, topic, stormNames.map { tokens[it] }.toSet())
        } else {
            null
        }
        val followUpMarker = tokens.firstOrNull()?.let { it in listOf("peki", "ya", "o", "bir", "ayrica") } ?: false
        // A name that is only a guess may turn out to be no place at all: it does not end a follow-up.
        val namesPlace = province != null || city != null || mention?.isGuess == false
        // Hours counted from now name no day: "Ankara'da yağmur var mı?" → "3 saat içinde yağar mı?" is about Ankara.
        val namesNoDay = date == null || (namedDate == null && (time.fromNow || date == daysToCome(question)))
        // "Yarın yağmur var mı?" → "Ankara'da?": the same question about another place.
        val isFollowUp = followUpMarker || (namesNoDay && (!namesPlace || !hasTopic))
        return WeatherIntent(
            topic, date, time.part, province, isFollowUp, hasTopic, namedPlace = city?.place, placeMention = mention?.name,
            placeMentionIsGuess = mention?.isGuess ?: false, asksWhen = has(arrayOf("ne zaman", "ne vakit", "hangi gun")),
            later = time.later, isLength = time.isLength,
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
        // "Kaçta?", "Ne zaman?" after an answer about rain.
        if (bare && has(arrayOf("kacta", "ne zaman", "ne vakit", "hangi gun"))) return WeatherTopic.RAIN_TIMING to false
        return if (bare) WeatherTopic.OVERVIEW to false else WeatherTopic.UNKNOWN to true
    }

    internal fun isStructural(token: String): Boolean {
        if (token in structureWords || token.firstOrNull()?.isDigit() == true || QuestionWords.isNumber(token) || month(token) != null) return true
        if (weekdayNames.any { token.startsWith(it) }) return true
        return isProvinceToken(token)
    }

    /** A province's name with a case ending or none ("bursa", "bursada"). */
    private fun isProvinceToken(token: String): Boolean = TurkishProvinces.all.any { province ->
        val name = TurkishProvinces.normalize(province.name)
        token.startsWith(name) && token.substring(name.length) in caseSuffixes
    }

    /** A day on its own: "yarın", "cumartesi". */
    private fun isDateWord(token: String): Boolean = parseDay(listOf(token)) != null

    /** A day or a part of it. */
    internal fun isDayWord(token: String): Boolean = isDateWord(token) || TimeOfDayReader.isPartWord(token)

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

    private class DatedClause(
        val date: DateReference, val asks: Boolean, val isPlan: Boolean, val isOthers: Boolean, val isChoice: Boolean, val words: List<String>,
    )

    /** Two days; [sharesTime]: the time in the question is that of both ("cumartesi ve pazar akşamı"). */
    private data class AskedDate(val date: DateReference?, val sharesTime: Boolean = true)

    /**
     * The day of the clause that asks: "Cuma pikniğe gideceğiz, yarın hava nasıl?" is about tomorrow. A day of a plan
     * counts when the question has none, two of them are a trip: "Cuma gidiyorum, pazar dönüyorum, hava nasıl?".
     */
    private fun parseDate(question: QuestionWords): AskedDate {
        val words = question.withEndingsJoined()
        var sharesTime = true
        val dated = words.clauses.mapNotNull { clause ->
            val tokens = clause.filter { i ->
                val next = words.token(i + 1) ?: ""
                when (words.tokens[i]) {
                    // "Bugünden sıcak mı yarın?", "bugün gibi mi yarın?": what it is compared with.
                    "bugunden" -> next == "itibaren" || next == "sonra"
                    "bugun", "bugunku" -> next != "gibi"
                    "bugune" -> next != "gore"
                    // "Pazartesiden beri yağıyor": since when.
                    else -> !next.startsWith("beri")
                }
            }.map { words.tokens[it] }
            val two = parseTwoDays(tokens)
            val date = parseDays(tokens) ?: two?.date ?: parseDay(tokens) ?: return@mapNotNull null
            if (two != null && two.date == date) sharesTime = two.sharesTime
            val last = words.token(clause.last - 1) ?: ""
            val isChoice = clause.first < clause.last && words.isQuestion(clause.last) &&
                (isDayWord(last) || last.firstOrNull()?.isNumber() == true || month(last) != null || last in dayFollowers)
            DatedClause(date, words.asks(clause), words.isPlan(clause.last), words.isPlanOfOthers(clause.last), isChoice, tokens)
        }
        // "Cuma mı cumartesi mi yağacak?"
        val choices = dated.filter { it.isChoice }
        if (choices.isNotEmpty() && choices.first().date != choices.last().date) {
            val first = choices.first()
            val last = choices.last()
            if (choices.size != 2) return AskedDate(DateReference.Days(DayBound(first.date), DayBound(last.date)))
            return AskedDate(DateReference.Both(first.date, last.date), isTimeShared(first.words, last.words))
        }
        return AskedDate(askedDate(dated), sharesTime)
    }

    private fun askedDate(dated: List<DatedClause>): DateReference? {
        dated.lastOrNull { it.asks }?.let { return it.date }
        val plans = dated.filter { it.isPlan }
        if (plans.isNotEmpty() && plans.first().date != plans.last().date) {
            val first = plans.first()
            val last = plans.last()
            // "Cuma akşam arkadaşlar geliyor, cumartesi pikniğe gideceğiz": two plans, no trip.
            if (first.isOthers && !last.isOthers) return last.date
            // "Bu akşam çıkıyorum, yarın sabah döneceğim": the hours of one night, which the reader of the time tells.
            if (first.date == DateReference.Today && first.words.any(TimeOfDayReader::isLateWord) && last.date == DateReference.Tomorrow &&
                last.words.any { TimeOfDayReader.isPartWord(it) || it.first().isNumber() }
            ) {
                return DateReference.Tomorrow
            }
            return DateReference.Days(DayBound(first.date), DayBound(last.date))
        }
        return dated.lastOrNull()?.date
    }

    /** "Cumaya kadar", "perşembeden sonra", "cuma ile pazar arası". */
    private fun parseDays(tokens: List<String>): DateReference? {
        fun isAblative(token: String) = listOf("dan", "den", "tan", "ten").any { token.endsWith(it) }
        fun isUntilWord(token: String?) = token == "kadar" || token == "dek"

        /** The day whose last word is at [end], and its first word: "26 aralığa", "cuma akşamına", but not "yarın akşama". */
        fun dayEnding(end: Int): Pair<DateReference, Int>? {
            val before = tokens.getOrNull(end - 1) ?: ""
            // "13 Kasım'dan 15'ine kadar"
            val number = dayNumber(tokens[end])
            if (number != null && number.ending in QuestionWords.possessiveEndings && before != "ayin" &&
                month(before)?.ofTheMonth != true && !TimeOfDayReader.isPartWord(before)
            ) {
                return DateReference.CalendarDay(null, number.day) to end
            }
            for (start in end downTo maxOf(0, end - 2)) {
                val date = parseDay(tokens.subList(start, end + 1)) ?: continue
                // "haftaya cumaya", "gelecek hafta cumaya"
                nextWeeks(date, tokens, start, end)?.let { return it }
                val last = tokens[end]
                val isWhole = start == end || parseDay(tokens.subList(start, end)) != date || last.startsWith("gun") ||
                    (TimeOfDayReader.isPartWord(last) && listOf("ina", "ine", "indan", "inden").any { last.endsWith(it) })
                return if (isWhole) date to start else null
            }
            return null
        }

        /** Before the time said with a day: "cuma akşam 10dan" ends at "cuma". */
        fun dayEndBefore(end: Int): Int {
            var last = end
            while (last >= 0 && (TimeOfDayReader.isPartWord(tokens[last]) || tokens[last].first().isNumber() || tokens[last] == "saat")) last--
            return last
        }
        parseMonthDays(tokens)?.let { return it }
        for (i in 1 until tokens.size) {
            val token = tokens[i]
            val before = tokens[i - 1]
            // "Cuma akşam 10'dan pazar sabah 10'a kadar"; the hours of one night are told by the reader of the time.
            val lastDay = dayEndBefore(i - 1)
            if (isUntilWord(token) && lastDay in 1 until i - 1) {
                val to = dayEnding(lastDay)
                if (to != null && to.second > 0 && isAblative(tokens[to.second - 1])) {
                    val first = dayEndBefore(to.second - 1)
                    // "bu akşam 10dan"
                    val from = if (first < 0) null else dayEnding(first) ?: dayEnding(first + 1)
                    if (from != null && from.first != to.first) {
                        if (!isDayAfter(from.first, to.first)) return DateReference.Days(DayBound(from.first), DayBound(to.first))
                        if (from.first != DateReference.Today) return from.first
                    }
                }
            }
            val isUntil = isUntilWord(token) && before.last() in "ae" && before !in weekdayNames
            val isBefore = token.startsWith("once") && isAblative(before)
            if (isUntil || isBefore) {
                val to = dayEnding(i - 1)
                if (to != null && to.first != DateReference.Today && to.first != DateReference.Tomorrow) {
                    val from = if (to.second > 0 && isAblative(tokens[to.second - 1])) dayEnding(to.second - 1) else null
                    return DateReference.Days(
                        from?.let { DayBound(it.first) }, DayBound(to.first, isIncluded = isUntil && to.first != DateReference.Weekend),
                    )
                }
            }
            // "Cumadan pazartesiye"
            if (token.last() in "ae" && !isUntilWord(tokens.getOrNull(i + 1))) {
                val to = dayEnding(i)
                if (to != null && to.second > 0 && isAblative(tokens[to.second - 1])) {
                    val from = dayEnding(to.second - 1)
                    if (from != null && from.first != to.first) return DateReference.Days(DayBound(from.first), DayBound(to.first))
                }
            }
            // "Bu öğleden sonra" and "bu akşamdan sonra" are hours of today.
            if ((token.startsWith("sonra") || token == "itibaren") && isAblative(before)) {
                val from = dayEnding(i - 1)
                val isHoursOfToday = from?.first == DateReference.Today && !before.startsWith("bugun") && !before.startsWith("gece")
                if (from != null && !before.startsWith("geceyarisi") && (token == "itibaren" || (from.first != DateReference.Tomorrow && !isHoursOfToday))) {
                    return DateReference.Days(DayBound(from.first, isIncluded = token == "itibaren"), null)
                }
            }
            if (token == "arasi" || token.startsWith("arasin")) {
                val to = dayEnding(i - 1) ?: continue
                if (to.second == 0) continue
                val isJoined = tokens[to.second - 1] in setOf("ile", "ve", "la", "le")
                if (to.second <= (if (isJoined) 1 else 0)) continue
                val from = dayEnding(to.second - if (isJoined) 2 else 1)
                if (from != null && from.first != to.first) return DateReference.Days(DayBound(from.first), DayBound(to.first))
            }
        }
        return null
    }

    /** "Haftaya cuma" and its first word, when the weekday found from [start] on is next week's. */
    private fun nextWeeks(date: DateReference, tokens: List<String>, start: Int, end: Int): Pair<DateReference, Int>? {
        if (date !is DateReference.Weekday) return null
        val next = DateReference.WeekdayNextWeek(date.weekday)
        val wider = listOf(start - 1, start - 2).firstOrNull { it >= 0 && parseDay(tokens.subList(it, end + 1)) == next } ?: return null
        return next to wider
    }

    /** "13-15 Kasım", "13 ile 15 Kasım arası", "ayın 13'ünden 15'ine kadar", "13'ü ile 15'i arası". */
    private fun parseMonthDays(tokens: List<String>): DateReference? {
        for (i in tokens.indices) {
            if (i > 0 && tokens[i - 1] == "saat") continue
            val joining = tokens.getOrNull(i + 1)?.takeIf { it == "ile" || it == "ve" || it == "veya" }
            val next = if (joining == null) i + 1 else i + 2
            val first = dayNumber(tokens[i]) ?: continue
            val last = tokens.getOrNull(next)?.let(::dayNumber) ?: continue
            if (first.day >= last.day) continue
            val named = tokens.getOrNull(i - 1)?.let(::month)
            val following = tokens.getOrNull(next + 1)?.let(::month)
            val month = if (following != null && last.day <= monthLengths[following.number - 1]) {
                following.number
            } else if (last.ending.isNotEmpty() && (first.ending.isNotEmpty() || tokens.getOrNull(i - 1) == "ayin")) {
                named?.takeIf { it.ofTheMonth }?.number
            } else {
                continue
            }
            // "13, 14 ve 15 Kasım"
            var earliest = first.day
            var k = i - 1
            while (k >= 0) {
                if (tokens[k] == "ve" || tokens[k] == "veya") k--
                val earlier = tokens.getOrNull(k)?.let(::dayNumber) ?: break
                if (earlier.ending != first.ending || earlier.day >= earliest || tokens.getOrNull(k - 1) == "saat") break
                earliest = earlier.day
                k--
            }
            val from = DateReference.CalendarDay(month, earliest)
            val to = DateReference.CalendarDay(month, last.day)
            // "13 ve 15 Kasım" leaves out the 14th.
            if (joining != null && joining != "ile" && earliest == first.day && tokens.none { it.startsWith("aras") }) return DateReference.Both(from, to)
            return DateReference.Days(DayBound(from), DayBound(to))
        }
        return null
    }

    /** "Bugün ve yarın", "bu akşam ve yarın", "cumartesi pazar". Null when it is one stretch of hours ("yarın akşam ve cuma sabah"). */
    private fun parseTwoDays(tokens: List<String>): AskedDate? {
        /** With the time said after the day: "yarın akşam", "cuma saat 8de". */
        fun dayEnding(end: Int): Pair<DateReference, Int>? {
            if (end < 0) return null
            for (start in end downTo maxOf(0, end - 3)) {
                if (!isStructural(tokens[start]) && !isDayWord(tokens[start])) return null
                val date = parseDay(tokens.subList(start, end + 1)) ?: continue
                // "haftaya cuma"
                return nextWeeks(date, tokens, start, end) ?: (date to start)
            }
            return null
        }
        fun dayStarting(start: Int): Pair<DateReference, Int>? =
            (start until minOf(start + 2, tokens.size)).firstNotNullOfOrNull { end -> parseDay(tokens.subList(start, end + 1))?.let { it to end } }
        for (i in 1 until tokens.size) {
            val isOr = tokens[i] == "ya" && tokens.getOrNull(i + 1) == "da"
            val isJoined = isOr || tokens[i] in dayJoiners
            val next = if (isOr) i + 2 else if (isJoined) i + 1 else i
            if (next >= tokens.size) continue
            val first = dayEnding(i - 1) ?: continue
            val (following, end) = dayStarting(next) ?: continue
            if (first.first == following) continue
            var second = following
            if (first.first is DateReference.WeekdayNextWeek && second is DateReference.Weekday) second = DateReference.WeekdayNextWeek(second.weekday)
            if (!isJoined) {
                // "13 Kasım - 15 Kasım"
                if (first.first is DateReference.CalendarDay && second is DateReference.CalendarDay) {
                    return AskedDate(DateReference.Days(DayBound(first.first), DayBound(second)))
                }
                val isBareWeekday = first.first is DateReference.Weekday && first.second == i - 1
                if ((!isBareWeekday && first.first !is DateReference.WeekdayNextWeek) || !isDayAfter(first.first, second)) continue
            }
            // "Yarın, cuma ve cumartesi"
            var earliest = first
            while (true) {
                val earlier = dayEnding(earliest.second - 1) ?: break
                if (earlier.first == earliest.first) break
                earliest = earlier
            }
            // "Cuma cumartesi pazar", "cuma, cumartesi ve pazar"
            var latest = second
            var last = end
            while (last + 1 < tokens.size) {
                val k = if (tokens[last + 1] == "ve" || tokens[last + 1] == "veya") last + 2 else last + 1
                if (k >= tokens.size || (!isDateWord(tokens[k]) && tokens[k] != "obur")) break
                val later = dayStarting(k) ?: break
                if (later.first == latest) break
                latest = later.first
                last = later.second
            }
            if (earliest.second < first.second || latest != second) {
                return AskedDate(DateReference.Days(DayBound(earliest.first), DayBound(latest)))
            }
            // "Cuma gecesi cumartesi sabahı": the night is the Friday's.
            var split = if (isJoined) i else next
            while (!isJoined && split < tokens.lastIndex && TimeOfDayReader.isPartWord(tokens[split])) split++
            val own = tokens.subList(first.second, split)
            val others = tokens.subList(maxOf(next, split), tokens.size)
            val part = others.firstNotNullOfOrNull(TimeOfDayReader::stemOfPart)
            if (isDayAfter(first.first, second) && own.any(TimeOfDayReader::isLateWord) && part != null && part != "gece" &&
                own.none { TimeOfDayReader.stemOfPart(it) == part }
            ) {
                return if (first.first == DateReference.Today) null else AskedDate(first.first)
            }
            return AskedDate(DateReference.Both(first.first, second), isTimeShared(own, others))
        }
        return null
    }

    /**
     * The words about one day and those about the next: "cumartesi ve pazar akşamı" is about both evenings, "bu akşam ve
     * yarın" and "cuma sabah mı cumartesi akşam mı" have no time in common.
     */
    private fun isTimeShared(first: List<String>, second: List<String>): Boolean {
        val one = first.firstNotNullOfOrNull(TimeOfDayReader::stemOfPart) ?: return true
        val other = second.firstNotNullOfOrNull(TimeOfDayReader::stemOfPart)
        if (other != null) return one == other
        // "Akşam cuma mı cumartesi mi yağar?"
        return first.indexOfFirst(TimeOfDayReader::isPartWord) < first.indexOfFirst(::isDateWord)
    }

    /** The second day right after the first; the one after "yarın" is taken for it when today is not known. */
    private fun isDayAfter(first: DateReference, second: DateReference): Boolean = when (first) {
        DateReference.Today -> second == DateReference.Tomorrow
        DateReference.Tomorrow -> second == DateReference.InDays(2) ||
            (second is DateReference.Weekday && (weekday == null || second.weekday == (weekday + 1) % 7 + 1))
        is DateReference.Weekday -> second is DateReference.Weekday && second.weekday == first.weekday % 7 + 1
        is DateReference.WeekdayNextWeek -> second is DateReference.WeekdayNextWeek && second.weekday == first.weekday % 7 + 1
        else -> false
    }

    /** "Önümüzdeki 48 saat"; up to a day it is told by the hour. */
    private fun daysToCome(words: QuestionWords): DateReference? {
        if (words.tokens.indices.any(words::isPast)) return null
        val count = words.tokens.indices.filter { words.isToCome(it, "saat") }
            .firstNotNullOfOrNull { i -> QuestionWords.count(words.tokens, i - 1)?.takeIf { it in 25..1000 } } ?: return null
        return DateReference.Days(null, DayBound(DateReference.InDays(if (hour != null) (hour + count) / 24 else (count + 23) / 24)))
    }

    /** "Bu hafta", "gelecek hafta", "önümüzdeki 3 gün": the days of a question that is not the long-range report's. */
    private fun parsePeriod(words: QuestionWords, topic: WeatherTopic): DateReference? {
        val tokens = words.tokens
        fun until(day: DateReference) = DateReference.Days(null, DayBound(day))
        fun isToCome(token: String?) = token == "gelecek" || token == "onumuzdeki"
        for ((i, token) in tokens.withIndex()) {
            val before = tokens.getOrNull(i - 1)
            val next = tokens.getOrNull(i + 1)
            if (token == "haftaya" && (next == "kadar" || next == "dek")) {
                return if (QuestionWords.count(tokens, i - 1) == null) until(DateReference.InDays(7)) else null
            }
            if (token == "haftaya" || (token.startsWith("hafta") && isToCome(before))) {
                return DateReference.Days(DayBound(DateReference.WeekdayNextWeek(2)), DayBound(DateReference.WeekdayNextWeek(1)))
            }
            if (token.startsWith("gun")) {
                val count = QuestionWords.count(tokens, i - 1)
                if (count != null && count in 1..14 && (next == "boyunca" || next == "icinde" || isToCome(tokens.getOrNull(i - 2)))) {
                    return until(DateReference.InDays(count))
                }
            }
            // Snow, sun, hail and thunder are looked for in all the days of the forecast when none is named.
            if (topic.looksAheadWhenUndated) continue
            if (token.startsWith("hafta") &&
                (before == "bu" || before == "tum" || before == "butun" || next == "boyunca" || next == "ici" || token == "haftalik")
            ) {
                return until(DateReference.Weekday(if (next == "ici") 6 else 1))
            }
            if (token.startsWith("gunler") && isToCome(before)) return until(DateReference.InDays(6))
        }
        return null
    }

    private fun parseDay(tokens: List<String>): DateReference? {
        val joined = " " + tokens.joinToString(" ") + " "
        fun has(vararg phrases: String): Boolean = phrases.any { joined.contains(" $it") }
        // A date wins over any other word: "26 Aralık Salı akşamı" is the 26th, whatever day of the week that is.
        parseCalendarDay(tokens)?.let { return it }
        if (has("haftaya bugun")) return DateReference.InDays(7)
        if (has("yarindan sonra", "obur gun", "ertesi gun")) return DateReference.InDays(2)
        if (has("hafta sonu", "haftasonu", "hafta sonunda", "haftasonunda")) return DateReference.Weekend
        if (has("yarin")) return DateReference.Tomorrow
        if (has("bugun", "bu aksam", "bu sabah", "bu gece", "simdi", "su an", "bu ogle")) return DateReference.Today
        // Longest match first so "pazartesi" isn't read as "pazar", "cumartesi" not as "cuma".
        val weekdays = weekdayNames.mapIndexed { index, name -> name to index + 1 }.sortedByDescending { it.first.length }
        for ((i, token) in tokens.withIndex()) {
            val day = weekdays.firstOrNull { token.startsWith(it.first) }?.second ?: continue
            val before = tokens.getOrNull(i - 1)
            val isNextWeeks = before in setOf("haftaya", "obur", "sonraki") ||
                (before == "hafta" && tokens.getOrNull(i - 2) in setOf("gelecek", "onumuzdeki", "obur", "sonraki")) ||
                ((before == "gelecek" || before == "onumuzdeki") && day == weekday)
            return if (isNextWeeks) DateReference.WeekdayNextWeek(day) else DateReference.Weekday(day)
        }
        for (i in 1 until tokens.size) {
            val isWeek = tokens[i] == "hafta"
            if (!isWeek && !tokens[i].startsWith("gun")) continue
            val n = QuestionWords.count(tokens, i - 1) ?: continue
            if (n in 1..60 && tokens.any { it.startsWith("sonra") }) return DateReference.InDays(if (isWeek) n * 7 else n)
        }
        return null
    }

    /** "Haftaya cuma": one day, not the week. */
    private fun isInNextWeek(date: DateReference?): Boolean = date is DateReference.WeekdayNextWeek || date == DateReference.InDays(7)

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

    private data class DayNumber(val day: Int, val ending: String)

    /** The day number a token starts with, and its ending ("26sinda"). */
    private fun dayNumber(token: String): DayNumber? {
        val digits = token.takeWhile { it.isDigit() }
        val ending = token.substring(digits.length)
        val day = digits.toIntOrNull() ?: return null
        if (day !in 1..31 || ending !in dayEndings) return null
        return DayNumber(day, ending)
    }

    /** "26 Aralık", "Aralığın 26'sında", "ayın 3'ünde". */
    private fun parseCalendarDay(tokens: List<String>): DateReference? {
        for ((previous, token) in tokens.zipWithNext()) {
            val named = month(token)
            val before = dayNumber(previous)
            if (named != null && before != null && before.day <= monthLengths[named.number - 1]) {
                return DateReference.CalendarDay(named.number, before.day)
            }
            val (day, ending) = dayNumber(token) ?: continue
            val suffixed = ending.isNotEmpty()
            if (previous == "ayin" && suffixed) return DateReference.CalendarDay(null, day)
            val month = month(previous) ?: continue
            if ((month.ofTheMonth || suffixed) && day <= monthLengths[month.number - 1]) {
                return DateReference.CalendarDay(month.number, day)
            }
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
        val ends = has(arrayOf("duracak", "dinecek", "biter", "bitecek", "kesilecek", "durur", "dinmesi", "sona erecek", "sona erer"))
        // Of the rain only: "Güneşli hava ne kadar sürecek?", "Kar ne kadar sürecek?" are about the sun and the snow.
        val rainEnds = ends || has(arrayOf("kesilir", "diner ", "diniyor", "surer", "surecek"))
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
        val otherTopic = has(
            arrayOf("derece", "sicak", "soguk", "serin", "ruzgar", "firtina", "uv", "sis ", "sisli", "hissed", "nem "),
        )
        if (!ends && !clothingWords && !goingOut && (!rainWords || has(arrayOf("yagmursuz"))) &&
            !has(arrayOf("semsiye", "krem", "kacta", "saat kac", "dogacak", "batacak", "dogar", "batar", "dogum", "batim")) &&
            (has(sunnyPhrases) || (!otherTopic && has(sunnyRemarks)))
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
        if (rainWords && !(snowFocus && !ends) &&
            (rainEnds || stormEnds || has(arrayOf("kacta", "ne zaman", "hangi gun", "saat kac", "ne vakit", "baslayacak", "baslar")))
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
        if (has(arrayOf("sis ", "sisli"))) return WeatherTopic.FOG
        if (has(arrayOf("hissedil", "hissedecek", "hissettir", "hissi"))) return WeatherTopic.FEELS_LIKE
        if (has(arrayOf("nem"))) return WeatherTopic.HUMIDITY
        if (has(arrayOf("derece", "sicaklik", "soguk", "sicak", "serin", "isi"))) return WeatherTopic.TEMPERATURE
        if (has(arrayOf("gidece", "gidiyor", "gitmek", "gitcem", "yolcu", "yola cik", "seyahat", "tatil", "ziyaret"))) {
            return WeatherTopic.TRAVEL
        }
        // Last, so a question about rain this week stays a rain question. Pressure is only in that report.
        val longRange = arrayOf(
            "bu hafta", "haftalik", "hafta boyunca", "onumuzdeki hafta", "haftaya", "gelecek hafta", "onumuzdeki gunler",
            "haftanin hava", "3 gunluk", "5 gunluk", "7 gunluk", "10 gunluk", "14 gunluk", "30 gunluk", "basinc",
        )
        if (date != DateReference.Weekend && !isInNextWeek(date) && has(longRange)) return WeatherTopic.LONG_RANGE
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
            "oglen", "ogleden", "aksama", "sabaha", "ogleye", "oglene", "geceye", "sonra", "obur", "gun", "gunu", "gunler", "ertesi", "hafta", "sonu", "sonunda", "haftasonu",
            "haftasonunda", "ayin", "aksami", "sabahi", "gecesi", "haftaya", "gelecek", "onumuzdeki", "kacta", "zaman", "vakit", "hangi",
            "kadar", "dek", "once", "itibaren", "arasi", "arasinda", "baslar", "baslayacak", "biter", "bitecek",
            "saatte", "saatlik", "dakika", "dakikada", "dk", "icinde", "icerisinde", "boyunca",
        )
        private val dayFollowers = setOf("gun", "gunu", "sonu", "haftasonu")
        private val dayJoiners = setOf("ve", "veya", "ile", "yada")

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

        /** Said in passing too: "Güneş var ama kaç derece?" asks about something else. */
        private val sunnyRemarks = arrayOf("gunes var", "gunes ol", "gunes gor")

        /** Index + 1 is the Foundation weekday (1 = Sunday). */
        private val weekdayNames = listOf("pazar", "pazartesi", "sali", "carsamba", "persembe", "cuma", "cumartesi")

        private val monthStems = listOf(
            "ocak", "subat", "mart", "nisan", "mayis", "haziran", "temmuz", "agustos", "eylul", "ekim", "kasim", "aralik",
        )
        private val monthLengths = listOf(31, 29, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)

        /** Case endings of a month name. Exact endings, so "aralıklı yağış" and "saat 12 aralığında" are not dates. */
        private val monthSuffixes =
            setOf("", "ta", "te", "da", "de", "a", "e", "ya", "ye", "i", "u", "in", "un", "taki", "teki", "daki", "deki", "dan", "den", "tan", "ten")

        /** "3'ü", "26'sında", "9'unda" (apostrophes are already gone). */
        private val dayEndings = QuestionWords.possessiveEndings + setOf("", "i", "u", "si", "su")

        private val otherDayAfterTomorrow = Regex("\\bobur(su)? ?gun")
        private val nightBetweenDays = Regex("\\b([a-z]+?)y?[iu] ([0-9]+ )?[a-z]+ baglayan gece")
        private val halfInNumbers = Regex("(?<![0-9.,:/])([0-9]{1,2})[.,]5(?= ?(saat|yas|kilo|km))")

        /**
         * "Cumartesiyi pazara bağlayan gece" is Saturday's; "öbürgün" and "öbürsü gün" are two words like "öbür gün"; "2,5 saat"
         * is "2 buçuk saat".
         */
        private fun withDaysReadAsOne(text: String): String =
            text.replace(otherDayAfterTomorrow, "obur gun").replace(nightBetweenDays, "$1 gece").replace(halfInNumbers, "$1 bucuk")

        private val numbersWithPoints = Regex("[0-9][.:/][0-9]")

        /** A day and its month in numbers. */
        private val writtenDates = monthStems.mapIndexed { i, name ->
            val month = i + 1
            val twoDigits = month.toString().padStart(2, '0')
            /** [isAlone]: "13.11" may be a day. */
            fun pattern(isAlone: Boolean): Regex {
                val alone = if (month == 5 || month == 10 || !isAlone) "(?!)" else "(?<!saat |aksam |sabah |gece |oglen )"
                return Regex(
                    "(?<![0-9.:/])(?:([0-9]{1,2})(?:/0?$month(?:/[0-9]{2,4})?|[.]0?$month[.][0-9]{4})|$alone(1[3-9]|2[0-9]|3[01])[.]$twoDigits)" +
                        "(?![.:/]?[0-9])",
                )
            }
            Triple(pattern(isAlone = true), pattern(isAlone = false), name)
        }

        /** "Yarın 15.08'de trenim var", "cuma 14.12'de otobüsüm var" */
        private val namedDays = Regex(
            "\\b(yarin|bugun|obur gun|bu (aksam|gece|sabah)|(${weekdayNames.joinToString("|")})\\b.*\\b(tren|otobus|ucag|vapur))",
        )
        private const val HOUR = "(?<![0-9.:/])([01]?[0-9]|2[0-3])[.:]"
        private const val NO_NUMBER = "(?![.:/]?[0-9]| ?derece)"
        private val firstHalf = Regex("$HOUR(?:0[1-9]|1[0-46-9]|2[0-9])$NO_NUMBER")
        private val secondHalf = Regex("$HOUR(?:3[1-9]|4[0-46-9]|5[0-9])$NO_NUMBER")

        /**
         * "13.11'de", "14/11" and "15.11.2026" are days, read with the name of their month; "18.10'da" and "14.05'te" are
         * times, as trains leave at ten past. "8.20'de" is read by its quarter: the forecast goes by the hour.
         */
        private fun withDatesAndTimesRead(text: String): String {
            if (!numbersWithPoints.containsMatchIn(text)) return text
            val isDayNamed = namedDays.containsMatchIn(text)
            val dated = writtenDates.fold(text) { read, (alone, withYear, name) ->
                (if (isDayNamed) withYear else alone).replace(read) { it.groupValues[1] + it.groupValues[2] + " " + name }
            }
            return dated.replace(firstHalf, "$1.15").replace(secondHalf, "$1.45")
        }
    }
}
