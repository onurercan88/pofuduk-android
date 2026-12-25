package com.pofuduk.core.matchday

import com.pofuduk.core.data.bundled
import com.pofuduk.core.datetime.LocalTimeParser
import com.pofuduk.core.matchday.MatchDayTestData.fixture
import com.pofuduk.core.matchday.MatchDayTestData.utc
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.model.Briefing
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.CurrentWeather
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.Place
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.provider.WeatherError
import com.pofuduk.core.provider.WeatherRepository
import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The short texts of the "Maç günü" card and screen, the sample data and the picker's search; the twin of the iOS
 * `MatchDayOverviewTests` with the same inputs and the same texts: change one side, change the other.
 */
class MatchDayOverviewTest {
    private val istanbul = ZoneId.of("Europe/Istanbul")

    /** Tuesday 22 December 2026, 12.00 in Istanbul. */
    private val now = utc("2026-12-22T09:00:00Z")

    /** The next day, 20.00 in Istanbul (hour 17 of the forecast). */
    private val tomorrowEvening = utc("2026-12-23T17:00:00Z")

    private fun facts(match: MatchFixture?, updated: Instant = now, at: Instant = now): MatchDayFacts =
        MatchDayFacts.of(MatchDayTestData.fenerbahce, NextMatchResponse("fenerbahce", updated, match), MatchDayTestData.catalog, at)

    /** Two days from 00.00 UTC of 23 December, 14 degrees and partly cloudy; [change] edits the hours it wants. */
    private fun snapshot(
        facts: MatchDayFacts, hourCount: Int = 48, days: List<DailyForecast> = emptyList(), source: WeatherDataSource = WeatherDataSource.OPEN_METEO,
        change: (Int, HourlyForecast) -> HourlyForecast = { _, hour -> hour },
    ): WeatherSnapshot {
        val start = utc("2026-12-23T00:00:00Z")
        val hours = (0 until hourCount).map { index ->
            change(
                index,
                HourlyForecast(
                    start.plusSeconds(index * 3600L), 14.0, 14.0, WeatherCondition.PARTLY_CLOUDY, precipitationProbability = 5, precipitationMm = 0.0,
                    windSpeedKmh = 10.0, windGustKmh = 20.0,
                ),
            )
        }
        return WeatherSnapshot(
            facts.ground!!, CurrentWeather(now, 14.0, 14.0, WeatherCondition.PARTLY_CLOUDY, humidity = 60, windSpeedKmh = 10.0), hours, days, source,
            now, now.plusSeconds(3 * 3600L),
        )
    }

    private fun HourlyForecast.wet(condition: WeatherCondition, chance: Int?, mm: Double = 0.0) =
        copy(condition = condition, precipitationProbability = chance, precipitationMm = mm)

    /** Kasımpaşa – Fenerbahçe tomorrow at 20.00. */
    private fun tomorrow(change: (Int, HourlyForecast) -> HourlyForecast = { _, hour -> hour }): MatchDayFacts =
        facts(fixture(kickoff = tomorrowEvening)).let { it.copy(snapshot = snapshot(it, change = change)) }

    private fun overview(facts: MatchDayFacts, at: Instant = now, zone: ZoneId = istanbul): MatchDayOverview =
        MatchDayCommentary().overview(facts, at, zone)

    private fun day(condition: WeatherCondition, chance: Int?, wind: Double? = null) = DailyForecast(
        utc("2026-12-22T21:00:00Z"), 3.6, 9.2, condition, precipitationProbability = chance,
        precipitationSumMm = if (chance == null) null else 4.0, maxWindKmh = wind,
    )

    // The match

