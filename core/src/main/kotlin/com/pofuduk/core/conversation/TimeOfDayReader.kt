package com.pofuduk.core.conversation

/** The time of day in a question. [fromNow]: "yarın sabaha kadar" starts now, so the day asked about is today. */
internal data class AskedTime(
    val part: DayPart?,
    val fromNow: Boolean = false,
    /** What is meant once it is over; null when it is tied to today ("bu sabah") or asks about the past. */
    val later: LaterTime? = null,
    /** "3 saat boyunca dışarıdayız": it says how long, not when. */
    val isLength: Boolean = false,
)

/**
 * Reads the part of the day, the clock hour or the hours a question asks about, from its normalized words. A part word
 * moves the hour it belongs to ("akşam saat 8den" is 20.00, "saat 6da sabah koşusu" 06.00) and no other one ("bu akşam
 * yola çıkıyorum, yarın saat 9da"). Greetings and since when it has been raining name no time asked about. From when,
 * until when and between when are hours of their own ("saat 14ten sonra"), and so is a trip: "sabah 8de çıkacağım,
 * akşam 6da döneceğim" asks about everything in between.
 */
internal class TimeOfDayReader(words: QuestionWords, private val date: DateReference?, private val isDateWord: (String) -> Boolean) {
    private enum class Part(
        val dayPart: DayPart,
        /** "akşama kadar": it ends where that part begins. Small hours count on from 24. */
        val until: Int,
    ) {
        MORNING(DayPart.Morning, 6), NOON(DayPart.Noon, 12), AFTERNOON(DayPart.Afternoon, 12),
        MID_AFTERNOON(DayPart.Afternoon, 16), LATE_AFTERNOON(DayPart.Span(16, 19), 17), EVENING(DayPart.Evening, 18),
        NIGHT(DayPart.Night, 24), DAWN(DayPart.Night, 27);

        val isLate: Boolean get() = this == EVENING || this == NIGHT

        /** "ikindiden sonra", "akşam çıkıp …": it begins where that part does. */
        val from: Int get() = if (this == MID_AFTERNOON) 16 else dayPart.span.first
    }

    /** One time that was said: a part of the day, an hour, or both ("akşam saat 8den"). */
    private data class Moment(
        val words: IntRange,
        /** Its own part, said right before the hour. */
        val part: Part? = null,
        /** The word with the hour. */
        val hour: Int? = null,
        /** "7.30", "7 buçuk" */
        val isHalfPast: Boolean = false,
        /** "gece yarısı" */
        val isMidnight: Boolean = false,
    )

    /** From when ("saat 14ten sonra"), until when ("akşama kadar"), or both ("13 ile 16 arası"). */
    private class Window(
        val start: Moment?,
        val end: Moment?,
        val words: IntRange,
        /** "Akşam 8den yarın sabaha kadar": it starts the day before. */
        val startsTheDayBefore: Boolean = false,
    ) {
        var isIgnored = false
    }

    /** One of the times by its first word; [window]: its place among the windows. */
    private class Said(val words: IntRange, val hasPart: Boolean, val window: Int? = null)

    private data class ClockNumber(val value: Int, val ending: String)

    private val words = words.withEndingsJoined()
    private val tokens: List<String> = this.words.tokens

    /** Words that name no time asked about. */
    private val ignored = BooleanArray(tokens.size)

    /** "8'i 10 geçe" without "saat": the 8 is an hour. */
    private val hoursPast = mutableSetOf<Int>()
    private val windows = mutableListOf<Window>()

    /** "sabaha karşı" */
    private var towardsMorning = false

    /** The evening or the night of the named day was said with it: "yarın gece sabaha karşı". */
    private var nightOfTheDay = false

    /** The word of the time that was chosen. */
    private var chosen: Int? = null

    /** Neither a part of the day nor the way it is written tells which of the two eights it is. */
    private var isBareHour = false

    fun read(): AskedTime {
        greetings()
        minutesPast()
        readWindows()
        val leaving = earlierClauses()
        windows.lastOrNull { !it.isIgnored }?.let { return hoursOf(it, leaving) }
        val moments = moments()
        if (moments.size > 1) hoursBetween(moments.first(), moments.last(), moments)?.let { return it }
        moments.firstNotNullOfOrNull { it.hour }?.let { hour ->
            chosen = hour
            val part = clockHour(hour)
            if (isWayBack(moments)) return untilTheWayBack(part)
            return AskedTime(part, later = later(part))
        }
        if (towardsMorning) {
            if (nightOfTheDay || date == null || date == DateReference.Today) return AskedTime(DayPart.Night)
            return if (date == DateReference.Tomorrow) AskedTime(DayPart.Night, fromNow = true) else AskedTime(null)
        }
        val last = moments.lastOrNull()
        val part = last?.part?.dayPart
        if (part == null) {
            // The hour then is the engine's to tell: it knows the clock.
            if (date != null && date != DateReference.Today) return AskedTime(null)
            minutesToCome()?.let { (minutes, isLength) ->
                return AskedTime(DayPart.Span(0, 24), fromNow = true, later = LaterTime.FromNow(minutes), isLength = isLength)
            }
            val minutes = minutesFromNow()
            return if (minutes == null) AskedTime(null) else AskedTime(DayPart.Hour(0), fromNow = true, later = LaterTime.FromNow(minutes))
        }
        chosen = last.words.last
        if (last.isMidnight) return AskedTime(DayPart.Span(23, 26))
        if (isWayBack(moments)) return untilTheWayBack(part)
        return AskedTime(part, later = later(part))
    }

    private fun token(i: Int): String? = words.token(i)

    /** "Şimdi çıkıyorum, 13te dönerim": one sets out now, and only when one is back is said. */
    private fun isWayBack(moments: List<Moment>): Boolean {
        if (moments.size != 1 || (date != null && date != DateReference.Today)) return false
        val time = moments[0].words
        if ((0 until time.first).none { words.endsClause(it) && words.isFirstPerson(it) }) return false
        val verb = tokens.indices.firstOrNull { it > time.last && words.isFirstPerson(it) } ?: return false
        return tokens.subList(time.last + 1, verb + 1).any { it == "evde" || it.startsWith("don") || it.startsWith("gel") }
    }

