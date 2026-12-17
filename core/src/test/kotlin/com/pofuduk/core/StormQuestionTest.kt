package com.pofuduk.core

import com.pofuduk.core.conversation.ConversationManager
import com.pofuduk.core.conversation.DateReference
import com.pofuduk.core.conversation.WeatherAnswerEngine
import com.pofuduk.core.conversation.WeatherOutlookEngine
import com.pofuduk.core.conversation.WeatherQueryParser
import com.pofuduk.core.conversation.WeatherTopic
import com.pofuduk.core.model.Briefing
import com.pofuduk.core.model.CurrentWeather
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.util.localDate
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Owner's report: "dolu ne zaman yağacak" was answered with the rain's talk. Hail is looked for in the forecast first;
 * where it shows none, the answer comes from the thunderstorms hail comes with, and says so. Port of the iOS
 * `StormQuestionTests`; the hail condition itself is in `HailConditionTest`.
 */
class StormQuestionTest {
    private val parser = WeatherQueryParser()
    private val now = TestClock.date(hour = 9) // Saturday 14 November 2026, Istanbul

    private fun dayStart(offset: Int): Instant =
        now.localDate(TestClock.istanbul).plusDays(offset.toLong()).atStartOfDay(TestClock.istanbul).toInstant()

    private fun snapshot(
        current: WeatherCondition = WeatherCondition.CLOUDY,
        days: List<Pair<WeatherCondition, Int?>>,
        hourly: ((Int, Instant) -> HourlyForecast)? = null,
    ): WeatherSnapshot {
        val hours = TestClock.hours(72) { i, time ->
            hourly?.invoke(i, time) ?: HourlyForecast(
                time = time, temperature = 10.0, condition = WeatherCondition.CLOUDY,
                precipitationProbability = 5, precipitationMm = 0.0,
            )
        }
        val daily = days.mapIndexed { i, day ->
            DailyForecast(
                date = dayStart(i), minTemperature = 5.0, maxTemperature = 12.0, condition = day.first,
                precipitationProbability = day.second,
            )
        }
        val cur = CurrentWeather(now, 10.0, 9.0, current, humidity = 60, windSpeedKmh = 10.0)
        return TestClock.snapshot(hourly = hours, current = cur, now = now, daily = daily)
    }

    private fun briefing(text: String, snapshot: WeatherSnapshot): Briefing {
        val query = ConversationManager().interpret(text, now)
        return WeatherAnswerEngine().answer(query, snapshot, now)
    }

    private fun text(text: String, snapshot: WeatherSnapshot): String = briefing(text, snapshot).sentences.joinToString(" ")

    private val dryDays: List<Pair<WeatherCondition, Int?>> = List(10) { WeatherCondition.CLOUDY to 10 }

    private fun stormyHours(range: IntRange, probability: Int = 80): (Int, Instant) -> HourlyForecast = { i, time ->
        val storm = i in range
        HourlyForecast(
            time = time, temperature = 18.0,
            condition = if (storm) WeatherCondition.THUNDERSTORM else WeatherCondition.CLOUDY,
            precipitationProbability = if (storm) probability else 5, precipitationMm = if (storm) 2.0 else 0.0,
        )
    }

    // Parser

    @Test fun hailQuestionsAreHailQuestions() {
        for (question in listOf(
            "Dolu yağacak mı?", "Dolu ne zaman yağacak?", "Ne zaman dolu yağacak", "Dolu var mı?", "Yarın dolu yağar mı",
            "Dolu bekleniyor mu", "İstanbul'da dolu yağacak mı",
        )) {
            assertEquals(WeatherTopic.HAIL, parser.parse(question).topic, question)
        }
        assertEquals(DateReference.Tomorrow, parser.parse("Yarın dolu yağar mı").date)
        assertTrue(parser.parse("Dolu ne zaman yağacak?").asksWhen)
        assertEquals("İstanbul", parser.parse("İstanbul'da dolu yağacak mı").province?.name)
    }

    @Test fun thunderQuestionsAreThunderQuestions() {
        for (question in listOf(
            "Gök gürültüsü olacak mı?", "Yıldırım düşer mi", "Şimşek çakacak mı", "Bu akşam gök gürültülü mü",
            "Ne zaman gök gürültüsü olacak",
        )) {
            assertEquals(WeatherTopic.THUNDER, parser.parse(question).topic, question)
        }
    }

