package com.pofuduk.core.widget

import com.pofuduk.core.TestClock
import com.pofuduk.core.engine.PrecipitationIntensity
import com.pofuduk.core.engine.PrecipitationKind
import com.pofuduk.core.engine.PrecipitationOutlook
import com.pofuduk.core.engine.WeatherSummaryEngine
import com.pofuduk.core.mock.MockWeatherData.Scenario.CLOUDY
import com.pofuduk.core.model.CurrentWeather
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.util.TurkishLocale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class WidgetSentenceTest {
    /**
     * The same weather in every hour, unless [later] changes the hours after the first one. Fetched at the moment it is
     * shown (a reading), or two hours before (a forecast).
     */
    private fun content(
        condition: WeatherCondition, hour: Int = 12, temperature: Double = 18.0, feelsLike: Double? = null,
        probability: Int? = 0, wind: Double = 5.0, uv: Double? = null, isDay: Boolean = true,
        isReading: Boolean = true, daily: List<DailyForecast> = emptyList(), count: Int = 48,
        later: (HourlyForecast) -> HourlyForecast = { it },
    ): WidgetContent {
        val now = TestClock.date(hour)
        val hourly = TestClock.hours(count) { _, t ->
            val h = HourlyForecast(t, temperature, feelsLike, condition, probability, windSpeedKmh = wind, uvIndex = uv)
            if (t > now) later(h) else h
        }
        val current = CurrentWeather(
            now, temperature, feelsLike ?: temperature, condition, humidity = 60, windSpeedKmh = wind, uvIndex = uv, isDay = isDay,
        )
        val s = TestClock.snapshot(
            hourly, current, now, daily, retrievedAt = if (isReading) now else now.minusSeconds(7200), source = WeatherDataSource.APPLE_WEATHER,
        )
        return WidgetContent(WidgetForecast.of(s), now)
    }

    private fun tomorrow(condition: WeatherCondition, probability: Int?) =
        listOf(DailyForecast(TestClock.date(0, day = 15), -3.4, 7.6, condition, probability))

    private fun assertSays(c: WidgetContent, short: String, long: String = short) {
        assertEquals(short, c.sentence)
        assertEquals(long, c.longSentence)
    }

    // Rules 1 to 6

    @Test fun fallingNow() {
        fun now(c: WeatherCondition) = content(c, probability = 90)
        assertSays(now(WeatherCondition.HAIL), "Dolu yağıyor, kapalı bir yerde kal.")
        assertSays(now(WeatherCondition.THUNDERSTORM), "Gök gürültülü sağanak var, dikkatli ol.", "Gök gürültülü sağanak var, dikkatli ol. Açık alanda kalma.")
        assertSays(now(WeatherCondition.HEAVY_RAIN), "Kuvvetli yağmur var, ıslanma sakın!")
        assertSays(now(WeatherCondition.RAIN), "Yağmur var, şemsiyemi açtım!", "Yağmur var, şemsiyemi açtım! Sen de şemsiyesiz çıkma.")
        assertSays(now(WeatherCondition.DRIZZLE), "Çiseliyor, şemsiyemi açtım!", "Çiseliyor, şemsiyemi açtım! Sen de şemsiyeni al.")
        assertSays(now(WeatherCondition.SNOW), "Kar yağıyor, atkımı taktım!", "Kar yağıyor, atkımı taktım! Sen de sıkı giyin.")
        assertSays(now(WeatherCondition.SLEET), "Karla karışık yağmur var, sıkı giyin.")
    }

    /** Thunder within the hour: he has neither the umbrella nor the scarf of the sentence. */
    @Test fun fallingNowInAnotherLook() {
        fun now(c: WeatherCondition) = content(c, probability = 90) { it.copy(condition = WeatherCondition.THUNDERSTORM) }
        for (c in listOf(WeatherCondition.RAIN, WeatherCondition.DRIZZLE)) {
            assertEquals(WeatherTheme.STORMY, now(c).theme)
            assertSays(now(c), "Yağmur var, şemsiyesiz çıkma.")
        }
        assertSays(now(WeatherCondition.SNOW), "Kar yağıyor, sıkı giyin.")
    }

    @Test fun likelyThisHour() {
        fun hour(c: WeatherCondition) = content(c, probability = 90, isReading = false)
        assertSays(hour(WeatherCondition.RAIN), "Bu saatte yağmur bekliyorum.", "Bu saatte yağmur bekliyorum. Şemsiyeni yanına al.")
        assertSays(hour(WeatherCondition.SNOW), "Bu saatte kar bekliyorum.", "Bu saatte kar bekliyorum. Sıkı giyin.")
        assertSays(hour(WeatherCondition.SLEET), "Bu saatte sulu kar bekliyorum.", "Bu saatte karla karışık yağmur bekliyorum.")
        assertSays(hour(WeatherCondition.THUNDERSTORM), "Bu saatte gök gürültüsü bekliyorum.", "Bu saatte gök gürültülü sağanak bekliyorum.")
        assertSays(hour(WeatherCondition.HAIL), "Bu saatte dolu bekliyorum.")
    }

    private fun from16(condition: WeatherCondition, probability: Int?) = content(WeatherCondition.CLOUDY) {
        if (it.time < TestClock.date(16)) it else it.copy(condition = condition, precipitationProbability = probability)
    }

    @Test fun likelyLater() {
        assertSays(from16(WeatherCondition.RAIN, 70), "16.00 gibi yağmur bekliyorum.", "Saat 16.00 gibi yağmur bekliyorum. Şemsiyeni yanına al.")
        assertSays(from16(WeatherCondition.SNOW, 70), "16.00 gibi kar bekliyorum.", "Saat 16.00 gibi kar bekliyorum. Sıkı giyin.")
        assertSays(from16(WeatherCondition.SLEET, null), "16.00 gibi sulu kar bekliyorum.", "Saat 16.00 gibi karla karışık yağmur bekliyorum.")
    }

    @Test fun possible() {
        fun now(c: WeatherCondition) = content(c, probability = 45, isReading = false)
        assertSays(now(WeatherCondition.RAIN), "Bu saatlerde yağmur ihtimali %45.", "Bu saatlerde yağmur ihtimali %45. Kesin değil.")
        assertSays(now(WeatherCondition.THUNDERSTORM), "Bu saatlerde gök gürültüsü ihtimali %45.", "Bu saatlerde gök gürültülü sağanak ihtimali %45.")
        assertSays(from16(WeatherCondition.RAIN, 40), "16.00 sonrası yağmur ihtimali %40.", "Saat 16.00 sonrası yağmur ihtimali %40. Kesin değil.")
        assertSays(from16(WeatherCondition.SNOW, 40), "16.00 sonrası kar ihtimali %40.", "Saat 16.00 sonrası kar ihtimali %40. Kesin değil.")
        assertSays(from16(WeatherCondition.HAIL, 40), "16.00 sonrası dolu ihtimali %40.", "Saat 16.00 sonrası dolu ihtimali %40. Kesin değil.")
        assertSays(from16(WeatherCondition.SLEET, 40), "16.00 sonrası sulu kar ihtimali %40.", "Saat 16.00 sonrası karla karışık yağmur ihtimali %40.")
    }

    /** Cannot come out of today's engine (rain without a probability counts as likely), but the sentence is ready. */
    @Test fun possibleWithoutAProbability() {
        val now = TestClock.date(12)
        val a = WeatherSummaryEngine().analyze(WidgetData.snapshot(CLOUDY, now), now)
        fun make(hour: Int) = WidgetSentences.make(
            a.copy(
                precipitation = PrecipitationOutlook(
                    kind = PrecipitationKind.RAIN, start = TestClock.date(hour), end = TestClock.date(18), lastsUntilEndOfDay = false,
                    intensity = PrecipitationIntensity.UNKNOWN, maxProbability = null, totalMm = null, isLikely = false,
                ),
            ),
            hourly = emptyList(), isReading = true,
        )
        assertEquals(WidgetSentence("Bu saatlerde yağmur olabilir."), make(12))
        assertEquals(WidgetSentence("16.00 sonrası yağmur olabilir.", "Saat 16.00 sonrası yağmur olabilir."), make(16))
    }

    /** The forecast says rain, its probability says hardly: he holds the umbrella, so he does not promise a dry day. */
    @Test fun rainWithALowProbability() {
        fun hour(c: WeatherCondition) = content(c, probability = 10, isReading = false)
        for (c in listOf(WeatherCondition.DRIZZLE, WeatherCondition.RAIN, WeatherCondition.HEAVY_RAIN)) {
            assertEquals(WeatherTheme.RAINY, hour(c).theme)
            assertSays(hour(c), "Bu saatte yağmur olabilir.")
        }
        assertSays(hour(WeatherCondition.SNOW), "Bu saatte kar olabilir.")
        assertSays(hour(WeatherCondition.SLEET), "Bu saatte sulu kar olabilir.", "Bu saatte karla karışık yağmur olabilir.")
        assertSays(hour(WeatherCondition.THUNDERSTORM), "Bu saatte gök gürültüsü olabilir.", "Bu saatte gök gürültülü sağanak olabilir.")
        assertSays(hour(WeatherCondition.HAIL), "Bu saatte dolu olabilir.")
    }

    /** 14.05 of a forecast made at 12.00, with the hours from 14.00 on as given: condition and probability. */
    private fun afternoon(hours: List<Pair<WeatherCondition, Int>>): WidgetContent {
        val hourly = TestClock.hours(48) { i, t ->
            val (condition, probability) = hours.getOrNull(i - 14) ?: (WeatherCondition.CLOUDY to 0)
            HourlyForecast(t, 18.0, condition = condition, precipitationProbability = probability, windSpeedKmh = 5.0)
        }
        val s = TestClock.snapshot(hourly, now = TestClock.date(12), source = WeatherDataSource.APPLE_WEATHER)
        return WidgetContent(WidgetForecast.of(s), TestClock.date(14, 5))
    }

    /** The period is named after its strongest hour, this hour after itself. */
    @Test fun thisHourIsNotNamedAfterALaterOne() {
        val rain = WeatherCondition.RAIN
        for (later in listOf(WeatherCondition.THUNDERSTORM, WeatherCondition.SLEET, WeatherCondition.HAIL)) {
            val c = afternoon(List(6) { rain to 80 } + (later to 80))
            assertEquals("Yağmurlu", c.conditionTitle)
            assertSays(c, "Bu saatte yağmur bekliyorum.", "Bu saatte yağmur bekliyorum. Şemsiyeni yanına al.")
        }
        assertSays(
            afternoon(listOf(rain to 80) + List(5) { WeatherCondition.SNOW to 80 }),
            "Bu saatte yağmur bekliyorum.", "Bu saatte yağmur bekliyorum. Şemsiyeni yanına al.",
        )
        assertSays(
            afternoon(listOf(rain to 45, WeatherCondition.THUNDERSTORM to 45)),
            "Bu saatlerde yağmur ihtimali %45.", "Bu saatlerde yağmur ihtimali %45. Kesin değil.",
        )
        // The hour itself names nothing: the period does.
        assertSays(
            afternoon(listOf(WeatherCondition.CLOUDY to 80, WeatherCondition.SLEET to 80)),
            "Bu saatte sulu kar bekliyorum.", "Bu saatte karla karışık yağmur bekliyorum.",
        )
    }

    /** A reading without rain in an hour that the forecast calls rainy: the noun is that hour's. */
    @Test fun aReadingTakesTheNounFromTheHour() {
        val now = TestClock.date(12)
        val hourly = TestClock.hours(48) { i, t ->
            HourlyForecast(
                t, 18.0, condition = if (i == 15) WeatherCondition.THUNDERSTORM else WeatherCondition.RAIN, precipitationProbability = 80,
            )
        }
        val current = CurrentWeather(now, 18.0, 18.0, WeatherCondition.CLOUDY, humidity = 60, windSpeedKmh = 5.0)
        val s = TestClock.snapshot(hourly, current, now, source = WeatherDataSource.APPLE_WEATHER)
        assertSays(
            WidgetContent(WidgetForecast.of(s), now), "Bu saatte yağmur bekliyorum.", "Bu saatte yağmur bekliyorum. Şemsiyeni yanına al.",
        )
    }

    /**
     * The same hours told from a fresh reading under a dry sky and, half an hour later, from the forecast: opening the app
     * must not turn "olabilir" into "beklemiyorum".
     */
    @Test fun aReadingAndTheForecastAgreeOnAnHourWithALowProbability() {
        // [now] null: the running hour is dry, and the named rain is still to come.
        fun at(minute: Int, later: Int = 0, now: Int? = 20): WidgetContent {
            val fetched = TestClock.date(14, 2)
            val hourly = TestClock.hours(48) { i, t ->
                val rainy = (i == 14 && now != null) || (i == 17 && later > 0)
                HourlyForecast(
                    t, 18.0, condition = if (rainy) WeatherCondition.RAIN else WeatherCondition.CLOUDY,
                    precipitationProbability = if (i == 14) now ?: 0 else if (i == 17) later else 0, windSpeedKmh = 5.0,
                )
            }
            val current = CurrentWeather(fetched, 18.0, 18.0, WeatherCondition.CLOUDY, humidity = 60, windSpeedKmh = 5.0)
            val s = TestClock.snapshot(hourly, current, fetched, source = WeatherDataSource.APPLE_WEATHER)
            return WidgetContent(WidgetForecast.of(s), TestClock.date(14, minute))
        }
        assertEquals(WidgetContent.State.READING, at(5).state)
        assertEquals(WidgetContent.State.FORECAST, at(45).state)
        for (minute in listOf(5, 45)) assertSays(at(minute), "Bu saatte yağmur olabilir.")
        assertEquals("17.00 gibi yağmur bekliyorum.", at(5, later = 80).sentence, "a likely rain later comes first under a dry sky")
        assertEquals("Bu saatte yağmur olabilir.", at(5, later = 20).sentence)
        assertSays(at(5, later = 20, now = null), "Hava bulutlu.")
    }

    /** After an hour of rain "Bugün yağış beklemiyorum" would deny it. */
    @Test fun fromOneOClockOnTheDrySentenceIsAboutTheRestOfTheDay() {
        fun at(hour: Int, minute: Int = 0): WidgetContent {
            val hourly = TestClock.hours(48) { i, t ->
                HourlyForecast(
                    t, 18.0, condition = if (i == 13) WeatherCondition.RAIN else WeatherCondition.CLEAR,
                    precipitationProbability = if (i == 13) 80 else 0, windSpeedKmh = 5.0,
                )
            }
            val s = TestClock.snapshot(hourly, now = TestClock.date(12), source = WeatherDataSource.APPLE_WEATHER)
            return WidgetContent(WidgetForecast.of(s), TestClock.date(hour, minute))
        }
        assertEquals("Bu saatte yağmur bekliyorum.", at(13, 59).sentence)
        assertEquals("Günün kalanında yağış beklemiyorum.", at(14).sentence)
        assertTrue(at(14).longSentence.length <= 60)
        assertEquals("Bugün yağış beklemiyorum.", content(WeatherCondition.CLOUDY, hour = 12).sentence)
        assertEquals("Günün kalanında yağış beklemiyorum.", content(WeatherCondition.CLOUDY, hour = 13).sentence)
    }

    /** He holds the umbrella now: a wetter period later does not make the rain something that only comes then. */
    @Test fun rainInThisHourComesBeforeALaterPeriod() {
        val dry = WeatherCondition.CLOUDY to 0
        for (hours in listOf(
            listOf(WeatherCondition.RAIN to 40, dry, WeatherCondition.RAIN to 80),
            listOf(WeatherCondition.RAIN to 20, dry, dry, WeatherCondition.RAIN to 35),
        )) {
            val c = afternoon(hours)
            assertEquals(WeatherTheme.RAINY, c.theme)
            assertSays(c, "Bu saatte yağmur olabilir.")
        }
    }

    /** 15.30 to 16.30 in India: the engine leaves out the running hour after 16.00. */
    @Test fun rainInTheRunningHourOfAHalfHourZone() {
        val hourly = TestClock.hours(48) { _, t ->
            HourlyForecast(t, 18.0, condition = WeatherCondition.RAIN, precipitationProbability = 80)
        }
        val s = TestClock.snapshot(hourly, now = TestClock.date(11), source = WeatherDataSource.APPLE_WEATHER)
            .let { it.copy(place = it.place.copy(timeZoneIdentifier = "Asia/Kolkata")) }
        val c = WidgetContent(WidgetForecast.of(s), TestClock.date(13, 40))
        assertEquals("15.30 tahmini", c.forecastNote)
        assertSays(c, "Bu saatte yağmur olabilir.")
    }

    // Rules 7 to 14

    @Test fun windHeatAndSun() {
        val clear = WeatherCondition.CLEAR
        assertSays(content(clear, wind = 45.0), "Bugün rüzgârlı, uçurtmam havada!", "Bugün rüzgârlı, uçurtmam havada! Sıkı giyin.")
        assertSays(content(clear, temperature = 30.0, feelsLike = 32.0, uv = 9.0), "Çok sıcak! Su iç, gölgede kal.")
        assertSays(
            content(clear, temperature = 30.0, feelsLike = 31.9, uv = 6.0),
            "Güneş güçlü, şapkanı unutma!", "Güneş güçlü, şapkanı unutma! Güneş kremi de iyi olur.",
        )
        // The day's maximum does not count, and neither does the sun at night.
        assertSays(
            content(clear, uv = 5.9) { it.copy(uvIndex = 9.0) },
            "Bugün yağış beklemiyorum.", "Bugün yağış beklemiyorum. Hadi dışarı çıkalım!",
        )
        assertSays(content(clear, temperature = 34.0, uv = 9.0, isDay = false), "Bugün yağış beklemiyorum.")
    }

    @Test fun tomorrow() {
        val cloudy = WeatherCondition.CLOUDY
        fun evening(c: WeatherCondition, p: Int?, hour: Int = 17) = content(cloudy, hour = hour, daily = tomorrow(c, p))
        assertSays(evening(WeatherCondition.RAIN, 60), "Yarın yağış bekliyorum: -3° / 8°.", "Yarın yağış bekliyorum. En düşük -3°, en yüksek 8°.")
        assertSays(evening(WeatherCondition.RAIN, null), "Yarın yağış bekliyorum: -3° / 8°.", "Yarın yağış bekliyorum. En düşük -3°, en yüksek 8°.")
        assertSays(evening(cloudy, 30), "Yarın yağış olabilir: -3° / 8°.", "Yarın yağış olabilir. En düşük -3°, en yüksek 8°.")
        assertSays(evening(cloudy, 29, hour = 21), "Yarın yağış beklemiyorum: -3° / 8°.", "Yarın yağış beklemiyorum. En düşük -3°, en yüksek 8°.")
        assertSays(evening(cloudy, null), "Yarın -3° / 8° bekliyorum.", "Yarın en düşük -3°, en yüksek 8° bekliyorum.")
        assertEquals("Günün kalanında yağış beklemiyorum.", evening(WeatherCondition.RAIN, 60, hour = 16).sentence)
        assertEquals("Günün kalanında yağış beklemiyorum.", content(cloudy, hour = 18).sentence, "no tomorrow in the data")
    }

    @Test fun theNightEndsAtSeven() {
        // 14 November: 9° at 05.00 and 2° at 07.00. 15 November: -4° at 06.00.
        fun night(hour: Int, count: Int = 48): String {
            val now = TestClock.date(hour)
            val temperatures = mapOf(5 to 9.0, 7 to 2.0, 30 to -4.0)
            val hourly = TestClock.hours(count) { i, t ->
                HourlyForecast(t, temperatures[i] ?: 12.0, condition = WeatherCondition.CLOUDY, precipitationProbability = 0)
            }
            val current = CurrentWeather(now, 12.0, 12.0, WeatherCondition.CLOUDY, humidity = 60, windSpeedKmh = 5.0, isDay = false)
            return WidgetContent(WidgetForecast.of(TestClock.snapshot(hourly, current, now)), now).sentence
        }
        assertEquals("Bu gece en düşük 9°. İyi geceler!", night(2))
        assertEquals("Bu gece en düşük 9°. İyi geceler!", night(5))
        assertEquals("Bugün yağış beklemiyorum.", night(6))
        assertEquals("Bu gece en düşük -4°. İyi geceler!", night(22))
        assertEquals("Bu gece en düşük -4°. İyi geceler!", night(22, count = 31))
        assertEquals("Günün kalanında yağış beklemiyorum.", night(22, count = 30), "the hours end before 07.00")
    }

    /** Summer: the sun is up before six, and he smiles. */
    @Test fun noGoodNightAfterSunrise() {
        val clear = WeatherCondition.CLEAR
        val hourly = TestClock.hours(48) { _, t ->
            HourlyForecast(t, 15.0, condition = clear, precipitationProbability = 0, windSpeedKmh = 5.0)
        }
        val daily = listOf(
            DailyForecast(TestClock.date(0), 15.0, 28.0, clear, 0, sunrise = TestClock.date(5, 10), sunset = TestClock.date(20, 30)),
        )
        val s = TestClock.snapshot(hourly, now = TestClock.date(2), daily = daily, source = WeatherDataSource.APPLE_WEATHER)
        fun early(minute: Int) = WidgetContent(WidgetForecast.of(s), TestClock.date(5, minute))
        assertEquals("Bu gece en düşük 15°. İyi geceler!", early(0).sentence)
        assertEquals(WeatherTheme.SUNNY, early(30).theme)
        assertSays(early(30), "Bugün yağış beklemiyorum.", "Bugün yağış beklemiyorum. Hadi dışarı çıkalım!")
    }

    /** The kite is up for the wind of the afternoon; a calm night still gets its good night. */
    @Test fun aCalmNightBeforeAWindyDay() {
        fun night(wind: Double, later: Double) = content(WeatherCondition.CLEAR, hour = 2, wind = wind, isDay = false) {
            if (it.time == TestClock.date(16)) it.copy(windSpeedKmh = later) else it
        }
        assertEquals(WeatherTheme.WINDY, night(5.0, later = 45.0).theme)
        assertEquals("Bu gece en düşük 18°. İyi geceler!", night(5.0, later = 45.0).sentence)
        assertEquals("Bugün rüzgârlı, uçurtmam havada!", night(45.0, later = 5.0).sentence)
    }

    @Test fun coldDryAndUnknown() {
        val cloudy = WeatherCondition.CLOUDY
        assertSays(content(cloudy, temperature = 12.0, feelsLike = 9.9), "Hava soğuk, sıkı giyin.", "Yağış beklemiyorum ama hava soğuk, sıkı giyin.")
        assertSays(content(cloudy, temperature = 12.0, feelsLike = 10.0), "Bugün yağış beklemiyorum.")
        // The hours end before the day does: nothing is said about rain.
        assertSays(content(cloudy, temperature = 5.0, count = 20), "Hava soğuk, sıkı giyin.")
        assertSays(content(WeatherCondition.PARTLY_CLOUDY, count = 20), "Hava parçalı bulutlu.")
        assertSays(content(WeatherCondition.CLEAR, isDay = false, count = 20), "Hava açık.")
    }

    // All of them

    @Test fun everySentenceFitsAndClaimsNothingLive() {
        val temperatures = listOf(-25.0, 9.0, 18.0, 45.0)
        val probabilities = listOf(null, 0, 30, 60, 100)
        for (condition in WeatherCondition.entries) for (hour in 0..23) for ((i, t) in temperatures.withIndex()) for (p in probabilities) {
            // The days take the other temperatures and probabilities in turn.
            val daily = listOf(DailyForecast(TestClock.date(0, day = 15), -25.0, t, WeatherCondition.CLOUDY, probabilities[(i + hour) % 5]))
            for (isReading in listOf(true, false)) {
                val c = content(
                    condition, hour, t, probability = p, uv = i * 3.0, isDay = hour in 7 until 18, isReading = isReading, daily = daily,
                )
                check(c, "$condition $hour $t $p $isReading")
            }
            // The same weather, but only from three hours later on.
            val later = content(WeatherCondition.CLOUDY, hour, t, daily = daily) {
                if (it.time < TestClock.date(hour).plusSeconds(3 * 3600)) it else it.copy(condition = condition, precipitationProbability = p)
            }
            check(later, "later $condition $hour $t $p")
        }
    }

    private val notLetters = Regex("[^\\p{L}]+")

    private fun check(c: WidgetContent, message: String) {
        assertTrue(c.sentence.length <= 42, "$message: ${c.sentence}")
        assertTrue(c.longSentence.length <= 60, "$message: ${c.longSentence}")
        for (text in listOf(c.sentence, c.longSentence)) {
            val words = text.lowercase(TurkishLocale).split(notLetters)
            if (c.state != WidgetContent.State.READING) {
                assertFalse("var" in words || "yağıyor" in words || "çiseliyor" in words, "$message: $text")
            }
            assertFalse("canlı" in words || "şu an" in text.lowercase(TurkishLocale), "$message: $text")
        }
        assertNotEquals(WidgetContent.State.NO_DATA, c.state, message)
        assertNotEquals(WidgetContent.State.ASLEEP, c.state, message)
    }
}
