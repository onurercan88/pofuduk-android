package com.pofuduk.core

import com.pofuduk.core.data.TurkishProvinces
import com.pofuduk.core.datetime.TurkishGrammar
import com.pofuduk.core.conversation.DateReference
import com.pofuduk.core.conversation.WeatherQueryParser
import com.pofuduk.core.conversation.WeatherTopic
import com.pofuduk.core.engine.CharacterPersonalityEngine
import com.pofuduk.core.engine.ClothingRecommendation
import com.pofuduk.core.engine.ClothingRecommendationEngine
import com.pofuduk.core.engine.TravelWeatherSummaryEngine
import com.pofuduk.core.engine.WeatherSummaryEngine
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.mock.MockWeatherData.Scenario
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.Place
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherCondition.CLEAR
import com.pofuduk.core.model.WeatherCondition.CLOUDY
import com.pofuduk.core.model.WeatherCondition.PARTLY_CLOUDY
import com.pofuduk.core.model.WeatherCondition.RAIN
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClothingRecommendationEngineTest {
    private val engine = ClothingRecommendationEngine()
    private val now = TestClock.date(8)

    private fun snap(make: (Int, Instant) -> HourlyForecast) = TestClock.snapshot(TestClock.hours(48, make), now = now)
    private fun ids(r: ClothingRecommendation?) = r?.items?.map { it.id }?.toSet() ?: emptySet()

    @Test fun hotWeather() {
        val r = assertNotNull(engine.recommend(snap { _, t -> hourly(t, 31.0, CLEAR, 0, 0.0, feelsLike = 33.0, wind = 8.0, uv = 8.0) }, now = now))
        assertTrue(ids(r).containsAll(listOf("lightClothes", "sunscreen", "sunglasses")))
        assertFalse("coat" in ids(r))
        assertTrue(r.summary.contains("hafif"), r.summary)
        assertTrue(r.summary.contains("güneşten korunmayı"))
        assertTrue(r.isNoteworthy)
    }

    @Test fun dayOffsetPicksThatLocalDay() {
        val s = snap { _, t -> hourly(t, 12.0, CLOUDY, 0, 0.0, feelsLike = 12.0, wind = 5.0) }
        val tomorrow = assertNotNull(engine.recommend(s, dayOffset = 1, now = now))
        assertTrue(tomorrow.briefingSentence.startsWith("Yarın"), tomorrow.briefingSentence)
        assertTrue(assertNotNull(engine.recommend(s, dayOffset = 0, now = now)).briefingSentence.startsWith("Bugün"))
        assertNull(engine.recommend(s, dayOffset = 5, now = now), "No hourly data that far: no advice")
    }

    @Test fun coldWeather() {
        val r = assertNotNull(engine.recommend(snap { _, t -> hourly(t, 0.0, CLOUDY, 0, 0.0, feelsLike = -3.0, wind = 10.0) }, now = now))
        assertTrue(ids(r).containsAll(listOf("thickCoat", "scarf", "gloves", "beanie", "sweater")))
        assertTrue(r.summary.contains("Kalın bir mont"), r.summary)
        assertTrue(r.summary.contains("eksi 3 derece"), r.summary)
    }

    /** Late in the day one felt temperature may be all that is left; below zero the words are those he says. */
    @Test fun feltTemperatureIsToldInWords() {
        fun reasons(cold: Double, warm: Double) = assertNotNull(engine.recommend(snap { i, t ->
            val felt = if (i % 24 < 12) cold else warm
            hourly(t, felt, CLOUDY, 0, 0.0, feelsLike = felt, wind = 5.0)
        }, now = now)).reasons
        assertEquals("Bugün hissedilen sıcaklık 13 derece civarında.", reasons(13.0, 13.4).first())
        assertEquals("Bugün hissedilen sıcaklık eksi 3 ile 2 derece arasında.", reasons(-3.0, 2.0).first())
        assertEquals("Saat 08.00 civarında eksi 6 derece, saat 12.00 civarında 8 derece hissedilecek; gün içinde fark büyük.",
            reasons(-6.0, 8.0)[1])
    }

    @Test fun windyWeatherExplainsChill() {
        val r = assertNotNull(engine.recommend(snap { _, t -> hourly(t, 18.0, PARTLY_CLOUDY, 0, 0.0, feelsLike = 14.0, wind = 45.0, gust = 65.0) }, now = now))
        assertTrue("windbreaker" in ids(r))
        assertTrue(r.summary.contains("rüzgâr nedeniyle"), r.summary)
        assertTrue(r.reasons.any { it.contains("Rüzgâr saatte 45") })
    }

    @Test fun rainyWeather() {
        val r = assertNotNull(engine.recommend(snap { i, t ->
            val wet = i in 14..16
            hourly(t, 17.0, if (wet) RAIN else CLOUDY, if (wet) 85 else 5, if (wet) 2.0 else 0.0, feelsLike = 17.0, wind = 10.0)
        }, now = now))
        assertTrue(ids(r).containsAll(listOf("umbrella", "waterproofShoes")))
        assertTrue(r.reasons.any { it.contains("Saat 14.00 civarında yağış") })
    }

    @Test fun largeMorningEveningDifferenceSuggestsLayers() {
        val r = assertNotNull(engine.recommend(snap { i, t ->
            val h = i % 24
            val temp = if (h < 11) 7.0 else if (h < 18) 19.0 else 9.0
            hourly(t, temp, CLEAR, 0, 0.0, feelsLike = temp, wind = 5.0)
        }, now = now))
        assertTrue(r.suggestsLayers)
        assertTrue(r.summary.contains("Katmanlı"), r.summary)
        assertTrue(r.reasons.any { it.contains("gün içinde fark büyük") })
    }

    /** Phone screenshot (iOS): "Yarın katmanlı giyinmek iyi olur; kalın bir mont, atkı, eldiven ve bere iyi olur." */
    @Test fun coldLayeredAdviceDoesNotRepeatItsWords() {
        val s = snap { i, t ->
            val h = i % 24
            val temp = if (h < 11) -2.0 else if (h < 18) 12.0 else 0.0
            hourly(t, temp, CLEAR, 0, 0.0, feelsLike = temp, wind = 5.0)
        }
        val r = assertNotNull(engine.recommend(s, TestClock.date(12, day = 15), now))
        assertTrue(r.suggestsLayers)
        for (text in listOf(r.summary, r.briefingSentence)) {
            assertTrue(text.lowercase().contains("katmanlı giyin; kalın bir mont, atkı, eldiven ve bere iyi olur."), text)
            assertEquals(1, text.split("iyi olur").size - 1, text)
        }
    }

    @Test fun mildDayIsNotNoteworthy() {
        val s = snap { _, t -> hourly(t, 22.0, CLEAR, 0, 0.0, feelsLike = 22.0, wind = 8.0, uv = 3.0) }
        val r = assertNotNull(engine.recommend(s, now = now))
        assertFalse(r.isNoteworthy)
        val a = WeatherSummaryEngine().analyze(s, now)
        assertFalse(CharacterPersonalityEngine().briefing(a, clothing = r).fullText.contains("tişört"))
    }

    @Test fun noHourlyDataMeansNoRecommendation() {
        assertNull(engine.recommend(TestClock.snapshot(emptyList(), now = now), now = now))
    }

    @Test fun tomorrowAndBriefingIntegration() {
        val s = MockWeatherData.snapshot(Scenario.SNOWY, now)
        val r = assertNotNull(engine.recommend(s, TestClock.date(12, day = 15), now))
        assertTrue(r.briefingSentence.startsWith("Yarın"))
        val today = assertNotNull(engine.recommend(s, now = now))
        val a = WeatherSummaryEngine().analyze(s, now)
        assertTrue(today.briefingSentence in CharacterPersonalityEngine().briefing(a, clothing = today).sentences)
    }
}