    private fun untilTheWayBack(part: DayPart): AskedTime {
        val until = DayPart.Span(0, part.span.end)
        return AskedTime(until, later = later(until, isUntil = true))
    }

    /** "3 saat sonra", "yarım saat sonra", "bir buçuk saat sonra", "20 dakika sonra", "48 saat sonra" */
    private fun minutesFromNow(): Int? =
        // "Bir saat sonra çıkıp üç saat sonra döneceğim": what is left of the day.
        tokens.indices.filter { token(it + 1)?.startsWith("sonra") == true }.mapNotNull(::minutesEndingAt).singleOrNull()

    /** "3 saat içinde", "önümüzdeki 12 saatte", "yarım saat boyunca": up to a day; longer ones are told by their days. */
    private fun minutesToCome(): Pair<Int, Boolean>? {
        val i = tokens.indices.singleOrNull { words.isToCome(it, "saat", "dakika", "dk") } ?: return null
        // "1 saat içinde çıkacağım": what comes after it is asked about. "24 saat içinde ne kadar yağdı?" is over.
        if (tokens.indices.any(words::isPast)) return null
        if (words.isWithin(i) && tokens.indices.any { words.isGoing(it) || words.isAppointment(it) }) return null
        if (tokens[i] in listOf("saatte", "dakikada") && tokens.indices.any(words::isSettingOut)) return null
        if (words.isLength(i) && words.beginsLater) return null
        // "3 saat sonra maç var, 2 saat boyunca yağar mı?": not the hours from now on.
        if (minutesFromNow() != null) return null
        return minutesEndingAt(i)?.takeIf { it <= 24 * 60 }?.let { it to words.isLength(i) }
    }

    /** "3 saat", "yarım saat", "bir buçuk saat", "20 dakika", "1 saat 15 dakika": the word at [i] ends it. */
    private fun minutesEndingAt(i: Int): Int? {
        if (i == 0) return null
        val isHalfMore = tokens[i - 1].startsWith("bucuk")
        val isHours = tokens[i].startsWith("saat")
        if (isHours && tokens[i - 1] == "yarim") return 30
        val count = QuestionWords.count(tokens, if (isHalfMore) i - 2 else i - 1) ?: return null
        if (isHours) return if (count in 1..1000) count * 60 + (if (isHalfMore) 30 else 0) else null
        if ((!tokens[i].startsWith("dakika") && !tokens[i].startsWith("dk")) || count !in 1..1440) return null
        var first = i - 1
        while (first > 0 && QuestionWords.isNumber(tokens[first - 1])) first -= 1
        val hours = if (token(first - 1) == "saat") QuestionWords.count(tokens, first - 2) ?: 0 else 0
        return if (hours in 0..1000) hours * 60 + count else null
    }

    // Once it is over

    /** [over]: from this hour on a trip that would have begun is tomorrow's. */
    private fun later(part: DayPart, isUntil: Boolean = false, over: Int? = null): LaterTime? {
        val at = chosen
        // "Sabah yağmur yağdı mı?", "Yağmur yağdı mı sabah?", but not "Dün yağdı, sabah da yağar mı?" or "Sabah yağar mı,
        // dün çok ıslandım".
        val asksAboutPast = tokens.indices.any { i ->
            words.isPast(i) && (words.isQuestion(i + 1) || at == null || at >= tokens.lastIndex ||
                (i > at && (at until i).none { words.isQuestion(it) || tokens[it] == "dun" || isToldAfterTheQuestion(today = it) }))
        }
        if (asksAboutPast) return null
        // "Bugün çok ıslandık, sabah yağmur var mı?" is not about today.
        val isTiedToToday = tokens.indices.any { i ->
            if (tokens[i].startsWith("bugun")) (i until (at ?: i)).none(words::isPast) && !isToldAfterTheQuestion(today = i)
            else i > 0 && tokens[i - 1] == "bu" && part(i) != null
        }
        if (isBareHour) {
            val next = at?.let { token(it + 1) } ?: ""
            val minute = if (next.startsWith("bucu")) 30 else if (isMinutes(next)) next.take(2).toInt() else 0
            return if (isTiedToToday) LaterTime.Evening(minute) else LaterTime.Next(every = 12, minute = minute)
        }
        if (isTiedToToday) return null
        if (isUntil) return LaterTime.Next(every = 24)
        if (over != null) return LaterTime.Tomorrow(from = over)
        // "Sabah 5te yola çıkacağım" and "sabaha kar yağar mı?" at three in the afternoon are about tomorrow.
        val isAhead = (at != null && tokens[at] == "sabaha") || tokens.indices.any(words::isAhead)
        val hours = part.span
        if (hours.end > 24) return null
        if (hours.first < LaterTime.EVENING_HOUR) {
            val end = if (part == Part.LATE_AFTERNOON.dayPart) hours.end else LaterTime.EVENING_HOUR
            return LaterTime.Tomorrow(from = if (isAhead) minOf(hours.end, end) else end)
        }
        return if (isAhead && hours.end < 24) LaterTime.Tomorrow(from = hours.end) else null
    }

    /** "Sabah ne giyeyim, bugün çok üşüdüm": the day of the remark, not of the question. */
    private fun isToldAfterTheQuestion(today: Int): Boolean {
        val at = chosen ?: return false
        if (at >= today || !tokens[today].startsWith("bugun")) return false
        return (at until today).any(words::asksAt) && (today until tokens.size).any { words.isPast(it) && !words.isQuestion(it + 1) }
    }

    // What is not asked about

    /** "İyi akşamlar, yarın hava nasıl?" */
    private fun greetings() {
        for (i in 1 until tokens.size) {
            if (tokens[i - 1] !in greetingWords || !isPartWord(tokens[i])) continue
            if (tokens[i].endsWith("lar") || tokens[i].endsWith("ler")) ignored[i] = true
        }
    }

