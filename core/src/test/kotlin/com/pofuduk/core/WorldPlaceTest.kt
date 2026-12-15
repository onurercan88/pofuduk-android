package com.pofuduk.core

import com.pofuduk.core.conversation.ConversationManager
import com.pofuduk.core.conversation.OutlookDay
import com.pofuduk.core.conversation.PlaceMention
import com.pofuduk.core.conversation.QuestionSuggestionEngine
import com.pofuduk.core.conversation.WeatherAnswerEngine
import com.pofuduk.core.conversation.WeatherQueryParser
import com.pofuduk.core.conversation.WeatherTopic
import com.pofuduk.core.data.TurkishProvinces
import com.pofuduk.core.data.WorldCities
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.model.BriefingAction
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.Place
import com.pofuduk.core.util.localDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Owner's report: "Düsseldorf'ta hava nasıl?" was answered with Istanbul's weather. Places outside the 81 provinces
 * are read from the offline city list, or looked up by the app; none is ever swapped for another. Port of the iOS
 * `WorldPlaceTests`.
 */
class WorldPlaceTest {
    private val parser = WeatherQueryParser()
    private val now = TestClock.date(hour = 9)
    private val sunny = MockWeatherData.Scenario.SUNNY

    // The city list

    @Test fun theListIsSane() {
        val cities = WorldCities.all
        assertEquals(219, cities.size, "the same list as iOS")
        assertEquals(cities.size, cities.map { it.name }.toSet().size, "a name twice")

        val seen = mutableMapOf<String, String>()
        val provinces = TurkishProvinces.all.map { TurkishProvinces.normalize(it.name) }.toSet()
        for (city in cities) {
            ZoneId.of(city.timeZoneIdentifier) // throws for an unknown zone
            assertTrue(city.coordinate.latitude in -90.0..90.0, city.name)
            assertTrue(city.coordinate.longitude in -180.0..180.0, city.name)
            assertTrue(city.forms.isNotEmpty(), city.name)
            assertTrue(city.country.isNotEmpty(), city.name)
            for (form in city.forms) {
                assertEquals(WorldCities.normalize(form), form, "$form is not normalized")
                assertTrue(form.all { it in 'a'..'z' || it == ' ' }, "$form has other characters")
                assertFalse(form in provinces, "$form is also a province")
                assertNull(seen[form], "$form: ${city.name} and ${seen[form]}")
                seen[form] = city.name
            }
        }
    }

    @Test fun everyCityIsFoundByEachOfItsSpellings() {
        for (city in WorldCities.all) {
            for (form in city.forms) {
                val intent = parser.parse("$form'da hava nasıl")
                assertEquals(city.name, intent.namedPlace?.name, form)
                assertNull(intent.province, form)
                assertNull(intent.placeMention, form)
            }
        }
    }

    @Test fun theLocationPickerFindsCitiesByNameSpellingOrCountry() {
        fun names(query: String, region: WorldCities.Region) = WorldCities.search(query, region).map { it.name }
        assertEquals(listOf("Londra"), names("londra", WorldCities.Region.EUROPE))
        assertEquals(listOf("Londra"), names("London", WorldCities.Region.EUROPE))
        assertContains(names("Almanya", WorldCities.Region.EUROPE), "Düsseldorf")
        assertTrue(names("londra", WorldCities.Region.ASIA).isEmpty())
        assertContains(names("japonya", WorldCities.Region.ASIA), "Tokyo")
        assertEquals(WorldCities.all.size, WorldCities.Region.entries.sumOf { WorldCities.search("", it).size })
    }

    @Test fun aPlaceCarriesWhatTheForecastNeeds() {
        val place = requireNotNull(parser.parse("Düsseldorf'ta hava nasıl?").namedPlace)
        assertEquals("Düsseldorf", place.name)
        assertEquals("Europe/Berlin", place.timeZoneIdentifier)
        assertTrue(abs(place.coordinate.latitude - 51.23) < 0.01)
        assertEquals(LocationSource.MANUAL, place.source)
        assertNull(place.province, "not a Turkish province: no MGM warnings, no traffic")
    }