    @Test
    fun `a match in the forecast`() {
        val o = overview(tomorrow())
        assertEquals("Kasımpaşa – Fenerbahçe", o.title)
        assertEquals("Süper Lig", o.competition)
        assertEquals("Yarın · 20.00", o.whenText)
        assertNull(o.groundClock)
        assertEquals("Recep Tayyip Erdoğan Stadyumu · Deplasmanda", o.place)
        assertEquals("Maç saatinde 14° · parçalı bulutlu", o.summary)
        assertEquals(WeatherCondition.PARTLY_CLOUDY, o.condition)
        assertFalse(o.isDay)
        assertEquals(listOf("19.00", "20.00", "21.00", "22.00"), o.hours.map { it.clock })
        assertEquals(listOf(false, true, false, false), o.hours.map { it.isKickoff })
        assertEquals(listOf("14°", "14°", "14°", "14°"), o.hours.map { it.temperature })
        assertEquals("Saat 20.00, maçın başladığı saat, 14 derece, parçalı bulutlu", o.hours[1].accessibilityLabel)
        assertEquals(emptyList(), o.comingDays)
        assertEquals(emptyList(), o.notices)
    }

    @Test
    fun `a match weeks away says that there may be one before it`() {
        val notice = "Bundan önce listede olmayan bir maç olabilir"
        assertEquals(listOf(notice), overview(facts(fixture(kickoff = utc("2027-01-20T17:45:00Z"), uefa = true))).notices)
        assertFalse(notice in overview(facts(fixture(kickoff = utc("2026-12-29T17:00:00Z")))).notices)
    }

    @Test
    fun `a kick-off within the hour is read with its own time`() {
        val f = facts(fixture(kickoff = tomorrowEvening.plusSeconds(30 * 60L))).let { it.copy(snapshot = snapshot(it)) }
        val o = overview(f)
        assertEquals("Yarın · 20.30", o.whenText)
        assertEquals(
            listOf("Saat 20.00, maçın başlama saati 20.30, 14 derece, parçalı bulutlu"), o.hours.filter { it.isKickoff }.map { it.accessibilityLabel },
        )
    }

    @Test
    fun `the home screen credits the card's forecast unless it names the same sources`() {
        fun report(f: MatchDayFacts) = MatchDayReport(f, Briefing(emptyList(), CharacterMood.IDLE, WeatherTheme.CLOUDY), overview(f))
        val match = tomorrow() // Open-Meteo
        val apple = snapshot(match, source = WeatherDataSource.APPLE_WEATHER)
        val completed = apple.copy(crossCheckSource = WeatherDataSource.OPEN_METEO)
        assertEquals(match.snapshot, report(match).uncreditedSnapshot(null))
        assertEquals(match.snapshot, report(match).uncreditedSnapshot(apple))
        assertNull(report(match).uncreditedSnapshot(completed))
        assertNull(report(match).uncreditedSnapshot(match.snapshot))
        assertEquals(completed, report(match.copy(snapshot = completed)).uncreditedSnapshot(apple))
        // No weather on the card, nothing to credit.
        assertNull(report(facts(null)).uncreditedSnapshot(null))
    }

    @Test
    fun `the clocks are the user's with the ground's beside them`() {
        val berlin = overview(tomorrow(), zone = ZoneId.of("Europe/Berlin"))
        assertEquals("Yarın · 18.00", berlin.whenText)
        assertEquals("Stadın saatiyle 20.00", berlin.groundClock)
        assertEquals(listOf("17.00", "18.00", "19.00", "20.00"), berlin.hours.map { it.clock })
        val tokyo = overview(tomorrow(), zone = ZoneId.of("Asia/Tokyo"))
        assertEquals("24 Aralık Perşembe · 02.00", tokyo.whenText)
        assertEquals("Stadın saatiyle yarın 20.00", tokyo.groundClock)
    }

    @Test
    fun `what is not sure about the time is said`() {
        val dateOnly = overview(facts(fixture(dateOnly = "2026-12-27")))
        assertEquals("27 Aralık Pazar · saati belli değil", dateOnly.whenText)
        val far = overview(facts(fixture(kickoff = utc("2027-01-17T16:00:00Z"))))
        assertEquals("17 Ocak Pazar · 19.00 (kesinleşmedi)", far.whenText)
        assertEquals("Hava tahmini maça yaklaşık 10 gün kala geliyor.", far.summary)
        assertNull(far.condition)
        assertEquals(emptyList(), far.hours)
        assertEquals(
            "Recep Tayyip Erdoğan Stadyumu (büyük ihtimalle)",
            overview(facts(fixture(kickoff = tomorrowEvening, venueName = "Yeni Stat"))).place,
        )
    }

