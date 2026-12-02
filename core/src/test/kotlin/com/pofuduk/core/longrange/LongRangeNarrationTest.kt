package com.pofuduk.core.longrange

import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.model.Briefing
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.WeatherTheme
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Port of the iOS `LongRangeNarrationTests`. */
class LongRangeNarrationTest {
    private val now = LongRangeFixtures.utc(2026, 11, 30, 2)

    private suspend fun demoAnalysis(): LongRangeAnalysis {
        val now = this.now
        return LongRangeForecastService.demo(now = { now }).analysis(MockWeatherData.istanbul)
    }

    private val kind = LongRangeSummary.Section.Kind.entries.associateBy { it.name }

    @Test fun testPartsFollowTheSpokenOrderAndLeaveTheSourcesOut() = runTest {
        val narration = LongRangeNarration(demoAnalysis())

        // The sample has wind but no notable pressure change or humidity, so there is no atmosphere part.
        assertEquals(
            listOf(
                LongRangeSummary.Section.Kind.OVERVIEW, LongRangeSummary.Section.Kind.FIRST_DAYS, LongRangeSummary.Section.Kind.MID_RANGE,
                LongRangeSummary.Section.Kind.LONG_RANGE, LongRangeSummary.Section.Kind.WIND, LongRangeSummary.Section.Kind.RELIABILITY,
                LongRangeSummary.Section.Kind.ADVICE,
            ),
            narration.parts.map { it.kind },
        )
        assertFalse(narration.parts.any { it.kind == LongRangeSummary.Section.Kind.SOURCES })
        // Every part opens with its own title, then says the report's sentences unchanged.
        val analysis = demoAnalysis()
        for (part in narration.parts) {
            assertEquals(part.title, part.sentences.firstOrNull { it != LongRangeForecastService.DEMO_NOTICE }, "${part.kind}")
            assertTrue(part.title.endsWith("."), part.title)
            val section = assertNotNull(analysis.summary.section(part.kind))
            assertEquals(section.sentences, part.sentences.takeLast(section.sentences.size), "${part.kind}")
        }
    }

    @Test fun testSampleDataIsSaidFirstAndOnlyForSampleData() = runTest {
        val analysis = demoAnalysis()
        val sample = LongRangeNarration(analysis)
        assertEquals(LongRangeForecastService.DEMO_NOTICE, sample.parts.firstOrNull()?.sentences?.firstOrNull())
        assertEquals(0, sample.parts.drop(1).flatMap { it.sentences }.count { it == LongRangeForecastService.DEMO_NOTICE })

        val real = LongRangeNarration(analysis.copy(isDemo = false))
        assertEquals("Genel hava görünümü.", real.parts.firstOrNull()?.sentences?.firstOrNull())
        assertFalse(real.parts.flatMap { it.sentences }.contains(LongRangeForecastService.DEMO_NOTICE))
    }

    /** Wind is told from the report, and the report admits that it has no gusts. */
    @Test fun testWindIsToldFromTheReportAndAdmitsItHasNoGusts() = runTest {
        val analysis = demoAnalysis()
        val narration = LongRangeNarration(analysis)
        val wind = assertNotNull(narration.parts.firstOrNull { it.kind == LongRangeSummary.Section.Kind.WIND })

        assertEquals("Rüzgâr.", wind.sentences.firstOrNull())
        assertEquals(analysis.summary.section(LongRangeSummary.Section.Kind.WIND)?.sentences, wind.sentences.drop(1))
        assertTrue(wind.sentences.contains("Rüzgâr hamlesi bilgisi yok; ani sert esintiler bu değerlerde görünmeyebilir."))
        // The sample has wind, so nobody says that wind data is missing.
        assertFalse(narration.parts.flatMap { it.sentences }.any { it.contains("Bu raporda henüz rüzgâr") })
    }

    /** Wind and pressure sit between the long-range trend and the uncertainty, in that order. */
    @Test fun testWindAndAtmosphereComeAfterTheTrendAndBeforeTheUncertainty() = runTest {
        var analysis = demoAnalysis()
        analysis = analysis.copy(summary = analysis.summary.copy(sections = analysis.summary.sections + LongRangeSummary.Section(
            kind = LongRangeSummary.Section.Kind.ATMOSPHERE, title = "Önemli atmosferik değişimler",
            sentences = listOf("Basınç yarın kadar yaklaşık 8 hektopaskal düşüyor."),
        )))
        val kinds = LongRangeNarration(analysis).parts.map { it.kind }
        assertEquals(
            listOf(
                LongRangeSummary.Section.Kind.OVERVIEW, LongRangeSummary.Section.Kind.FIRST_DAYS, LongRangeSummary.Section.Kind.MID_RANGE,
                LongRangeSummary.Section.Kind.LONG_RANGE, LongRangeSummary.Section.Kind.WIND, LongRangeSummary.Section.Kind.ATMOSPHERE,
                LongRangeSummary.Section.Kind.RELIABILITY, LongRangeSummary.Section.Kind.ADVICE,
            ),
            kinds,
        )
        assertEquals("Önemli atmosferik değişimler.", LongRangeNarration(analysis).parts[5].sentences.firstOrNull())
    }

    @Test fun testBriefingCarriesTheRestAsFollowUpsAndKeepsTheWholeText() = runTest {
        val narration = LongRangeNarration(demoAnalysis())
        val briefing = assertNotNull(narration.briefing(WeatherTheme.CLOUDY))

        assertEquals(narration.parts[0].sentences, briefing.sentences)
        assertEquals(narration.parts.drop(1).map { it.sentences }, briefing.followUps.map { it.sentences })
        assertEquals(WeatherTheme.CLOUDY, briefing.theme)
        // The text that can be read again is everything that is said.
        assertEquals(narration.parts.flatMap { it.sentences }.joinToString(" "), briefing.fullText)
        assertTrue(briefing.followUps.all { it.followUps.isEmpty() })
    }

    @Test fun testNothingToTellGivesNoBriefing() = runTest {
        var analysis = demoAnalysis()
        analysis = analysis.copy(summary = analysis.summary.copy(sections = emptyList()))
        val narration = LongRangeNarration(analysis)
        assertTrue(narration.parts.isEmpty())
        assertNull(narration.briefing(WeatherTheme.CLOUDY))
    }

    @Test fun testPlainBriefingIsUnchanged() {
        val briefing = Briefing(sentences = listOf("Bir.", "İki."), restingMood = CharacterMood.IDLE, theme = WeatherTheme.SUNNY)
        assertTrue(briefing.followUps.isEmpty())
        assertEquals("Bir. İki.", briefing.fullText)
    }
}