    // Questions that name a city

    @Test fun citiesInTheWayPeopleWrite() {
        val questions = listOf(
            "Düsseldorf'ta hava nasıl?" to "Düsseldorf", "düsseldorf da hava nasıl" to "Düsseldorf",
            "Dusseldorfta yağmur var mı" to "Düsseldorf", "Londra'da yarın hava nasıl" to "Londra",
            "London'da hava" to "Londra", "Tokyo'da kar var mı" to "Tokyo", "Kuala Lumpur'da hava nasıl" to "Kuala Lumpur",
            "Tel Aviv'de yağmur yağıyor mu" to "Tel Aviv", "Moskova'da kar var mı" to "Moskova",
            "New York'ta hava nasıl" to "New York", "Berlin için hava nasıl" to "Berlin", "Paris hava durumu" to "Paris",
            "Bakü'de bugün hava nasıl" to "Bakü", "Münih'te hava" to "Münih", "Munich'te hava" to "Münih",
            "Köln'de yağmur var mı" to "Köln", "Dubai'de hava kaç derece" to "Dubai",
        )
        for ((question, name) in questions) {
            val intent = parser.parse(question)
            assertEquals(name, intent.namedPlace?.name, question)
            assertNull(intent.placeMention, question)
            assertFalse(intent.isFollowUp, question)
        }
    }

    @Test fun theDestinationWins() {
        val intent = parser.parse("İstanbul'dan Londra'ya gideceğim")
        assertEquals("Londra", intent.namedPlace?.name)
        assertNull(intent.province)
        // The other way round: a province is the destination.
        val home = parser.parse("Londra'dan Ankara'ya gideceğim")
        assertEquals("Ankara", home.province?.name)
        assertNull(home.namedPlace)
        assertEquals("Berlin", parser.parse("Yarın Ankara'dan Berlin'e gideceğim").namedPlace?.name)
    }

    @Test fun wordsThatOnlyStartLikeACityAreNot() {
        for (question in listOf(
            "Sam yeli var mı", "Romatizma için hava nasıl", "Hamburger yerken hava nasıl", "Parisli arkadaşım var hava nasıl",
            "Portokal suyu içerken hava nasıl", "Roman okuyacağım hava nasıl", "Bonnie ile hava nasıl",
        )) {
            assertNull(parser.parse(question).namedPlace, question)
        }
        // "Şam" the city is asked by its other names; the word itself is a wind.
        assertEquals("Şam", parser.parse("Dimaşk'ta hava nasıl").namedPlace?.name)
    }

    @Test fun aBareCityIsAFollowUp() {
        val intent = parser.parse("Peki Londra?")
        assertEquals("Londra", intent.namedPlace?.name)
        assertFalse(intent.hasTopic, "keeps the topic of the conversation")
        assertEquals(WeatherTopic.OVERVIEW, parser.parse("Tel Aviv?").topic)
    }

    @Test fun theConversationKeepsTheCityUntilAnotherPlaceIsNamed() {
        val conversation = ConversationManager()
        assertEquals("Londra", conversation.interpret("Londra'da hava nasıl?", now).namedPlace?.name)

        val tomorrow = conversation.interpret("Peki yarın?", now)
        assertEquals("Londra", tomorrow.namedPlace?.name)
        assertNull(tomorrow.province)

        val ankara = conversation.interpret("Peki Ankara?", now)
        assertEquals("Ankara", ankara.province?.name)
        assertNull(ankara.namedPlace, "one place at a time")

        val afterwards = conversation.interpret("Peki akşam?", now)
        assertEquals("Ankara", afterwards.province?.name)
        assertNull(afterwards.namedPlace)
    }