class TravelWeatherTest {
    private val engine = TravelWeatherSummaryEngine()
    private val now = TestClock.date(10)

    private fun snapshot(place: Place, scenario: Scenario, shift: Double = 0.0, at: Instant = now): WeatherSnapshot {
        val s = MockWeatherData.snapshot(scenario, at, place)
        return s.copy(
            source = WeatherDataSource.OPEN_METEO,
            daily = s.daily.map { it.copy(minTemperature = it.minTemperature + shift, maxTemperature = it.maxTemperature + shift) },
            hourly = s.hourly.map { it.copy(temperature = it.temperature + shift) },
        )
    }

    private val istanbul get() = TurkishProvinces.search("İstanbul")[0].place
    private val bursa get() = TurkishProvinces.search("Bursa")[0].place

    @Test fun destinationResolvedFromQuestion() {
        val parser = WeatherQueryParser()
        assertEquals(WeatherTopic.TRAVEL, parser.parse("Yarın Bursa'ya gideceğim. Hava nasıl?").topic)
        assertEquals("Bursa", parser.province("Yarın Bursa'ya gideceğim")?.name)
        assertEquals(DateReference.Weekend, parser.parse("Hafta sonu Antalya'ya gitmek istiyorum. Hava uygun mu?").date)
        assertEquals("Ankara", parser.province("İstanbul'dan Ankara'ya yolculuk yapacağım")?.name)
    }