    /** "8'i 10 geçe", "8'i çeyrek geçe": written like "gece" after normalizing. "Ayın 3'ü gece" has no minutes. */
    private fun minutesPast() {
        for (i in tokens.indices) {
            if (tokens[i] != "gece") continue
            var k = i - 1
            while (k >= 0 && (tokens[k] in minuteWords || tokens[k].all { it.isNumber() })) k--
            if (k < 0 || k >= i - 1) continue
            val hour = number(tokens[k]) ?: continue
            if (hour.ending !in accusativeEndings) continue
            for (j in k + 1..i) ignored[j] = true
            hoursPast += k
        }
    }

    /**
     * The time of an earlier clause is not asked about: "Sabah 8de yağmur yağdı, akşam da yağar mı?" and "Saat 8de maç
     * var, akşam yağmur yağar mı?" ask about the evening, "Bu akşam yola çıkıyorum, yarın hava nasıl?" about all of
     * tomorrow. "Sabah 9da çıkıyorum, akşama kadar yağmur yağar mı?" asks about the hours in between: when one leaves is
     * returned.
     */
    private fun earlierClauses(): Moment? {
        var leaving: Moment? = null
        val moments = moments()
        // Hours without a part of their own may still belong to the part said before them.
        val said = (
            moments.map { Said(it.words, hasPart = it.part != null) } + windows.mapIndexed { n, window ->
                Said(window.words, window.start?.part != null || window.end?.part != null || window.end?.isMidnight == true, n)
            }
            ).sortedBy { it.words.first }
        fun ignore(time: Said, keepsPart: Boolean = false) {
            time.window?.let { windows[it].isIgnored = true }
            for (i in time.words) if (!(keepsPart && part(i) != null)) ignored[i] = true
        }
        for (n in 1 until said.size) {
            val next = said[n]
            val between = said[n - 1].words.last + 1 until next.words.first
            val end = said.drop(n + 1).firstOrNull { it.hasPart }?.words?.first ?: tokens.size
            // "… akşam döneceğim": a plan too, not the question.
            val isPlan = next.window == null && (next.words.last + 1 until end).any { words.endsClause(it) || words.isDuty(it) }
            val asksInNext = between.any(words::endsClause) && !isPlan
            // "Yarın akşam değil, sabah yağmur var mı?"
            val isPast = between.any(words::isPast) || token(said[n - 1].words.last + 1) == "degil"
            if (!isPast && asksInNext && next.window != null && windows[next.window].start == null && between.any(words::isFirstPerson)) {
                leaving = moments.lastOrNull { it.words.last < next.words.first }
            }
            if (isPast || (next.hasPart && asksInNext)) {
                for (m in 0 until n) ignore(said[m])
            } else if (asksInNext) {
                // An hour without its own part may still belong to the one before: "Akşam maç var, saat 8de …".
                for (m in 0 until n) ignore(said[m], keepsPart = true)
            }
        }
        if (said.size > 1) {
            val last = said.last()
            val asked = (said[said.size - 2].words.last + 1 until last.words.first).firstOrNull(words::asksAt)
            val rest = last.words.last + 1 until tokens.size
            // "Akşam ne giyeyim, sabah çok üşüdüm": told after the question.
            val isTold = asked != null && rest.any { words.isPast(it) && !words.isQuestion(it + 1) }
            // "Bu akşam yağmur var mı, yarın sabah uçağım var": a plan of another day than the question's.
            val isAnotherDays = asked != null && rest.none(words::asksAt) && (asked until last.words.first).any { isDateWord(tokens[it]) } &&
                (0 until asked).any { isDateWord(tokens[it]) || (tokens[it] == "bu" && part(it + 1) != null) }
            if (isTold || isAnotherDays) ignore(last)
        }
        for (time in said) {
            if (time.words.all { ignored[it] }) continue
            val first = time.words.first
            val day = tokens.indices.firstOrNull { it > time.words.last && (isDateWord(tokens[it]) || tokens[it] in otherDayWords) } ?: continue
            val between = time.words.last + 1 until day
            // "Akşam 7de maçım var yarın, yağmur yağar mı?": the day is said last in the same clause.
            val isSaidLast = words.endsClause(day - 1) && !words.isPast(day - 1) && day !in words.pauses && token(first - 1) != "bu" &&
                token(first - 1)?.let(isDateWord) != true && (between.first until between.last).none(words::endsClause)
            // "Bu akşam 8de çıkıyorum, yarın sabah 6da döneceğim": a trip through the night.
            val isTrip = date == DateReference.Tomorrow && said.any { next ->
                next.words.first > day && next.window == null && (next.words.last + 1 until tokens.size).any(words::endsClause)
            }
            if (between.any(words::isPast) || (between.any(words::endsClause) && !isSaidLast && !isTrip)) ignore(time)
        }
        return leaving
    }

    // Moments

    /** The times left that are no window, in their order. */
    private fun moments(): List<Moment> {
        val result = mutableListOf<Moment>()
        for (i in tokens.indices) {
            if (windows.any { i in it.words }) continue
            if (isClockHour(i)) {
                val place = if (token(i - 1) == "saat") i - 2 else i - 1
                val own = partEnding(place)
                // The part said with it was the last moment found.
                result.lastOrNull()?.let { if (own != null && it.hour == null && it.words.last == place) result.removeAt(result.lastIndex) }
                result += Moment((if (own == null) i else startOfPartEnding(place))..i, part = own, hour = i)
            } else if (part(i) != null && (isMidnight(i) || (token(i + 1) != null && part(i + 1) == null && isMidnight(i + 1)))) {
                // "Bu akşam gece yarısı"
                val before = result.lastOrNull()?.takeIf { it.hour == null && !it.isMidnight && it.words.last == i - 1 && it.part!!.isLate }
                if (before != null) result.removeAt(result.lastIndex)
                result += Moment((before?.words?.first ?: i)..(if (isMidnight(i)) i else i + 1), part = Part.NIGHT, isMidnight = true)
            } else if (part(i) != null) {
                val isTwoWords = part(i + 1) == null && partEnding(i + 1) != null
                result += Moment(i..(if (isTwoWords) i + 1 else i), part = part(i))
            }
        }
        return result
    }