    @Test fun hailAndThunderNamedWithOtherPrecipitationStayRainQuestions() {
        assertEquals(WeatherTopic.RAIN, parser.parse("Dolu ya da kar yağacak mı").topic)
        assertEquals(WeatherTopic.RAIN, parser.parse("Yağmur ve dolu var mı").topic)
        assertEquals(WeatherTopic.RAIN, parser.parse("Gök gürültülü yağmur var mı").topic)
        assertEquals(WeatherTopic.RAIN, parser.parse("Sağanak ve dolu olacak mı").topic)
    }

    @Test fun hailEndingAndOtherQuestionsAboutItKeepTheirTopic() {
        assertEquals(WeatherTopic.RAIN_TIMING, parser.parse("Dolu ne zaman dinecek").topic)
        assertEquals(WeatherTopic.GOING_OUT, parser.parse("Dolu yağarsa dışarı çıkabilir miyim").topic)
        assertEquals(WeatherTopic.UMBRELLA, parser.parse("Dolu için şemsiye alayım mı").topic)
        assertEquals(WeatherTopic.CLOTHING, parser.parse("Dolu yağarsa ne giymeliyim").topic)
    }

    @Test fun howLongAStormLastsIsTheRainsEnding() {
        for (question in listOf(
            "Gök gürültüsü ne zaman geçecek", "Dolu ne zaman geçer", "Dolu ne kadar sürecek", "Gök gürültüsü devam edecek mi",
        )) {
            assertEquals(WeatherTopic.RAIN_TIMING, parser.parse(question).topic, question)
        }
    }

    @Test fun generalPrecipitationNamedWithHailIsARainQuestion() {
        assertEquals(WeatherTopic.RAIN, parser.parse("Yağış ya da dolu var mı").topic)
        assertEquals(WeatherTopic.RAIN, parser.parse("Yarın yağış ve gök gürültüsü olacak mı").topic)
        // "Dolu yağışı" is the hail's own fall.
        assertEquals(WeatherTopic.HAIL, parser.parse("Dolu yağışı ne zaman").topic)
    }

    @Test fun aPlaceCalledYildirimOrSimsekIsNoStorm() {
        assertEquals(WeatherTopic.OVERVIEW, parser.parse("Yıldırım'da hava nasıl?").topic)
        assertEquals(WeatherTopic.OVERVIEW, parser.parse("Şimşek'te yarın hava nasıl").topic)
    }

    /** Phone report: "Bursa Yıldırım hava durumu" (no apostrophe) read as lightning. Yıldırım is a district of Bursa. */
    @Test fun aPlaceCalledYildirimOrSimsekWithoutApostropheIsNoStorm() {
        for (question in listOf(
            "Bursa Yıldırım hava durumu", "bursa yıldırım hava durumu", "Yıldırım Bursa hava durumu", "Bursa Yıldırım hava nasıl",
            "Bursa Yıldırım yarın hava nasıl", "Bursa Yıldırım nasıl", "Bursa Yıldırım ilçesi hava durumu",
            "Bursa'nın Yıldırım ilçesinde hava nasıl", "Ankara Şimşek hava durumu",
        )) {
            val intent = parser.parse(question)
            assertEquals(WeatherTopic.OVERVIEW, intent.topic, question)
            assertNotNull(intent.province, question)
        }
        assertEquals("Bursa", parser.parse("Bursa Yıldırım hava durumu").province?.name)
        assertEquals(DateReference.Tomorrow, parser.parse("Bursa Yıldırım yarın hava nasıl").date)
        // The rain question about the district stays a rain question.
        assertEquals(WeatherTopic.RAIN, parser.parse("Bursa Yıldırım ilçesinde yarın yağmur var mı").topic)
    }

