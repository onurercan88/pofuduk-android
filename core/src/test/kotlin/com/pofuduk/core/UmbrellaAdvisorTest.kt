package com.pofuduk.core

import com.pofuduk.core.conversation.DateReference
import com.pofuduk.core.conversation.DayPart
import com.pofuduk.core.conversation.ResolvedQuery
import com.pofuduk.core.conversation.WeatherAnswerEngine
import com.pofuduk.core.conversation.WeatherTopic
import com.pofuduk.core.engine.CharacterPersonalityEngine
import com.pofuduk.core.engine.ClothingRecommendationEngine
import com.pofuduk.core.engine.LaterPrecipitationRelation
import com.pofuduk.core.engine.UmbrellaAdvice
import com.pofuduk.core.engine.WeatherSummaryEngine
import com.pofuduk.core.model.CurrentWeather
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.PersonalityStyle
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.notification.MorningBriefingEngine
import com.pofuduk.core.speech.SpeechTextNormalizer
import java.time.Instant
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UmbrellaAdvisorTest {
    private val cloudy = WeatherCondition.PARTLY_CLOUDY
    private val raining = WeatherCondition.RAIN

    /** A day with the given wet hours (probability by hour); every other hour is dry. */
    private fun snapshot(
        wet: Map<Int, Int>,
        hour: Int,
        current: WeatherCondition = cloudy,
        condition: WeatherCondition = raining,
        count: Int = 24,
    ): Pair<WeatherSnapshot, Instant> {
        val now = TestClock.date(hour, minute = 20)
        val hours = TestClock.hours(count) { i, time ->
            val probability = wet[i] ?: 0
            HourlyForecast(
                time = time, temperature = 15.0, feelsLike = 15.0,
                condition = if (wet[i] != null && probability >= 60) condition else cloudy,
                precipitationProbability = probability, precipitationMm = if (wet[i] != null) 1.0 else 0.0,
                windSpeedKmh = 5.0, windGustKmh = 8.0, uvIndex = 1.0,
            )
        }
        val weather = CurrentWeather(now, 15.0, 15.0, current, humidity = 70, windSpeedKmh = 5.0)
        return TestClock.snapshot(hours, current = weather, now = now) to now
    }

    private fun words(
        wet: Map<Int, Int>,
        hour: Int,
        current: WeatherCondition = cloudy,
        condition: WeatherCondition = raining,
        count: Int = 24,
        phrasing: UmbrellaAdvice.Phrasing = UmbrellaAdvice.Phrasing.STANDALONE,
    ): List<String> {
        val (s, now) = snapshot(wet, hour, current, condition, count)
        return WeatherSummaryEngine().analyze(s, now).umbrella.sentences(TestClock.istanbul, phrasing = phrasing)
    }

    /** The morning talk from the rain on, without what to wear and the good wishes. */
    private fun morning(
        wet: Map<Int, Int>,
        hour: Int = 11,
        current: WeatherCondition = raining,
        condition: WeatherCondition = raining,
    ): List<String> {
        val (s, now) = snapshot(wet, hour, current, condition)
        return MorningBriefingEngine().briefing(s, WeatherSummaryEngine().analyze(s, now), clothing = null, now = now)
            .sentences.drop(3).dropLast(1)
    }

    /** The rain and the umbrella in the main talk. */
    private fun main(s: WeatherSnapshot, now: Instant): List<String> {
        val analysis = WeatherSummaryEngine().analyze(s, now)
        return CharacterPersonalityEngine().precipitationSentences(analysis) + analysis.umbrellaSentences
    }

    /** It is 11.20; likely hours of the given kinds. */
    private fun kinds(hours: Map<Int, WeatherCondition>, current: WeatherCondition): Pair<WeatherSnapshot, Instant> {
        val (s, now) = snapshot(hours.mapValues { 80 }, hour = 11, current = current)
        return s.copy(hourly = s.hourly.mapIndexed { i, hour -> hours[i]?.let { hour.copy(condition = it) } ?: hour }) to now
    }

    private fun number(pattern: String, text: String): Int? = Regex(pattern).find(text)?.value?.toInt()

    private fun morning(s: WeatherSnapshot, now: Instant): String =
        MorningBriefingEngine().briefing(s, WeatherSummaryEngine().analyze(s, now), clothing = null, now = now).fullText

    private fun answer(s: WeatherSnapshot, now: Instant, date: DateReference = DateReference.Today, part: DayPart? = null) =
        WeatherAnswerEngine().answer(ResolvedQuery(WeatherTopic.UMBRELLA, date, part), s, now)

    @Test fun noRainMeansNoWordAboutAnUmbrella() {
        assertEquals(emptyList(), words(emptyMap(), hour = 8))
        // Below the "possible" threshold.
        assertEquals(emptyList(), words(mapOf(15 to 25), hour = 8))
    }

    @Test fun rainThatHasPassedIsNotMentioned() {
        assertEquals(emptyList(), words(mapOf(8 to 80), hour = 10))
    }

    @Test fun oneLikelyWindowNamesItsHoursAndTheDryRest() {
        assertEquals(
            listOf("Saat 08.00 ile 09.00 arasında şemsiye lazım olacak gibi görünüyor.", "Diğer saatlerde yağış beklenmiyor."),
            words(mapOf(8 to 80), hour = 7),
        )
    }

    @Test fun lowChanceIsSaidAsDoubtful() {
        assertEquals(
            listOf(
                "Saat 14.00 ile 15.00 arasında şemsiye lazım olabilir; ihtimal yüzde 30, kesin değil.",
                "Diğer saatlerde yağış beklenmiyor.",
            ),
            words(mapOf(14 to 30), hour = 8),
        )
        assertTrue(words(mapOf(14 to 30, 15 to 50), hour = 8)[0].contains("en fazla yüzde 50"))
    }

    @Test fun twoWindows() {
        assertEquals(
            "Saat 08.00 ile 09.00 ve saat 17.00 ile 19.00 arasında şemsiye lazım olacak gibi görünüyor.",
            words(mapOf(8 to 80, 17 to 70, 18 to 70), hour = 7).first(),
        )
    }

    @Test fun manyWindowsAreCalledOnAndOff() {
        // Only the first one is named, so the other hours are not called dry.
        assertEquals(
            listOf("Şemsiyen yanında olsun: aralıklı yağış var, ilki saat 08.00 ile 09.00 arasında."),
            words(mapOf(8 to 80, 12 to 80, 17 to 80), hour = 7),
        )
        assertEquals(
            listOf("Zaman zaman şemsiye gerekebilir; ihtimal en fazla yüzde 40, kesin değil."),
            words(mapOf(8 to 40, 12 to 40, 17 to 40), hour = 7),
        )
    }

    @Test fun anotherDayIsNamedOnceAndNotItsPart() {
        val (s, now) = snapshot(mapOf(41 to 80), hour = 8, count = 48) // tomorrow 17.00
        val said = answer(s, now, DateReference.Tomorrow, DayPart.Hour(17))
        assertTrue(said.fullText.contains("Yarın saat 17.00 ile 18.00 arasında"), said.fullText)
    }

    @Test fun doubtfulAnswerStartsWithAMaybe() {
        val (s, now) = snapshot(mapOf(14 to 30), hour = 8)
        assertEquals("Belki lazım olur.", answer(s, now).sentences.first())
    }

    @Test fun aLowChanceElsewhereIsNotCalledDry() {
        assertEquals(
            listOf(
                "Saat 08.00 ile 09.00 arasında şemsiye lazım olacak gibi görünüyor.",
                "Saat 20.00 ile 21.00 arasında da düşük bir ihtimal var.",
            ),
            words(mapOf(8 to 80, 20 to 40), hour = 7),
        )
    }

    @Test fun rainToTheEndOfTheDay() {
        assertEquals(
            "Saat 22.00 sonrasında şemsiye lazım olacak gibi görünüyor.",
            words(mapOf(22 to 80, 23 to 80), hour = 9).first(),
        )
    }

    @Test fun mostOfTheDayWetDoesNotListHours() {
        assertEquals(
            listOf("Önümüzdeki saatlerde hava çoğunlukla yağışlı görünüyor; şemsiyeni al."),
            words((9..21).associateWith { 80 }, hour = 8),
        )
    }

    @Test fun fallingNowWithADryRest() {
        assertEquals(
            listOf("Şu an yağış var, şimdi çıkacaksan şemsiye al.", "Saat 10.00 sonrasında yağış beklenmiyor."),
            words(mapOf(8 to 80, 9 to 80), hour = 8, current = raining),
        )
        // The forecast missed the shower: nothing to say about when it stops.
        assertEquals(
            listOf("Şu an yağış var, şimdi çıkacaksan şemsiye al.", "Sonraki saatlerde yağış beklenmiyor."),
            words(emptyMap(), hour = 8, current = raining),
        )
    }

    @Test fun fallingNowAndAgainLater() {
        assertEquals(
            listOf(
                "Şu an yağış var, şimdi çıkacaksan şemsiye al.",
                "Yağış saat 09.00 sonrasında ara verebilir, ama saat 17.00 ile 18.00 arasında şemsiye yine lazım olacak gibi görünüyor.",
                "Diğer saatlerde yağış beklenmiyor.",
            ),
            words(mapOf(8 to 80, 17 to 80), hour = 8, current = raining),
        )
    }

    /**
     * The owner's morning (2026-12-25): "take an umbrella" and "you may need one at seven" stood side by side
     * as if one did not know of the other, and nothing said when the drizzle would stop.
     */
    @Test fun theLaterRainIsTiedToTheRainNow() {
        assertEquals(
            listOf(
                "Şu sıralar çisenti var ve bir süre daha sürmesi bekleniyor.", "Şimdi çıkacaksan şemsiye al.",
                "Yağış saat 14.00 sonrasında ara verebilir, ama saat 19.00 ile 20.00 arasında şemsiye yine lazım olabilir.",
                "Diğer saatlerde yağış beklenmiyor.",
            ),
            morning(mapOf(11 to 45, 12 to 70, 13 to 70, 19 to 40), current = WeatherCondition.DRIZZLE),
        )
    }

    @Test fun aBreakTheForecastHasToldIsNotToldAgain() {
        assertEquals(
            listOf(
                "Şu anki yağmur ara verebilir; akşam yeniden başlaması bekleniyor.", "Şimdi çıkacaksan şemsiye al.",
                "Saat 19.00 ile 21.00 arasında da lazım olacak gibi görünüyor.", "Diğer saatlerde yağış beklenmiyor.",
            ),
            morning(mapOf(11 to 40, 19 to 80, 20 to 80)),
        )
    }

    /** The forecast has this hour dry while it rains: "it goes on" and "the other hours are dry" cannot both be said. */
    @Test fun rainToldAsGoingOnLeavesNoDryHoursBeforeIt() {
        assertEquals(
            listOf(
                "Şu sıralar yağmur var ve bir süre daha sürmesi bekleniyor.", "Şimdi çıkacaksan şemsiye al.",
                "Saat 13.00 ile 15.00 arasında da lazım olacak gibi görünüyor.", "Sonrasında yağış beklenmiyor.",
            ),
            morning(mapOf(13 to 80, 14 to 80)),
        )
        assertEquals(
            listOf(
                "Şu sıralar çisenti var; akşam da yağmur olabilir, ama kesin değil.", "Şimdi çıkacaksan şemsiye al.",
                "Saat 19.00 ile 20.00 arasında da lazım olabilir.", "Diğer saatlerde yağış beklenmiyor.",
            ),
            morning(mapOf(19 to 40), current = WeatherCondition.DRIZZLE),
        )
    }

    @Test fun manyWindowsWhileItIsFalling() {
        val afterForecast = UmbrellaAdvice.Phrasing.AFTER_FORECAST
        assertEquals(
            listOf(
                "Şu an yağış var, şimdi çıkacaksan şemsiye al.",
                "Yağış aralıklı olarak sürecek gibi görünüyor, şemsiyen yanında kalsın.",
                "Sonraki yağış saat 13.00 ile 14.00 arasında bekleniyor.",
            ),
            words(mapOf(11 to 80, 13 to 80, 16 to 80, 19 to 80), hour = 11, current = raining),
        )
        assertEquals(
            listOf(
                "Şimdi çıkacaksan şemsiye al.",
                "Yağış saat 12.00 sonrasında ara verebilir, ama zaman zaman şemsiye yine gerekebilir.",
            ),
            words(mapOf(11 to 80, 13 to 40, 16 to 40, 19 to 40), hour = 11, current = raining, phrasing = afterForecast),
        )
        assertEquals(
            listOf("Şimdi çıkacaksan şemsiye al.", "Sonra da zaman zaman gerekebilir."),
            words(mapOf(13 to 40, 16 to 40, 19 to 40), hour = 11, current = raining, phrasing = afterForecast),
        )
        assertEquals(
            listOf(
                "Şu an yağış var, şimdi çıkacaksan şemsiye al.",
                "Önümüzdeki saatlerde de hava çoğunlukla yağışlı görünüyor.",
            ),
            words((11..23).filter { it != 14 }.associateWith { 80 }, hour = 11, current = raining),
        )
    }

    /** "Ancak öğle saatlerinde yağmur bekleniyor" was said while it was raining already. */
    @Test fun morningTalkDuringTheRainToldByTheForecast() {
        assertEquals(
            listOf("Şu sıralar yağmur var.", "Şimdi çıkacaksan şemsiye al.", "Saat 12.00 sonrasında yağış beklenmiyor."),
            morning(mapOf(11 to 80)),
        )
        assertEquals(
            "Şu sıralar yağmur var ve bir süre daha sürmesi bekleniyor.", morning(mapOf(11 to 80, 12 to 80)).first(),
        )
        assertEquals(
            "Şu sıralar çisenti var; sürüp sürmeyeceği kesin değil.",
            morning(mapOf(11 to 40), current = WeatherCondition.DRIZZLE).first(),
        )
        assertEquals(
            listOf("Şu sıralar yağmur var ve gün sonuna kadar sürebilir.", "Şimdi çıkacaksan şemsiye al."),
            morning((11..23).associateWith { 80 }),
        )
        assertTrue(
            morning(mapOf(11 to 80, 12 to 80), condition = WeatherCondition.THUNDERSTORM)
                .contains("Şu sıralar yağmur var; gök gürültülü sağanak da bekleniyor."),
        )
    }

    /** Another kind in the running period is worth its name, also when it is only possible. */
    @Test fun aPossibleThunderstormIsNamedWhileItIsRaining() {
        val (rain, now) = snapshot(mapOf(11 to 40, 12 to 40), hour = 11, current = raining)
        val s = rain.copy(
            hourly = rain.hourly.mapIndexed { i, hour -> if (i == 12) hour.copy(condition = WeatherCondition.THUNDERSTORM) else hour },
        )
        val analysis = WeatherSummaryEngine().analyze(s, now)
        val morning = MorningBriefingEngine().briefing(s, analysis, clothing = null, now = now).fullText
        assertTrue(morning.contains("Şu sıralar yağmur var; gök gürültülü sağanak da olabilir, ama kesin değil."), morning)
        val main = CharacterPersonalityEngine().briefing(analysis).fullText
        assertTrue(
            main.contains("Şu sıralar yağmur var. Önümüzdeki saatlerde gök gürültülü sağanak ihtimali yüzde 40 civarında."), main,
        )
    }

    /** Snow asks for no umbrella, but the hours with it are not dry. */
    @Test fun hoursWithSnowAreNotCalledDry() {
        val (rain, now) = snapshot(mapOf(8 to 80, 9 to 80, 14 to 90, 15 to 90), hour = 8, current = raining)
        val s = rain.copy(
            hourly = rain.hourly.mapIndexed { i, hour -> if (i in 14..15) hour.copy(condition = WeatherCondition.SNOW) else hour },
        )
        fun said(snapshot: WeatherSnapshot) = WeatherSummaryEngine().analyze(snapshot, now).umbrella.sentences(TestClock.istanbul)
        assertEquals(listOf("Şu an yağış var, şimdi çıkacaksan şemsiye al."), said(s))
        assertEquals(
            listOf("Saat 08.00 ile 10.00 arasında şemsiye lazım olacak gibi görünüyor."),
            said(s.copy(current = s.current.copy(condition = WeatherCondition.CLOUDY))),
        )
    }

    /** Every mix of dry, possible and likely hours while it is falling, in both briefings. */
    @Test fun noMixOfHoursContradictsTheRainNow() {
        val chances = listOf(0, 40, 80)
        for (mix in 0 until 243) {
            var rest = mix
            val wet = mutableMapOf<Int, Int>()
            for (hour in listOf(11, 12, 14, 18, 22)) {
                if (chances[rest % 3] > 0) wet[hour] = chances[rest % 3]
                rest /= 3
            }
            val (s, now) = snapshot(wet, hour = 11, current = raining)
            val analysis = WeatherSummaryEngine().analyze(s, now)
            for (said in listOf(
                MorningBriefingEngine().briefing(s, analysis, clothing = null, now = now).fullText,
                CharacterPersonalityEngine().briefing(analysis).fullText,
            )) {
                assertTrue(said.contains("Şimdi çıkacaksan şemsiye al."), said)
                for (untied in listOf("arasında şemsiye lazım", "sonrasında şemsiye lazım", "Zaman zaman şemsiye", "Ancak ")) {
                    assertFalse(said.contains(untied), "$wet: $said")
                }
                assertTrue(said.split("ara verebilir").size <= 2, "$wet: $said")
                // Told as going on until a period still ahead: no break and no dry hours before it.
                val period = analysis.precipitation
                if (analysis.laterPrecipitation == LaterPrecipitationRelation.CONTINUES && period!!.isLikely &&
                    !period.start.isBefore(analysis.umbrella.runningUntil ?: now)
                ) {
                    assertFalse(said.contains("ara verebilir") || said.contains("Diğer saatlerde"), "$wet: $said")
                }
                // One end for the same rain: "yaklaşık 2 saat" does not go with a break four hours later.
                val hours = number("(?<=var ve yaklaşık )\\d+(?= saat)", said)
                val clock = number("(?<=aat )\\d+(?=\\.00 sonrasında (ara|yağış))", said)
                if (hours != null && clock != null) assertTrue(abs(clock - 11 - hours) <= 1, "$wet: $said")
                // Two dry hours or more come first: not "mostly wet".
                if (wet[12] == null && wet[14] == null) assertFalse(said.contains("çoğunlukla yağışlı"), "$wet: $said")
            }
        }
    }

    /** "It goes on" was followed by "it may stop at twelve" when this hour was only possibly wet and the next one dry. */
    @Test fun noBreakAfterRainToldAsGoingOn() {
        assertEquals(
            listOf(
                "Şu sıralar yağmur var ve bir süre daha sürmesi bekleniyor.", "Şimdi çıkacaksan şemsiye al.",
                "Saat 13.00 ile 15.00 arasında da lazım olacak gibi görünüyor.", "Sonrasında yağış beklenmiyor.",
            ),
            morning(mapOf(11 to 40, 13 to 80, 14 to 80)),
        )
        assertEquals(
            listOf(
                "Şu sıralar yağmur var ve bir süre daha sürmesi bekleniyor.", "Şimdi çıkacaksan şemsiye al.",
                "Saat 22.00 sonrasında da lazım olacak gibi görünüyor.",
            ),
            morning(mapOf(20 to 40, 22 to 80, 23 to 80), hour = 20),
        )
        // The rain just told is not "the next rain" either.
        assertEquals(
            listOf(
                "Şu sıralar yağmur var ve bir süre daha sürmesi bekleniyor.", "Şimdi çıkacaksan şemsiye al.",
                "Yağış aralıklı olarak sürecek gibi görünüyor, şemsiyen yanında kalsın.",
            ),
            morning(mapOf(12 to 80, 14 to 80, 16 to 80)),
        )
    }

    @Test fun dryHoursFirstAreNotMostlyWet() {
        val evening = (14..23).associateWith { 80 }
        assertEquals(
            listOf(
                "Şu anki yağmur ara verebilir; öğleden sonra yeniden başlaması bekleniyor.", "Şimdi çıkacaksan şemsiye al.",
                "Saat 14.00 sonrasında da lazım olacak gibi görünüyor.",
            ),
            morning(evening, hour = 9),
        )
        assertEquals(
            listOf(
                "Şu sıralar yağmur var.", "Şimdi çıkacaksan şemsiye al.",
                "Yağış saat 10.00 sonrasında ara verebilir, ama saat 14.00 sonrasında şemsiye yine lazım olacak gibi görünüyor.",
            ),
            morning(evening + (9 to 80), hour = 9),
        )
    }

    /** Two likely hours, three possible ones: "about two hours" and "a break after four" were two ends of one rain. */
    @Test fun oneEndIsToldForTheSameRain() {
        val (s, now) = snapshot(mapOf(11 to 80, 12 to 80, 13 to 40, 14 to 40, 15 to 40, 19 to 80), hour = 11, current = raining)
        val said = main(s, now)
        assertEquals("Şu sıralar yağmur var.", said.first())
        assertTrue(said.any { it.startsWith("Yağış saat 16.00 sonrasında ara verebilir, ama saat 19.00") }, "$said")
        val (short, _) = snapshot(mapOf(11 to 80, 12 to 80, 19 to 80), hour = 11, current = raining)
        assertEquals("Şu sıralar yağmur var ve yaklaşık 2 saat sürebilir.", main(short, now).first())
    }

    @Test fun thePartOfTheDayWeAreInIsNotStillToCome() {
        assertEquals(
            listOf(
                "Şu sıralar çisenti var; sürüp sürmeyeceği kesin değil.", "Şimdi çıkacaksan şemsiye al.",
                "Saat 09.00 ile 10.00 arasında da lazım olabilir.", "Diğer saatlerde yağış beklenmiyor.",
            ),
            morning(mapOf(9 to 40), hour = 8, current = WeatherCondition.DRIZZLE),
        )
    }

    /** Drizzle now and stronger rain in the evening sounded like one long rain. */
    @Test fun dryHoursBeforeStrongerRainAreTold() {
        val (dry, now) = snapshot((18..22).associateWith { 80 }, hour = 10, current = WeatherCondition.DRIZZLE)
        val s = dry.copy(hourly = dry.hourly.mapIndexed { i, hour -> if (i in 18..22) hour.copy(precipitationMm = 3.0) else hour })
        val said = main(s, now)
        assertTrue(said[0].startsWith("Şu sıralar çisenti var; saat 18.00 civarında kuvvetlenmesi bekleniyor"), "$said")
        assertEquals("Diğer saatlerde yağış beklenmiyor.", said.last())
    }

    /** Rain that is only possible later is told without a break, so the dry hours before it are told here. */
    @Test fun dryHoursBeforePossibleRainAreTold() {
        val wet = mapOf(21 to 40, 22 to 40, 23 to 40)
        val (s, now) = snapshot(wet, hour = 15, current = raining)
        assertEquals(
            listOf("Saat 21.00 sonrasında da lazım olabilir.", "Diğer saatlerde yağış beklenmiyor."), main(s, now).takeLast(2),
        )
        assertEquals("Diğer saatlerde yağış beklenmiyor.", morning(wet, hour = 15).last())
    }

    /** The forecast has this hour dry, but it is raining: with every later hour wet no other hours are left. */
    @Test fun theHourOfTheRainNowIsNotADryOne() {
        assertEquals(
            listOf("Şu an yağış var, şimdi çıkacaksan şemsiye al.", "Saat 22.00 sonrasında da lazım olacak gibi görünüyor."),
            words(mapOf(22 to 80, 23 to 80), hour = 21, current = raining),
        )
    }

    /** "About two hours" hid the likely rain at eleven in the evening. */
    @Test fun rainThatGoesOnToMidnightIsToldAsThat() {
        val (s, now) = snapshot(mapOf(20 to 80, 21 to 80, 22 to 40, 23 to 80), hour = 20, current = raining)
        val said = main(s, now)
        assertEquals("Şu sıralar yağmur var.", said.first())
        assertEquals("Yağış gün sonuna kadar sürebilir.", said.last())
    }

    @Test fun lightRainIsNotToldBesideTheStormNow() {
        for (current in listOf(WeatherCondition.THUNDERSTORM, WeatherCondition.HEAVY_RAIN, WeatherCondition.HAIL)) {
            val (s, now) = kinds(mapOf(11 to raining, 12 to raining, 13 to raining), current)
            val said = main(s, now).joinToString(" ")
            assertTrue(said.contains("; yağış yaklaşık 3 saat sürebilir."), said)
            assertFalse(said.contains("Hafif bir yağış"), said)
        }
        // After a break it is another rain.
        val (s, now) = kinds(mapOf(15 to raining, 16 to raining), WeatherCondition.HEAVY_RAIN)
        assertTrue("Hafif bir yağış bekleniyor." in main(s, now))
    }

    /** The forecast names one period: hail or a thunderstorm in another one was only "take an umbrella again". */
    @Test fun hailAfterTheToldPeriodIsWarnedAbout() {
        val hail = WeatherCondition.HAIL
        val warning = "Saat 18.00 ile 20.00 arasında dolu olabilir; şemsiye yetmez, o sırada kapalı bir yerde kal."
        val (s, now) = kinds(mapOf(11 to raining, 12 to raining, 18 to hail, 19 to hail), raining)
        for (said in listOf(main(s, now).joinToString(" "), morning(s, now))) {
            assertTrue(said.contains("şemsiye yine lazım olacak gibi görünüyor. $warning Diğer saatlerde"), said)
        }
        val (dry, _) = kinds(mapOf(11 to raining, 18 to WeatherCondition.THUNDERSTORM), cloudy)
        assertTrue("Saat 18.00 ile 19.00 arasında gök gürültülü sağanak olabilir; o sırada açık alanda kalma." in main(dry, now))
        // Told by the forecast, or falling now: not once more.
        val (told, _) = kinds(mapOf(14 to hail, 15 to hail), raining)
        assertFalse(main(told, now).any { "yetmez" in it })
        val (falling, _) = kinds(mapOf(11 to hail, 15 to raining, 16 to raining), hail)
        assertFalse(main(falling, now).any { "yetmez" in it })
    }

    private fun WeatherSnapshot.possible(i: Int) =
        copy(hourly = hourly.mapIndexed { index, hour -> if (index == i) hour.copy(precipitationProbability = 40) else hour })

    /** "O sırada" pointed to the last hours named, not to the storm's own. */
    @Test fun theStormIsToldWithItsOwnHours() {
        val storm = WeatherCondition.THUNDERSTORM
        // It may hail now; the rain at six in the evening is only rain.
        val (likely, now) = kinds(mapOf(11 to WeatherCondition.HAIL, 18 to raining, 19 to raining), raining)
        val s = likely.possible(11)
        for (said in listOf(main(s, now).joinToString(" "), morning(s, now))) {
            assertTrue(
                said.contains(
                    "Şimdi çıkacaksan şemsiye al. Şu sıralar dolu da olabilir; şemsiye yetmez, kapalı bir yerde kal. " +
                        "Saat 18.00 ile 20.00 arasında da lazım olacak gibi görünüyor. Diğer saatlerde",
                ),
                said,
            )
        }
        // The low chance at five is told last, the storm is at nine.
        val evening = kinds(mapOf(14 to raining, 15 to raining, 17 to raining, 21 to storm), cloudy).first.possible(17)
        for (said in listOf(main(evening, now).joinToString(" "), morning(evening, now), answer(evening, now).fullText)) {
            assertTrue(
                said.contains(
                    "Saat 17.00 ile 18.00 arasında da düşük bir ihtimal var. " +
                        "Saat 21.00 ile 22.00 arasında gök gürültülü sağanak olabilir; o sırada açık alanda kalma.",
                ),
                said,
            )
        }
        // Twice, and to the end of the day.
        val twice = kinds(mapOf(12 to raining, 15 to storm, 16 to raining, 23 to storm), cloudy).first
        assertTrue("Saat 15.00 sonrasında zaman zaman gök gürültülü sağanak olabilir; o sırada açık alanda kalma." in main(twice, now))
    }

    /** "It may stop" has no time: the possible hours until then are not dry. */
    @Test fun theHoursBeforeTheBreakAreNotCalledDry() {
        val (s, now) = snapshot(mapOf(15 to 40, 16 to 40, 17 to 40, 20 to 80), hour = 15, current = raining)
        assertEquals("Saat 20.00 ile 21.00 arasında da lazım olacak gibi görünüyor.", main(s, now).last())
        val (short, _) = snapshot(mapOf(15 to 40, 20 to 80), hour = 15, current = raining)
        assertEquals("Diğer saatlerde yağış beklenmiyor.", main(short, now).last())
    }

    /** The snow at noon is the next precipitation, not the rain after it. */
    @Test fun theNextPrecipitationMayBeSnow() {
        val snow = WeatherCondition.SNOW
        val (s, now) = kinds(mapOf(12 to snow, 13 to snow, 15 to raining, 17 to raining, 19 to raining), raining)
        for (said in listOf(main(s, now).joinToString(" "), answer(s, now).fullText)) {
            assertTrue(said.contains("Yağış aralıklı olarak sürecek"), said)
            assertFalse(said.contains("Sonraki yağış"), said)
        }
    }

    /** The answer to "Will it rain?" names what is only possible as the talks do, and speaks for the asked hours only. */
    @Test fun theRainAnswerWhileItIsRaining() {
        fun rain(hours: Map<Int, WeatherCondition>, chance: Int = 40, part: DayPart? = null): String {
            val (likely, now) = kinds(hours, raining)
            val s = likely.copy(
                hourly = likely.hourly.mapIndexed { i, hour -> if (i in hours) hour.copy(precipitationProbability = chance) else hour },
            )
            return WeatherAnswerEngine().answer(ResolvedQuery(WeatherTopic.RAIN, DateReference.Today, part), s, now).fullText
        }
        val sleet = rain(mapOf(20 to WeatherCondition.SLEET, 21 to WeatherCondition.SLEET))
        assertTrue(sleet.contains("Şu an yağmur var. Saat 20.00 sonrasında karla karışık yağmur ihtimali yüzde 40 civarında."), sleet)
        val same = rain(mapOf(20 to raining, 21 to raining))
        assertTrue(same.contains("Şu an yağmur var. Saat 20.00 sonrasında da yağmur ihtimali yüzde 40"), same)
        val hail = rain(mapOf(11 to WeatherCondition.HAIL, 12 to WeatherCondition.HAIL))
        assertTrue(hail.contains("Şu an yağmur var. Önümüzdeki saatlerde dolu ihtimali yüzde 40 civarında."), hail)
        val thisHour = rain(mapOf(11 to WeatherCondition.HAIL))
        assertTrue(thisHour.contains("Şu an yağmur var; dolu ihtimali de yüzde 40 civarında."), thisHour)
        val noon = rain(mapOf(16 to raining, 17 to raining), chance = 80, part = DayPart.Noon)
        assertTrue(noon.contains("Şu an yağış var ama bugün öğle saatlerinde başka yağış beklenmiyor."), noon)
        assertFalse(rain(mapOf(16 to raining), chance = 80, part = DayPart.Hour(11)).contains("beklenmiyor"))
    }

    @Test fun warningsComeBeforeTheDryHours() {
        assertEquals(
            listOf(
                "Şu an yağış var, şimdi çıkacaksan şemsiye al.",
                "Şu sıralar gök gürültülü sağanak var; açık alanda kalma.", "Saat 12.00 sonrasında yağış beklenmiyor.",
            ),
            words(
                mapOf(11 to 90), hour = 11, current = WeatherCondition.THUNDERSTORM, condition = WeatherCondition.THUNDERSTORM,
            ),
        )
    }

    /** Snow after the rain was "the rain starting again", and hail now went on "until the end of the day". */
    @Test fun whatIsComingIsToldByItsName() {
        val snow = WeatherCondition.SNOW
        fun check(hours: Map<Int, WeatherCondition>, current: WeatherCondition, inMorning: String, inMain: List<String>) {
            val (s, now) = kinds(hours, current)
            assertTrue(morning(s, now).contains(inMorning), morning(s, now))
            assertEquals(inMain, main(s, now).take(inMain.size))
        }
        check(
            mapOf(14 to snow, 15 to snow), raining,
            "Şu anki yağmur ara verebilir; öğleden sonra kar yağışı bekleniyor.",
            listOf("Şu anki yağmur ara verebilir; saat 14.00 civarında kar yağışı bekleniyor ve yaklaşık 2 saat sürebilir."),
        )
        check(
            mapOf(15 to raining, 16 to raining), snow,
            "Şu anki kar ara verebilir; öğleden sonra yağmur bekleniyor.",
            listOf("Şu anki kar ara verebilir; saat 15.00 civarında yağmur bekleniyor ve yaklaşık 2 saat sürebilir."),
        )
        check(
            mapOf(12 to snow, 13 to snow, 14 to snow), raining,
            "Şu sıralar yağmur var; öğle saatlerinde kar yağışına dönmesi bekleniyor.",
            listOf("Şu sıralar yağmur var; saat 12.00 civarında kar yağışına dönmesi bekleniyor ve yaklaşık 3 saat sürebilir."),
        )
        check(
            mapOf(11 to raining, 12 to WeatherCondition.THUNDERSTORM, 13 to raining), raining,
            "Şu sıralar yağmur var; gök gürültülü sağanak da bekleniyor.",
            listOf("Şu sıralar yağmur var; gök gürültülü sağanak da bekleniyor.", "Yağış yaklaşık 3 saat sürebilir."),
        )
        check(
            (11..23).associateWith { raining }, WeatherCondition.HAIL,
            "Şu sıralar dolu var; yağış gün sonuna kadar sürebilir.",
            listOf("Şu sıralar dolu var; yağış gün sonuna kadar sürebilir."),
        )
    }

    /** The voice reads a bare "kar" as "kâr" (profit). */
    @Test fun snowAddedToTheRainIsNotReadAsProfit() {
        val snow = WeatherCondition.SNOW
        val (s, now) = kinds(mapOf(11 to raining, 12 to snow, 13 to snow, 14 to snow), raining)
        val said = morning(s, now)
        assertTrue(said.contains("Şu sıralar yağmur var; kar yağışı da bekleniyor."), said)
        assertFalse(Regex("(?<![\\p{L}])[Kk]ar(?![\\p{L}])(?! yağışı)").containsMatchIn(SpeechTextNormalizer.spoken(said).text), said)
    }

    @Test fun snowAsksForNoUmbrella() {
        val snow = WeatherCondition.SNOW
        assertEquals(emptyList(), words(mapOf(9 to 90, 10 to 90), hour = 8, current = snow, condition = snow))
    }

    @Test fun missingHoursAreNeverCalledDry() {
        // The hourly data stops at 14.00.
        assertEquals(
            listOf("Saat 09.00 ile 10.00 arasında şemsiye lazım olacak gibi görünüyor."),
            words(mapOf(9 to 80), hour = 8, count = 14),
        )
    }

    @Test fun thunderIsWarnedAbout() {
        assertTrue(
            words(mapOf(15 to 90), hour = 8, condition = WeatherCondition.THUNDERSTORM)
                .any { it.startsWith("Gök gürültülü sağanak olabilir") },
        )
    }

    @Test fun hailIsWarnedAboutBecauseAnUmbrellaIsNotEnough() {
        assertTrue(
            words(mapOf(15 to 90), hour = 8, condition = WeatherCondition.HAIL).any { it.startsWith("Dolu olabilir") },
        )
        assertFalse(
            words(mapOf(15 to 90), hour = 8, condition = WeatherCondition.RAIN).any { it.startsWith("Dolu olabilir") },
        )
    }

    /**
     * The owner's morning (2026-12-11): a passing shower now, a 30 % day, dry afterwards. The old closing line
     * said "take an umbrella" without a word about when.
     */
    @Test fun passingMorningShower() {
        val (s, now) = snapshot(mapOf(8 to 80), hour = 8, current = raining)
        val analysis = WeatherSummaryEngine().analyze(s, now)
        for (style in PersonalityStyle.entries) {
            val said = CharacterPersonalityEngine(style).briefing(analysis).fullText
            assertTrue(said.contains("Şimdi çıkacaksan şemsiye al."), said)
            assertTrue(said.contains("Saat 09.00 sonrasında yağış beklenmiyor."), said)
            assertFalse(said.contains("Şemsiyeni unutma"), said)
            assertFalse(said.contains("almanı öneririm"), said)
        }
    }

    @Test fun everyPlaceGivesTheSameHours() {
        val (s, now) = snapshot(mapOf(14 to 80), hour = 8)
        val analysis = WeatherSummaryEngine().analyze(s, now)
        val clothing = ClothingRecommendationEngine().recommend(s, now = now)
        val reply = answer(s, now)
        val morning = MorningBriefingEngine().briefing(s, analysis, clothing = clothing, now = now)
        val briefing = CharacterPersonalityEngine().briefing(analysis, clothing = clothing)
        val expected = "Saat 14.00 ile 15.00 arasında şemsiye lazım olacak gibi görünüyor."
        for (said in listOf(briefing.fullText, reply.fullText, morning.fullText, clothing?.summary ?: "")) {
            assertTrue(said.contains(expected), said)
        }
        assertEquals("Evet, şemsiye almanı öneririm.", reply.sentences.first())
        assertEquals("Şemsiye al: 14.00–15.00", briefing.advice.first())
        assertTrue(clothing?.items?.any { it.id == "umbrella" } ?: false)
    }

    @Test fun aPartOfTheDaySaysNothingAboutTheRest() {
        val (s, now) = snapshot(mapOf(19 to 80), hour = 8)
        val said = answer(s, now, part = DayPart.Evening)
        assertTrue(said.fullText.contains("19.00 ile 20.00 arasında"), said.fullText)
        assertFalse(said.fullText.contains("Diğer saatlerde"), said.fullText)
    }
}