    /** The time whose last word is at [end]: "akşam saat 8den", "gece yarısına", "7 buçuğa". */
    private fun momentEnding(end: Int): Moment? {
        if (end !in tokens.indices || ignored[end]) return null
        if (isMidnight(end)) return Moment((if (tokens[end].startsWith("yarisi")) end - 1 else end)..end, isMidnight = true)
        var i = if (tokens[end].startsWith("saatler")) end - 1 else end
        if (i < 0) return null
        var isHalfPast = false
        val before = number(token(i - 1))
        if (tokens[i].startsWith("bucu") && startsWithDigit(token(i - 1))) {
            i--
            isHalfPast = true
        } else if (isMinutes(tokens[i]) && before != null && before.ending.isEmpty() && before.value <= 24) {
            isHalfPast = !tokens[i].startsWith("00")
            i--
        }
        number(tokens[i])?.let { hour ->
            // "15'inden 18'ine kadar": days of the month.
            if (hour.value > 24 || (hour.ending in QuestionWords.possessiveEndings && !isHourOfPart(i))) return null
            var first = if (token(i - 1) == "saat") i - 1 else i
            val part = partEnding(first - 1)
            if (part != null) first = startOfPartEnding(first - 1)
            return Moment(first..end, part, hour = i, isHalfPast = isHalfPast)
        }
        return partEnding(i)?.let { Moment(startOfPartEnding(i)..end, part = it) }
    }

    /** "gece yarısına", "geceyarısından" */
    private fun isMidnight(i: Int): Boolean =
        tokens[i].startsWith("geceyarisi") || (tokens[i].startsWith("yarisi") && token(i - 1)?.let(::isNightWord) == true)

    // From when, until when

    private fun readWindows() {
        for (i in 1 until tokens.size) {
            val token = tokens[i]
            val before = tokens[i - 1]
            if (token == "beri" || token == "beridir") {
                ignoreTimeEnding(i - 1)
            } else if (token == "yana" && before == "bu") {
                ignoreTimeEnding(i - 2)
            } else if ((token == "karsi" || token == "dogru") && before == "sabaha") {
                towardsMorning = true
                nightOfTheDay = nightOfTheDay || isNightNamed(before = i - 1)
                ignored[i - 1] = true
            } else if (token == "kadar" && startsWithDigit(before) && isTemperatureVerb(token(i + 1))) {
                // "Sıcaklık gece 5e kadar düşer mi?": the 5 is no hour.
                ignored[i - 1] = true
            } else if (token == "kadar" || token == "dek") {
                addWindowUntil(if (before == "olana" || before == "oluncaya") i - 2 else i - 1, keyword = i)
            } else if (token == "olmadan" && isPartWord(before)) {
                addWindowUntil(i - 1, keyword = i)
            } else if (token.startsWith("once") && isAblative(before) && !before.startsWith("ogle")) {
                addWindowUntil(i - 1, keyword = i)
            } else if (((token.startsWith("sonra") && !before.startsWith("ogle")) || token == "itibaren") && isAblative(before)) {
                val start = momentEnding(i - 1) ?: continue
                windows += Window(start, end = null, words = start.words.first..i)
            } else if (token == "arasi" || token.startsWith("arasin")) {
                addWindowBetween(if (before.startsWith("saat")) i - 2 else i - 1, keyword = i)
            } else if (startsWithDigit(before) && isAblative(before) && number(token)?.ending in dativeEndings &&
                token(i + 1).let { it !in untilWords && it?.startsWith("aras") != true && !isTemperatureVerb(it) } && !isAboutDegrees
            ) {
                // "9dan 5e çalışıyorum"
                addWindowUntil(i, keyword = i)
            }
        }
    }

    /** "akşama kadar", "akşam 8den gece 2ye kadar" */
    private fun addWindowUntil(last: Int, keyword: Int) {
        val end = momentEnding(last) ?: return
        val first = end.words.first
        var window = Window(start = null, end = end, words = first..keyword)
        // "Yarın gece sabaha kadar", "sabahtan akşama kadar", "akşam 8den yarın sabaha kadar", "… öbür gün sabaha kadar".
        for (dayWords in 0..2) {
            val isDayBetween = dayWords > 0
            val before = first - 1 - dayWords
            if (isDayBetween && !isDay(before + 1, dayWords)) continue
            val start = momentEnding(before) ?: continue
            if (!isAblative(tokens[before]) && (isDayBetween || start.hour != null)) continue
            window = Window(start, end, start.words.first..keyword, startsTheDayBefore = isDayBetween)
            break
        }
        windows += window
    }

    /** "yarın", "cuma günü", "öbür gün" */
    private fun isDay(i: Int, count: Int): Boolean {
        val first = token(i) ?: return false
        if (count == 1) return isDateWord(first)
        return token(i + 1)?.startsWith("gun") == true && (isDateWord(first) || first in nextDayWords)
    }

    /** "saat 13 ile 16 arası", "9-18 arasında" */
    private fun addWindowBetween(last: Int, keyword: Int) {
        var end = momentEnding(last) ?: return
        if (end.hour != null && isAboutDegrees) return
        // "9-15 arası": two hours, not a quarter past nine.
        if ((end.isHalfPast || (end.hour ?: last) < last) && tokens[last].all { it.isNumber() } && !startsWithDigit(token((end.hour ?: 0) - 1)) &&
            token(end.words.first - 1).let { it != "ile" && it != "ve" }
        ) {
            end = Moment(last..last, hour = last)
        }
        val isJoined = token(end.words.first - 1) in joiners
        val start = momentEnding(end.words.first - if (isJoined) 2 else 1) ?: return
        windows += Window(start, end, start.words.first..keyword)
    }

