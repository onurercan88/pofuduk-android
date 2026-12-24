package com.pofuduk.core

import com.pofuduk.core.engine.CharacterPersonalityEngine
import com.pofuduk.core.engine.WeatherSummaryEngine
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.mock.MockWeatherData.Scenario
import com.pofuduk.core.model.Briefing
import com.pofuduk.core.model.IntroductionStore
import com.pofuduk.core.model.PersonalityStyle
import com.pofuduk.core.notification.MorningBriefingEngine
import com.pofuduk.core.store.InMemoryKeyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** "Ben Pofuduk" is said once, with the first forecast he tells on a phone. */
class IntroductionTest {
    private fun briefing(
        scenario: Scenario = Scenario.SUNNY, hour: Int = 15, style: PersonalityStyle = PersonalityStyle.FRIENDLY, introducing: Boolean,
    ): Briefing {
        val now = TestClock.date(hour)
        val analysis = WeatherSummaryEngine().analyze(MockWeatherData.snapshot(scenario, now), now)
        return CharacterPersonalityEngine(style).briefing(analysis, introducing = introducing)
    }

    @Test fun aKnownPofudukGoesStraightToTheWeather() {
        assertEquals("İyi günler! Senin için hava durumunu inceledim.", briefing(introducing = false).sentences[0])
        assertEquals("Merhaba! Senin için hava durumunu inceledim.", briefing(hour = 23, introducing = false).sentences[0])
        assertEquals("İyi günler! Bulutlarla konuştum bile.", briefing(style = PersonalityStyle.PLAYFUL, introducing = false).sentences[0])
        for (style in PersonalityStyle.entries) for (scenario in Scenario.entries) {
            val told = briefing(scenario, style = style, introducing = false)
            assertFalse("Pofuduk" in told.fullText, told.fullText)
            assertFalse(told.introduces)
        }
    }

    @Test fun theFirstForecastSaysWhoIsTalkingInEveryStyleAndWeather() {
        assertEquals("İyi günler! Ben Pofuduk, havayı senin için kontrol ettim.", briefing(introducing = true).sentences[0])
        assertEquals(
            "İyi günler! Ben Pofuduk, bulutlarla konuştum bile.",
            briefing(style = PersonalityStyle.PLAYFUL, introducing = true).sentences[0],
        )
        assertEquals(
            "İyi akşamlar. Ben Pofuduk. Bu akşamın ve yarının havasına birlikte bakalım.",
            briefing(hour = 18, style = PersonalityStyle.CALM, introducing = true).sentences[0],
        )
        assertEquals("İyi günler. Ben Pofuduk.", briefing(Scenario.STORMY, introducing = true).sentences[0], "calm in a storm")
        for (style in PersonalityStyle.entries) for (scenario in Scenario.entries) {
            val first = briefing(scenario, style = style, introducing = true)
            assertTrue(first.introduces)
            assertTrue("Ben Pofuduk" in first.sentences[0], first.sentences[0])
            val later = briefing(scenario, style = style, introducing = false)
            assertEquals(later, first.onceKnown, "told again: the same weather without the introduction")
            assertEquals(later, later.onceKnown)
        }
    }

    @Test fun theMorningGreetingIntroducesHimToo() {
        val now = TestClock.date(8)
        fun morning(scenario: Scenario, introducing: Boolean): Briefing {
            val snapshot = MockWeatherData.snapshot(scenario, now)
            val analysis = WeatherSummaryEngine().analyze(snapshot, now)
            return MorningBriefingEngine().briefing(snapshot, analysis, clothing = null, now = now, introducing = introducing)
        }
        assertEquals("Günaydın! Ben Pofuduk.", morning(Scenario.SUNNY, introducing = true).sentences[0])
        assertTrue(morning(Scenario.SUNNY, introducing = true).introduces)
        assertEquals("Günaydın. Ben Pofuduk.", morning(Scenario.STORMY, introducing = true).sentences[0])
        assertEquals("Günaydın!", morning(Scenario.SUNNY, introducing = false).sentences[0])
        assertEquals(morning(Scenario.SUNNY, introducing = false), morning(Scenario.SUNNY, introducing = true).onceKnown)
        assertEquals(morning(Scenario.STORMY, introducing = false), morning(Scenario.STORMY, introducing = true).onceKnown)
    }

    @Test fun withoutAPlaceHeSaysWhoHeIsOnlyToANewUser() {
        val engine = CharacterPersonalityEngine()
        assertEquals("Merhaba! Ben Pofuduk.", engine.locationNeededBriefing(introducing = true).sentences[0])
        assertEquals("Merhaba!", engine.locationNeededBriefing().sentences[0])
        assertEquals(engine.locationNeededBriefing(), engine.locationNeededBriefing(introducing = true).onceKnown)
    }

    @Test fun itIsRememberedOnThePhone() {
        val phone = InMemoryKeyValueStore()
        val store = IntroductionStore(phone, knowsUser = false)
        assertFalse(store.isDone)
        // The app was closed before he spoke, but the place is kept already: still a new user.
        assertFalse(IntroductionStore(phone, knowsUser = true).isDone)
        store.markDone()
        assertTrue(IntroductionStore(phone, knowsUser = false).isDone)
        store.reset()
        assertFalse(IntroductionStore(phone, knowsUser = true).isDone, "Verilerimi sil")
        assertTrue(IntroductionStore(InMemoryKeyValueStore(), knowsUser = true).isDone, "an update: an older version has said it")
    }
}
