package com.pofuduk.core

import com.pofuduk.core.conversation.ConversationManager
import com.pofuduk.core.conversation.WeatherQueryService
import com.pofuduk.core.data.TurkishProvinces
import com.pofuduk.core.mock.DemoWeatherRepository
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.Place
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.provider.WeatherError
import com.pofuduk.core.provider.WeatherException
import com.pofuduk.core.provider.WeatherRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Live-like repository: mock data labelled as Open-Meteo; records which places were asked for. */
private class RecordingRepository(private val failFor: String? = null) : WeatherRepository {
    val requested = mutableListOf<String>()
    override suspend fun snapshot(place: Place, forceRefresh: Boolean): WeatherSnapshot {
        requested += place.name
        if (place.name == failFor) throw WeatherException(WeatherError.NETWORK)
        val shift = if (place.name == "Bursa") -3.0 else 0.0
        val s = MockWeatherData.snapshot(MockWeatherData.Scenario.RAINY_AFTERNOON, TestClock.date(10), place)
        return s.copy(
            source = WeatherDataSource.OPEN_METEO,
            daily = s.daily.map { it.copy(minTemperature = it.minTemperature + shift, maxTemperature = it.maxTemperature + shift) },
        )
    }
}

class WeatherQueryServiceTest {
    private val now = TestClock.date(10)
    private val istanbul = TurkishProvinces.search("İstanbul")[0].place

    private suspend fun ask(service: WeatherQueryService, text: String, current: Place? = istanbul) =
        service.answer(ConversationManager().interpret(text, now), current)

    @Test fun questionAboutAnotherProvinceFetchesThatPlace() = runTest {
        val repo = RecordingRepository()
        val text = ask(WeatherQueryService(repo) { now }, "Yarın İzmir'de hava nasıl?").fullText
        assertEquals(listOf("İzmir"), repo.requested)
        assertTrue(text.startsWith("Yarın İzmir'de"), text)
    }

    @Test fun travelComparesDestinationWithCurrentPlace() = runTest {
        val repo = RecordingRepository()
        val text = ask(WeatherQueryService(repo) { now }, "Yarın Bursa'ya gideceğim. Hava nasıl?").fullText
        assertEquals(listOf("Bursa", "İstanbul"), repo.requested)
        assertTrue(text.startsWith("Yarın Bursa'da hava İstanbul'dan biraz daha serin olacak"), text)
    }

    @Test fun aTripSomeHoursFromNowIsAboutItsDay() = runTest {
        val text = ask(WeatherQueryService(RecordingRepository()) { now }, "48 saat sonra Bursa'ya gideceğim. Hava nasıl?").fullText
        assertTrue(text.startsWith("Pazartesi Bursa'da hava"), text)
    }

    @Test fun originFailureDoesNotBlockTravelAnswer() = runTest {
        val text = ask(WeatherQueryService(RecordingRepository(failFor = "İstanbul")) { now }, "Yarın Bursa'ya gideceğim").fullText
        assertTrue(text.startsWith("Yarın Bursa'da hava"), text)
        assertFalse(text.contains("İstanbul'dan"), text)
    }

    @Test fun travelWithoutDestinationAsksWhere() = runTest {
        val b = ask(WeatherQueryService(RecordingRepository()) { now }, "Yarın seyahate çıkacağım")
        assertTrue(b.fullText.startsWith("Nereye gideceğini anlayamadım."), b.fullText)
        assertEquals(CharacterMood.THINKING, b.restingMood)
    }

    @Test fun noPlaceKnownAsksForOne() = runTest {
        val b = ask(WeatherQueryService(RecordingRepository()) { now }, "Yarın hava nasıl?", current = null)
        assertTrue(b.fullText.startsWith("Önce bir konum seçmen gerekiyor."), b.fullText)
    }

