package com.pofuduk.core

import com.pofuduk.core.conversation.ConversationManager
import com.pofuduk.core.conversation.DateReference
import com.pofuduk.core.conversation.DayPart
import com.pofuduk.core.conversation.QuestionSuggestionEngine
import com.pofuduk.core.conversation.ResolvedQuery
import com.pofuduk.core.conversation.WeatherAnswerEngine
import com.pofuduk.core.conversation.WeatherIntent
import com.pofuduk.core.conversation.WeatherQueryParser
import com.pofuduk.core.conversation.WeatherTopic
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.mock.MockWeatherData.Scenario
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Port of the iOS `ConversationWideningTests`. */
class QueryRecognitionTest {
    private val parser = WeatherQueryParser()

    private fun topic(text: String) = parser.parse(text).topic

    @Test fun questionsAboutOtherThingsAreNotUnderstood() {
        for (text in listOf(
            "Futbol maçı kaç kaç bitti?", "Bugün borsa nasıl?", "Yarın ne yapsam?", "Bana bir fıkra anlat",
            "asdf", "Yarın futbol maçı var mı?", "Sistem nasıl çalışıyor?", "Havale yaptım mı?", "",
        )) {
            assertEquals(WeatherTopic.UNKNOWN, topic(text), text)
        }
    }

    @Test fun weatherQuestionsAndBareFollowUpsAreStillUnderstood() {
        for (text in listOf(
            "Hava nasıl?", "Yarın hava nasıl?", "Yarın?", "Peki akşam?", "Ankara?", "Cumartesi?", "Bu akşam ne olacak?",
            "Saat 17.00'de?", "Yarın Bursa'da?", "Havalar ne zaman düzelecek?",
        )) {
            assertNotEquals(WeatherTopic.UNKNOWN, topic(text), text)
        }
        assertEquals(WeatherIntent(WeatherTopic.OVERVIEW, DateReference.Tomorrow), parser.parse("Yarın hava nasıl?"))
    }

    @Test fun bareQuestionHasNoTopicOfItsOwn() {
        assertFalse(parser.parse("Peki akşam?").hasTopic)
        assertFalse(parser.parse("Peki Ankara?").hasTopic)
        assertTrue(parser.parse("Peki yağmur var mı?").hasTopic)
        assertTrue(parser.parse("Peki hava nasıl?").hasTopic, "asking for the weather in general is a topic")
    }

    @Test fun greetingAndThanks() {
        assertEquals(WeatherTopic.GREETING, topic("Merhaba"))
        assertEquals(WeatherTopic.GREETING, topic("Günaydın!"))
        assertEquals(WeatherTopic.THANKS, topic("Teşekkürler"))
        assertEquals(WeatherTopic.THANKS, topic("Çok sağ ol"))
        // A greeting in front of a real question does not turn it into small talk.
        val both = parser.parse("Merhaba, yarın hava nasıl?")
        assertEquals(WeatherTopic.OVERVIEW, both.topic)
        assertEquals(DateReference.Tomorrow, both.date)
    }

    @Test fun newTopics() {
        assertEquals(WeatherTopic.FEELS_LIKE, topic("Hava kaç gibi hissettirecek?"))
        assertEquals(WeatherTopic.FEELS_LIKE, topic("Hissedilen sıcaklık kaç?"))
        assertEquals(WeatherTopic.HUMIDITY, topic("Nem kaç?"))
        assertEquals(WeatherTopic.HUMIDITY, topic("Bugün nemli mi?"))
        assertEquals(WeatherTopic.SUN, topic("Gün batımı kaçta?"))
        assertEquals(WeatherTopic.SUN, topic("Güneş ne zaman doğacak?"))
        assertEquals(WeatherTopic.SUN, topic("Hava kaçta kararır?"))
        assertEquals(WeatherTopic.UV, topic("Güneş kremi sürmeli miyim?"), "sunscreen is not the sun")
        assertEquals(WeatherTopic.FOG, topic("Sis var mı?"))
        assertEquals(WeatherTopic.FOG, topic("Yarın sabah sisli mi olacak?"))
        assertEquals(DayPart.Morning, parser.parse("Yarın sabah sisli mi olacak?").dayPart)
    }