    @Test fun destinationNotFound() {
        assertNull(WeatherQueryParser().province("Yarın Atlantis'e gideceğim"))
    }

    @Test fun comparisonWithOrigin() {
        val tomorrow = TravelWeatherSummaryEngine.travelDays(TestClock.date(12, day = 15), null, TestClock.istanbul)
        val summary = engine.summarize(snapshot(bursa, Scenario.RAINY_AFTERNOON, -3.0), snapshot(istanbul, Scenario.RAINY_AFTERNOON), tomorrow, now)
        val text = summary.briefing.fullText
        assertTrue(text.startsWith("Yarın Bursa'da hava İstanbul'dan biraz daha serin olacak"), text)
        assertTrue(text.contains("Öğleden sonra yağış bekleniyor."), text)
        assertTrue(text.contains("Yanına") && text.contains("şemsiye"), text)
        assertEquals(1, summary.days.size)
    }

    @Test fun multipleTravelDates() {
        val days = TravelWeatherSummaryEngine.travelDays(TestClock.date(9, day = 15), TestClock.date(9, day = 17), TestClock.istanbul)
        assertEquals(3, days.size)
        val summary = engine.summarize(snapshot(bursa, Scenario.SUNNY), null, days, now)
        assertEquals(3, summary.days.size)
        assertTrue(summary.briefing.sentences.any { it.startsWith("Pazartesi") }, summary.briefing.fullText)
        assertTrue(summary.briefing.fullText.contains("daha belirsiz"), "Day +3 is flagged as less certain")
    }

    /** From midnight to six "yarın" may be either day: the answer says "Pazar", as every other answer does. */
    @Test fun pastMidnightTomorrowIsCalledByItsName() {
        val days = TravelWeatherSummaryEngine.travelDays(TestClock.date(12, day = 15), TestClock.date(12, day = 16), TestClock.istanbul)
        for ((hour, name) in listOf(0 to "Pazar", 5 to "Pazar", 6 to "Yarın", 23 to "Yarın")) {
            val sentences = engine.summarize(snapshot(bursa, Scenario.SUNNY), null, days, TestClock.date(hour, minute = 10)).briefing.sentences
            assertTrue(sentences[0].startsWith("$name Bursa'da hava"), "$hour ${sentences[0]}")
            assertTrue(sentences.any { it.startsWith("Pazartesi ") }, "$hour $sentences")
        }
    }

    /** A Saturday a week ahead is not today's name. */
    @Test fun aDayOfNextWeekIsCalledSo() {
        val days = listOf(21, 22).map { java.time.LocalDate.of(2026, 11, it) }
        val sentences = engine.summarize(snapshot(bursa, Scenario.SUNNY), null, days, now).briefing.sentences
        assertTrue(sentences[0].startsWith("Haftaya Cumartesi Bursa'da hava"), sentences[0])
        assertTrue(sentences.any { it.startsWith("Haftaya Pazar ") }, "$sentences")
    }

    /** The week begins on Monday: said on a weekend, "haftaya pazartesi" is the Monday right after it, not the one in nine days. */
    @Test fun aDayAfterNextWeekIsCalledByItsDate() {
        val cases = listOf(
            Triple(14, 23, "23 Kasım Pazartesi"), Triple(15, 23, "23 Kasım Pazartesi"),
            Triple(15, 22, "Haftaya Pazar"), Triple(16, 23, "Haftaya Pazartesi"),
        )
        for ((today, day, label) in cases) {
            val now = TestClock.date(hour = 12, day = today)
            val forecast = MockWeatherData.snapshot(Scenario.SUNNY, now, bursa)
            val text = engine.summarize(forecast, null, listOf(java.time.LocalDate.of(2026, 11, day)), now).briefing.fullText
            assertTrue(text.startsWith("$label Bursa'da hava"), "$today $text")
        }
    }

    @Test fun missingFutureForecast() {
        val days = TravelWeatherSummaryEngine.travelDays(TestClock.date(9, day = 25), null, TestClock.istanbul)
        val summary = engine.summarize(snapshot(bursa, Scenario.SUNNY), null, days, now)
        assertTrue(summary.days.isEmpty())
        assertEquals(1, summary.unavailableDays.size)
        assertTrue(summary.briefing.fullText.contains("henüz tahmin yok"))
        assertFalse(summary.briefing.fullText.contains("derece"))
    }

    @Test fun partlyCoveredTrip() {
        val days = TravelWeatherSummaryEngine.travelDays(TestClock.date(9, day = 22), TestClock.date(9, day = 25), TestClock.istanbul)
        val summary = engine.summarize(snapshot(bursa, Scenario.CLOUDY), null, days, now)
        assertEquals(2, summary.days.size) // mock covers 10 days: 14–23
        assertEquals(2, summary.unavailableDays.size)
        assertTrue(summary.briefing.fullText.contains("2 gün için tahmin henüz yayımlanmadı"))
    }