    /** The place is chosen, only its forecast is missing: it is tried again, and he never asks for a place. */
    @Test fun aKnownPlaceWithoutForecastIsTriedAgain() = runTest {
        val repo = RecordingRepository(failFor = "İstanbul")
        val b = ask(WeatherQueryService(repo) { now }, "Yarın hava nasıl?")
        assertEquals(listOf("İstanbul"), repo.requested)
        assertEquals(CharacterMood.ERROR, b.restingMood)
        assertTrue(b.fullText.startsWith("Üzgünüm, şu an hava durumu bilgisine ulaşamadım."), b.fullText)
    }

    /** Only the questions that would ask for a place wait while it is still being looked for. */
    @Test fun theCurrentPlaceIsNeededOnlyWithoutANamedOne() = runTest {
        val questions = mapOf(
            "Yarın hava nasıl?" to true, "Kar ne zaman yağacak?" to true, "Detaylı hava analizini anlat." to true,
            "Yarın İzmir'de hava nasıl?" to false, "Yarın Bursa'ya gideceğim. Hava nasıl?" to false,
            "Yarın seyahate çıkacağım" to false, "Merhaba" to false, "Teşekkürler" to false, "En sevdiğin renk ne?" to false,
        )
        for ((question, isNeeded) in questions) {
            val query = ConversationManager().interpret(question, now)
            assertEquals(isNeeded, query.needsCurrentPlace, question)
            val answer = WeatherQueryService(RecordingRepository()) { now }.answer(query, currentPlace = null).fullText
            assertEquals(isNeeded, answer.startsWith("Önce bir konum seçmen gerekiyor."), answer)
        }
    }

    @Test fun networkErrorIsHonest() = runTest {
        val b = ask(WeatherQueryService(RecordingRepository(failFor = "İzmir")) { now }, "İzmir'de yağmur var mı?")
        assertEquals(CharacterMood.ERROR, b.restingMood)
        assertTrue(b.fullText.contains("İnternet bağlantını"), b.fullText)
    }

    @Test fun demoAnswersAreLabelled() = runTest {
        val b = ask(WeatherQueryService(DemoWeatherRepository(MockWeatherData.Scenario.SUNNY) { now }) { now }, "Yarın hava nasıl?")
        assertEquals("Bu cevap örnek verilere dayanıyor.", b.sentences.last())
    }
}

class TravelWeatherServiceTest {
    private val now = TestClock.date(10)
    private val istanbul = TurkishProvinces.search("İstanbul")[0].place
    private val bursa = TurkishProvinces.search("Bursa")[0].place

    @Test fun dateRangeWithOriginAndPacking() = runTest {
        val r = com.pofuduk.core.conversation.TravelWeatherService(RecordingRepository()) { now }
            .summary(bursa, TestClock.date(9, day = 15), TestClock.date(9, day = 16), istanbul)
        val s = kotlin.test.assertIs<com.pofuduk.core.conversation.TravelWeatherService.Result.Success>(r).summary
        assertEquals(2, s.days.size)
        assertTrue(s.days.all { it.originMaxTemperature != null })
        assertTrue(s.packing.any { it.id == "umbrella" }, s.packing.toString())
    }

    /** A day picked here may be over at the destination. */
    @Test fun daysThatAreOverAreLeftOut() = runTest {
        suspend fun days(departure: Int, back: Int?): List<Int> {
            val r = com.pofuduk.core.conversation.TravelWeatherService(RecordingRepository()) { now }
                .summary(bursa, TestClock.date(9, day = departure), back?.let { TestClock.date(9, day = it) }, istanbul)
            return kotlin.test.assertIs<com.pofuduk.core.conversation.TravelWeatherService.Result.Success>(r).summary.days.map { it.date.atZone(bursa.timeZone).dayOfMonth }
        }
        assertEquals(listOf(14, 15), days(13, 15))
        assertEquals(listOf(14), days(13, null))
    }

    @Test fun destinationFailureIsReported() = runTest {
        val r = com.pofuduk.core.conversation.TravelWeatherService(RecordingRepository(failFor = "Bursa")) { now }
            .summary(bursa, TestClock.date(9, day = 15), null, istanbul)
        assertEquals(WeatherError.NETWORK, kotlin.test.assertIs<com.pofuduk.core.conversation.TravelWeatherService.Result.Failure>(r).error)
    }
}