    /** [leaving]: when somebody sets out, for a window that only has an end. */
    private fun hoursOf(window: Window, leaving: Moment?): AskedTime {
        chosen = window.words.last
        val end = window.end
        if (end == null) {
            val from = hourOf(window.start!!)
            val part = DayPart.Span(from, if (from >= DayPart.Night.span.first) DayPart.Night.span.end else 24)
            return AskedTime(part, later = later(part))
        }
        val start = window.start ?: leaving
        if (start != null) {
            var part = hoursFrom(start, end, endsAfterIt = false)
            // "Cuma sabah 9dan cumartesi akşam 6ya kadar"
            if (window.startsTheDayBefore && part.span.end <= 24) part = DayPart.Span(part.span.first, part.span.end + 24)
            // "Bu akşam yola çıkıyorum, yarın sabaha kadar …", not "yarın akşam yola çıkıyorum, sabaha kadar …".
            val isTheDayBefore = (window.startsTheDayBefore || (window.start == null && isMorning(end))) && isTomorrowSaidBetween(start, end)
            val over = when {
                window.start != null -> null
                start.hour == null -> start.part!!.dayPart.span.end
                else -> part.span.first + 1
            }
            return AskedTime(
                part, fromNow = isTheDayBefore, later = if (isTheDayBefore) null else later(part, over = if (isBareHour) null else over),
            )
        }
        var to = if (end.hour != null) hourOf(end) else if (end.isMidnight) 24 else end.part!!.until
        if (end.isHalfPast) to++
        // "Yarın 00.00'a kadar": when it ends.
        if (to == 0) to = 24
        if (isMorning(end) && date != null && date != DateReference.Today) {
            // "Yarın gece kar yağar mı, sabaha kadar sürer mi?"
            if (isNightNamed(before = end.words.first)) return AskedTime(DayPart.hours(DayPart.Night.span.first, to + 24))
            // "Yarın sabaha kadar" starts now; the morning of a later day is not enough to go by.
            return if (date == DateReference.Tomorrow) AskedTime(DayPart.Span(0, to + 24), fromNow = true) else AskedTime(null)
        }
        // "Yarın akşama kadar yağar mı?" starts now too; who is out until then asks about that day.
        if (end.hour == null && !end.isMidnight && date == DateReference.Tomorrow &&
            token(end.words.first - 1)?.startsWith("yarin") == true && tokens.indices.none { it > window.words.last && words.isAway(it) }
        ) {
            return AskedTime(DayPart.Span(0, to + 24), fromNow = true)
        }
        return AskedTime(DayPart.Span(0, to), later = later(DayPart.Span(0, to), isUntil = true))
    }

    private fun isMorning(moment: Moment): Boolean = moment.part == Part.MORNING

    /** The first of two times is today's: "bu akşam ya da yarın sabah". */
    private fun isTomorrowSaidBetween(first: Moment, last: Moment): Boolean =
        date == DateReference.Tomorrow && (first.words.last + 1 until last.words.first).any { tokens[it].startsWith("yarin") }

    /**
     * Two times of one question: a trip ("sabah 8de çıkacağım, akşam 6da döneceğim"), or both asked about ("sabah ve
     * akşam"). Null when the second one only tells more about the first.
     */
    private fun hoursBetween(first: Moment, last: Moment, moments: List<Moment>): AskedTime? {
        val between = first.words.last + 1 until last.words.first
        // "Yarın akşam 8de mi, cuma akşam 8de mi?": a time of each day.
        if (date is DateReference.Both && between.any { isDateWord(tokens[it]) }) return null
        val isTrip = between.any(words::endsClause)
        val startsToday = first.part?.isLate == true && isTomorrowSaidBetween(first, last)
        chosen = last.words.last
        val partsEnd = if (first.hour == null) first.part!!.dayPart.span.end else null
        // "Akşam çıkıp gece yarısı döneceğim"
        if ((first.isMidnight || last.isMidnight) && (isTrip || (last.words.last + 1 until tokens.size).any(words::isFirstPerson))) {
            val part = hoursFrom(first, last, endsAfterIt = true)
            return AskedTime(part, later = later(part, over = if (isBareHour) null else partsEnd ?: (part.span.first + 1)))
        }
        if (moments.all { it.hour == null }) {
            val parts = moments.mapNotNull { it.part }
            if (parts.toSet().size < 2) return null
            // "Bu akşam ve yarın öğlen", "yarın akşam ve cuma sabah"
            val goesOn = startsToday || between.any { isDateWord(tokens[it]) || tokens[it] in nextDayWords }
            // "Bu gece çok soğuk, yarın sabah ne giyeyim?": what is said about the first is not asked.
            if (goesOn && !isTrip && !(startsToday && between.any(words::asksAt)) &&
                !between.all { isDateWord(tokens[it]) || tokens[it] in wordsBetweenDays }
            ) {
                return null
            }
            val part = hoursOfParts(parts, goesOn)
            if (startsToday) return AskedTime(part, fromNow = true)
            return AskedTime(part, later = later(part, over = if (isTrip) partsEnd else null))
        }
        // "Sabah okula gidiyor, saat 3te çıkıyor" asks about three o'clock.
        val isBothAsked = if (isTrip) {
            last.part != null || first.hour != null
        } else {
            first.hour != null && last.hour != null && ((first.part != null && last.part != null) || between.all { tokens[it] in joiningWords || isMinutes(tokens[it]) })
        }
        if (!isBothAsked) return null
        val part = (if (isTrip) leavingFor(first, last, between) else null) ?: hoursFrom(first, last, endsAfterIt = true)
        if (startsToday) return AskedTime(part, fromNow = true)
        val over = partsEnd ?: (part.span.first + 1)
        return AskedTime(part, later = later(part, over = if (isTrip && !isBareHour) over else null))
    }