    @Test fun anAnswerForACityNamesIt() {
        val query = ConversationManager().interpret("Düsseldorf'ta hava nasıl?", now)
        val place = requireNotNull(query.namedPlace)
        val snapshot = MockWeatherData.snapshot(sunny, now, place)
        val answer = WeatherAnswerEngine().answer(query, snapshot, now)
        assertEquals("Düsseldorf için bakıyorum.", answer.sentences.first())
        assertContains(answer.sentences.joinToString(" "), "Düsseldorf'ta")

        // A question about the place the user is in is not announced.
        val plain = ConversationManager()
        val here = plain.interpret("Hava nasıl?", now)
        assertNotEquals(
            "İstanbul için bakıyorum.",
            WeatherAnswerEngine().answer(here, MockWeatherData.snapshot(sunny, now), now).sentences.first(),
        )
        // A greeting names no place.
        val greeting = plain.interpret("Merhaba Londra", now)
        assertFalse(WeatherAnswerEngine().answer(greeting, snapshot, now).sentences.any { it.contains("için bakıyorum") })
    }

    @Test fun theOutlookOfACityOpensItsOwnScreen() {
        assertNull(ConversationManager().interpret("Kars'ta kar ne zaman yağacak?", now).namedPlace)

        val abroad = ConversationManager().interpret("Londra'da kar ne zaman yağacak?", now)
        val place = requireNotNull(abroad.namedPlace)
        val days = (1..15).map { offset ->
            OutlookDay(
                date = now.localDate(place.timeZone).plusDays(offset.toLong()).atStartOfDay(place.timeZone).toInstant(),
                rainChance = 30, snowChance = 0,
            )
        }
        val snapshot = MockWeatherData.snapshot(sunny, now, place)
        val answer = WeatherAnswerEngine().answer(abroad, snapshot, now, days)
        assertEquals(BriefingAction.OpenLongRange(place), answer.action)
        assertEquals("Londra için bakıyorum.", answer.sentences.first())
    }

    // Names no list knows

    @Test fun aNameWithAnApostropheIsLookedUp() {
        for ((question, name) in listOf(
            "Kadıköy'de hava nasıl" to "Kadıköy", "Yarın Kadıköy'e gideceğim" to "Kadıköy",
            "Lüleburgaz'da kar var mı" to "Lüleburgaz",
        )) {
            val intent = parser.parse(question)
            assertEquals(name, intent.placeMention, question)
            assertFalse(intent.placeMentionIsGuess, question)
            assertNull(intent.namedPlace, question)
            assertFalse(intent.isFollowUp, "a named place is not a follow-up: $question")
        }
        assertNull(parser.parse("Iğdır'da hava nasıl").placeMention, "a province needs no lookup")
    }

    @Test fun aWordWithoutAnApostropheIsOnlyAGuess() {
        for ((question, name) in listOf(
            "kadıköy de yağmur var mı" to "Kadıköy", "Esenler için hava nasıl" to "Esenler",
            "Esenler hava durumu nasıl" to "Esenler", "bodrum da hava nasıl" to "Bodrum",
            // As people type: no apostrophe, or no ending at all.
            "kadıköyde hava nasıl" to "Kadıköy", "kadikoyde hava nasil" to "Kadikoy",
            "kadıköy hava nasıl" to "Kadıköy", "bodrumda yağmur var mı" to "Bodrum",
            "kaşta hava nasıl" to "Kaş", "urla yarın hava nasıl" to "Urla",
            "gökçeada da hava nasıl" to "Gökçeada", "lüleburgazda kar var mı" to "Lüleburgaz",
        )) {
            val intent = parser.parse(question)
            assertEquals(name, intent.placeMention, question)
            assertTrue(intent.placeMentionIsGuess, question)
            assertNull(intent.namedPlace, question)
        }
    }