    @Test fun differentTimeZone() {
        val london = Place("Londra", coordinate = Coordinate(51.5, -0.12), timeZoneIdentifier = "Europe/London", source = LocationSource.MANUAL)
        // 01:00 in Istanbul is still the previous day in London.
        val early = TestClock.date(1, day = 15)
        val days = TravelWeatherSummaryEngine.travelDays(early, null, ZoneId.of("Europe/London"))
        assertEquals(14, days.first().dayOfMonth)
        val dest = MockWeatherData.snapshot(Scenario.CLOUDY, early, london).copy(source = WeatherDataSource.OPEN_METEO)
        val summary = engine.summarize(dest, snapshot(istanbul, Scenario.CLOUDY), days, early)
        assertTrue(summary.briefing.fullText.contains("Londra saati İstanbul saatinden 3 saat geride"), summary.briefing.fullText)
    }

    /** Delhi is two and a half hours ahead of Turkey; it was told as "2 saat". */
    @Test fun timeDifferenceWithPartOfAnHour() {
        val delhi = Place("Delhi", coordinate = Coordinate(28.6, 77.2), timeZoneIdentifier = "Asia/Kolkata", source = LocationSource.MANUAL)
        val days = TravelWeatherSummaryEngine.travelDays(now, null, delhi.timeZone)
        val summary = engine.summarize(MockWeatherData.snapshot(Scenario.CLOUDY, now, delhi), snapshot(istanbul, Scenario.CLOUDY), days, now)
        assertTrue(summary.briefing.fullText.contains("Delhi saati İstanbul saatinden 2 buçuk saat ileride"), summary.briefing.fullText)
        assertEquals(listOf("yarım saat", "1 saat", "2 saat 45 dakika", "45 dakika"),
            listOf(30, 60, 165, 45).map(TravelWeatherSummaryEngine::spokenDifference))
    }

    /** "Hava çisentili. Yağış beklenmiyor." was told of a day with 59 % (Delhi): no single hour reached the limit. */
    @Test fun aRainyDayWithoutARainyHourIsNotCalledDry() {
        fun told(day: Int, at: Instant, condition: WeatherCondition, probability: Int?): String {
            val dry = snapshot(bursa, Scenario.CLOUDY, at = at)
            val wet = dry.copy(
                hourly = dry.hourly.map { it.copy(condition = WeatherCondition.CLOUDY, precipitationProbability = 10, precipitationMm = 0.0) },
                daily = dry.daily.map { it.copy(condition = condition, precipitationProbability = probability) },
            )
            val days = TravelWeatherSummaryEngine.travelDays(TestClock.date(9, day = day), null, TestClock.istanbul)
            return engine.summarize(wet, null, days, at).briefing.fullText
        }
        val evening = TestClock.date(20, day = 14)
        val drizzle = WeatherCondition.DRIZZLE
        assertTrue("Yağış ihtimali yüzde 59." in told(15, evening, drizzle, 59))
        assertTrue("Yağış ihtimali düşük." in told(15, evening, drizzle, 20))
        assertTrue("Yağış beklenmiyor." in told(15, evening, WeatherCondition.CLOUDY, 10))
        assertTrue("Günün kalanında yağış beklenmiyor." in told(14, evening, drizzle, 59))
        assertTrue("Yağış ihtimali yüzde 59." in told(14, TestClock.date(1, day = 14), drizzle, 59))
    }

    @Test fun ablative() {
        assertEquals("İstanbul'dan", TurkishGrammar.ablative("İstanbul"))
        assertEquals("İzmir'den", TurkishGrammar.ablative("İzmir"))
        assertEquals("Kars'tan", TurkishGrammar.ablative("Kars"))
    }

    @Test fun locativeOfNamesAbroad() {
        for (name in listOf("Nancy", "Calgary", "Brooklyn", "Sydney", "Tromsø", "Győr", "Santa Fé")) {
            assertTrue(TurkishGrammar.locative(name) in setOf("$name'de", "$name'te"), TurkishGrammar.locative(name))
        }
        assertEquals("Reykjavík'te", TurkishGrammar.locative("Reykjavík"))
        for (name in listOf("Hatay", "Konya", "Alanya", "Bombay", "Bogotá", "York")) {
            assertTrue(TurkishGrammar.locative(name) in setOf("$name'da", "$name'ta"), TurkishGrammar.locative(name))
        }
    }
}