    /** "Sabah 9da toplantım var, 7de çıkacağım": the second hour is when one sets out for the first. */
    private fun leavingFor(appointment: Moment, time: Moment, between: IntRange): DayPart? {
        if (time.hour == null || appointment.hour == null) return null
        fun isLeaving(i: Int) =
            leavingStems.any { tokens[i].startsWith(it) } || (words.isSomewhere(i) && !tokens[i].startsWith("evde"))
        val after = time.words.last + 1 until tokens.size
        val end = after.firstOrNull { words.endsClause(it) || words.isDuty(it) } ?: tokens.lastIndex
        if ((after.first..end).none(::isLeaving) || between.any(::isLeaving)) return null
        val isOfTheSamePart = time.part == null && !isWrittenOn24Hours(time.hour)
        var from = hourOf(if (isOfTheSamePart) time.copy(part = appointment.part) else time)
        val to = hourOf(appointment)
        // "Sabah 6da uçağım var, gece 3te evden çıkacağım", "akşam 7de düğün var, 3te kuafördeyim"
        if (from >= 24 && from - 24 < to) from -= if (from - 12 < to) 12 else 24
        // "Sabah 9da işe başlıyorum, 5te çıkıyorum" and "akşam 10da vardiyam var, 6da çıkıyorum" are no way there.
        val isShift = tokens.any { word -> listOf("vardiya", "nobet", "mesai").any { word.startsWith(it) } }
        val isFar = (to >= 15 && !isShift) || tokens.any { it == "evden" || it.startsWith("ucag") || it.startsWith("ucus") }
        return if (to - from in 1..(if (isFar) 5 else 2)) DayPart.hours(from, to + 1) else null
    }

    /** "Sabah ve akşam", "bu akşam ve gece", "akşam çıkıp sabah döneceğim". [goesOn]: the last one is the next day's. */
    private fun hoursOfParts(parts: List<Part>, goesOn: Boolean): DayPart {
        val first = parts.first().dayPart.span
        val last = parts.last().dayPart.span
        if (goesOn && parts.first().isLate && parts.last() != Part.MORNING && last.end <= 24) return DayPart.hours(first.first, last.end + 24)
        if (parts.first().isLate && last.end <= first.first && (goesOn || date == null || date == DateReference.Today)) {
            return DayPart.hours(first.first, DayPart.Night.span.end + 3)
        }
        return DayPart.hours(parts.minOf { it.dayPart.span.first }, parts.maxOf { it.dayPart.span.end })
    }

    /** [endsAfterIt]: the hour, or the part, of the end belongs to it ("akşam 6da döneceğim"), not so "akşam 6ya kadar". */
    private fun hoursFrom(start: Moment, end: Moment, endsAfterIt: Boolean): DayPart {
        var from = hourOf(start)
        val isBareStart = isBareHour
        var to: Int
        var isExact = true
        if (end.isMidnight) {
            to = 24
        } else if (end.hour != null) {
            isExact = end.part != null || isWrittenOn24Hours(end.hour)
            // "akşam 8 ile 11 arası": the first eleven after it.
            to = if (isExact) hourOf(end) else number(tokens[end.hour])!!.value
        } else {
            to = if (endsAfterIt) end.part!!.dayPart.span.end else end.part!!.until
        }
        while (to <= from) to += if (isExact) 24 else 12
        // "Saat 10dan gece 2ye kadar" starts at ten in the evening.
        if (isBareStart && isExact && (end.hour != null || end.part == Part.MORNING) && to - from > 12) from += 12
        isBareHour = isBareStart && !isExact
        if (end.hour != null && (endsAfterIt || end.isHalfPast)) to++
        return DayPart.hours(from, to)
    }

    /** Small hours of the coming night count on from 24. */
    private fun hourOf(moment: Moment): Int {
        isBareHour = false
        val i = moment.hour ?: return if (moment.isMidnight) 24 else moment.part!!.from
        return clockHour(i, own = moment.part, looksAfter = false).span.first
    }

    /** Between the day and "sabaha": "yarın gece sabaha karşı". */
    private fun isNightNamed(before: Int): Boolean {
        for (k in before - 1 downTo 0) {
            if (isLateWord(tokens[k]) && !ignored[k]) return true
            if (isDateWord(tokens[k])) return false
        }
        return false
    }

    private val isAboutDegrees: Boolean
        get() = "saat" !in tokens && (tokens.any { it.startsWith("sicakl") || it.startsWith("derece") } || asksHowWarm)

    /** "Yarın hava 5 ile 10 arasında mı?", not "Hava 8 gibi mi açacak?". */
    private val asksHowWarm: Boolean
        get() = "hava" in tokens && tokens.indices.any {
            tokens[it] in rangeWords && words.isQuestion(it + 1) && token(it + 2)?.startsWith("ol") != false
        }

    /** "Yarın hava 10a kadar çıkar mı?" too. */
    private fun isTemperatureVerb(token: String?): Boolean =
        token != null && (
            temperatureVerbs.any { token.startsWith(it) } ||
                (token.startsWith("cik") && (isAboutDegrees || ("hava" in tokens && !words.isFirstPersonVerb(token))))
            )

    /** The time that ends at [end], with what belongs to it: "sabah saat 8den" beri. */
    private fun ignoreTimeEnding(end: Int) {
        val last = token(end) ?: return
        if (!isPartWord(last) && !startsWithDigit(last)) return
        var start = end
        while (start > 0 && (tokens[start - 1] == "saat" || isPartWord(tokens[start - 1]) || startsWithDigit(tokens[start - 1]))) start--
        for (i in start..end) ignored[i] = true
    }

    // Parts of the day

    private fun part(i: Int): Part? {
        val token = token(i) ?: return null
        if (ignored[i]) return null
        val next = token(i + 1) ?: ""
        return when {
            token.startsWith("ogle") -> when {
                token.endsWith("den") && next.startsWith("sonra") -> Part.AFTERNOON
                token.endsWith("den") && next.startsWith("once") -> Part.MORNING
                else -> Part.NOON
            }
            token.startsWith("sabah") -> Part.MORNING
            token.startsWith("ikindi") -> Part.MID_AFTERNOON
            token.startsWith("aksamustu") || token.startsWith("aksamuzeri") -> Part.LATE_AFTERNOON
            token.startsWith("aksam") -> if (next.startsWith("ustu") || next.startsWith("uzeri")) Part.LATE_AFTERNOON else Part.EVENING
            else -> if (isNightWord(token)) Part.NIGHT else null
        }
    }