    @Test fun wordsThatAreNotPlacesAreNotLookedUp() {
        for (question in listOf(
            "Hava nasıl?", "Bugün de hava nasıl", "Yarın da yağmur var mı", "Sen de hava durumu nasıl",
            "Akşam hava nasıl", "Saat 5'te yağmur var mı", "Cumartesi'ye hava nasıl", "Kasım'da kar var mı",
            "Hafta sonu için hava nasıl", "Pofuduk'a teşekkürler", "Pofuduk'un söylediği hava", "Merhaba",
            "Peki akşam?", "Bu aksam icin yagmur var mi", "Abi hava durumu nasıl", "Avrupa'da hava nasıl",
            "Türkiye'de kar var mı", "Orada hava nasıl", "Aşk nedir",
            // Found in review: a word before "da/de", "için" or "hava durumu" that is no name.
            "Merak ettim de yarın yağmur yağacak mı?", "Hava o kadar da soğuk mu?",
            "Yürüyüşe çıkacağım da hava nasıl?", "Çok da sıcak olacak mı?", "Araba da yıkayacağım",
            "Şu anki hava durumu", "Buranın hava durumu nasıl", "Günlük hava durumu", "Saatlik hava durumu",
            "Güncel hava durumu", "Günün hava durumu", "Haftanın hava durumu",
            "Araba yıkatmak için hava uygun mu?", "Çamaşır asmak için hava uygun mu?",
            "Benim için yarın hava nasıl?", "Piknik için hava nasıl?", "Bağdat Caddesi'nde hava nasıl?",
            "Bağdat caddesi hava nasıl", "Havalar ne zaman düzelecek", "Güneş ne zaman çıkar",
            "Bana hava durumunu söyler misin", "Yarın hava nasıl olacak acaba", "Parkta hava nasıl",
            "Gün batımı saat kaçta?", "Şemsiye almalı mıyım?",
        )) {
            assertNull(parser.parse(question).placeMention, question)
        }
    }

    /** The questions the app itself offers never start a lookup. */
    @Test fun suggestedQuestionsNameNoPlace() {
        for (question in listOf(
            QuestionSuggestionEngine.LONG_RANGE_QUESTION, "Yağmur ne zaman duracak?", "Yağmur saat kaçta başlayacak?",
            "Şemsiye gerekir mi?", "Rüzgâr çok mu esecek?", "Güneş kremi gerekir mi?", "Sis var mı?", "Bugün ne giysem?",
            "Akşam yağmur var mı?", "Yarın hava nasıl?", "Yarın ne giysem?", "Yarın yağmur var mı?",
            "Hafta sonu hava nasıl?", "Gün batımı saat kaçta?",
        )) {
            assertNull(parser.parse(question).placeMention, question)
        }
    }

    @Test fun aGuessKeepsThePlaceOfTheConversation() {
        val conversation = ConversationManager()
        conversation.interpret("Ankara'da hava nasıl?", now)
        val query = conversation.interpret("Halısaha için hava nasıl?", now)
        assertEquals("Halısaha", query.placeMention)
        assertTrue(query.placeMentionIsGuess)
        assertEquals("Ankara", query.province?.name, "until the name is found, Ankara stays")

        conversation.resolveMention(null)
        assertEquals("Ankara", conversation.interpret("Peki yarın?", now).province?.name)
    }

    @Test fun cityNamesInsideOtherNames() {
        assertEquals("Ankara", parser.parse("Ankara Kazan'da hava nasıl?").province?.name)
        assertNull(parser.parse("Ankara Kazan'da hava nasıl?").namedPlace)
        assertNull(parser.parse("Bağdat Caddesi'nde hava nasıl?").namedPlace)
        assertNull(parser.parse("Limanın hava durumu").namedPlace)
        assertEquals("Kazan", parser.parse("Kazan'da hava nasıl?").namedPlace?.name)
        assertEquals(WeatherTopic.OVERVIEW, parser.parse("Montreal'de hava nasıl?").topic, "not about a \"mont\"")
    }

