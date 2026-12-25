package com.pofuduk.core

import com.pofuduk.core.conversation.ConversationManager
import com.pofuduk.core.conversation.WeatherAnswerEngine
import com.pofuduk.core.conversation.WeatherOutlookEngine
import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.engine.CharacterPersonalityEngine
import com.pofuduk.core.engine.DayOutlookEngine
import com.pofuduk.core.engine.PrecipitationKind
import com.pofuduk.core.engine.WeatherSummaryEngine
import com.pofuduk.core.model.Briefing
import com.pofuduk.core.model.CurrentWeather
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.provider.AppleWeatherConditionMapper
import com.pofuduk.core.provider.CurrentConditionsReconciler
import com.pofuduk.core.store.CoreJson
import com.pofuduk.core.util.localDate
import kotlinx.serialization.builtins.ListSerializer
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Hail as a condition of its own: Apple Weather reports it, and it used to be folded into sleet ("karla karışık
 * yağmur"). The hail questions look for it first and only then at the thunderstorms it comes with. Port of the iOS
 * `HailConditionTests`.
 */
class HailConditionTest {
    private val now = TestClock.date(hour = 9) // Saturday 14 November 2026, Istanbul
    private val localCaveat = WeatherOutlookEngine.HAIL_LOCAL_CAVEAT

    private fun dayStart(offset: Int): Instant =
        now.localDate(TestClock.istanbul).plusDays(offset.toLong()).atStartOfDay(TestClock.istanbul).toInstant()

    /** Hours are numbered from Saturday midnight: 15 is 15:00 today, 40 is 16:00 tomorrow. */
    private fun forecastHours(
        vararg spans: Pair<IntRange, WeatherCondition>,
        probability: Int = 80,
    ): (Int, Instant) -> HourlyForecast = { i, time ->
        val span = spans.firstOrNull { i in it.first }
        if (span != null) {
            HourlyForecast(
                time = time, temperature = 12.0, condition = span.second,
                precipitationProbability = probability, precipitationMm = 2.0,
            )
        } else {
            HourlyForecast(
                time = time, temperature = 12.0, condition = WeatherCondition.CLOUDY,
                precipitationProbability = 5, precipitationMm = 0.0,
            )
        }
    }

    private val cloudy = forecastHours()

    private fun snapshot(
        current: WeatherCondition = WeatherCondition.CLOUDY,
        days: List<Pair<WeatherCondition, Int?>>,
        hourly: (Int, Instant) -> HourlyForecast,
    ): WeatherSnapshot {
        val hours = TestClock.hours(72, hourly)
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

    // The condition

    @Test fun appleHailIsHailAndTheWinterMixStaysSleet() {
        assertEquals(WeatherCondition.HAIL, AppleWeatherConditionMapper.condition("hail"))
        assertEquals(WeatherCondition.SLEET, AppleWeatherConditionMapper.condition("sleet"))
        assertEquals(WeatherCondition.SLEET, AppleWeatherConditionMapper.condition("wintryMix"))
    }

    @Test fun hailHasItsOwnWordsAndCountsAsPrecipitation() {
        assertTrue(WeatherCondition.HAIL.isPrecipitation)
        assertEquals("dolu yağışlı", TurkishFormatting.conditionName(WeatherCondition.HAIL))
        assertEquals("dolu", CharacterPersonalityEngine.precipitationNoun(WeatherCondition.HAIL))
        val serializer = ListSerializer(WeatherCondition.serializer())
        val json = CoreJson.encodeToString(serializer, listOf(WeatherCondition.HAIL))
        assertEquals(listOf(WeatherCondition.HAIL), CoreJson.decodeFromString(serializer, json))
    }

    @Test fun aHailRunIsAHailPeriodThatIsLikely() {
        val hours = TestClock.hours(72, forecastHours(15..17 to WeatherCondition.HAIL))
        val outlook = WeatherSummaryEngine().precipitationOutlook(hours.subList(12, 21))
        assertNotNull(outlook)
        assertEquals(PrecipitationKind.HAIL, outlook.kind)
        assertTrue(outlook.isLikely)
    }

    // Hail questions with hail in the forecast

    @Test fun hailLaterTodayIsSaidWithItsOwnWords() {
        val forecast = snapshot(days = dryDays, hourly = forecastHours(15..17 to WeatherCondition.HAIL))
        assertEquals("Bugün saat 15.00 civarında dolu bekleniyor. $localCaveat", text("Dolu ne zaman yağacak?", forecast))
    }

    @Test fun hailFallingNowIsSaidAtOnce() {
        val forecast = snapshot(current = WeatherCondition.HAIL, days = dryDays, hourly = cloudy)
        assertEquals("Şu an dolu yağıyor. $localCaveat", text("Dolu yağıyor mu?", forecast))
    }

    @Test fun hailOnALaterDayIsFoundByTheDayOrByItsHours() {
        var days = dryDays.toMutableList().also { it[3] = WeatherCondition.HAIL to 70 }
        assertEquals(
            "İlk dolu ihtimali Salı günü görünüyor; yağış ihtimali yüzde 70. $localCaveat",
            text("Dolu ne zaman yağacak?", snapshot(days = days, hourly = cloudy)),
        )

        // Tomorrow's own forecast says rain, one of its hours says hail.
        days = dryDays.toMutableList().also { it[1] = WeatherCondition.RAIN to 70 }
        val forecast = snapshot(days = days, hourly = forecastHours(40..41 to WeatherCondition.HAIL, probability = 70))
        assertEquals(
            "İlk dolu ihtimali yarın görünüyor; yağış ihtimali yüzde 70. $localCaveat",
            text("Dolu ne zaman yağacak?", forecast),
        )
    }

    @Test fun hailIsLookedForBeforeThunderstorms() {
        // A storm this afternoon, hail on Wednesday: the hail is what was asked.
        val days = dryDays.toMutableList().also { it[4] = WeatherCondition.HAIL to 60 }
        val forecast = snapshot(days = days, hourly = forecastHours(15..17 to WeatherCondition.THUNDERSTORM))
        val answer = text("Dolu ne zaman yağacak?", forecast)
        assertTrue(answer.startsWith("İlk dolu ihtimali Çarşamba günü görünüyor"), answer)
        assertFalse(answer.contains("gök gürültülü"), answer)
        assertFalse(answer.contains(WeatherOutlookEngine.HAIL_PREFACE), answer)
    }

    @Test fun hailOnANamedDay() {
        val hours = forecastHours(40..41 to WeatherCondition.HAIL)
        assertEquals(
            "Yarın saat 16.00 civarında dolu bekleniyor. $localCaveat",
            text("Yarın dolu yağacak mı?", snapshot(days = dryDays, hourly = hours)),
        )

        // The day's own forecast says hail, its hours do not.
        var days = dryDays.toMutableList().also { it[1] = WeatherCondition.HAIL to 70 }
        assertEquals(
            "Yarın dolu ihtimali var. Yağış ihtimali yüzde 70. $localCaveat",
            text("Yarın dolu yağacak mı?", snapshot(days = days, hourly = cloudy)),
        )

        // A day beyond the hours: the day's forecast only, and a doubtful one is not named as a chance.
        days = dryDays.toMutableList().also { it[3] = WeatherCondition.HAIL to 70 }
        val tuesday = text("Salı dolu yağacak mı?", snapshot(days = days, hourly = cloudy))
        assertTrue(tuesday.contains("dolu ihtimali var. Yağış ihtimali yüzde 70."), tuesday)
        assertTrue(tuesday.endsWith(localCaveat), tuesday)
        days[3] = WeatherCondition.HAIL to 10
        val doubtful = text("Salı dolu yağacak mı?", snapshot(days = days, hourly = cloudy))
        assertTrue(doubtful.contains("dolu ve gök gürültülü sağanak görünmüyor."), doubtful)
        assertFalse(doubtful.contains("ihtimali var"), doubtful)
        assertFalse(doubtful.contains(localCaveat), doubtful)
    }

    @Test fun severalDaysSayTheirOwnKindAndEndWithOneCaveat() {
        // Saturday a thunderstorm, Sunday hail: nothing stands in for hail on Sunday, so no preface; the thunderstorm
        // found makes the answer end with the caveat that it does not tell where the hail falls.
        val forecast = snapshot(
            days = dryDays,
            hourly = forecastHours(15..17 to WeatherCondition.THUNDERSTORM, 30..32 to WeatherCondition.HAIL),
        )
        assertEquals(
            listOf(
                "Bugün saat 15.00 civarında gök gürültülü sağanak bekleniyor.",
                "Yarın saat 06.00 civarında dolu bekleniyor.",
                WeatherOutlookEngine.HAIL_CAVEAT,
            ),
            briefing("Hafta sonu dolu yağacak mı?", forecast).sentences,
        )
        // Hail on both days: only the local caveat, once.
        val both = snapshot(
            days = dryDays,
            hourly = forecastHours(15..17 to WeatherCondition.HAIL, 30..32 to WeatherCondition.HAIL),
        )
        val sentences = briefing("Hafta sonu dolu yağacak mı?", both).sentences
        assertEquals(1, sentences.count { it == localCaveat }, "$sentences")
        assertEquals(localCaveat, sentences.last())
        assertFalse(sentences.contains(WeatherOutlookEngine.HAIL_PREFACE))
    }

    @Test fun hailNamedDayWhileItFallsAndPartsOfTheDay() {
        // Falling now, asked about today by name.
        val falling = snapshot(current = WeatherCondition.HAIL, days = dryDays, hourly = forecastHours(9..10 to WeatherCondition.HAIL))
        assertEquals("Şu an dolu yağıyor. $localCaveat", text("Bugün dolu yağıyor mu?", falling))

        // Hail tomorrow at 16:00: the evening has none, the afternoon hour is named without repeating its time.
        val forecast = snapshot(days = dryDays, hourly = forecastHours(40..40 to WeatherCondition.HAIL))
        assertEquals(
            "Yarın saat 16.00 civarında dolu bekleniyor. $localCaveat",
            text("Yarın saat 16'da dolu yağar mı?", forecast),
        )
        val evening = text("Yarın akşam dolu yağar mı?", forecast)
        assertTrue(evening.startsWith("Yarın akşam dolu ve gök gürültülü sağanak görünmüyor."), evening)
        assertFalse(evening.contains(localCaveat), evening)
    }

    @Test fun weakAndStrayHailAreNotPromises() {
        // 40 %: a chance, not an expectation.
        val weak = snapshot(days = dryDays, hourly = forecastHours(15..16 to WeatherCondition.HAIL, probability = 40))
        assertEquals("Bugün saat 15.00 civarında dolu ihtimali var. $localCaveat", text("Dolu ne zaman yağacak?", weak))
        // 20 %: a stray hour is nothing, and a doubtful hail day is not counted either.
        val stray = text(
            "Dolu ne zaman yağacak?",
            snapshot(days = dryDays, hourly = forecastHours(15..16 to WeatherCondition.HAIL, probability = 20)),
        )
        assertTrue(stray.startsWith("Önümüzdeki 9 günde dolu ve gök gürültülü sağanak görünmüyor."), stray)
        val days = dryDays.toMutableList().also { it[2] = WeatherCondition.HAIL to 10 }
        val doubtful = text("Dolu ne zaman yağacak?", snapshot(days = days, hourly = cloudy))
        assertFalse(doubtful.contains("İlk dolu"), doubtful)
    }

    @Test fun rainTurningToHailIsToldAsHail() {
        // It rains now; hail is forecast next, or after dry hours.
        for ((hours, words) in listOf(
            10..11 to "saat 10.00 civarında doluya dönmesi bekleniyor",
            15..16 to "ara verebilir; saat 15.00 civarında dolu bekleniyor",
        )) {
            val forecast = snapshot(current = WeatherCondition.RAIN, days = dryDays, hourly = forecastHours(hours to WeatherCondition.HAIL))
            val rain = text("Yağmur ne zaman yağacak?", forecast)
            assertTrue(rain.contains(words), rain)
            val said = CharacterPersonalityEngine().precipitationSentences(WeatherSummaryEngine().analyze(forecast, now)).joinToString(" ")
            assertTrue(said.contains(words), said)
        }
    }

    // Thunder questions do not take hail for a storm

    @Test fun thunderQuestionsDoNotCountHail() {
        val days = dryDays.toMutableList().also { it[3] = WeatherCondition.HAIL to 70 }
        val forecast = snapshot(days = days, hourly = forecastHours(40..41 to WeatherCondition.HAIL))
        assertEquals(
            "Önümüzdeki 9 günde gök gürültülü sağanak görünmüyor. Daha uzak günler için şu an tahminim yok.",
            text("Gök gürültüsü olacak mı?", forecast),
        )
        val tomorrow = text("Yarın gök gürültüsü olacak mı?", forecast)
        assertTrue(tomorrow.startsWith("Yarın gök gürültülü sağanak görünmüyor."), tomorrow)
        assertFalse(tomorrow.contains(localCaveat), tomorrow)
        assertFalse(tomorrow.contains(WeatherOutlookEngine.HAIL_PREFACE), tomorrow)
    }

    // Elsewhere in the app

    @Test fun aDayWithHailIsCalledHailUnlessThereIsAThunderstorm() {
        val c = WeatherCondition.CLOUDY
        assertEquals(
            WeatherCondition.HAIL,
            DayOutlookEngine.condition(listOf(WeatherCondition.RAIN, WeatherCondition.HAIL, WeatherCondition.SNOW, c)),
        )
        assertEquals(
            WeatherCondition.THUNDERSTORM,
            DayOutlookEngine.condition(listOf(WeatherCondition.HAIL, WeatherCondition.THUNDERSTORM)),
        )
    }

    @Test fun hailCountsAsSevereAsAThunderstormWhenObserved() {
        assertEquals(
            CurrentConditionsReconciler.severity(WeatherCondition.THUNDERSTORM),
            CurrentConditionsReconciler.severity(WeatherCondition.HAIL),
        )
    }
}