    @Test
    fun `a match that has started and one that is about over`() {
        val started = overview(tomorrow(), at = tomorrowEvening.plusSeconds(30 * 60L))
        assertEquals("Bugün · 20.00 (programa göre başladı)", started.whenText)
        assertEquals("Statta şu sıralar 14° · parçalı bulutlu", started.summary)
        val over = overview(tomorrow(), at = tomorrowEvening.plusSeconds(2 * 3600L))
        assertNull(over.summary)
        assertNull(over.condition)
        assertEquals(emptyList(), over.hours)
        assertEquals("Kasımpaşa – Fenerbahçe", over.title)
    }

    @Test
    fun `without a match only the club is named`() {
        assertEquals(MatchDayOverview("Fenerbahçe", summary = "Önümüzdeki haftalarda kayıtlı maç yok."), overview(facts(null)))
        val passed = overview(facts(fixture(kickoff = now.minusSeconds(4 * 3600L)), updated = now.minusSeconds(73 * 3600L)))
        assertEquals(
            MatchDayOverview("Fenerbahçe", summary = "Sıradaki maçın bilgisi henüz gelmedi.", notices = listOf("Maç bilgisi birkaç gündür yenilenmedi")),
            passed,
        )
    }

    @Test
    fun `without weather the reason is said`() {
        assertEquals("Stadın hava tahminine şu an ulaşamadım.", overview(facts(fixture(kickoff = tomorrowEvening))).summary)
        assertEquals("Bu maçın stadını bulamadım.", overview(facts(fixture(home = "Bilinmeyen", kickoff = tomorrowEvening))).summary)
        val named = overview(facts(fixture(home = "Bilinmeyen", kickoff = tomorrowEvening, venueName = "Yeni Stat", lat = 41.0, lon = 29.0)))
        assertEquals("Bu stadın havasını henüz söyleyemiyorum.", named.summary)
        assertEquals("Yeni Stat", named.place)
        val empty = facts(fixture(kickoff = tomorrowEvening)).let { it.copy(snapshot = snapshot(it, hourCount = 0)) }
        assertEquals("Bu maç için hava tahmini henüz yok.", overview(empty).summary)
    }

    // The weather in a few words

    @Test
    fun `rain is shown with its chance and symbol`() {
        val o = overview(tomorrow { index, hour -> if (index == 18) hour.wet(WeatherCondition.RAIN, 70, 1.0) else hour })
        assertEquals("Maç saatinde 14° · hafif yağmur ihtimali %70", o.summary)
        assertEquals(WeatherCondition.RAIN, o.condition)
        assertEquals(listOf(null, null, 70, null), o.hours.map { it.chance })
        assertEquals("Saat 21.00, 14 derece, yağmurlu, yağış ihtimali yüzde 70", o.hours[2].accessibilityLabel)
    }

    @Test
    fun `a storm in any hour of the match comes first`() {
        val o = overview(
            tomorrow { index, hour ->
                when (index) {
                    17 -> hour.wet(WeatherCondition.RAIN, 80, 1.0)
                    18 -> hour.wet(WeatherCondition.THUNDERSTORM, 40, 1.0)
                    else -> hour
                }
            },
        )
        assertEquals("Maç saatinde 14° · gök gürültülü sağanak ihtimali %40", o.summary)
        assertEquals(WeatherCondition.THUNDERSTORM, o.condition)
    }

    @Test
    fun `a rain too unlikely to be told is not drawn`() {
        val slight = overview(tomorrow { index, hour -> if (index == 17) hour.wet(WeatherCondition.DRIZZLE, 10) else hour })
        assertEquals("Maç saatinde 14° · düşük yağış ihtimali", slight.summary)
        assertEquals(WeatherCondition.CLOUDY, slight.condition)
        val storm = overview(tomorrow { index, hour -> if (index == 18) hour.wet(WeatherCondition.THUNDERSTORM, 10) else hour })
        assertEquals("Maç saatinde 14° · düşük gök gürültülü sağanak ihtimali", storm.summary)
        assertEquals(WeatherCondition.PARTLY_CLOUDY, storm.condition)
    }