    @Test fun theNameIsNotInheritedByTheNextQuestion() {
        val conversation = ConversationManager()
        assertEquals("Kadıköy", conversation.interpret("Kadıköy'de hava nasıl", now).placeMention)

        val place = Place(
            name = "İstanbul", district = "Kadıköy", province = "İstanbul", coordinate = Coordinate(40.99, 29.03),
            timeZoneIdentifier = "Europe/Istanbul", source = LocationSource.MANUAL,
        )
        conversation.resolveMention(place)
        val next = conversation.interpret("Peki yarın?", now)
        assertNull(next.placeMention)
        assertEquals(place, next.namedPlace)

        val nothing = ConversationManager()
        nothing.interpret("Xyzabc'ta hava nasıl", now)
        nothing.resolveMention(null)
        val afterwards = nothing.interpret("Peki yarın?", now)
        assertNull(afterwards.placeMention)
        assertNull(afterwards.namedPlace)

        // Without a pending name it changes nothing.
        val plain = ConversationManager()
        plain.interpret("Londra'da hava nasıl", now)
        plain.resolveMention(place)
        assertEquals("Londra", plain.interpret("Peki yarın?", now).namedPlace?.name)
    }

    @Test fun notFindingTheNameIsSaidNotAnsweredForAnotherPlace() {
        val reply = WeatherAnswerEngine().placeNotFound("Xyzabc")
        assertEquals("Xyzabc için bir yer bulamadım.", reply.sentences.first())
        assertFalse(reply.fullText.contains("derece"))
    }

    // What the geocoder returns

    private fun place(name: String, district: String? = null, province: String? = null) = Place(
        name = name, district = district, province = province, coordinate = Coordinate(1.0, 1.0),
        timeZoneIdentifier = "Europe/Istanbul", source = LocationSource.MANUAL,
    )

    @Test fun onlyThePlaceThatWasAskedForIsAccepted() {
        fun named(mention: String, place: Place, exactly: Boolean = false) =
            PlaceMention.named(mention, place, exactly)?.name
        assertEquals("Düsseldorf", named("Dusseldorf", place("Düsseldorf", district = "Düsseldorf")))
        // Called what was asked, not the province it is in.
        assertEquals("Kadıköy", named("Kadıköy", place("İstanbul", district = "Kadıköy", province = "İstanbul")))
        assertEquals("Lüleburgaz", named("Lüleburgaz", place("Kırklareli", district = "Lüleburgaz", province = "Kırklareli")))
        assertEquals("Frankfurt am Main", named("Frankfurt", place("Frankfurt am Main")))
        assertEquals("Hannover", named("Hannovr", place("Hannover")), "one letter off")

        assertNull(named("Üsküdar", place("İstanbul", district = "Kadıköy", province = "İstanbul")))
        assertNull(named("Esen", place("Esenyurt")), "the start of another name")
        assertNull(named("Ali", place("Alanya")))
        assertNull(named("Paris", place("Parrish")))
        assertNull(
            named("Almanya", place(PlaceMention.UNNAMED_PLACE, district = "Almanya")),
            "a country is not a place to give a forecast for",
        )

        // A guess is taken only when a place is called exactly that.
        assertEquals("Bodrum", named("Bodrum", place("Muğla", district = "Bodrum", province = "Muğla"), exactly = true))
        assertNull(named("Hannovr", place("Hannover"), exactly = true))
        assertNull(named("Frankfurt", place("Frankfurt am Main"), exactly = true))
    }

    @Test fun theFirstMatchingResultIsTaken() {
        val results = listOf(
            place("Kadıköy", district = "Çankaya"), place("İstanbul", district = "Kadıköy", province = "İstanbul"),
        )
        val found = PlaceMention.firstMatch("Kadıköy", results)
        assertEquals("Kadıköy", found?.name)
        assertNull(found?.province, "the first one")
        assertNull(found?.district, "said once, by its name")
        assertNull(PlaceMention.firstMatch("Üsküdar", results))
        assertEquals(3, PlaceMention.editDistance("kitten", "sitting"))
    }
}