    /** The part word that ends at [i]: one word, or two ("öğleden sonra", "akşam üstü"). */
    private fun partEnding(i: Int): Part? {
        part(i)?.let { return it }
        val token = token(i) ?: return null
        val before = token(i - 1) ?: return null
        return when {
            token == "karsi" || token == "dogru" -> if (before == "sabaha") Part.DAWN else null
            token.startsWith("sonra") || token.startsWith("once") -> if (before.startsWith("ogle")) part(i - 1) else null
            token.startsWith("ustu") || token.startsWith("uzeri") -> part(i - 1)
            else -> null
        }
    }

    private fun startOfPartEnding(i: Int): Int = if (part(i) == null) i - 1 else i

    // Clock hours

    private fun isClockHour(i: Int): Boolean {
        val (value, ending) = number(tokens[i]) ?: return false
        if (ignored[i] || value > 24 || isMeasure(i)) return false
        if (i in hoursPast || token(i - 1) == "saat") return true
        // The minutes of "8.15te".
        val before = number(token(i - 1))
        if (isMinutes(tokens[i]) && before != null && before.ending.isEmpty() && before.value <= 24) return false
        val next = token(i + 1) ?: ""
        if (isMinutes(next)) return !asksHowWarm
        // "7 veya 8 gibi", "7 ya da 8de", "7-8 gibi"
        if (ending.isEmpty()) {
            val other = when {
                next == "veya" -> i + 2
                next == "ya" && token(i + 2) == "da" -> i + 3
                number(next)?.value == value + 1 -> i + 1
                else -> null
            }
            if (other != null && token(other) != null && isClockHour(other)) return true
        }
        if (isHourOfPart(i) && (ending in accusativeEndings || ending in QuestionWords.possessiveEndings || ending == "si")) return true
        // "3te", "8 gibi"; "ayın 3te", "sıcaklık 10 gibi" are no hours.
        if (ending in hourEndings || (ending in dativeEndings && next == "dogru")) return token(i - 1) != "ayin"
        return ending.isEmpty() && next in hourFollowers && !isAboutDegrees
    }

    /** "sabahın 3'ünde", "gecenin 2'si" */
    private fun isHourOfPart(i: Int): Boolean = token(i - 1) in genitiveParts

    /** "10-15 dakikaya", "10-15 derece", "3 gün sonra", "2 saat sonra", "2 buçuk yaşında" */
    private fun isMeasure(i: Int): Boolean {
        val measured = token(i + 2)
        if (token(i + 1) == "bucuk" && token(i - 1) != "saat" && measured != null) return isUnit(measured)
        // Not "5'te 2 saat".
        val last = if (tokens[i].all { it.isNumber() } && token(i + 1)?.all { it.isNumber() } == true) i + 1 else i
        if (!tokens[last].all { it.isNumber() }) return false
        val unit = token(last + 1) ?: return false
        return isUnit(unit)
    }

    private fun isUnit(word: String): Boolean = word == "saat" || word == "ay" || units.any { word.startsWith(it) }

    private fun isMinutes(token: String): Boolean {
        val minutes = number(token) ?: return false
        return token.take(2) in minuteNumbers && minutes.ending in minuteEndings
    }

    /** "14", "09.30" and "10.00" */
    private fun isWrittenOn24Hours(i: Int): Boolean {
        val value = number(tokens[i])!!.value
        return value > 12 || value == 0 || tokens[i].startsWith("0") || (value > 9 && isMinutes(token(i + 1) ?: ""))
    }