    @Test
    fun `a chance the source does not give is not invented`() {
        val o = overview(tomorrow { _, hour -> hour.wet(WeatherCondition.SNOW, null, 1.0) })
        assertEquals("Maç saatinde 14° · kar yağışı bekleniyor", o.summary)
        assertEquals(listOf<Int?>(null, null, null, null), o.hours.map { it.chance })
    }

    @Test
    fun `strong wind is added`() {
        val o = overview(tomorrow { index, hour -> if (index == 18) hour.copy(windSpeedKmh = 45.0) else hour })
        assertEquals("Maç saatinde 14° · parçalı bulutlu · kuvvetli rüzgâr", o.summary)
    }

    @Test
    fun `without the hour the day is shown`() {
        val dateOnly = facts(fixture(dateOnly = "2026-12-23"))
        val o = overview(dateOnly.copy(snapshot = snapshot(dateOnly, days = listOf(day(WeatherCondition.RAIN, 60)))))
        assertEquals("Yarın · saati belli değil", o.whenText)
        assertEquals("Maç günü 9° / 4° · yağmur ihtimali %60", o.summary)
        assertEquals(WeatherCondition.RAIN, o.condition)
        assertTrue(o.isDay)
        assertEquals(emptyList(), o.hours)
        val noHoursYet = facts(fixture(kickoff = tomorrowEvening))
        val cloudy = noHoursYet.copy(snapshot = snapshot(noHoursYet, hourCount = 6, days = listOf(day(WeatherCondition.CLOUDY, 10, wind = 50.0))))
        assertEquals("Maç günü 9° / 4° · bulutlu · kuvvetli rüzgâr", overview(cloudy).summary)
    }

    // The coming days and what to know about the data

    /** Twelve days at the ground from 21 December (yesterday): 10, 11, 12… degrees, cloudy; [change] edits the days it wants. */
    private fun days(facts: MatchDayFacts, change: (Int, DailyForecast) -> DailyForecast = { _, day -> day }): List<DailyForecast> {
        val start = LocalTimeParser.day("2026-12-21", facts.ground!!.timeZone)!!
        return (0 until 12).map { index ->
            change(
                index,
                DailyForecast(start.plusSeconds(index * 86_400L), index - 3.0, index + 9.0, WeatherCondition.CLOUDY, precipitationProbability = 5),
            )
        }
    }

    private fun withDays(facts: MatchDayFacts, change: (Int, DailyForecast) -> DailyForecast = { _, day -> day }): MatchDayFacts =
        facts.copy(snapshot = snapshot(facts, days = days(facts, change)))

    @Test
    fun `the coming days are listed from today and the match day is marked`() {
        val f = withDays(tomorrow()) { index, day ->
            when (index) {
                1 -> day.copy(condition = WeatherCondition.RAIN, precipitationProbability = 60, maxWindKmh = 50.0)
                3 -> day.copy(condition = WeatherCondition.RAIN, precipitationProbability = 10)
                else -> day
            }
        }
        val coming = overview(f).comingDays
        assertEquals(listOf("Bugün", "Yarın · maç günü", "24 Aralık Perşembe", "25 Aralık Cuma", "26 Aralık Cumartesi"), coming.map { it.name })
        assertEquals(listOf("Yağmur ihtimali %60 · kuvvetli rüzgâr", "Bulutlu", "Düşük yağış ihtimali", "Bulutlu", "Bulutlu"), coming.map { it.words })
        assertEquals(listOf(WeatherCondition.RAIN) + List(4) { WeatherCondition.CLOUDY }, coming.map { it.condition })
        assertEquals(listOf("10° / -2°", "11° / -1°", "12° / 0°", "13° / 1°", "14° / 2°"), coming.map { it.temperatures })
        assertEquals(
            listOf(
                "Bugün, yağmur ihtimali yüzde 60, kuvvetli rüzgâr, en yüksek 10 derece, en düşük eksi 2 derece",
                "Yarın, maç günü, bulutlu, en yüksek 11 derece, en düşük eksi 1 derece",
            ),
            coming.take(2).map { it.accessibilityLabel },
        )
    }