    /** The name with another topic of the question: it is that topic's question, about a place. */
    @Test fun aPlaceCalledYildirimKeepsTheTopicOfTheQuestion() {
        val cases = listOf(
            "Bursa Yıldırım yarın kaç derece" to WeatherTopic.TEMPERATURE, "Bursa Yıldırım rüzgar var mı" to WeatherTopic.WIND,
            "Bursa Yıldırım güneşli mi" to WeatherTopic.SUNNY, "Bursa Yıldırım kar yağacak mı" to WeatherTopic.SNOW,
            "Bursa Yıldırım ne giyeyim" to WeatherTopic.CLOTHING, "Bursa Yıldırım şemsiye lazım mı" to WeatherTopic.UMBRELLA,
            "Bursa Yıldırım yarın nasıl" to WeatherTopic.OVERVIEW, "Yıldırım Bursa yarın nasıl" to WeatherTopic.OVERVIEW,
            "Bursa Yıldırım Mimar Sinan hava durumu" to WeatherTopic.OVERVIEW, "Hava durumu Bursa Yıldırım" to WeatherTopic.OVERVIEW,
            "Bursa hava durumu Yıldırım" to WeatherTopic.OVERVIEW, "Bursa Yıldırım dolu var mı" to WeatherTopic.HAIL,
            "Yıldırım kaç derece" to WeatherTopic.TEMPERATURE, "Yıldırım Mahallesi hava durumu" to WeatherTopic.OVERVIEW,
        )
        for ((question, topic) in cases) assertEquals(topic, parser.parse(question).topic, question)
    }

    /** Not in the offline lists: the name is looked up like any other place. */
    @Test fun yildirimAloneBeforeHavaIsAPlaceToLookUp() {
        for (question in listOf(
            "Yıldırım hava durumu", "yıldırım havası", "Yıldırım hava nasıl", "Yıldırım için hava", "Yıldırım yarın hava nasıl",
            "Yıldırım bu akşam hava nasıl", "Hava durumu Yıldırım",
        )) {
            val intent = parser.parse(question)
            assertEquals(WeatherTopic.OVERVIEW, intent.topic, question)
            assertEquals("Yıldırım", intent.placeMention, question)
            assertTrue(intent.placeMentionIsGuess, question)
        }
        assertEquals("Şimşek", parser.parse("Şimşek hava durumu").placeMention)
    }

    /** The same words asked about as lightning stay storm questions, with a province or without. */
    @Test fun lightningAskedAboutNextToAProvinceIsStillAStormQuestion() {
        for (question in listOf(
            "Bursa'da yıldırım var mı", "Bursa yıldırım düşer mi", "Bursa yıldırım var mı hava",
            "İstanbul'da hava nasıl, yıldırım var mı", "Hava nasıl olacak, yıldırım düşer mi",
            "Hava nasıl, İstanbul'da yıldırım var mı", "Yarın Bursa Yıldırım var mı hava", "Bursa şimşek çakacak mı hava",
            "Hava durumu İstanbul yıldırım uyarısı var mı", "Bursa yıldırım yarın var mı hava durumu",
            "Yıldırım İstanbul düşer mi hava durumu", "Bursa yıldırım olabilir mi", "Bursa yıldırım yarın olacak mı",
            "Yıldırım ne zaman düşecek Bursa hava", "Bursa yıldırım riski var mı hava nasıl", "Bursa yıldırım varmı hava durumu",
            "Bursa'nın Yıldırım ilçesinde yıldırım düştü mü", "Yıldırım düşer mi", "Yıldırım çarpar mı",
        )) {
            assertEquals(WeatherTopic.THUNDER, parser.parse(question).topic, question)
        }
        // Going out and the umbrella are still those questions, as before.
        assertEquals(WeatherTopic.GOING_OUT, parser.parse("Yıldırım olduğunda dışarı çıkabilir miyim").topic)
        assertEquals(WeatherTopic.CLOTHING, parser.parse("Yıldırım düşerse ne giymeliyim").topic)
    }

    @Test fun askingWhereItFallsOrUsingOtherWordsIsStillAStormQuestion() {
        assertEquals(WeatherTopic.HAIL, parser.parse("Şu an dışarıda dolu yağıyor mu").topic)
        assertEquals(WeatherTopic.THUNDER, parser.parse("Dışarıda gök gürültüsü var mı").topic)
        assertEquals(WeatherTopic.THUNDER, parser.parse("Gök gürlüyor mu").topic)
        assertEquals(WeatherTopic.THUNDER, parser.parse("Yarın gök gürler mi").topic)
    }

