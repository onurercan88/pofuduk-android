package com.pofuduk.core

import com.pofuduk.core.conversation.ConversationManager
import com.pofuduk.core.conversation.PlaceLookup
import com.pofuduk.core.conversation.PlaceMention
import com.pofuduk.core.conversation.WeatherOutlookEngine
import com.pofuduk.core.conversation.WeatherQueryService
import com.pofuduk.core.longrange.LongRangeError
import com.pofuduk.core.longrange.LongRangeForecastService
import com.pofuduk.core.longrange.LongRangeForecasting
import com.pofuduk.core.mock.DemoWeatherRepository
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.model.BriefingAction
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.Place
import com.pofuduk.core.provider.OpenMeteoTimeZone
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A typed question from the words to the answer: the name is looked up, the long range fetched when it is needed. */
class PlaceQuestionFlowTest {
    private val now = TestClock.date(hour = 9)
    private val here = MockWeatherData.istanbul

    private fun found(name: String, district: String? = null, zone: String = "Europe/Istanbul") = Place(
        name = name, district = district, coordinate = Coordinate(40.99, 29.03), timeZoneIdentifier = zone,
        source = LocationSource.MANUAL,
    )

    /** What is said for a typed question, as the app does it. */
    private suspend fun ask(
        question: String, results: List<Place> = emptyList(), zone: String? = null,
        longRange: LongRangeForecasting? = null, searched: MutableList<String> = mutableListOf(),
        conversation: ConversationManager = ConversationManager(),
    ) = run {
        val lookup = PlaceLookup(search = { searched += it; results }, zoneAt = { zone })
        val service = WeatherQueryService(DemoWeatherRepository(MockWeatherData.Scenario.SUNNY, { now }), longRange) { now }
        val (query, missing) = conversation.lookUp(conversation.interpret(question, now), lookup::find)
        if (missing != null) service.placeNotFound(missing) else service.answer(query, here)
    }

    @Test fun aPlaceOutsideTheListsIsLookedUpAndNamed() = runBlocking {
        val searched = mutableListOf<String>()
        val answer = ask("Kadıköy'de hava nasıl?", listOf(found("İstanbul", district = "Kadıköy")), searched = searched)
        assertEquals(listOf("Kadıköy"), searched)
        assertEquals("Kadıköy için bakıyorum.", answer.sentences.first())
    }

    @Test fun aPlaceThatCannotBeFoundIsSaidSo() = runBlocking {
        val answer = ask("Xyzabc'ta hava nasıl?")
        assertEquals("Xyzabc için bir yer bulamadım.", answer.sentences.first())
    }

    @Test fun aWordThatOnlyLooksLikeAPlaceIsAnsweredNormally() = runBlocking {
        val answer = ask("Halısaha için hava nasıl?", listOf(found("Halı", district = "Saha")))
        assertTrue(answer.sentences.none { it.contains("bulamadım") || it.contains("için bakıyorum") }, answer.fullText)
        assertContains(answer.fullText, "derece")
    }

    @Test fun theConversationGoesOnWithTheFoundPlace() = runBlocking {
        val conversation = ConversationManager()
        ask("Kadıköy'de hava nasıl?", listOf(found("Kadıköy")), conversation = conversation)
        val next = ask("Peki yarın?", conversation = conversation)
        assertEquals("Kadıköy için bakıyorum.", next.sentences.first())
    }

    @Test fun aPlaceAbroadGetsItsOwnTimeZone() = runBlocking {
        val result = found("Heidelberg", zone = "")
        val lookup = PlaceLookup(search = { listOf(result) }, zoneAt = { "Europe/Berlin" })
        assertEquals("Europe/Berlin", lookup.find("Heidelberg", exactly = false)?.timeZoneIdentifier)
        // Without its time zone the days and hours would be wrong: no place then.
        assertNull(PlaceLookup({ listOf(result) }, { null }).find("Heidelberg", exactly = false))
    }

    @Test fun theZoneIsOnlyAskedForTheNamedPlace() = runBlocking {
        val asked = mutableListOf<Coordinate>()
        val lookup = PlaceLookup(search = { listOf(found("Ankara", zone = "")) }, zoneAt = { asked += it; "Europe/Berlin" })
        assertNull(lookup.find("Heidelberg", exactly = false))
        assertTrue(asked.isEmpty())
        assertNull(PlaceMention.firstMatch("Heidelberg", listOf(found("Ankara"))))
    }

    @Test fun aDestinationIsAskedForItsTimeZoneOnlyWithoutOne() = runBlocking {
        val asked = mutableListOf<Coordinate>()
        val lookup = PlaceLookup(search = { emptyList() }, zoneAt = { asked += it; "Europe/Berlin" })
        val abroad = found("Heidelberg", zone = "")
        assertEquals(found("Heidelberg", zone = "Europe/Berlin"), lookup.withTimeZone(abroad))
        assertEquals(listOf(abroad.coordinate), asked)
        assertEquals(found("Kadıköy"), lookup.withTimeZone(found("Kadıköy")))
        assertEquals(1, asked.size, "a place that has its zone is not asked about")
        assertNull(PlaceLookup({ emptyList() }, { null }).withTimeZone(abroad))
    }

    @Test fun theOpenMeteoTimeZoneIsReadAndFailuresAreNull() = runBlocking {
        val http = StubHttpClient("""{"latitude":49.4,"longitude":8.7,"timezone":"Europe/Berlin"}""")
        assertEquals("Europe/Berlin", OpenMeteoTimeZone(http).zoneAt(Coordinate(49.4093, 8.6942)))
        assertContains(http.requestedUrls.single(), "latitude=49.41&longitude=8.69&timezone=auto")
        assertNull(OpenMeteoTimeZone(StubHttpClient("{}")).zoneAt(Coordinate(1.0, 1.0)))
        assertNull(OpenMeteoTimeZone(StubHttpClient("""{"timezone":"Nowhere/City"}""")).zoneAt(Coordinate(1.0, 1.0)))
        assertNull(OpenMeteoTimeZone(StubHttpClient(status = 500)).zoneAt(Coordinate(1.0, 1.0)))
        assertNull(OpenMeteoTimeZone(StubHttpClient(error = networkError)).zoneAt(Coordinate(1.0, 1.0)))
    }

    @Test fun anOutlookQuestionFetchesTheLongRangeAndOffersItsScreen() = runBlocking {
        val report = LongRangeForecastService.demo(now = { now }, snowy = true)
        val answer = ask("Kar ne zaman yağacak?", longRange = report)
        assertEquals(BriefingAction.OpenLongRange(null), answer.action)
        assertContains(answer.sentences, WeatherOutlookEngine.DETAIL_SENTENCE)
        assertNotNull(ask("Londra'da kar ne zaman yağacak?", longRange = report).action)
    }

    @Test fun aLongRangeFailureStillAnswers() = runBlocking {
        val failing = LongRangeForecasting { throw LongRangeError.Network }
        val answer = ask("Kar ne zaman yağacak?", longRange = failing)
        assertContains(answer.fullText, "kar görünmüyor")
        assertNull(answer.action)
    }
}
