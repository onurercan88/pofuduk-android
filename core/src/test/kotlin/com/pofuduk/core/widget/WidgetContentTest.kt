package com.pofuduk.core.widget

import com.pofuduk.core.TestClock
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.mock.MockWeatherData.Scenario.CLOUDY
import com.pofuduk.core.mock.MockWeatherData.Scenario.RAINY_AFTERNOON
import com.pofuduk.core.mock.MockWeatherData.Scenario.SNOWY
import com.pofuduk.core.mock.MockWeatherData.Scenario.STORMY
import com.pofuduk.core.mock.MockWeatherData.Scenario.SUNNY
import com.pofuduk.core.mock.MockWeatherData.Scenario.WINDY
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherTheme
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WidgetContentTest {
    private val eleven = TestClock.date(11)

    private fun assertNoWeather(c: WidgetContent) {
        assertNull(c.temperature)
        assertNull(c.condition)
        assertNull(c.range)
        assertNull(c.dataTime)
        assertNull(c.smallDataLine)
        assertNull(c.forecastNote)
        assertEquals("", c.conditionTitle)
        assertEquals(emptyList(), c.hours)
        assertEquals(emptyList(), c.sources)
        assertEquals("", c.sourceText("Apple Weather"))
        assertEquals(WeatherTheme.CLOUDY, c.theme)
        assertTrue(c.isDay)
        for (text in listOf(c.sentence, c.longSentence, c.headerLine, c.dataLine.orEmpty(), c.accessibilityLabel)) {
            assertFalse(text.any { it.isDigit() }, text)
        }
    }

    // The scenarios of the specification

    @Test fun rainLaterToday() {
        val c = WidgetData.content(RAINY_AFTERNOON, eleven)
        assertEquals(WidgetContent.State.READING, c.state)
        assertEquals("Kadıköy", c.placeName)
        assertEquals("Kadıköy, İstanbul", c.placeFull)
        assertNull(c.placeNote)
        assertEquals("22°", c.temperature)
        assertEquals("Güneşli", c.conditionTitle)
        assertEquals(WeatherCondition.CLEAR, c.condition)
        assertTrue(c.isDay)
        assertEquals(WeatherTheme.SUNNY, c.theme)
        assertEquals(CharacterMood.HAPPY, c.mood)
        assertEquals("16° / 24°", c.range)
        assertEquals("14.00 gibi yağmur bekliyorum.", c.sentence)
        assertEquals("Saat 14.00 gibi yağmur bekliyorum. Şemsiyeni yanına al.", c.longSentence)
        assertEquals("Cmt 11.00", c.dataTime)
        assertNull(c.forecastNote)
        assertEquals("Veri: Cmt 11.00", c.dataLine)
        assertEquals("Veri 11.00", c.smallDataLine)
        assertEquals("Kadıköy, İstanbul", c.headerLine)
        assertEquals(listOf("12.00", "13.00", "14.00", "15.00", "16.00"), c.hours.map { it.label })
        assertEquals(listOf(null, null, "%80", "%80", "%80"), c.hours.map { it.chance })
        assertEquals(listOf("23°", "23°", "24°", "24°", "24°"), c.hours.map { it.temperature })
        assertEquals(
            listOf(WeatherCondition.PARTLY_CLOUDY, WeatherCondition.PARTLY_CLOUDY, WeatherCondition.RAIN, WeatherCondition.RAIN, WeatherCondition.RAIN),
            c.hours.map { it.condition },
        )
    }

    @Test fun theForecastOfThisHour() {
        val c = WidgetData.content(RAINY_AFTERNOON, eleven, TestClock.date(14, 20))
        assertEquals(WidgetContent.State.FORECAST, c.state)
        assertEquals("24°", c.temperature)
        assertEquals(WeatherCondition.RAIN, c.condition)
        assertEquals(WeatherTheme.RAINY, c.theme)
        assertEquals("Bu saatte yağmur bekliyorum.", c.sentence)
        assertEquals("Bu saatte yağmur bekliyorum. Şemsiyeni yanına al.", c.longSentence)
        assertEquals("14.00 tahmini", c.forecastNote)
        assertEquals("Cmt 11.00", c.dataTime)
        assertEquals("14.00 tahmini · Veri: Cmt 11.00", c.dataLine)
        assertEquals("Veri 11.00", c.smallDataLine)
        assertEquals("15.00", c.hours.first().label)
    }

    @Test fun theEveningTellsTomorrow() {
        val c = WidgetData.content(RAINY_AFTERNOON, eleven, TestClock.date(18, 5))
        assertEquals(WidgetContent.State.FORECAST, c.state)
        assertFalse(c.isDay)
        assertEquals(WeatherTheme.NIGHT, c.theme)
        assertEquals(CharacterMood.SLEEPING, c.mood)
        assertEquals("Yarın yağış bekliyorum: 17° / 25°.", c.sentence)
        assertEquals("Yarın yağış bekliyorum. En düşük 17°, en yüksek 25°.", c.longSentence)
        assertEquals(List(5) { false }, c.hours.map { it.isDay })
    }

    @Test fun twelveHoursLaterHeSleeps() {
        val c = WidgetData.content(RAINY_AFTERNOON, eleven, TestClock.date(23))
        assertEquals(WidgetContent.State.ASLEEP, c.state)
        assertEquals(CharacterMood.SLEEPING, c.mood)
        assertEquals("Kadıköy", c.placeName)
        assertEquals("Uyuyakalmışım! Dokun, bakayım.", c.sentence)
        assertEquals(c.sentence, c.longSentence)
        assertEquals("Güncel veri yok", c.dataLine)
        assertNoWeather(c)
    }

    @Test fun theOtherScenarios() {
        fun check(scenario: MockWeatherData.Scenario, fetched: Instant, sentence: String, mood: CharacterMood? = null, long: String? = null) {
            val c = WidgetData.content(scenario, fetched)
            assertEquals(sentence, c.sentence)
            mood?.let { assertEquals(it, c.mood) }
            long?.let { assertEquals(it, c.longSentence) }
        }
        check(RAINY_AFTERNOON, TestClock.date(14, 10), "Yağmur var, şemsiyemi açtım!", long = "Yağmur var, şemsiyemi açtım! Sen de şemsiyesiz çıkma.")
        check(SNOWY, TestClock.date(10), "Kar yağıyor, atkımı taktım!", mood = CharacterMood.CELEBRATING)
        check(STORMY, TestClock.date(9), "12.00 gibi gök gürültüsü bekliyorum.", mood = CharacterMood.WARNING)
        check(STORMY, TestClock.date(13), "Gök gürültülü sağanak var, dikkatli ol.")
        check(WINDY, TestClock.date(11), "Bugün rüzgârlı, uçurtmam havada!")
        check(SUNNY, TestClock.date(11), "Güneş güçlü, şapkanı unutma!")
        check(SUNNY, TestClock.date(23), "Bu gece en düşük 13°. İyi geceler!")
        check(CLOUDY, TestClock.date(10), "Bugün yağış beklemiyorum.", long = "Bugün yağış beklemiyorum.")
    }

    @Test fun noData() {
        val c = WidgetContent(null, eleven)
        assertEquals(WidgetContent.State.NO_DATA, c.state)
        assertEquals("Pofuduk", c.placeName)
        assertEquals(CharacterMood.HAPPY, c.mood)
        assertEquals("Merhaba! Dokun, havayı anlatayım.", c.sentence)
        assertNull(c.dataLine)
        assertNoWeather(c)
    }

    // Borders

    @Test fun theReadingLastsHalfAnHour() {
        fun state(seconds: Long) = WidgetData.content(SUNNY, eleven, eleven.plusSeconds(seconds)).state
        assertEquals(WidgetContent.State.READING, state(29 * 60 + 59))
        assertEquals(WidgetContent.State.FORECAST, state(30 * 60))
        assertEquals(WidgetContent.State.FORECAST, state(12 * 3600 - 1))
        assertEquals(WidgetContent.State.ASLEEP, state(12 * 3600))
    }

    @Test fun aClockThatWasSetBack() {
        assertEquals(WidgetContent.State.READING, WidgetData.content(SUNNY, eleven, eleven.minusSeconds(600)).state)
        val c = WidgetData.content(SUNNY, eleven, eleven.minusSeconds(11 * 60))
        assertEquals(WidgetContent.State.ASLEEP, c.state)
        assertNoWeather(c)
    }

    @Test fun aMissingHourIsNotFilledFromItsNeighbour() {
        fun content(hour: Int, minute: Int) = WidgetData.content(SUNNY, eleven, TestClock.date(hour, minute)) { s ->
            s.copy(hourly = s.hourly.filter { it.time != TestClock.date(14) })
        }
        assertEquals("13.00 tahmini", content(13, 59).forecastNote)
        assertEquals(WidgetContent.State.ASLEEP, content(14, 0).state)
        assertEquals("15.00 tahmini", content(15, 0).forecastNote)
    }

    @Test fun aShortHourlyListEndsEarlier() {
        fun content(hour: Int, minute: Int) =
            WidgetData.content(SUNNY, eleven, TestClock.date(hour, minute)) { it.copy(hourly = it.hourly.take(14)) }
        assertEquals(WidgetContent.State.FORECAST, content(13, 59).state)
        assertEquals(emptyList(), content(13, 59).hours)
        assertEquals(WidgetContent.State.ASLEEP, content(14, 0).state)
    }

    /** The day changes while the data stays: the range and the sentence are those of the new day. */
    @Test fun afterMidnight() {
        val fetched = TestClock.date(20)
        assertEquals("11° / 17°", WidgetData.content(CLOUDY, fetched, TestClock.date(23, 59)).range)
        val c = WidgetData.content(CLOUDY, fetched, TestClock.date(0, day = 15))
        assertEquals("12° / 18°", c.range)
        assertEquals("Cmt 20.00", c.dataTime)
        assertEquals("00.00 tahmini", c.forecastNote)
        assertEquals("Bu gece en düşük 11°. İyi geceler!", c.sentence)
        assertEquals("Bugün yağış beklemiyorum.", WidgetData.content(CLOUDY, fetched, TestClock.date(7, day = 15)).sentence)
    }

    @Test fun theHourTakesItsValuesFromTheForecast() {
        // Feels like the temperature where the source does not say; no wind is no strong wind.
        val c = WidgetData.content(WINDY, eleven, TestClock.date(12)) { s ->
            s.copy(hourly = s.hourly.map { it.copy(feelsLike = null, windSpeedKmh = null, windGustKmh = null) })
        }
        assertEquals(WeatherTheme.SUNNY, c.theme)
        assertEquals("Bugün yağış beklemiyorum.", c.sentence)
        assertEquals("Bugün yağış beklemiyorum. Hadi biraz dışarı çıkalım!", c.longSentence)
    }

    /** The source gives no day: the stored hours of today have to do. */
    @Test fun theRangeWithoutADailyForecast() {
        val c = WidgetData.content(SUNNY, TestClock.date(22)) { it.copy(daily = emptyList(), hourly = it.hourly.take(24)) }
        assertEquals("16° / 19°", c.range)
    }

    @Test fun smallChancesAreNotShown() {
        val chances = listOf(19, 20, null, 0, 29)
        val c = WidgetData.content(CLOUDY, eleven) { s ->
            s.copy(hourly = s.hourly.mapIndexed { i, h -> h.copy(precipitationProbability = chances[i % 5]) })
        }
        assertEquals(listOf(null, null, "%29", null, "%20"), c.hours.map { it.chance })
    }

    // Place, sources, label

    @Test fun placeNotes() {
        fun content(source: LocationSource) = WidgetData.content(SUNNY, eleven) { it.copy(place = it.place.copy(source = source)) }
        assertEquals("Kadıköy · Yaklaşık konum", content(LocationSource.IP_APPROXIMATE).headerLine)
        assertEquals("Kadıköy · Son bilinen konum", content(LocationSource.LAST_KNOWN).headerLine)
        assertEquals("Kadıköy, İstanbul", content(LocationSource.GPS).headerLine)
        val city = WidgetData.content(SUNNY, eleven) { it.copy(place = it.place.copy(district = null)) }
        assertEquals("İstanbul", city.placeName)
        assertEquals("İstanbul", city.headerLine)
    }

    @Test fun sources() {
        fun sources(source: WeatherDataSource, cross: WeatherDataSource?) =
            WidgetData.content(SUNNY, eleven) { it.copy(source = source, crossCheckSource = cross) }.sourceText("X Weather")
        assertEquals("X Weather", sources(WeatherDataSource.APPLE_WEATHER, null))
        assertEquals("X Weather", sources(WeatherDataSource.APPLE_WEATHER, WeatherDataSource.APPLE_WEATHER))
        assertEquals("X Weather, Open-Meteo.com", sources(WeatherDataSource.APPLE_WEATHER, WeatherDataSource.OPEN_METEO))
        assertEquals("Open-Meteo.com, X Weather", sources(WeatherDataSource.OPEN_METEO, WeatherDataSource.APPLE_WEATHER))
        assertEquals("WeatherAPI.com", sources(WeatherDataSource.WEATHER_API, null))
    }

    @Test fun spokenLabels() {
        assertEquals(
            "Pofuduk. Kadıköy, İstanbul. 22 derece, güneşli. Saat 14.00 gibi yağmur bekliyorum. Şemsiyeni yanına al. " +
                "Verinin saati Cumartesi 11.00. Kaynak: Apple Weather, Open-Meteo.com.",
            WidgetData.content(RAINY_AFTERNOON, eleven) { it.copy(crossCheckSource = WeatherDataSource.OPEN_METEO) }.accessibilityLabel,
        )
        val later = WidgetData.content(RAINY_AFTERNOON, eleven, TestClock.date(14, 20)) {
            it.copy(place = it.place.copy(source = LocationSource.LAST_KNOWN))
        }
        assertEquals(
            "Pofuduk. Kadıköy, İstanbul. Son bilinen konum. Saat 14.00 tahmini: 24 derece, yağmurlu. " +
                "Bu saatte yağmur bekliyorum. Şemsiyeni yanına al. Verinin saati Cumartesi 11.00. Kaynak: Apple Weather.",
            later.accessibilityLabel,
        )
        assertEquals(
            "Pofuduk. Kadıköy, İstanbul. Güncel veri yok. Yenilemek için dokun.",
            WidgetData.content(SUNNY, eleven, TestClock.date(23)).accessibilityLabel,
        )
        assertEquals("Pofuduk. Havayı göstermem için dokun.", WidgetContent(null, eleven).accessibilityLabel)
    }

    @Test fun everyWeekdayIsShortened() {
        val days = (14..20).map { WidgetData.content(SUNNY, TestClock.date(9, day = it)).dataTime }
        assertEquals(listOf("Cmt", "Paz", "Pzt", "Sal", "Çar", "Per", "Cum").map { "$it 09.00" }, days)
    }
}