    @Test fun hailAndThunderLookAheadWhenNoDayIsNamed() {
        assertTrue(ConversationManager().interpret("Dolu ne zaman yağacak?", now).looksAhead)
        assertFalse(ConversationManager().interpret("Yarın dolu yağacak mı?", now).looksAhead)
        // "Yarın hava nasıl?" and then "Dolu ne zaman yağacak?": asking when is not asking about tomorrow.
        val asking = ConversationManager()
        asking.interpret("Yarın hava nasıl?", now)
        val asksWhen = asking.interpret("Dolu ne zaman yağacak?", now)
        assertEquals(WeatherTopic.HAIL, asksWhen.topic)
        assertTrue(asksWhen.looksAhead)
        // Without "ne zaman" a follow-up keeps the day.
        val following = ConversationManager()
        following.interpret("Yarın hava nasıl?", now)
        assertFalse(following.interpret("Gök gürültüsü olacak mı?", now).looksAhead)
        // The same for thunder: asking when looks ahead.
        val thunder = ConversationManager()
        thunder.interpret("Yarın hava nasıl?", now)
        val thunderWhen = thunder.interpret("Ne zaman gök gürültüsü olacak", now)
        assertEquals(WeatherTopic.THUNDER, thunderWhen.topic)
        assertTrue(thunderWhen.looksAhead)
    }

    // Hail

    @Test fun hailWithNoThunderstormSaysWhatItLooksAtAndThatNoneIsSeen() {
        val answer = text("Dolu ne zaman yağacak?", snapshot(days = dryDays))
        assertTrue(answer.startsWith("Önümüzdeki 9 günde dolu ve gök gürültülü sağanak görünmüyor."), answer)
        assertFalse(answer.contains("dolu da beklemiyorum"), "what the forecast shows is said, not a promise: $answer")
        assertContains(answer, "Daha uzak günler için şu an tahminim yok.")
        assertFalse(answer.contains(WeatherOutlookEngine.HAIL_PREFACE), "nothing was found to stand in for hail")
        assertFalse(answer.contains(WeatherOutlookEngine.HAIL_CAVEAT), "no storm, nothing to be careful about")
        assertNull(briefing("Dolu ne zaman yağacak?", snapshot(days = dryDays)).action, "no long-range data for storms")
    }

    @Test fun hailThatIsNotAboutRainWhileItRainsNow() {
        // The owner's case: it rains now, and the answer must not be "Şu an yağmur var; sürüp sürmeyeceği kesin değil".
        val days = dryDays.toMutableList().also { it[3] = WeatherCondition.THUNDERSTORM to 70 }
        val answer = text("Dolu ne zaman yağacak?", snapshot(current = WeatherCondition.RAIN, days = days))
        assertTrue(answer.startsWith(WeatherOutlookEngine.HAIL_PREFACE), "no hail in the forecast, the storm stands in: $answer")
        assertContains(answer, "İlk gök gürültülü sağanak ihtimali Salı günü görünüyor; yağış ihtimali yüzde 70.")
        assertTrue(answer.endsWith(WeatherOutlookEngine.HAIL_CAVEAT), answer)
        assertFalse(answer.contains("sürüp sürmeyeceği kesin değil"), answer)
    }

    @Test fun hailTomorrowIsSaidAsTomorrow() {
        val days = dryDays.toMutableList().also { it[1] = WeatherCondition.THUNDERSTORM to 60 }
        assertContains(text("Dolu var mı?", snapshot(days = days)), "İlk gök gürültülü sağanak ihtimali yarın görünüyor")
    }

    @Test fun aThunderstormLaterTodayAnswersAtOnce() {
        val answer = text("Dolu ne zaman yağacak?", snapshot(days = dryDays, hourly = stormyHours(15..17)))
        assertContains(answer, "Bugün saat 15.00 civarında gök gürültülü sağanak bekleniyor.")
        assertTrue(answer.startsWith(WeatherOutlookEngine.HAIL_PREFACE), answer)
        assertTrue(answer.endsWith(WeatherOutlookEngine.HAIL_CAVEAT), answer)
        assertFalse(answer.contains("Önümüzdeki"), "settled today, the coming days are not searched")
    }

