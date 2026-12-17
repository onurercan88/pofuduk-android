package com.pofuduk.core

import com.pofuduk.core.conversation.DateReference
import com.pofuduk.core.conversation.DayPart
import com.pofuduk.core.conversation.ResolvedQuery
import com.pofuduk.core.conversation.WeatherAnswerEngine
import com.pofuduk.core.conversation.WeatherTopic
import com.pofuduk.core.engine.CharacterPersonalityEngine
import com.pofuduk.core.engine.ClothingRecommendationEngine
import com.pofuduk.core.engine.UmbrellaAdvice
import com.pofuduk.core.engine.WeatherSummaryEngine
import com.pofuduk.core.model.CurrentWeather
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.PersonalityStyle
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.notification.MorningBriefingEngine
import java.time.Instant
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
                "Şu an yağış var, şimdi çıkacaksan şemsiye al.", "Yağışın saat 09.00 civarında dinmesi bekleniyor.",
                "Saat 17.00 ile 18.00 arasında şemsiye lazım olacak gibi görünüyor.", "Diğer saatlerde yağış beklenmiyor.",
            ),
            words(mapOf(8 to 80, 17 to 80), hour = 8, current = raining),
        )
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