    @Test fun morePhrasingsForTheExistingTopics() {
        assertEquals(WeatherTopic.RAIN_TIMING, topic("Yağmur ne zaman duracak?"))
        assertEquals(WeatherTopic.RAIN_TIMING, topic("Yağmur ne zaman dinecek?"))
        assertEquals(WeatherTopic.THUNDER, topic("Gök gürültüsü olacak mı?"))
        assertEquals(WeatherTopic.HAIL, topic("Dolu yağacak mı?"))
        assertEquals(WeatherTopic.RAIN, topic("Çamaşır asılır mı?"))
        assertEquals(WeatherTopic.RAIN, topic("Arabamı yıkatsam mı?"))
        assertEquals(WeatherTopic.GOING_OUT, topic("Koşuya çıkabilir miyim?"))
        assertEquals(WeatherTopic.GOING_OUT, topic("Yarın bisiklete binebilir miyim?"))
        assertEquals(WeatherTopic.GOING_OUT, topic("Pikniğe gidebilir miyiz?"))
        assertEquals(WeatherTopic.GOING_OUT, topic("Mangal yapsak olur mu?"))
        assertEquals(WeatherTopic.CLOTHING, topic("Üşür müyüm?"))
        assertEquals(WeatherTopic.LONG_RANGE, topic("Bu hafta hava nasıl?"))
        assertEquals(WeatherTopic.LONG_RANGE, topic("Basınç nasıl?"))
        // The week words are the last resort: the topic of the question wins, and the weekend stays the weekend.
        assertEquals(WeatherTopic.RAIN, topic("Bu hafta yağmur var mı?"))
        val weekend = parser.parse("Bu hafta sonu hava nasıl?")
        assertEquals(WeatherTopic.OVERVIEW, weekend.topic)
        assertEquals(DateReference.Weekend, weekend.date)
        // "koşullar" (conditions) is not a run.
        assertEquals(WeatherTopic.OVERVIEW, topic("Hava koşulları nasıl?"))
    }
}

class ConversationContextTest {
    private val now = TestClock.date(hour = 9)

    @Test fun followUpKeepsTheTopicAsWellAsTheDay() {
        val m = ConversationManager()
        m.interpret("Yarın yağmur var mı?", now)
        val q = m.interpret("Peki akşam?", now)
        assertEquals(WeatherTopic.RAIN, q.topic)
        assertEquals(DateReference.Tomorrow, q.date)
        assertEquals(DayPart.Evening, q.dayPart)
    }

    @Test fun bareQuestionWithoutContextIsAnOverview() {
        assertEquals(WeatherTopic.OVERVIEW, ConversationManager().interpret("Peki akşam?", now).topic)
    }

    @Test fun newTopicOrNewDayReplacesTheContext() {
        val m = ConversationManager()
        m.interpret("Yarın yağmur var mı?", now)
        assertEquals(WeatherTopic.WIND, m.interpret("Peki rüzgar?", now).topic)
        assertEquals(WeatherTopic.OVERVIEW, m.interpret("Cumartesi hava nasıl?", now).topic)
    }

    @Test fun notUnderstoodAndSmallTalkKeepTheConversation() {
        val m = ConversationManager()
        m.interpret("Yarın yağmur var mı?", now)
        assertEquals(WeatherTopic.UNKNOWN, m.interpret("Futbol maçı kaç kaç bitti?", now).topic)
        assertEquals(WeatherTopic.THANKS, m.interpret("Teşekkürler", now).topic)
        val q = m.interpret("Peki akşam?", now)
        assertEquals(WeatherTopic.RAIN, q.topic)
        assertEquals(DateReference.Tomorrow, q.date)
    }
}

class WiderAnswersTest {
    private val now = TestClock.date(hour = 9)
    private val answers = WeatherAnswerEngine()

    private fun snapshot(scenario: Scenario = Scenario.SUNNY): WeatherSnapshot =
        MockWeatherData.snapshot(scenario, now).copy(source = WeatherDataSource.OPEN_METEO)

    private fun ask(text: String, snapshot: WeatherSnapshot): List<String> =
        answers.answer(ConversationManager().interpret(text, now), snapshot, now).sentences

    private fun text(question: String, snapshot: WeatherSnapshot) = ask(question, snapshot).joinToString(" ")

    private fun smallTalk(topic: WeatherTopic) = answers.smallTalk(ResolvedQuery(topic, DateReference.Today))