    @Test fun aThunderstormNowAnswersAtOnce() {
        val answer = text("Dolu var mı?", snapshot(current = WeatherCondition.THUNDERSTORM, days = dryDays))
        assertContains(answer, "Şu an gök gürültülü sağanak var.")
        assertTrue(answer.endsWith(WeatherOutlookEngine.HAIL_CAVEAT), answer)
    }

    @Test fun aWeakThunderstormChanceIsSaidAsAChance() {
        val faint = snapshot(days = dryDays, hourly = stormyHours(15..17, probability = 35))
        assertContains(text("Dolu ne zaman yağacak?", faint), "Bugün saat 15.00 civarında gök gürültülü sağanak ihtimali var.")
    }

    @Test fun aDoubtfulThunderstormDayIsNotCounted() {
        val days = dryDays.toMutableList().also { it[2] = WeatherCondition.THUNDERSTORM to 10 }
        assertFalse(text("Dolu ne zaman yağacak?", snapshot(days = days)).contains("İlk gök gürültülü"))
    }

    @Test fun hailOnANamedDay() {
        val days = dryDays.toMutableList().also { it[1] = WeatherCondition.THUNDERSTORM to 70 }
        val stormyTomorrow = snapshot(days = days, hourly = stormyHours(30..32, probability = 75))
        val answer = text("Yarın dolu yağacak mı?", stormyTomorrow)
        assertContains(answer, "Yarın saat")
        assertContains(answer, "gök gürültülü sağanak bekleniyor.")
        assertTrue(answer.endsWith(WeatherOutlookEngine.HAIL_CAVEAT), answer)

        val calm = text("Yarın dolu yağacak mı?", snapshot(days = dryDays))
        assertContains(calm, "Yarın dolu ve gök gürültülü sağanak görünmüyor.")
        assertFalse(calm.contains("dolu da beklemiyorum"), calm)
        assertFalse(calm.contains(WeatherOutlookEngine.HAIL_CAVEAT), calm)
    }

    @Test fun hailOnANamedDayWithRainSaysTheRain() {
        val rainy = snapshot(days = dryDays) { i, time ->
            val wet = i in 30..33
            HourlyForecast(
                time = time, temperature = 9.0, condition = if (wet) WeatherCondition.RAIN else WeatherCondition.CLOUDY,
                precipitationProbability = if (wet) 80 else 5, precipitationMm = if (wet) 2.0 else 0.0,
            )
        }
        val answer = text("Yarın dolu yağacak mı?", rainy)
        assertContains(answer, "Yarın dolu ve gök gürültülü sağanak görünmüyor.")
        assertContains(answer, "yağmur bekleniyor")
    }

    @Test fun aDayBeyondTheHoursIsAnsweredFromItsOwnForecast() {
        // The hourly data covers three days; Tuesday has the day's forecast only.
        val days = dryDays.toMutableList()
        days[3] = WeatherCondition.THUNDERSTORM to 70
        val stormy = text("Salı dolu yağacak mı?", snapshot(days = days))
        assertContains(stormy, "gök gürültülü sağanak ihtimali var. Yağış ihtimali yüzde 70.")
        assertTrue(stormy.endsWith(WeatherOutlookEngine.HAIL_CAVEAT), stormy)

        // A doubtful thunderstorm day is "none", and is not named again as a chance.
        days[3] = WeatherCondition.THUNDERSTORM to 10
        val doubtful = text("Salı dolu yağacak mı?", snapshot(days = days))
        assertContains(doubtful, "gök gürültülü sağanak görünmüyor.")
        assertFalse(doubtful.contains("ihtimali var"), doubtful)
        assertFalse(doubtful.contains(WeatherOutlookEngine.HAIL_CAVEAT), doubtful)

        days[3] = WeatherCondition.RAIN to 60
        val rainy = text("Salı dolu yağacak mı?", snapshot(days = days))
        assertContains(rainy, "gök gürültülü sağanak görünmüyor.")
        assertContains(rainy, "yağmur ihtimali var.")
        assertFalse(rainy.contains(WeatherOutlookEngine.HAIL_CAVEAT), rainy)
    }

