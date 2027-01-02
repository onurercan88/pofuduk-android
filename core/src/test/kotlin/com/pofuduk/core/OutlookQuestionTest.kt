package com.pofuduk.core

import com.pofuduk.core.conversation.ConversationManager
import com.pofuduk.core.conversation.DateReference
import com.pofuduk.core.conversation.OutlookDay
import com.pofuduk.core.conversation.WeatherAnswerEngine
import com.pofuduk.core.conversation.WeatherOutlookEngine
import com.pofuduk.core.conversation.WeatherQueryParser
import com.pofuduk.core.conversation.WeatherTopic
import com.pofuduk.core.conversation.outlookDays
import com.pofuduk.core.longrange.LongRangeForecastService
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.model.Briefing
import com.pofuduk.core.model.BriefingAction
import com.pofuduk.core.model.CurrentWeather
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.util.localDate
import kotlinx.coroutines.runBlocking
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Owner's report: "kar var mı / kar ne zaman yağacak" and "İstanbul'da ne zaman güneşli günler olacak" were both
 * answered with "Şu an yağmur var; sürüp sürmeyeceği kesin değil". Port of the iOS `OutlookQuestionTests`.
 */
class OutlookQuestionTest {
    private val parser = WeatherQueryParser()
    private val now = TestClock.date(hour = 9) // Saturday 14 November 2026, Istanbul

    private fun dayStart(offset: Int): Instant =
        now.localDate(TestClock.istanbul).plusDays(offset.toLong()).atStartOfDay(TestClock.istanbul).toInstant()

    private fun hour(time: Instant, temperature: Double, condition: WeatherCondition, probability: Int, mm: Double) =
        HourlyForecast(
            time = time, temperature = temperature, condition = condition,
            precipitationProbability = probability, precipitationMm = mm,
        )