    @Test fun notUnderstoodSaysSoAndNeverGivesAWeatherOverview() {
        val reply = answers.answer(ResolvedQuery(WeatherTopic.UNKNOWN, DateReference.Today), snapshot(), now)
        assertContains(reply.fullText, "anlayamadım")
        assertContains(reply.fullText, "hava durumuyla ilgili")
        assertFalse(reply.fullText.contains("derece"), "no guessed overview")
        assertEquals(CharacterMood.THINKING, reply.restingMood)
        assertEquals(reply.sentences, ask("Futbol maçı kaç kaç bitti?", snapshot()))
    }

    @Test fun smallTalkNeedsNoForecast() {
        assertEquals("Rica ederim!", smallTalk(WeatherTopic.THANKS)?.sentences?.first())
        assertEquals("Merhaba! Ben Pofuduk.", smallTalk(WeatherTopic.GREETING)?.sentences?.first())
        assertNotNull(smallTalk(WeatherTopic.UNKNOWN))
        assertNull(smallTalk(WeatherTopic.RAIN), "a weather question is for the forecast")
    }

    @Test fun feelsLike() {
        val nowText = text("Hava kaç gibi hissettirecek?", snapshot(Scenario.STORMY))
        assertContains(nowText, "şu an hava")
        assertContains(nowText, "gibi hissediliyor")
        assertContains(text("Hava kaç gibi hissettirecek?", snapshot()), "buna yakın")
        val tomorrow = text("Yarın hissedilen sıcaklık kaç?", snapshot(Scenario.STORMY))
        assertTrue(tomorrow.startsWith("Yarın İstanbul'da hissedilen sıcaklık"), tomorrow)
        assertContains(tomorrow, "arasında")
    }

    @Test fun humidityIsOnlyKnownForNow() {
        assertContains(text("Nem kaç?", snapshot()), "nem yüzde 45")
        assertContains(text("Yarın nem kaç olacak?", snapshot()), "bilgiye ait tahmin verisi yok")
        val base = snapshot()
        assertContains(text("Nem kaç?", base.copy(current = base.current.copy(humidity = 88))), "bunaltıcı")
        // A provider that gave none.
        assertContains(text("Nem kaç?", base.copy(current = base.current.copy(humidity = 0))), "tahmin verisi yok")
    }

    @Test fun sunriseAndSunset() {
        val base = snapshot()
        assertEquals(
            listOf("Yarın İstanbul'da gün doğumu saat 07.00, gün batımı saat 17.30."), ask("Yarın gün batımı kaçta?", base),
        )
        val onlySunset = base.copy(daily = base.daily.mapIndexed { i, d -> if (i == 0) d.copy(sunrise = null) else d })
        assertEquals(listOf("Bugün İstanbul'da gün batımı saat 17.30."), ask("Bugün güneş ne zaman batacak?", onlySunset))
        val none = base.copy(daily = base.daily.mapIndexed { i, d -> if (i == 1) d.copy(sunrise = null, sunset = null) else d })
        assertContains(text("Yarın gün batımı kaçta?", none), "tahmin verisi yok")
    }

    @Test fun fog() {
        val base = snapshot()
        fun foggy(range: IntRange) =
            base.copy(hourly = base.hourly.mapIndexed { i, h -> if (i in range) h.copy(condition = WeatherCondition.FOG) else h })
        // Tomorrow 06.00-08.00.
        assertEquals(listOf("Yarın saat 06.00 ile 08.00 arasında sis bekleniyor."), ask("Yarın sis var mı?", foggy(30..32)))
        assertEquals(listOf("Yarın sis beklenmiyor."), ask("Yarın sis var mı?", base))
        assertEquals(listOf("Yarın saat 06.00 civarında sis bekleniyor."), ask("Yarın sis var mı?", foggy(30..30)))
        // No hourly data that far ahead: the day's summary decides, and without it nothing is claimed.
        assertContains(text("Sis var mı?", base), "sis beklenmiyor")
        val far = base.copy(hourly = base.hourly.take(24))
        assertContains(text("Yarın sis var mı?", far), "tahmin verisi yok")
        val foggyDay = far.copy(daily = far.daily.mapIndexed { i, d -> if (i == 1) d.copy(condition = WeatherCondition.FOG) else d })
        assertEquals(listOf("Yarın sisli bir hava bekleniyor."), ask("Yarın sis var mı?", foggyDay))
    }