    @Test fun theDaysOwnThunderstormForecastCountsWhenTheHoursDoNotShowIt() {
        val days = dryDays.toMutableList()
        days[1] = WeatherCondition.THUNDERSTORM to 70
        val answer = text("Yarın dolu yağacak mı?", snapshot(days = days))
        assertContains(answer, "Yarın gök gürültülü sağanak ihtimali var. Yağış ihtimali yüzde 70.")
        assertTrue(answer.endsWith(WeatherOutlookEngine.HAIL_CAVEAT), answer)

        // Not for a part of the day the day's figure does not speak for, and not for today, whose figure covers hours gone.
        val evening = text("Yarın akşam dolu yağar mı?", snapshot(days = days, hourly = stormyHours(30..32)))
        assertContains(evening, "gök gürültülü sağanak görünmüyor.")
        assertFalse(evening.contains(WeatherOutlookEngine.HAIL_CAVEAT), evening)
        days[0] = WeatherCondition.THUNDERSTORM to 70
        val today = text("Bugün dolu yağacak mı?", snapshot(days = days))
        assertContains(today, "gök gürültülü sağanak görünmüyor.")
    }

    @Test fun partsOfTheDayAreAnsweredForThatPart() {
        // Saturday 14 November, 09:00. The stormy hours are numbered from midnight: 19 is 19:00 today, 39 is 15:00 tomorrow.
        val hourAnswer = text("Yarın saat 15'te gök gürültüsü olacak mı", snapshot(days = dryDays, hourly = stormyHours(39..39)))
        assertEquals("Yarın saat 15.00 civarında gök gürültülü sağanak bekleniyor.", hourAnswer)

        val afternoonStorm = snapshot(days = dryDays, hourly = stormyHours(15..17))
        val notEvening = text("Bu akşam dolu yağacak mı?", afternoonStorm)
        assertContains(notEvening, "Bu akşam dolu ve gök gürültülü sağanak görünmüyor.")
        assertFalse(notEvening.contains(WeatherOutlookEngine.HAIL_CAVEAT), notEvening)

        val eveningStorm = text("Bu akşam dolu yağacak mı?", snapshot(days = dryDays, hourly = stormyHours(19..19)))
        assertContains(eveningStorm, "Bu akşam saat 19.00 civarında gök gürültülü sağanak bekleniyor.")
        assertTrue(eveningStorm.endsWith(WeatherOutlookEngine.HAIL_CAVEAT), eveningStorm)
    }

    @Test fun aStormInTheHoursOfALaterDayIsFoundWhateverTheDaySays() {
        // Tomorrow's own forecast says rain, one of its hours says thunderstorm: the question without a day finds it, as
        // the question about tomorrow does.
        val days = dryDays.toMutableList().also { it[1] = WeatherCondition.RAIN to 70 }
        val forecast = snapshot(days = days, hourly = stormyHours(40..41, probability = 70))
        val ahead = text("Dolu ne zaman yağacak?", forecast)
        assertContains(ahead, "İlk gök gürültülü sağanak ihtimali yarın görünüyor; yağış ihtimali yüzde 70.")
        assertContains(text("Yarın dolu yağacak mı?", forecast), "gök gürültülü sağanak bekleniyor.")
    }

    @Test fun aStrayThunderstormHourIsNotAChance() {
        val stray = text("Dolu ne zaman yağacak?", snapshot(days = dryDays, hourly = stormyHours(15..17, probability = 20)))
        assertFalse(stray.contains("Bugün saat"), stray)
        assertContains(stray, "Önümüzdeki 9 günde dolu ve gök gürültülü sağanak görünmüyor.")
    }