    @Test
    fun `the list reaches the day of the match only inside the forecast`() {
        fun names(kickoff: String) = overview(withDays(facts(fixture(kickoff = utc(kickoff))))).comingDays.map { it.name }
        val five = listOf("Bugün", "Yarın", "24 Aralık Perşembe", "25 Aralık Cuma", "26 Aralık Cumartesi")
        assertEquals(five + listOf("27 Aralık Pazar", "28 Aralık Pazartesi · maç günü"), names("2026-12-28T17:00:00Z"))
        assertEquals(five, names("2027-01-01T17:00:00Z"), "beyond the forecast, though the data has that day")
        assertEquals(five, names("2027-01-16T16:00:00Z"))
        assertEquals(emptyList(), names("2026-12-22T06:10:00Z"), "about over: nothing left to say")
    }

    @Test
    fun `a match weeks away still says that its own forecast is not there`() {
        val f = withDays(facts(fixture(kickoff = utc("2027-01-16T16:00:00Z"))))
        val o = overview(f)
        assertEquals("Hava tahmini maça yaklaşık 10 gün kala geliyor.", o.summary)
        assertNull(o.condition)
        assertEquals(emptyList(), o.hours)
        val failed = overview(f.copy(snapshot = null, forecastError = WeatherError.NETWORK))
        assertEquals("Hava tahmini maça yaklaşık 10 gün kala geliyor.", failed.summary)
        assertEquals(emptyList(), failed.comingDays)
    }

    @Test
    fun `in the evening today is what is left of it`() {
        // 21.00 on the 23rd: the rain of that morning is over, and so is the forecast's freshness.
        val evening = utc("2026-12-23T18:00:00Z")
        val base = facts(fixture(kickoff = utc("2027-01-16T16:00:00Z")), at = evening)
        val days = days(base) { index, day ->
            if (index == 2) day.copy(condition = WeatherCondition.RAIN, precipitationProbability = 90, maxWindKmh = 50.0) else day
        }
        val f = base.copy(snapshot = snapshot(base, days = days) { index, hour -> if (index < 6) hour.wet(WeatherCondition.RAIN, 90, 2.0) else hour })
        val o = overview(f, at = evening)
        assertEquals("Bugün", o.comingDays.first().name)
        assertEquals("Parçalı bulutlu", o.comingDays.first().words)
        assertEquals(WeatherCondition.PARTLY_CLOUDY, o.comingDays.first().condition)
        assertEquals(listOf(false, true), o.comingDays.take(2).map { it.isDay })
        // There is no forecast of the match that could be old; that of the days is, and that is said beside them.
        assertEquals(listOf("Bundan önce listede olmayan bir maç olabilir"), o.notices)
        assertEquals("Bu tahmin güncel olmayabilir. İleriki günlerin tahmini değişebilir.", o.comingNote)
        assertEquals("İleriki günlerin tahmini değişebilir.", overview(f).comingNote)
    }

    @Test
    fun `the days have their dates while the ground has another one`() {
        // 00.30 on Wednesday in Istanbul, 21.30 on Tuesday in London.
        val night = utc("2026-12-22T21:30:00Z")
        val f = withDays(facts(fixture(home = "Arsenal", kickoff = utc("2026-12-24T20:00:00Z")), at = night))
        assertEquals(
            listOf("22 Aralık Salı", "23 Aralık Çarşamba", "24 Aralık Perşembe · maç günü", "25 Aralık Cuma", "26 Aralık Cumartesi"),
            overview(f, at = night).comingDays.map { it.name },
        )
        assertEquals(listOf("Bugün", "Yarın"), overview(f, at = night, zone = ZoneId.of("Europe/London")).comingDays.take(2).map { it.name })
    }