    /** A snapshot with the given sky for each day, today first; dry hours unless [hourly] says otherwise. */
    private fun snapshot(
        current: WeatherCondition = WeatherCondition.CLOUDY,
        days: List<Pair<WeatherCondition, Int?>>,
        hourly: ((Int, Instant) -> HourlyForecast)? = null,
    ): WeatherSnapshot {
        val hours = TestClock.hours(72) { i, time ->
            hourly?.invoke(i, time) ?: hour(time, 10.0, WeatherCondition.CLOUDY, 5, 0.0)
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

    private fun longRangeDay(offset: Int, rain: Int? = null, snow: Int? = null) =
        OutlookDay(date = dayStart(offset), rainChance = rain, snowChance = snow)

    private fun briefing(text: String, snapshot: WeatherSnapshot, longRange: List<OutlookDay>? = null): Briefing {
        val query = ConversationManager().interpret(text, now)
        return WeatherAnswerEngine().answer(query, snapshot, now, longRange)
    }

    private fun text(text: String, snapshot: WeatherSnapshot, longRange: List<OutlookDay>? = null): String =
        briefing(text, snapshot, longRange).sentences.joinToString(" ")

    /** Ten dry days: nothing to find. */
    private val dryDays: List<Pair<WeatherCondition, Int?>> = List(10) { WeatherCondition.CLOUDY to 10 }

    private fun dryDaysWith(vararg changes: Pair<Int, Pair<WeatherCondition, Int?>>) =
        dryDays.toMutableList().also { days -> changes.forEach { days[it.first] = it.second } }

    // Parser

    @Test fun snowQuestions() {
        for (question in listOf(
            "Kar var mı?", "Kar ne zaman yağacak?", "Ne zaman kar yağacak?", "Yarın kar yağacak mı?",
            "İstanbul'da kar yağar mı", "Bu hafta kar var mı", "Kar yağışı olacak mı",
        )) {
            assertEquals(WeatherTopic.SNOW, parser.parse(question).topic, question)
        }
        assertEquals(WeatherTopic.SNOW, parser.parse("Kars'ta kar var mı").topic)
        assertEquals("Kars", parser.parse("Kars'ta kar var mı").province?.name)
        assertEquals(DateReference.Tomorrow, parser.parse("Yarın kar yağacak mı?").date)
    }

    @Test fun snowEndingAndOtherRainStayRainQuestions() {
        assertEquals(WeatherTopic.RAIN_TIMING, parser.parse("Kar ne zaman duracak?").topic)
        assertEquals(WeatherTopic.RAIN_TIMING, parser.parse("Kar yağışı ne zaman bitecek").topic)
        assertEquals(WeatherTopic.RAIN_TIMING, parser.parse("Yağmur ne zaman yağacak?").topic)
        assertEquals(WeatherTopic.RAIN, parser.parse("Yağmur ve kar var mı").topic)
        assertEquals(WeatherTopic.RAIN, parser.parse("Dolu ya da kar yağacak mı").topic)
        assertEquals(WeatherTopic.RAIN, parser.parse("Yağmur var mı?").topic)
        assertEquals(WeatherTopic.CLOTHING, parser.parse("Kar yağarsa ne giymeliyim").topic)
    }

    @Test fun wordsThatOnlyStartLikeSnowAreNot() {
        for (question in listOf("Karar verdim hava nasıl", "Kara yolu hava nasıl", "Karışık hava mı")) {
            assertNotEquals(WeatherTopic.SNOW, parser.parse(question).topic, question)
        }
        val karaman = parser.parse("Karaman'da hava nasıl")
        assertEquals("Karaman", karaman.province?.name)
        assertNotEquals(WeatherTopic.SNOW, karaman.topic)
    }

    @Test fun sunnyQuestions() {
        for (question in listOf(
            "İstanbul'da ne zaman güneşli günler olacak?", "Hava ne zaman açılacak?", "Bu hafta güneş görünecek mi?",
            "Hafta sonu hava güneşli mi?", "Yağmursuz günler ne zaman?", "Ne zaman hava güzel olacak",
            "Güneş ne zaman açacak", "Havalar ne zaman düzelecek",
        )) {
            assertEquals(WeatherTopic.SUNNY, parser.parse(question).topic, question)
        }
        assertEquals("İstanbul", parser.parse("İstanbul'da ne zaman güneşli günler olacak?").province?.name)
    }

    @Test fun sunAndRainEndingAreNotSunny() {
        assertEquals(WeatherTopic.SUN, parser.parse("Güneş ne zaman batacak?").topic)
        assertEquals(WeatherTopic.SUN, parser.parse("Güneş ne zaman doğacak").topic)
        assertEquals(WeatherTopic.SUN, parser.parse("Gün batımı kaçta").topic)
        assertEquals(WeatherTopic.RAIN_TIMING, parser.parse("Yağmur ne zaman duracak, hava ne zaman açılır").topic)
        assertEquals(WeatherTopic.CLOTHING, parser.parse("Güneşli bir günde ne giymeliyim").topic)
        assertEquals(WeatherTopic.UV, parser.parse("Güneş kremi sürmeli miyim").topic)
    }

    @Test fun onlyAnUndatedQuestionLooksAhead() {
        assertTrue(ConversationManager().interpret("Kar ne zaman yağacak?", now).looksAhead)
        assertFalse(ConversationManager().interpret("Yarın kar yağacak mı?", now).looksAhead)
        assertFalse(ConversationManager().interpret("Akşam kar var mı?", now).looksAhead)
        // "Yarın hava nasıl?" and then "Kar var mı?": still about tomorrow.
        val conversation = ConversationManager()
        conversation.interpret("Yarın hava nasıl?", now)
        val followUp = conversation.interpret("Kar var mı?", now)
        assertEquals(WeatherTopic.SNOW, followUp.topic)
        assertFalse(followUp.looksAhead)
    }

    // Snow outlook

    @Test fun snowThatIsNotFallingNowButComesInTheRegularForecast() {
        // The owner's case: it rains now, "Kar ne zaman yağacak?".
        val days = dryDaysWith(3 to (WeatherCondition.SNOW to 70))
        val answer = text("Kar ne zaman yağacak?", snapshot(current = WeatherCondition.RAIN, days = days))
        assertContains(answer, "Şu an yağmur var, kar değil.")
        assertContains(answer, "İlk kar ihtimali Salı günü görünüyor; yağış ihtimali yüzde 70.")
        assertFalse(answer.contains("sürüp sürmeyeceği kesin değil"), answer)
    }

    @Test fun snowTomorrowIsSaidAsTomorrow() {
        val days = dryDaysWith(1 to (WeatherCondition.SNOW to 60))
        assertContains(text("Kar var mı?", snapshot(days = days)), "İlk kar ihtimali yarın görünüyor")
    }

    @Test fun snowFallingNowOrLaterTodayAnswersAtOnce() {
        val falling = text("Kar var mı?", snapshot(current = WeatherCondition.SNOW, days = dryDays))
        assertEquals("Şu an kar yağıyor.", falling)

        val later = snapshot(days = dryDays) { i, time ->
            val snowy = i in 15..17
            hour(time, -1.0, if (snowy) WeatherCondition.SNOW else WeatherCondition.CLOUDY, if (snowy) 80 else 5,
                if (snowy) 1.0 else 0.0)
        }
        assertContains(text("Kar ne zaman yağacak?", later), "Bugün saat 15.00 civarında kar bekleniyor.")
    }

    @Test fun noSnowIsSaidWithTheDaysLookedAt() {
        val answer = text("Kar ne zaman yağacak?", snapshot(days = dryDays))
        assertContains(answer, "Önümüzdeki 9 günde kar görünmüyor.")
        assertContains(answer, "Daha uzak günler için şu an tahminim yok.")
        assertNull(briefing("Kar ne zaman yağacak?", snapshot(days = dryDays)).action, "no report, no button")
    }

    @Test fun sleetIsNotCalledSnow() {
        val days = dryDaysWith(2 to (WeatherCondition.SLEET to 65))
        val answer = text("Kar ne zaman yağacak?", snapshot(days = days))
        assertContains(answer, "Karla karışık yağmur ihtimali Pazartesi günü")
        assertFalse(answer.contains("İlk kar ihtimali"), answer)
    }

    @Test fun aDoubtfulSnowDayIsNotCountedAsSnow() {
        val days = dryDaysWith(2 to (WeatherCondition.SNOW to 10))
        assertFalse(text("Kar ne zaman yağacak?", snapshot(days = days)).contains("İlk kar ihtimali"))
    }

    @Test fun snowInTheLongRangeReportOpensItsScreen() {
        val longRange = (1..15).map { longRangeDay(it, rain = 30, snow = if (it >= 12) 45 else 0) }
        val answer = briefing("Kar ne zaman yağacak?", snapshot(days = dryDays), longRange)
        val joined = answer.sentences.joinToString(" ")
        assertContains(joined, "Uzun vadeli tahminde ilk kar ihtimali 26 Kasım Perşembe civarında görünüyor, yüzde 45 kadar.")
        assertContains(joined, "O kadar uzak günler daha belirsiz.")
        assertEquals(WeatherOutlookEngine.DETAIL_SENTENCE, answer.sentences.last())
        assertEquals(BriefingAction.OpenLongRange(null), answer.action)
    }

    @Test fun theButtonOpensTheNamedPlace() {
        val query = ConversationManager().interpret("Kars'ta kar ne zaman yağacak?", now)
        val kars = requireNotNull(query.province)
        val longRange = (1..15).map { longRangeDay(it, rain = 30, snow = 0) }
        val answer = WeatherAnswerEngine().answer(query, snapshot(days = dryDays), now, longRange)
        assertEquals(BriefingAction.OpenLongRange(kars.place), answer.action)
    }

    @Test fun noSnowInformationInTheReportIsNotNoSnow() {
        val longRange = (1..15).map { longRangeDay(it, rain = 30, snow = null) }
        val answer = text("Kar ne zaman yağacak?", snapshot(days = dryDays), longRange)
        assertContains(answer, "Uzun vadeli tahminde kar bilgisi yok.")
        assertFalse(answer.contains("O kadar uzak günler daha belirsiz."), answer)
    }

    @Test fun partialLongRangeDaysAreNotUsed() {
        val longRange = (1..15).map { longRangeDay(it, rain = 30, snow = 0) } +
            OutlookDay(date = dayStart(16), isPartial = true, rainChance = 30, snowChance = 90)
        assertFalse(text("Kar ne zaman yağacak?", snapshot(days = dryDays), longRange).contains("ilk kar ihtimali"))
    }

    // Sunny outlook

    @Test fun sunnyDaysAreFoundInTheRegularForecast() {
        val days = dryDaysWith(
            0 to (WeatherCondition.RAIN to 80), 1 to (WeatherCondition.RAIN to 70), 2 to (WeatherCondition.RAIN to 60),
            3 to (WeatherCondition.PARTLY_CLOUDY to 10), 4 to (WeatherCondition.CLEAR to 5),
        )
        val answer = text("İstanbul'da ne zaman güneşli günler olacak?", snapshot(current = WeatherCondition.RAIN, days = days))
        assertContains(answer, "Şu an yağmur var.")
        assertContains(answer, "Salı günü hava")
        assertContains(answer, "güneşli ya da parçalı bulutlu 2 gün var")
        assertFalse(answer.contains("sürüp sürmeyeceği kesin değil"), answer)
    }

    @Test fun aRainyDayIsNotSunnyEvenIfItsSkyIsClearInTheSummary() {
        val days = dryDaysWith(2 to (WeatherCondition.CLEAR to 80))
        assertFalse(text("Ne zaman güneşli günler olacak?", snapshot(days = days)).contains("Pazartesi günü hava"))
    }

    @Test fun sunnyFromTheLongRangeSaysOnlyThatItIsDry() {
        val days: List<Pair<WeatherCondition, Int?>> = List(10) { WeatherCondition.RAIN to 80 }
        val longRange = (1..15).map { longRangeDay(it, rain = if (it >= 11) 10 else 70) }
        val answer = briefing("Ne zaman güneşli günler olacak?", snapshot(days = days), longRange)
        val joined = answer.sentences.joinToString(" ")
        assertContains(joined, "Yağış ihtimalinin düşük olduğu ilk gün 25 Kasım Çarşamba civarında.")
        assertContains(joined, "Güneş mi bulut mu olacağı o kadar uzak günler için kesin değil.")
        assertFalse(joined.contains("güneşli"), "a dry day is not called sunny: $joined")
        assertEquals(BriefingAction.OpenLongRange(null), answer.action)
    }

    @Test fun noSunnyDayIsSaidHonestly() {
        val days: List<Pair<WeatherCondition, Int?>> = List(10) { WeatherCondition.RAIN to 80 }
        val answer = text("Ne zaman güneşli günler olacak?", snapshot(days = days))
        assertContains(answer, "Önümüzdeki 9 günde belirgin bir güneşli gün görünmüyor.")
        assertContains(answer, "Daha uzak günler için şu an tahminim yok.")
    }

    // Rain outlook

    @Test fun whenWillItRainLooksAheadWhenTodayIsDry() {
        val days = dryDaysWith(2 to (WeatherCondition.RAIN to 70))
        assertContains(
            text("Yağmur ne zaman yağacak?", snapshot(days = days)),
            "Bugün yağış beklenmiyor. Bir sonraki yağmur ihtimali Pazartesi günü görünüyor; yağış ihtimali yüzde 70.",
        )
    }

    @Test fun whenWillItRainKeepsItsAnswerWhileItIsRaining() {
        val later = TestClock.date(hour = 15)
        val rainy = MockWeatherData.snapshot(MockWeatherData.Scenario.RAINY_AFTERNOON, later)
        val query = ConversationManager().interpret("Yağmur ne zaman yağacak?", later)
        val engine = WeatherAnswerEngine()
        assertFalse(engine.needsLongRange(query, rainy, later))
        assertNull(engine.answer(query, rainy, later).action)
    }

    // A named day

    @Test fun aSnowQuestionWithADayAnswersForThatDay() {
        val tomorrowSnow = snapshot(days = dryDays) { i, time ->
            val snowy = i in 30..33 // tomorrow 06:00-09:00
            hour(time, -2.0, if (snowy) WeatherCondition.SNOW else WeatherCondition.CLOUDY, if (snowy) 85 else 5,
                if (snowy) 1.0 else 0.0)
        }
        val yes = text("Yarın kar yağacak mı?", tomorrowSnow)
        assertContains(yes, "06.00")
        assertFalse(yes.contains("kar beklenmiyor"), yes)

        assertContains(text("Yarın kar yağacak mı?", snapshot(days = dryDays)), "kar beklenmiyor")
        assertNull(briefing("Yarın kar yağacak mı?", snapshot(days = dryDays)).action)
    }

    @Test fun aDayForecastThatSaysSnowIsNotAnsweredNoSnow() {
        val days = dryDaysWith(1 to (WeatherCondition.SNOW to 70))
        assertContains(text("Yarın kar yağacak mı?", snapshot(days = days)), "kar ihtimali var. Yağış ihtimali yüzde 70.")
    }

    @Test fun aSunnyQuestionWithADayGivesThatDaysWeather() {
        val answer = text("Yarın hava güneşli mi?", snapshot(days = dryDays))
        assertFalse(answer.contains("Daha uzak günler"), answer)
        assertTrue(answer.isNotEmpty())
    }

    // Found in review

    /** Rain and snow by hour of today. */
    private fun rainThenSnow(
        current: WeatherCondition = WeatherCondition.CLOUDY, rain: IntRange, snow: IntRange,
    ): WeatherSnapshot = snapshot(current = current, days = dryDays) { i, time ->
        val condition = if (i in rain) WeatherCondition.RAIN else if (i in snow) WeatherCondition.SNOW else WeatherCondition.CLOUDY
        val cloudy = condition == WeatherCondition.CLOUDY
        hour(time, 0.0, condition, if (cloudy) 5 else 80, if (cloudy) 0.0 else 1.0)
    }

    @Test fun snowAfterRainIsNotAnsweredNoSnow() {
        for (question in listOf("Bu akşam kar var mı?", "Bugün kar yağacak mı?", "Kar ne zaman yağacak?")) {
            for (snapshot in listOf(
                rainThenSnow(rain = 18..19, snow = 21..22), // a dry hour in between
                rainThenSnow(rain = 17..19, snow = 20..21), // one wet period, mostly rain
            )) {
                val answer = text(question, snapshot)
                assertFalse(answer.contains("kar beklenmiyor"), "$question: $answer")
                assertTrue(answer.contains("kar bekleniyor"), "$question: $answer")
            }
        }
    }

    @Test fun rainTurningToSnowSaysWhenTheSnowStarts() {
        val turning = rainThenSnow(current = WeatherCondition.RAIN, rain = 9..10, snow = 11..15)
        for (question in listOf("Kar ne zaman yağacak?", "Bugün kar yağacak mı?")) {
            val answer = text(question, turning)
            assertTrue(answer.contains("saat 11.00 civarında kar bekleniyor"), "$question: $answer")
        }
    }

    @Test fun snowThatAlreadyFellIsNotStillExpected() {
        val days = dryDaysWith(0 to (WeatherCondition.SNOW to 80))
        assertContains(text("Bugün kar yağacak mı?", snapshot(days = days)), "kar beklenmiyor")
    }

    @Test fun sunThatComesOutLaterTodayIsSaid() {
        val days = dryDaysWith(1 to (WeatherCondition.RAIN to 80))
        val clearing = snapshot(current = WeatherCondition.RAIN, days = days) { i, time ->
            val raining = i < 12
            hour(time, 10.0, if (raining) WeatherCondition.RAIN else WeatherCondition.CLEAR, if (raining) 80 else 5,
                if (raining) 1.0 else 0.0)
        }
        assertContains(text("Güneş ne zaman açacak?", clearing), "Bugün saat 12.00 civarında hava açılacak gibi görünüyor.")
    }

    @Test fun dryButCloudyDaysComeBeforeTheLongRange() {
        val longRange = (1..15).map { longRangeDay(it, rain = 10) }
        val answer = text("Ne zaman güneşli günler olacak?", snapshot(days = dryDays), longRange)
        assertContains(answer, "yağışsız ama")
        assertFalse(answer.contains("Yağış ihtimalinin düşük olduğu ilk gün"), answer)
    }

    @Test fun snowTheReportShowsInTheFirstDaysIsNotLeftOut() {
        val longRange = (1..15).map { longRangeDay(it, rain = 30, snow = if (it == 5) 60 else 0) }
        val answer = text("Kar ne zaman yağacak?", snapshot(days = dryDays), longRange)
        assertContains(answer, "yüzde 60 kar ihtimali var; günlük tahmin henüz kar göstermiyor.")
        assertFalse(answer.contains("kar görünmüyor"), answer)
    }

    @Test fun daysWithoutSnowInformationAreNotCalledSnowless() {
        val longRange = (1..15).map { longRangeDay(it, rain = 30, snow = if (it <= 11) 0 else null) }
        val answer = text("Kar ne zaman yağacak?", snapshot(days = dryDays), longRange)
        assertContains(answer, "Önümüzdeki 11 günde kar görünmüyor.")
        assertContains(answer, "Daha uzak günler için kar bilgisi yok.")
    }

    @Test fun askingWhenIsNotAskingAboutTheDayBefore() {
        val conversation = ConversationManager()
        conversation.interpret("Yarın hava nasıl?", now)
        val query = conversation.interpret("Kar ne zaman yağacak?", now)
        assertEquals(DateReference.Today, query.date)
        assertTrue(query.looksAhead)
    }

    @Test fun otherTopicsAreNotTakenForSunOrCloth() {
        val expected = listOf(
            "Açık hava konserine gideceğim, yağmur yağacak mı?" to WeatherTopic.RAIN,
            "Açık havada yürüyüş yapabilir miyim?" to WeatherTopic.GOING_OUT,
            "Hava güzelse dışarı çıkabilir miyim?" to WeatherTopic.GOING_OUT,
            "Güneş ne zaman çıkacak?" to WeatherTopic.SUNNY,
            "Güneş ne zaman çıkar" to WeatherTopic.SUNNY,
            "Güzel günler ne zaman gelecek" to WeatherTopic.SUNNY,
            "Karlar ne zaman yağacak?" to WeatherTopic.SNOW,
            "Karlar yağacak mı?" to WeatherTopic.SNOW,
            "Teşekkürler, güzel günler" to WeatherTopic.THANKS,
        )
        for ((question, topic) in expected) {
            assertEquals(topic, parser.parse(question).topic, question)
        }
    }

    // Which questions fetch the long-range report

    @Test fun onlyTheOutlookQuestionsNeedTheLongRangeReport() {
        val engine = WeatherAnswerEngine()
        val dry = snapshot(days = dryDays)
        fun needs(question: String) = engine.needsLongRange(ConversationManager().interpret(question, now), dry, now)
        assertTrue(needs("Kar ne zaman yağacak?"))
        assertTrue(needs("Ne zaman güneşli günler olacak?"))
        assertTrue(needs("Yağmur ne zaman yağacak?")) // dry today, so it looks ahead
        assertFalse(needs("Yarın kar yağacak mı?"))
        assertFalse(needs("Yarın hava güneşli mi?"))
        assertFalse(needs("Hava nasıl?"))
        assertFalse(needs("Yağmur var mı?"))
    }

    @Test fun theDemoLongRangeReportFeedsTheOutlook() = runBlocking {
        val analysis = LongRangeForecastService.demo(now = { now }, snowy = true).analysis(MockWeatherData.istanbul)
        val days = analysis.outlookDays
        assertEquals(analysis.days.size, days.size)
        assertEquals(analysis.days.map { it.date }, days.map { it.date })

        val answer = briefing("Kar ne zaman yağacak?", MockWeatherData.snapshot(MockWeatherData.Scenario.SUNNY, now), days)
        assertEquals(BriefingAction.OpenLongRange(null), answer.action)
        assertEquals(WeatherOutlookEngine.DETAIL_SENTENCE, answer.sentences.last())
    }
}