    @Test fun severalDaysSayTheHailPrefaceAndCaveatOnce() {
        // "Hafta sonu": Saturday (today) and Sunday, each with its own line, the preface first and the caveat last.
        val days = dryDays.toMutableList().also { it[1] = WeatherCondition.THUNDERSTORM to 70 }
        val stormySunday = snapshot(days = days, hourly = stormyHours(30..32, probability = 75))
        val answer = briefing("Hafta sonu dolu yağacak mı?", stormySunday).sentences
        assertEquals(WeatherOutlookEngine.HAIL_PREFACE, answer.first())
        assertEquals(WeatherOutlookEngine.HAIL_CAVEAT, answer.last())
        assertEquals(1, answer.count { it == WeatherOutlookEngine.HAIL_PREFACE }, "preface once")
        assertEquals(1, answer.count { it == WeatherOutlookEngine.HAIL_CAVEAT }, "caveat once")
        assertTrue(answer.any { it.startsWith("Bugün dolu ve gök gürültülü sağanak görünmüyor") }, answer.joinToString(" "))
        assertTrue(answer.any { it.contains("gök gürültülü sağanak bekleniyor") }, answer.joinToString(" "))

        // Nothing found: no preface (nothing stands in for hail) and no caveat.
        val calm = briefing("Hafta sonu dolu yağacak mı?", snapshot(days = dryDays)).sentences
        assertFalse(calm.contains(WeatherOutlookEngine.HAIL_PREFACE))
        assertFalse(calm.contains(WeatherOutlookEngine.HAIL_CAVEAT))
        assertEquals(2, calm.size, "one line for each day: $calm")
    }

    // Thunder

    @Test fun thunderHasNoHailTalk() {
        val answer = text("Gök gürültüsü olacak mı?", snapshot(days = dryDays))
        assertFalse(answer.contains("Dolu"), answer)
        assertContains(answer, "Önümüzdeki 9 günde gök gürültülü sağanak görünmüyor.")

        val stormy = text("Şimşek çakacak mı", snapshot(days = dryDays, hourly = stormyHours(15..17)))
        assertEquals("Bugün saat 15.00 civarında gök gürültülü sağanak bekleniyor.", stormy)
    }

    @Test fun thunderOnANamedDay() {
        assertContains(text("Yarın yıldırım düşer mi", snapshot(days = dryDays)), "Yarın gök gürültülü sağanak görünmüyor.")
        val days = dryDays.toMutableList().also { it[1] = WeatherCondition.THUNDERSTORM to 70 }
        val stormy = text("Yarın yıldırım düşer mi", snapshot(days = days, hourly = stormyHours(40..41)))
        assertContains(stormy, "gök gürültülü sağanak bekleniyor.")
        assertFalse(stormy.contains("Dolu"), stormy)
    }

    @Test fun aThunderstormOnALaterDayHasNoHailCaveat() {
        val days = dryDays.toMutableList().also { it[3] = WeatherCondition.THUNDERSTORM to 70 }
        assertEquals(
            "İlk gök gürültülü sağanak ihtimali Salı günü görünüyor; yağış ihtimali yüzde 70.",
            text("Gök gürültüsü olacak mı?", snapshot(days = days)),
        )
    }

    @Test fun hailAndThunderNeverOfferTheLongRangeScreen() {
        val forecast = snapshot(days = dryDays)
        for (question in listOf("Dolu ne zaman yağacak?", "Gök gürültüsü olacak mı?")) {
            val query = ConversationManager().interpret(question, now)
            assertFalse(WeatherAnswerEngine().needsLongRange(query, forecast, now), question)
        }
    }

    @Test fun theHailAnswerIsNeverTheRainAnswer() {
        // The owner's case: it rains now and the rain is a weak chance: the rain answer says it is not certain it goes on.
        val wet = snapshot(current = WeatherCondition.RAIN, days = dryDays) { i, time ->
            val weak = i in 9..10
            HourlyForecast(
                time = time, temperature = 10.0, condition = if (weak) WeatherCondition.RAIN else WeatherCondition.CLOUDY,
                precipitationProbability = if (weak) 40 else 5, precipitationMm = if (weak) 0.5 else 0.0,
            )
        }
        val rain = text("Yağmur ne zaman yağacak?", wet)
        assertContains(rain, "sürüp sürmeyeceği kesin değil", message = "the fixture must reproduce the report: $rain")
        val hail = text("Dolu ne zaman yağacak?", wet)
        assertNotEquals(rain, hail)
        assertFalse(hail.contains("sürüp sürmeyeceği kesin değil"), hail)
        assertContains(hail, "dolu ve gök gürültülü sağanak görünmüyor")
    }
}