    private fun clockHour(i: Int, own: Part? = null, looksAfter: Boolean = true): DayPart {
        val value = number(tokens[i])!!.value
        isBareHour = false
        if (value == 24) return DayPart.NightHour(0)
        if (value > 12) return DayPart.Hour(value)
        val part = own ?: partOfHour(i, value, looksAfter)
        isBareHour = part == null && !isWrittenOn24Hours(i)
        return when (part) {
            Part.MORNING -> DayPart.Hour(value)
            Part.NOON, Part.AFTERNOON, Part.MID_AFTERNOON -> DayPart.Hour(if (value in 1..6) value + 12 else value)
            Part.LATE_AFTERNOON -> DayPart.Hour(if (value < 12) value + 12 else value)
            Part.EVENING -> if (value % 12 <= 3) DayPart.NightHour(value % 12) else DayPart.Hour(value + 12)
            Part.NIGHT -> when {
                value % 12 in DayPart.SMALL_HOURS -> DayPart.NightHour(value % 12)
                else -> DayPart.Hour(if (value == 6) 6 else value + 12)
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
    private fun partOfHour(i: Int, value: Int, looksAfter: Boolean): Part? {
        val after = if (looksAfter) partAfterHour(i) else null
        var isOtherClause = false
        var isAfterQuestion = false
        for (k in i - 1 downTo 0) {
            val part = partEnding(k)
            if (part != null) {
                val isRightBefore = k == i - 1 || (k == i - 2 && tokens[i - 1] == "saat")
                // "Sabah yağmur yağar mı, 3te döneceğim"
                if (isAfterQuestion && part == Part.MORNING && value in 1..5) return after
                if (isOtherClause) {
                    if (after != null) return after
                    // "Sabah okula gidiyor, saat 3te çıkıyor"; but who has a match in the evening leaves for it at 19.00.
                    if (part == Part.MORNING && value in 1..5) return null
                    val isEveningHour = part == Part.EVENING && value in 7..9
                    if (part != Part.NIGHT && !isEveningHour && (i + 1 until tokens.size).any(words::isFirstPerson)) return null
                }
                // Nobody calls these the evening, unless they are said together.
                if (part == Part.EVENING && value in 1..3 && !isRightBefore) return after
                return part
            }
            if (startsWithDigit(tokens[k])) {
                if (isMinutes(tokens[k]) && startsWithDigit(token(k - 1))) continue
                return after ?: partGoingOn(k, value) ?: laterPart(i, value, looksAfter)
            }
            if (isDateWord(tokens[k]) || tokens[k] in otherDayWords || words.isPast(k)) break
            if (words.endsClause(k)) isOtherClause = true
            if (words.asksAt(k)) isAfterQuestion = true
        }
        if (after == Part.EVENING && value in 1..3) return null
        return after ?: laterPart(i, value, looksAfter)
    }

    /** "Akşam 7de maç var, saat 9da yağmur yağar mı?": still the evening, and one o'clock is the night after it. */
    private fun partGoingOn(earlier: Int, value: Int): Part? {
        val place = if (token(earlier - 1) == "saat") earlier - 2 else earlier - 1
        val hour = number(tokens[earlier])?.value ?: return null
        val word = token(place) ?: return null
        if (hour !in 1..12 || !isLateWord(word)) return null
        if (value in 7..12 && hour < value) return if (isNightWord(word)) Part.NIGHT else Part.EVENING
        return if (value in 1..(if (isNightWord(word)) 5 else 3) && hour >= 7) Part.NIGHT else null
    }

    /** "Saat 8de yağmur var mı akşam?"; not "saat 10da çıkıp akşam döneceğim". */
    private fun laterPart(i: Int, value: Int, looksAfter: Boolean): Part? {
        if (!looksAfter) return null
        val k = tokens.indices.firstOrNull { it > i + 1 && part(it) != null } ?: return null
        if (token(k + 1) in partFollowers || (i until tokens.size).any(words::endsClause)) return null
        val part = part(k)
        return when (part) {
            Part.MORNING, Part.EVENING -> if (value in 4..11) part else null
            Part.NIGHT -> if (value in 9..12 || value in 1..5) part else null
            else -> null
        }
    }

    /** "saat 6da sabah koşusuna"; not "saat 10da, akşam da". */
    private fun partAfterHour(i: Int): Part? {
        var k = i + 1
        while (token(k)?.let { isMinutes(it) || it in hourFollowers } == true) k++
        val following = token(k + 1)
        if (following == "da" || following == "de") return null
        return part(k) ?: if (token(k) == "sabaha") partEnding(k + 1) else null
    }

    private fun number(token: String?): ClockNumber? {
        val digits = token?.takeWhile { it.isNumber() } ?: return null
        if (digits.length !in 1..2) return null
        return digits.toIntOrNull()?.let { ClockNumber(it, token.substring(digits.length)) }
    }

    private fun startsWithDigit(token: String?): Boolean = token?.firstOrNull()?.isNumber() == true

    private fun isAblative(token: String): Boolean = ablativeEndings.any { token.endsWith(it) }

    companion object {
        /** Starts like a part of the day, whatever the word is ("geçecek" too): never a name of a place. */
        fun isPartWord(token: String): Boolean = stemOfPart(token) != null

        /** Which part of the day a word starts like: the same one for "akşam" and "akşamı". */
        fun stemOfPart(token: String): String? = partStems.firstOrNull { token.startsWith(it) }

        /** "gece" in any form; not "geçer", "geçecek", "geçen", "geçemez". */
        private fun isNightWord(token: String): Boolean =
            token.startsWith("gece") && (token == "gecenin" || passingStems.none { token.startsWith(it) })

        fun isLateWord(token: String): Boolean = token.startsWith("aksam") || isNightWord(token)

        private val partStems = listOf("ogle", "sabah", "ikindi", "aksam", "gece")
        private val passingStems = listOf("gecer", "gecec", "gecen", "geceb", "gecemez", "gecemiyor", "gecemey")
        private val greetingWords = setOf("iyi", "hayirli")
        private val minuteWords = setOf("bes", "on", "yirmi", "yirmibes", "ceyrek")
        private val accusativeEndings = setOf("i", "u", "yi", "yu")
        private val dativeEndings = setOf("a", "e", "ya", "ye")
        private val ablativeEndings = listOf("dan", "den", "tan", "ten")
        private val minuteNumbers = setOf("00", "15", "30", "45")
        private val minuteEndings = setOf(
            "", "da", "de", "ta", "te", "dan", "den", "tan", "ten", "a", "e", "ya", "ye", "daki", "deki", "taki", "teki",
        )
        private val hourEndings = setOf("da", "de", "ta", "te", "daki", "deki", "taki", "teki")
        private val genitiveParts = setOf("sabahin", "oglenin", "ogleninin", "ikindinin", "aksamin", "gecenin")
        private val leavingStems = listOf("cik", "yola", "ayril", "hareket", "hazir")
        private val hourFollowers = setOf(
            "gibi", "civari", "civarinda", "civarlari", "civarlarinda", "sulari", "sularinda", "bucuk", "bucukta", "de", "da", "te", "ta",
        )
        private val joiners = setOf("ile", "ve", "la", "le")

        /** "saat 8 ve 10da" */
        private val joiningWords = setOf("ve", "veya", "ya", "da", "de", "ile", "saat", "mi", "mu")
        private val partFollowers = setOf("da", "de", "mi", "mu")
        private val units = listOf(
            "dakika", "dk", "derece", "gun", "hafta", "saniye", "kilo", "km", "metre", "mm", "mili", "cm", "santi", "kisi", "yas", "saatlik", "saate", "saatte",
        )
        private val untilWords = setOf("kadar", "dek", "olana", "oluncaya")
        private val rangeWords = setOf("arasi", "arasinda", "civari", "civarinda", "gibi")

        /** "öbür gün", "ertesi gün" */
        private val nextDayWords = setOf("obur", "ertesi")

        /** What may stand between the times of two days that are one stretch: "bu akşam ve yarın sabah". */
        private val wordsBetweenDays = joiningWords + nextDayWords + setOf("yada", "bu", "gun", "gunu")
        private val otherDayWords = setOf("hafta", "haftaya", "haftasonu", "ertesi", "obur")
        private val temperatureVerbs = listOf("dus", "gerile", "yuksel", "ulas", "iner", "inec", "inebil", "inmez")
    }
}