    @Test fun rainEndQuestionIsAnsweredFromTheSameData() {
        val base = snapshot()
        val raining = base.copy(
            current = base.current.copy(condition = WeatherCondition.RAIN),
            hourly = base.hourly.mapIndexed { i, h ->
                if (i in 9..11) h.copy(condition = WeatherCondition.RAIN, precipitationProbability = 80, precipitationMm = 1.0) else h
            },
        )
        assertContains(text("Yağmur ne zaman duracak?", raining), "Şu an yağmur var ve yaklaşık 3 saat daha sürebilir.")
    }
}

class QuestionSuggestionTest {
    private val engine = QuestionSuggestionEngine()
    private val parser = WeatherQueryParser()
    private val zone = TestClock.istanbul
    private val longRange = QuestionSuggestionEngine.LONG_RANGE_QUESTION

    @Test fun withoutAForecastTheTimeOfDayDecides() {
        val morning = engine.suggestions(TestClock.date(hour = 9), zone, null)
        assertEquals("Bugün ne giysem?", morning.first())
        assertEquals(longRange, morning.last())
        assertEquals(5, morning.size)
        assertEquals(morning.size, morning.toSet().size)
        val night = engine.suggestions(TestClock.date(hour = 21), zone, null)
        assertEquals("Yarın hava nasıl?", night.first())
        assertFalse("Bugün ne giysem?" in night, "tomorrow's clothes in the evening")
    }

    @Test fun rainRightNowAsksWhenItStops() {
        val base = MockWeatherData.snapshot(Scenario.SUNNY, TestClock.date(hour = 10))
        val raining = base.copy(current = base.current.copy(condition = WeatherCondition.RAIN))
        assertEquals("Yağmur ne zaman duracak?", engine.suggestions(TestClock.date(hour = 10), zone, raining).first())
    }

    @Test fun rainLaterTodayAsksWhenItStarts() {
        val now = TestClock.date(hour = 9)
        val list = engine.suggestions(now, zone, MockWeatherData.snapshot(Scenario.RAINY_AFTERNOON, now))
        assertEquals(listOf("Yağmur saat kaçta başlayacak?", "Şemsiye gerekir mi?"), list.take(2))
    }

    @Test fun strongWindAndWeekend() {
        val thursday = TestClock.date(hour = 10, day = 12)
        val list = engine.suggestions(thursday, zone, MockWeatherData.snapshot(Scenario.STORMY, thursday), limit = 8)
        assertTrue("Rüzgâr çok mu esecek?" in list, "$list")
        assertTrue("Hafta sonu hava nasıl?" in list, "$list")
        assertFalse("Hafta sonu hava nasıl?" in engine.suggestions(TestClock.date(hour = 10), zone, null, limit = 8))
    }

    @Test fun theQuestionJustAskedIsNotSuggestedAgain() {
        val now = TestClock.date(hour = 9)
        assertTrue("Şemsiye gerekir mi?" in engine.suggestions(now, zone, null))
        assertFalse("Şemsiye gerekir mi?" in engine.suggestions(now, zone, null, lastTopic = WeatherTopic.UMBRELLA))
        val afterReport = engine.suggestions(now, zone, null, lastTopic = WeatherTopic.LONG_RANGE)
        assertFalse(longRange in afterReport)
        assertTrue(afterReport.isNotEmpty())
        assertEquals(3, engine.suggestions(now, zone, null, limit = 3).size)
    }

    /** A chip that the parser does not understand would answer "anlayamadım" to a tap. */
    @Test fun everySuggestionIsUnderstood() {
        for (scenario in Scenario.entries) {
            for (day in listOf(12, 14)) {
                for (hour in 0..23) {
                    val now = TestClock.date(hour = hour, day = day)
                    var s = MockWeatherData.snapshot(scenario, now)
                    if (hour % 5 == 0) s = s.copy(current = s.current.copy(condition = WeatherCondition.FOG))
                    if (hour % 7 == 0) s = s.copy(current = s.current.copy(condition = WeatherCondition.RAIN))
                    for (question in engine.suggestions(now, zone, s, limit = 12)) {
                        assertNotEquals(WeatherTopic.UNKNOWN, parser.parse(question).topic, "$question ($scenario, $hour)")
                    }
                }
            }
        }
    }
}