    @Test
    fun `old and sample data are named`() {
        val old = facts(fixture(kickoff = tomorrowEvening), updated = now.minusSeconds(73 * 3600L))
        assertEquals(
            listOf("Örnek veri — gerçek maç değil", "Maç bilgisi birkaç gündür yenilenmedi"),
            overview(old.copy(snapshot = snapshot(old, source = WeatherDataSource.DEMO))).notices,
        )
        assertEquals(listOf("Hava tahmini güncel olmayabilir"), overview(tomorrow(), at = now.plusSeconds(4 * 3600L)).notices)
    }

    @Test
    fun `the age of the fixtures is written on the user's clock`() {
        assertEquals("Maç bilgisi güncellemesi: 22 Aralık 12.00", MatchDayTexts.fixturesUpdated(now, istanbul))
    }

    // Sample data

    private val sampleWeather = object : WeatherRepository {
        override suspend fun snapshot(place: Place, forceRefresh: Boolean): WeatherSnapshot =
            MockWeatherData.snapshot(MockWeatherData.Scenario.SUNNY, now, place)
    }

    @Test
    fun `the sample match is tomorrow evening at home and says it is not real`() = runTest {
        val report = demoMatchDayService(sampleWeather, { MatchDayTestData.catalog }) { now }.report(MatchDayTestData.arsenal, istanbul)
        val o = report.overview
        assertEquals("Arsenal – Örnekspor", o.title)
        assertEquals("Örnek Lig", o.competition)
        assertEquals("Yarın · 23.00", o.whenText)
        assertEquals("Stadın saatiyle 20.00", o.groundClock)
        assertEquals("Emirates Stadium · Evinde", o.place)
        assertEquals(listOf("Örnek veri — gerçek maç değil"), o.notices)
        assertEquals(4, o.hours.size)
        assertEquals(listOf("Bugün", "Yarın · maç günü", "24 Aralık Perşembe", "25 Aralık Cuma", "26 Aralık Cumartesi"), o.comingDays.map { it.name })
        assertTrue(report.briefing.sentences.any { "son 5 günde toplam yaklaşık 7 milimetre" in it })
        assertTrue("Bu cevap örnek verilere dayanıyor." in report.briefing.sentences)
    }

    @Test
    fun `the sample works for every club of the real catalog`() = runTest {
        val service = demoMatchDayService(sampleWeather) { now }
        for (club in ClubCatalog.bundled.clubs) {
            val report = service.report(club, istanbul)
            assertEquals("${club.name} – Örnekspor", report.overview.title)
            assertEquals(4, report.overview.hours.size, club.name)
        }
    }

    @Test
    fun `the club table is read with the first report, not before`() = runTest {
        var reads = 0
        val service = demoMatchDayService(sampleWeather, { reads += 1; MatchDayTestData.catalog }) { now }
        assertEquals(0, reads)
        service.report(MatchDayTestData.arsenal, istanbul)
        assertTrue(reads > 0)
    }

    // Club picker

    @Test
    fun `search also finds a later word of the name after the ones that start with it`() {
        val clubs = listOf("Atlético Madrid" to "a", "Madrid United" to "b", "Real Madrid" to "c", "Manchester City" to "d")
            .map { (name, id) -> Club(id, name, emptyList(), MatchDayTestData.arsenal.stadium) }
        val catalog = ClubCatalog(clubs)
        assertEquals(listOf("b", "a", "c"), catalog.search("madrid").map { it.id })
        assertEquals(listOf("d"), catalog.search("cit").map { it.id })
        assertEquals(emptyList(), catalog.search("adrid"))
        assertEquals(listOf("Fenerbahçe", "Galatasaray", "Beşiktaş", "Trabzonspor"), ClubCatalog.bundled.search("").take(4).map { it.name })
        assertEquals(listOf("Fatih Karagümrük"), ClubCatalog.bundled.search("karagümrük").map { it.name })
    }
}
