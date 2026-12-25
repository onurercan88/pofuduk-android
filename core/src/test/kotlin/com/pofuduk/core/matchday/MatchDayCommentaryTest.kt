package com.pofuduk.core.matchday

import com.pofuduk.core.datetime.LocalTimeParser
import com.pofuduk.core.matchday.MatchDayTestData.fixture
import com.pofuduk.core.matchday.MatchDayTestData.utc
import com.pofuduk.core.model.Briefing
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.CurrentWeather
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.provider.WeatherError
import com.pofuduk.core.speech.SpeechTextNormalizer
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The words about a match ([MatchDayFacts] + [MatchDayCommentary]); the twin of the iOS `MatchDayCommentaryTests` with the
 * same inputs and the same sentences: change one side, change the other.
 */
class MatchDayCommentaryTest {
    private val istanbul = ZoneId.of("Europe/Istanbul")

    /** Tuesday 22 December 2026, 12.00 in Istanbul. */
    private val now = utc("2026-12-22T09:00:00Z")

    /** The next day, 20.00 in Istanbul. */
    private val tomorrowEvening = utc("2026-12-23T17:00:00Z")

    // Builders

    private fun facts(match: MatchFixture?, club: Club = MatchDayTestData.fenerbahce, at: Instant = now, updated: Instant = at): MatchDayFacts =
        MatchDayFacts.of(club, NextMatchResponse(club.id, updated, match), MatchDayTestData.catalog, at)

    /** Hourly forecast from 00.00 UTC of [day]; [change] edits the hours it wants (UTC hour index). */
    private fun snapshot(
        facts: MatchDayFacts, day: String, temperature: Double = 14.0, condition: WeatherCondition = WeatherCondition.PARTLY_CLOUDY,
        hourCount: Int = 48, days: List<DailyForecast> = emptyList(), retrieved: Instant = now, source: WeatherDataSource = WeatherDataSource.OPEN_METEO,
        change: (Int, HourlyForecast) -> HourlyForecast = { _, hour -> hour },
    ): WeatherSnapshot {
        val start = utc("${day}T00:00:00Z")
        val hours = (0 until hourCount).map { index ->
            change(
                index,
                HourlyForecast(
                    start.plusSeconds(index * 3600L), temperature, temperature, condition, precipitationProbability = 5, precipitationMm = 0.0,
                    windSpeedKmh = 10.0, windGustKmh = 20.0,
                ),
            )
        }
        return WeatherSnapshot(
            facts.ground!!, CurrentWeather(retrieved, temperature, temperature, condition, humidity = 60, windSpeedKmh = 10.0), hours, days, source,
            retrieved, retrieved.plusSeconds(3 * 3600L),
        )
    }

    private fun HourlyForecast.wet(condition: WeatherCondition, chance: Int?, mm: Double) =
        copy(condition = condition, precipitationProbability = chance, precipitationMm = mm)

    private fun pastDays(amounts: List<Double?>, highs: List<Double>) = PastWeather(
        amounts.zip(highs).mapIndexed { index, (mm, high) ->
            DailyForecast(utc("2026-12-16T21:00:00Z").plusSeconds(index * 86_400L), high - 5, high, WeatherCondition.CLOUDY, precipitationSumMm = mm)
        },
        now,
    )

    private fun say(facts: MatchDayFacts, at: Instant = now, zone: ZoneId = istanbul): Briefing = MatchDayCommentary().briefing(facts, at, zone)

    /** Kasımpaşa – Fenerbahçe tomorrow at 20.00, with a forecast that [change] edits. */
    private fun tomorrow(
        temperature: Double = 14.0, condition: WeatherCondition = WeatherCondition.PARTLY_CLOUDY, hourCount: Int = 48,
        change: (Int, HourlyForecast) -> HourlyForecast = { _, hour -> hour },
    ): MatchDayFacts {
        val f = facts(fixture(kickoff = tomorrowEvening))
        return f.copy(snapshot = snapshot(f, "2026-12-23", temperature, condition, hourCount, change = change))
    }

    /** The sentences after the three about the match itself. */
    private fun weather(facts: MatchDayFacts): List<String> = say(facts).sentences.drop(3)

    private fun midnight(iso: String, zone: ZoneId = istanbul): Instant = LocalTimeParser.day(iso, zone)!!

    // The match

    @Test
    fun `tells the whole story of an away match`() {
        val f = tomorrow(temperature = 6.0, condition = WeatherCondition.CLEAR) { _, hour -> hour.copy(feelsLike = 2.0) }
            .copy(past = pastDays(listOf(7.4, 0.0, 0.0, 4.6, 0.0), listOf(11.2, 10.1, 8.4, 6.6, 7.7)))
        val briefing = say(f)
        assertEquals(
            listOf(
                "Sıradaki Süper Lig maçı Kasımpaşa ile Fenerbahçe arasında.",
                "Maç yarın, başlama saati 20.00.",
                "Fenerbahçe deplasmanda, stat Recep Tayyip Erdoğan Stadyumu.",
                "Maç saatinde hava açık, sıcaklık 6 derece, hissedilen 2 derece.",
                "Maç sırasında yağış beklenmiyor.",
                "Tribün buz gibi olabilir, stada gideceksen kat kat giyin.",
                "Stadın çevresine son 5 günde toplam yaklaşık 12 milimetre yağış düştü, gündüz en yüksek sıcaklık 7 ile 11 derece arasındaydı.",
            ),
            briefing.sentences,
        )
        assertEquals(WeatherTheme.NIGHT, briefing.theme)
        assertEquals(CharacterMood.HAPPY, briefing.restingMood)
        assertEquals(MatchDayFacts.Side.AWAY, f.side)
        assertEquals((16..19).map { utc("2026-12-23T$it:00:00Z") }, f.hours.map { it.time })
    }

    @Test
    fun `a home match today and a match later in the week`() {
        val home = fixture(home = "Fenerbahce", away = "Rapid Wien", kickoff = utc("2026-12-22T17:45:00Z"))
        assertEquals(
            listOf(
                "Sıradaki Süper Lig maçı Fenerbahçe ile Rapid Wien arasında.", "Maç bugün, başlama saati 20.45.",
                "Fenerbahçe kendi evinde, stat Ülker Stadyumu Şükrü Saracoğlu Spor Kompleksi.",
            ),
            say(facts(home)).sentences.take(3),
        )
        assertEquals("Maç 27 Aralık Pazar günü, başlama saati 16.00.", say(facts(fixture(kickoff = utc("2026-12-27T13:00:00Z")))).sentences[1])
        assertEquals("Maç 1 Ocak Cuma günü, başlama saati 11.30.", say(facts(fixture(kickoff = utc("2027-01-01T08:30:00Z")))).sentences[1])
    }

    /**
     * The Odds API lists no Turkish Cup and the league only round by round: on 2026-12-22 its next match of Fenerbahçe was
     * in the Champions League four weeks later, with a cup match the same evening and a league round before it.
     */
    @Test
    fun `the next match is the next one of its competition`() {
        val match = fixture(home = "Fenerbahce", away = "Villarreal", kickoff = utc("2027-01-20T17:45:00Z"), uefa = true)
            .copy(competition = "UEFA Şampiyonlar Ligi")
        assertEquals(
            listOf(
                "Sıradaki UEFA Şampiyonlar Ligi maçı Fenerbahçe ile Villarreal arasında.", "Maç 20 Ocak Çarşamba günü, başlama saati 20.45.",
                "Bundan önce listemde olmayan bir maç daha olabilir.",
            ),
            say(facts(match)).sentences.take(3),
        )
        assertEquals("Sıradaki maç Fenerbahçe ile Villarreal arasında.", say(facts(match.copy(competition = null))).sentences[0])
        fun cautions(kickoff: String) = say(facts(fixture(kickoff = utc(kickoff)))).sentences.any { it.contains("listemde olmayan") }
        assertFalse(cautions("2026-12-29T17:00:00Z")) // a week later: the usual rhythm
        assertTrue(cautions("2026-12-30T17:00:00Z"))
    }

    @Test
    fun `a far kick-off is called provisional and has no forecast yet`() {
        val f = facts(fixture(kickoff = utc("2027-01-10T16:00:00Z"))).copy(past = pastDays(List(5) { 0.0 }, List(5) { 9.0 }))
        assertEquals(
            listOf(
                "Sıradaki Süper Lig maçı Kasımpaşa ile Fenerbahçe arasında.",
                "Maç 10 Ocak Pazar günü, başlama saati şimdilik 19.00.",
                "Bundan önce listemde olmayan bir maç daha olabilir.",
                "Fenerbahçe deplasmanda, stat Recep Tayyip Erdoğan Stadyumu.",
                "Hava tahmini maça yaklaşık 10 gün kala geliyor, o zaman tekrar bakalım.",
            ),
            say(f).sentences, "the last days say nothing about a match weeks away",
        )
    }

    @Test
    fun `an unknown time is said and the day is told`() {
        val base = facts(fixture(dateOnly = "2026-12-26"))
        val start = midnight("2026-12-26")
        val f = base.copy(
            snapshot = snapshot(
                base, "2026-12-23",
                days = listOf(
                    DailyForecast(start.minusSeconds(86_400L), 20.0, 30.0, WeatherCondition.CLEAR),
                    DailyForecast(start, -2.0, 3.4, WeatherCondition.CLOUDY, precipitationProbability = 10, precipitationSumMm = 0.0, maxWindKmh = 18.0),
                ),
            ),
        )
        assertEquals(
            listOf(
                "Maç 26 Aralık Cumartesi günü, saati henüz kesinleşmedi.",
                "Fenerbahçe deplasmanda, stat Recep Tayyip Erdoğan Stadyumu.",
                "O gün hava bulutlu, sıcaklık eksi 2 ile 3 derece arasında.",
                "Yağış beklenmiyor.",
                "Tribün buz gibi olabilir, stada gideceksen kat kat giyin.",
                "Maça daha birkaç gün var, tahmin değişebilir.",
            ),
            say(f).sentences.drop(1),
        )
        assertEquals(emptyList(), f.hours)
        // The placeholder "midnight UTC" is no time either.
        assertEquals("Maç 26 Aralık Cumartesi günü, saati henüz kesinleşmedi.", say(facts(fixture(kickoff = utc("2026-12-26T00:00:00Z")))).sentences[1])
    }

    @Test
    fun `a match abroad is told in both clocks`() {
        // 20.00 in London is 23.00 in Istanbul.
        val match = fixture(home = "Arsenal", kickoff = utc("2026-12-23T20:00:00Z"), uefa = true)
        val sentences = say(facts(match)).sentences
        assertEquals("Maç yarın, başlama saati senin saatinle 23.00, stadın saatiyle 20.00.", sentences[1])
        assertEquals("Fenerbahçe deplasmanda, stat Emirates Stadium.", sentences[2])
        // 22.30 in London is already the day after in Istanbul: the user's day is told.
        val late = fixture(home = "Arsenal", kickoff = utc("2026-12-23T22:30:00Z"), uefa = true)
        assertEquals("Maç 24 Aralık Perşembe günü, başlama saati senin saatinle 01.30, stadın saatiyle yarın 22.30.", say(facts(late)).sentences[1])
        // Tomorrow at 04.00 in Melbourne is today at 20.00 in Istanbul.
        val evening = facts(fixture(kickoff = utc("2026-12-22T17:00:00Z")))
        assertEquals(
            "Maç yarın, başlama saati senin saatinle 04.00, stadın saatiyle bugün 20.00.",
            say(evening, zone = ZoneId.of("Australia/Melbourne")).sentences[1],
        )
        val friday = fixture(home = "Arsenal", kickoff = utc("2026-12-25T22:30:00Z"), uefa = true)
        assertEquals(
            "Maç 26 Aralık Cumartesi günü, başlama saati senin saatinle 01.30, stadın saatiyle 25 Aralık Cuma günü 22.30.",
            say(facts(friday)).sentences[1],
        )
        // A user in London sees one clock.
        assertEquals("Maç yarın, başlama saati 20.00.", say(facts(match), zone = ZoneId.of("Europe/London")).sentences[1])
    }

    @Test
    fun `a date without a time is told as written wherever the user is`() {
        // Midnight of the 24th in London is 03.00 of the 24th in Istanbul, and still the 23rd in New York.
        val match = fixture(home = "Arsenal", dateOnly = "2026-12-24")
        for (zone in listOf("Europe/Istanbul", "America/New_York", "Asia/Tokyo")) {
            assertEquals("Maç 24 Aralık Perşembe günü, saati henüz kesinleşmedi.", say(facts(match), zone = ZoneId.of(zone)).sentences[1], zone)
        }
    }

    @Test
    fun `on neutral ground nobody is at home`() {
        val named = facts(fixture(home = "Fenerbahçe", away = "Galatasaray", kickoff = tomorrowEvening, venueName = "Papara Park"))
        assertNull(named.side)
        assertEquals("Maçın oynanacağı stat Papara Park.", say(named).sentences[2])
        val own = facts(fixture(home = "Galatasaray", kickoff = tomorrowEvening, venueName = "RAMS Park"))
        assertEquals(MatchDayFacts.Side.AWAY, own.side)
        assertEquals("Fenerbahçe deplasmanda, stat RAMS Park.", say(own).sentences[2])
    }

    @Test
    fun `a ground the table does not know makes the home ground only probable`() {
        fun third(venueName: String) =
            say(facts(fixture(home = "Fenerbahçe", away = "Galatasaray", kickoff = tomorrowEvening, venueName = venueName))).sentences[2]
        assertEquals("Maçın oynanacağı stat büyük ihtimalle Ülker Stadyumu Şükrü Saracoğlu Spor Kompleksi.", third("Al-Awwal Park"))
        assertEquals(
            "Fenerbahçe kendi evinde, stat Ülker Stadyumu Şükrü Saracoğlu Spor Kompleksi.",
            third("Ülker Stadyumu Şükrü Saracoğlu Spor Kompleksi, İstanbul"),
        )
    }

    @Test
    fun `coordinates of the home ground keep it a home match and its clock`() {
        fun match(venueName: String?, lat: Double, lon: Double) =
            facts(fixture(home = "Fenerbahçe", away = "Galatasaray", kickoff = tomorrowEvening, venueName = venueName, lat = lat, lon = lon))
        // About 300 m from the table's point; the name is not in the table.
        val near = match("Kadıköy", 40.99, 29.036)
        assertEquals(MatchDayFacts.Side.HOME, near.side)
        assertEquals("Europe/Istanbul", near.ground?.timeZoneIdentifier)
        assertEquals("Fenerbahçe kendi evinde, stat Kadıköy.", say(near).sentences[2])
        // Coordinates without a name: nothing to call the ground.
        val unnamed = match(null, 40.99, 29.036)
        assertEquals("Fenerbahçe kendi evinde.", say(unnamed).sentences[2])
        assertEquals("Fenerbahçe", unnamed.ground?.name)
        // Far from every ground in the table: whose clock it runs on is unknown, so no weather is told.
        val far = match("Al-Awwal Park", 24.7, 46.7)
        assertNull(far.ground)
        assertNull(far.side)
        assertEquals(listOf("Maçın oynanacağı stat Al-Awwal Park.", "Bu stadın hava durumunu henüz söyleyemiyorum."), say(far).sentences.takeLast(2))
    }

    @Test
    fun `an unknown home club has no ground and is written as the source writes it`() {
        val f = facts(fixture(home = "Bodø/Glimt", kickoff = tomorrowEvening))
        assertEquals(MatchDayFacts.Side.AWAY, f.side)
        assertNull(f.ground)
        val briefing = say(f)
        assertEquals(
            listOf(
                "Sıradaki Süper Lig maçı Bodø/Glimt ile Fenerbahçe arasında.", "Maç yarın, başlama saati 20.00.", "Fenerbahçe deplasmanda.",
                "Bu maçın stadını bulamadım, o yüzden havasını söyleyemiyorum.",
            ),
            briefing.sentences,
        )
        assertEquals(CharacterMood.IDLE, briefing.restingMood)
    }

    @Test
    fun `a club found by the start of its name is only probable`() {
        val f = facts(fixture(home = "Trabzon", kickoff = tomorrowEvening))
        assertEquals("Trabzon", f.homeName)
        assertEquals("Fenerbahçe deplasmanda, stat büyük ihtimalle Papara Park.", say(f).sentences[2])
    }

    @Test
    fun `no match, a passed match and old fixtures`() {
        assertEquals(
            listOf("Fenerbahçe için önümüzdeki haftalarda kayıtlı bir maç bulamadım.", "Fikstür belli olunca buradan söylerim."), say(facts(null)).sentences,
        )
        val passed = facts(fixture(kickoff = utc("2026-12-22T05:59:59Z")))
        assertEquals(MatchDayPlan.Passed, passed.plan)
        assertEquals(listOf("Fenerbahçe için sıradaki maçın bilgisi henüz gelmedi.", "Biraz sonra tekrar bakalım."), say(passed).sentences)
        val old = "Maç bilgisi birkaç gündür yenilenmedi, gün ve saat değişmiş olabilir."
        val limit = now.minus(Duration.ofHours(72))
        assertFalse(old in say(facts(fixture(kickoff = tomorrowEvening), updated = limit)).sentences)
        assertEquals(old, say(facts(fixture(kickoff = tomorrowEvening), updated = limit.minusSeconds(1))).sentences[2])
        assertEquals(
            listOf("Fenerbahçe için önümüzdeki haftalarda kayıtlı bir maç bulamadım.", "Maç bilgisi birkaç gündür yenilenmedi, yeni maçlar eklenmiş olabilir."),
            say(facts(null, updated = limit.minusSeconds(1))).sentences,
        )
    }

    // The weather in the hours of the match

    @Test
    fun `rain in the first hour is told with its chance, not as a sky`() {
        val briefing = say(tomorrow { index, hour -> if (index >= 17) hour.wet(WeatherCondition.RAIN, 80, 3.0) else hour })
        assertEquals(
            listOf(
                "Maç saatinde sıcaklık 14 derece.", "Maç sırasında yağmur bekleniyor, ihtimal yüzde 80.",
                "Zemin ıslak olabilir, stada gideceksen yağmurluğunu al.",
            ),
            briefing.sentences.drop(3),
        )
        assertEquals(WeatherTheme.RAINY, briefing.theme)
    }

    @Test
    fun `rain that starts later, heavy, light and possible rain`() {
        val later = tomorrow { index, hour -> if (index == 18) hour.wet(WeatherCondition.HEAVY_RAIN, 90, 9.0) else hour }
        assertEquals(
            listOf(
                "Maç saatinde hava parçalı bulutlu, sıcaklık 14 derece.", "Maçın ilerleyen dakikalarında kuvvetli yağmur bekleniyor, ihtimal yüzde 90.",
                "Zemin ağırlaşabilir, stada gideceksen yağmurluğunu al.",
            ),
            weather(later),
        )
        val possible = tomorrow { index, hour -> if (index == 17) hour.wet(WeatherCondition.DRIZZLE, 40, 0.3) else hour }
        assertEquals(
            listOf("Maç saatinde sıcaklık 14 derece.", "Maç sırasında hafif yağmur ihtimali var, yüzde 40.", "Stada gideceksen yağmurluğun yanında olsun."),
            weather(possible),
        )
        val slight = tomorrow { index, hour -> if (index == 17) hour.wet(WeatherCondition.RAIN, 20, 0.2) else hour }
        assertEquals(
            listOf("Maç saatinde sıcaklık 14 derece.", "Maç sırasında düşük bir yağış ihtimali var.", "Hava serin, stada gideceksen üzerine bir şey al."),
            weather(slight),
        )
    }

    @Test
    fun `rain before and after the match is not told as rain in the match`() {
        val f = tomorrow(temperature = 18.0) { index, hour -> if (index == 16 || index == 19) hour.wet(WeatherCondition.RAIN, 95, 5.0) else hour }
        assertEquals(
            listOf("Maç saatinde hava parçalı bulutlu, sıcaklık 18 derece.", "Maç sırasında yağış beklenmiyor.", "Futbol için güzel bir hava görünüyor."),
            weather(f),
        )
        // 20.30: the match runs into the third hour.
        val base = facts(fixture(kickoff = tomorrowEvening.plusSeconds(1800)))
        val half = base.copy(
            snapshot = snapshot(base, "2026-12-23", 18.0) { index, hour -> if (index == 19) hour.wet(WeatherCondition.RAIN, 95, 5.0) else hour },
        )
        assertEquals("Maçın ilerleyen dakikalarında yağmur bekleniyor, ihtimal yüzde 95.", weather(half)[1])
    }

    @Test
    fun `snow, sleet, hail and thunder`() {
        fun last(condition: WeatherCondition, chance: Int) =
            weather(tomorrow(temperature = 1.0) { index, hour -> if (index >= 17) hour.wet(condition, chance, 1.0) else hour }).takeLast(2)
        assertEquals(
            listOf("Maç sırasında kar yağışı bekleniyor, ihtimal yüzde 70.", "Stada gideceksen sıkı giyin, belki turuncu top bile görürüz."),
            last(WeatherCondition.SNOW, 70),
        )
        assertEquals(listOf("Maç sırasında kar yağışı ihtimali var, yüzde 30.", "Stada gideceksen sıkı giyin."), last(WeatherCondition.SNOW, 30))
        assertEquals(
            listOf("Maç sırasında karla karışık yağmur bekleniyor, ihtimal yüzde 65.", "Zemin ıslak olabilir, stada gideceksen sıkı giyin."),
            last(WeatherCondition.SLEET, 65),
        )
        assertEquals(
            listOf("Maç sırasında dolu yağışı bekleniyor, ihtimal yüzde 60.", "Stada gideceksen üstü kapalı bir yer seç."), last(WeatherCondition.HAIL, 60),
        )
        assertEquals(
            listOf("Maç sırasında gök gürültülü sağanak ihtimali var, yüzde 50.", "Gök gürültülü havada maç gecikebilir, yola çıkmadan önce duyurulara bak."),
            last(WeatherCondition.THUNDERSTORM, 50),
        )
        val storm = say(tomorrow { _, hour -> hour.wet(WeatherCondition.THUNDERSTORM, 90, 4.0) })
        assertEquals(WeatherTheme.STORMY, storm.theme)
        assertEquals(CharacterMood.WARNING, storm.restingMood)
    }

    private class Wet(val condition: WeatherCondition, val chance: Int, val mm: Double)

    /** The match's hours from 20.00; dry clouds around them. */
    private fun hours(vararg wet: Wet, temperature: Double = 22.0, feelsLike: Double = temperature) =
        tomorrow(temperature = temperature, condition = WeatherCondition.CLOUDY) { index, hour ->
            val felt = hour.copy(feelsLike = feelsLike)
            wet.getOrNull(index - 17)?.let { felt.wet(it.condition, it.chance, it.mm) } ?: felt
        }

    @Test
    fun `a thunderstorm in any hour of the match is told beside the rain`() {
        val delay = "Gök gürültülü havada maç gecikebilir, yola çıkmadan önce duyurulara bak."
        val after = hours(Wet(WeatherCondition.RAIN, 70, 3.0), Wet(WeatherCondition.THUNDERSTORM, 55, 4.0))
        assertEquals(
            listOf(
                "Maç saatinde sıcaklık 22 derece.", "Maç sırasında yağmur bekleniyor, ihtimal yüzde 70.",
                "Gök gürültülü sağanak ihtimali de var, yüzde 55.", delay,
            ),
            weather(after),
        )
        assertEquals(WeatherTheme.RAINY, say(after).theme) // the storm is only possible
        val likely = hours(Wet(WeatherCondition.RAIN, 60, 1.0), Wet(WeatherCondition.THUNDERSTORM, 90, 8.0))
        assertEquals(
            listOf("Maç sırasında hafif yağmur bekleniyor, ihtimal yüzde 60.", "Gök gürültülü sağanak da bekleniyor, ihtimal yüzde 90.", delay),
            weather(likely).drop(1),
        )
        assertEquals(WeatherTheme.STORMY, say(likely).theme)
        assertEquals(CharacterMood.WARNING, say(likely).restingMood)
        val first = hours(Wet(WeatherCondition.THUNDERSTORM, 50, 2.0), Wet(WeatherCondition.RAIN, 70, 3.0))
        assertEquals(
            listOf("Maç sırasında gök gürültülü sağanak ihtimali var, yüzde 50.", "Yağmur da bekleniyor, ihtimal yüzde 70.", delay), weather(first).drop(1),
        )
        // Rain that is only possible says nothing that the storm does not.
        assertEquals(
            "Maçın ilerleyen dakikalarında gök gürültülü sağanak bekleniyor, ihtimal yüzde 80.",
            weather(hours(Wet(WeatherCondition.CLOUDY, 5, 0.0), Wet(WeatherCondition.THUNDERSTORM, 80, 4.0)))[1],
        )
        assertEquals(3, weather(hours(Wet(WeatherCondition.RAIN, 40, 1.0), Wet(WeatherCondition.THUNDERSTORM, 80, 4.0))).size)
    }

    @Test
    fun `possible rain that is earlier or more probable than the storm is told too`() {
        val delay = "Gök gürültülü havada maç gecikebilir, yola çıkmadan önce duyurulara bak."
        assertEquals(
            listOf(
                "Maç saatinde sıcaklık 18 derece.", "Maç sırasında yağmur ihtimali var, yüzde 55.",
                "Gök gürültülü sağanak ihtimali de var, yüzde 30.", delay,
            ),
            weather(hours(Wet(WeatherCondition.RAIN, 55, 3.0), Wet(WeatherCondition.THUNDERSTORM, 30, 1.0), temperature = 18.0)),
        )
        assertEquals(
            listOf(
                "Maç saatinde sıcaklık 22 derece.", "Maç sırasında gök gürültülü sağanak ihtimali var, yüzde 40.",
                "Yağmur ihtimali de var, yüzde 55.", delay,
            ),
            weather(hours(Wet(WeatherCondition.THUNDERSTORM, 40, 1.0), Wet(WeatherCondition.RAIN, 55, 3.0))),
        )
        // Later and less probable: the storm's sentence covers it.
        assertEquals(3, weather(hours(Wet(WeatherCondition.THUNDERSTORM, 50, 1.0), Wet(WeatherCondition.RAIN, 40, 3.0))).size)
    }

    @Test
    fun `a storm that is hardly possible is named but not shown`() {
        val f = hours(Wet(WeatherCondition.THUNDERSTORM, 20, 0.3))
        assertEquals(
            listOf(
                "Maç saatinde sıcaklık 22 derece.", "Maç sırasında düşük bir gök gürültülü sağanak ihtimali var.", "Yola çıkmadan önce tahmine bir daha bak.",
            ),
            weather(f),
        )
        assertEquals(WeatherTheme.NIGHT, say(f).theme)
        assertEquals(CharacterMood.HAPPY, say(f).restingMood)
        // Not told beside likely rain, so not shown either.
        assertEquals(WeatherTheme.RAINY, say(hours(Wet(WeatherCondition.THUNDERSTORM, 20, 0.3), Wet(WeatherCondition.RAIN, 70, 3.0))).theme)
    }

    @Test
    fun `snow and rain in one match are told as both`() {
        val snow = Wet(WeatherCondition.SNOW, 80, 1.0)
        val rain = Wet(WeatherCondition.RAIN, 70, 1.0)
        for (f in listOf(hours(snow, rain, temperature = 1.0), hours(rain, snow, temperature = 1.0))) {
            assertEquals(
                listOf("Maç sırasında karla karışık yağmur bekleniyor, ihtimal yüzde 80.", "Zemin ıslak olabilir, stada gideceksen sıkı giyin."),
                weather(f).takeLast(2),
            )
        }
    }

    @Test
    fun `what the source does not name is not called rain`() {
        val cloudy = Wet(WeatherCondition.CLOUDY, 50, 0.3)
        assertEquals(
            listOf(
                "Maç saatinde hava bulutlu, sıcaklık eksi 6 derece, hissedilen eksi 11 derece.", "Maç sırasında yağış ihtimali var, yüzde 50.",
                "Stada gideceksen sıkı giyin.",
            ),
            weather(hours(cloudy, cloudy, temperature = -6.0, feelsLike = -11.0)),
        )
        assertEquals(
            listOf("Maç sırasında yağış bekleniyor, ihtimal yüzde 70.", "Zemin ıslak olabilir, stada gideceksen yağmurluğunu al."),
            weather(hours(Wet(WeatherCondition.CLOUDY, 70, 1.0))).takeLast(2),
        )
    }

    @Test
    fun `a chance the source does not give is not invented`() {
        val f = tomorrow { index, hour -> if (index >= 17) hour.wet(WeatherCondition.RAIN, null, 3.0) else hour }
        assertEquals("Maç sırasında yağmur bekleniyor.", weather(f)[1])
    }

    @Test
    fun `wind, fog, heat and cold`() {
        fun wind(speed: Double?, gust: Double?) = weather(tomorrow { _, hour -> hour.copy(windSpeedKmh = speed, windGustKmh = gust) })
        assertEquals(
            listOf("Rüzgâr saatte 42 kilometreye kadar çıkabilir, ani esintiler 65 kilometreyi bulabilir.", "Rüzgâr uzun topları şaşırtabilir."),
            wind(42.0, 65.0).takeLast(2),
        )
        assertEquals(listOf("Ani esintiler saatte 61 kilometreyi bulabilir.", "Rüzgâr uzun topları şaşırtabilir."), wind(null, 61.0).takeLast(2))
        assertEquals("Rüzgâr saatte 40 kilometreye kadar çıkabilir.", wind(40.0, 44.0)[2])
        assertEquals(
            listOf("Maç saatinde hava sisli, sıcaklık 14 derece.", "Maç sırasında yağış beklenmiyor.", "Sis görüşü düşürebilir."),
            weather(tomorrow(condition = WeatherCondition.FOG)),
        )
        assertEquals("Hava çok sıcak olabilir, stada gideceksen bol su iç.", weather(tomorrow(temperature = 31.0)).last())
        assertEquals("Tribün soğuk olabilir, stada gideceksen sıkı giyin.", weather(tomorrow(temperature = 9.9)).last())
        assertEquals("Maç saatinde hava parçalı bulutlu, sıcaklık eksi 4 derece.", weather(tomorrow(temperature = -4.0)).first())
    }

    @Test
    fun `fog that comes later in the match is told`() {
        fun foggy(temperature: Double) =
            tomorrow(temperature = temperature) { index, hour -> if (index == 18) hour.copy(condition = WeatherCondition.FOG) else hour }
        assertEquals(
            listOf(
                "Maç saatinde hava parçalı bulutlu, sıcaklık 18 derece.", "Maç sırasında yağış beklenmiyor.",
                "Maçın ilerleyen dakikalarında sis olabilir.", "Sis görüşü düşürebilir.",
            ),
            weather(foggy(18.0)),
        )
        assertEquals(
            listOf("Maçın ilerleyen dakikalarında sis olabilir.", "Tribün buz gibi olabilir, stada gideceksen kat kat giyin."),
            weather(foggy(2.0)).takeLast(2),
        )
        // Under way there is no remark any more, but the fog is still told.
        val started = utc("2026-12-23T17:20:00Z")
        val base = facts(fixture(kickoff = tomorrowEvening), at = started)
        val f = base.copy(
            snapshot = snapshot(base, "2026-12-23", retrieved = started) { index, hour -> if (index == 18) hour.copy(condition = WeatherCondition.FOG) else hour },
        )
        assertEquals("Maçın kalanında sis olabilir.", say(f, started).sentences.last())
    }

    @Test
    fun `heat counts in every hour and beats rain that is only possible`() {
        val hot = "Hava çok sıcak olabilir, stada gideceksen bol su iç."
        val warmer = tomorrow { index, hour -> (if (index >= 18) 31.2 else 29.4).let { hour.copy(temperature = it, feelsLike = it) } }
        assertEquals(listOf("Maç saatinde hava parçalı bulutlu, sıcaklık 29 derece.", "Maç sırasında yağış beklenmiyor.", hot), weather(warmer))
        assertEquals(
            listOf("Maçın ilerleyen dakikalarında hafif yağmur ihtimali var, yüzde 30.", hot),
            weather(hours(Wet(WeatherCondition.CLOUDY, 5, 0.0), Wet(WeatherCondition.DRIZZLE, 30, 0.1), temperature = 37.0)).takeLast(2),
        )
        assertEquals(
            "Zemin ıslak olabilir, stada gideceksen yağmurluğunu al.", weather(hours(Wet(WeatherCondition.RAIN, 80, 3.0), temperature = 37.0)).last(),
        )
    }

    @Test
    fun `the most important remark comes first`() {
        fun remark(temperature: Double, condition: WeatherCondition = WeatherCondition.PARTLY_CLOUDY, wind: Double = 45.0, gust: Double = 60.0) =
            weather(tomorrow(temperature = temperature, condition = condition) { _, hour -> hour.copy(windSpeedKmh = wind, windGustKmh = gust) }).last()
        assertEquals("Tribün buz gibi olabilir, stada gideceksen kat kat giyin.", remark(-8.0))
        assertEquals("Hava çok sıcak olabilir, stada gideceksen bol su iç.", remark(39.0))
        assertEquals("Tribün buz gibi olabilir, stada gideceksen kat kat giyin.", remark(-7.0, WeatherCondition.FOG, wind = 5.0, gust = 10.0))
        // Wind that is dangerous beats even the rain, and nobody is happy about it.
        val danger = "Rüzgâr çok kuvvetli, stada gideceksen açık alanlarda dikkatli ol."
        assertEquals(danger, remark(14.0, wind = 60.0, gust = 70.0))
        assertEquals("Rüzgâr uzun topları şaşırtabilir.", remark(14.0, wind = 50.0, gust = 89.0))
        assertEquals(danger, remark(14.0, wind = 50.0, gust = 90.0))
        val storm = tomorrow { index, hour ->
            val windy = hour.copy(windSpeedKmh = 75.0, windGustKmh = 115.0)
            if (index >= 17) windy.wet(WeatherCondition.RAIN, 80, 3.0) else windy
        }
        assertEquals(danger, weather(storm).last())
        assertEquals(CharacterMood.WARNING, say(storm).restingMood)
    }

    @Test
    fun `daylight decides between sunny and clear`() {
        val base = facts(fixture(kickoff = utc("2026-12-23T11:00:00Z")))
        val f = base.copy(snapshot = snapshot(base, "2026-12-23", 18.0, WeatherCondition.CLEAR))
        assertEquals("Maç saatinde hava güneşli, sıcaklık 18 derece.", weather(f)[0])
        assertEquals(WeatherTheme.SUNNY, say(f).theme)
    }

    @Test
    fun `no rain is only promised when every hour of the match is there`() {
        // The forecast ends with the first hour of the match.
        assertEquals(
            listOf("Maç saatinde hava parçalı bulutlu, sıcaklık 18 derece.", "Futbol için güzel bir hava görünüyor."),
            weather(tomorrow(temperature = 18.0, hourCount = 18)),
        )
    }

    // The day

    @Test
    fun `without the kick-off hour the day is told and without the day nothing is invented`() {
        val f = tomorrow(hourCount = 10)
        assertEquals(listOf("Bu maç için hava tahmini henüz yok."), weather(f))
        val rainy = DailyForecast(midnight("2026-12-23"), 12.0, 21.0, WeatherCondition.RAIN, precipitationProbability = 70, precipitationSumMm = 6.0, maxWindKmh = 45.0)
        assertEquals(
            listOf(
                "Yarın sıcaklık 12 ile 21 derece arasında.", "Yağmur bekleniyor, ihtimal yüzde 70.",
                "Rüzgâr saatte 45 kilometreye kadar çıkabilir.", "Zemin ıslak olabilir, stada gideceksen yağmurluğunu al.",
            ),
            weather(f.copy(snapshot = f.snapshot!!.copy(daily = listOf(rainy)))),
        )
    }

    /** The match's day only, tomorrow. */
    private fun day(forecast: DailyForecast, kickoff: Instant? = null, hourCount: Int = 0): MatchDayFacts {
        val f = facts(if (kickoff == null) fixture(dateOnly = "2026-12-23") else fixture(kickoff = kickoff))
        return f.copy(snapshot = snapshot(f, "2026-12-23", hourCount = hourCount, days = listOf(forecast)))
    }

    @Test
    fun `a hot, a frosty and a stormy day`() {
        fun last(low: Double, high: Double, condition: WeatherCondition = WeatherCondition.CLEAR, chance: Int = 0, mm: Double = 0.0, wind: Double? = null) =
            weather(day(DailyForecast(midnight("2026-12-23"), low, high, condition, chance, mm, wind))).takeLast(2)
        assertEquals(listOf("Yağış beklenmiyor.", "Hava çok sıcak olabilir, stada gideceksen bol su iç."), last(20.0, 38.0))
        assertEquals(listOf("Yağış beklenmiyor.", "Futbol için güzel bir hava görünüyor."), last(20.0, 33.0))
        assertEquals(
            listOf("Yağış bekleniyor, ihtimal yüzde 70.", "Zemin ıslak olabilir, stada gideceksen sıkı giyin."),
            last(-10.0, -4.0, WeatherCondition.CLOUDY, chance = 70, mm = 2.0),
        )
        assertEquals(
            listOf("Rüzgâr saatte 70 kilometreye kadar çıkabilir.", "Rüzgâr çok kuvvetli, stada gideceksen açık alanlarda dikkatli ol."),
            last(10.0, 14.0, wind = 70.0),
        )
        assertEquals(
            listOf("Düşük bir gök gürültülü sağanak ihtimali var.", "Yola çıkmadan önce tahmine bir daha bak."),
            last(18.0, 24.0, WeatherCondition.THUNDERSTORM, chance = 20, mm = 0.4),
        )
        assertEquals("Gök gürültülü sağanak bekleniyor, ihtimal yüzde 80.", last(18.0, 24.0, WeatherCondition.THUNDERSTORM, chance = 80, mm = 6.0)[0])
    }

    @Test
    fun `hours that stop before the match do not promise a dry day`() {
        // The hours end at noon in Istanbul: their amount (0 mm) is the morning's, the chance is the whole day's.
        val forecast = DailyForecast(midnight("2026-12-23"), 9.0, 18.0, WeatherCondition.CLOUDY, precipitationProbability = 70, precipitationSumMm = 0.0)
        assertEquals(
            listOf(
                "Yarın hava bulutlu, sıcaklık 9 ile 18 derece arasında.", "Yağış bekleniyor, ihtimal yüzde 70.",
                "Zemin ıslak olabilir, stada gideceksen yağmurluğunu al.",
            ),
            weather(day(forecast, tomorrowEvening, hourCount = 10)),
        )
        // Hours up to midnight there: the day's amount counts.
        assertEquals("Yağış beklenmiyor.", weather(day(forecast, hourCount = 21))[1])
        assertEquals("Yağış bekleniyor, ihtimal yüzde 70.", weather(day(forecast, hourCount = 20))[1])
    }

    @Test
    fun `the ground's day is not called the user's day`() {
        // 01.30 on the 24th in Istanbul, 22.30 on the 23rd in London; the forecast has that day, not the hour.
        val base = facts(fixture(home = "Arsenal", kickoff = utc("2026-12-23T22:30:00Z"), uefa = true))
        val forecast = DailyForecast(midnight("2026-12-23", ZoneId.of("Europe/London")), 1.0, 4.0, WeatherCondition.CLOUDY)
        val f = base.copy(snapshot = snapshot(base, "2026-12-23", hourCount = 0, days = listOf(forecast)))
        assertEquals("Maç günü statta hava bulutlu, sıcaklık 1 ile 4 derece arasında.", weather(f)[0])
    }

    @Test
    fun `a day with only a chance names no kind`() {
        val base = facts(fixture(dateOnly = "2026-12-22"))
        val forecast = DailyForecast(midnight("2026-12-22"), 14.6, 15.4, WeatherCondition.CLOUDY, precipitationProbability = 45, precipitationSumMm = 1.0)
        val f = base.copy(snapshot = snapshot(base, "2026-12-22", hourCount = 0, days = listOf(forecast)))
        assertEquals(
            listOf(
                "Maç bugün, saati henüz kesinleşmedi.", "Fenerbahçe deplasmanda, stat Recep Tayyip Erdoğan Stadyumu.",
                "Bugün hava bulutlu, sıcaklık 15 derece civarında.", "Yağış ihtimali var, yüzde 45.", "Stada gideceksen yağmurluğun yanında olsun.",
            ),
            say(f).sentences.drop(1),
        )
    }

    // A match under way

    @Test
    fun `a match that has started is told from now on`() {
        val started = utc("2026-12-23T18:10:00Z")
        val base = facts(fixture(kickoff = tomorrowEvening), at = started)
        val f = base.copy(
            snapshot = snapshot(base, "2026-12-23", retrieved = started) { index, hour -> if (index == 17) hour.wet(WeatherCondition.RAIN, 90, 3.0) else hour },
        )
        assertEquals(
            listOf(
                "Programa göre Kasımpaşa ile Fenerbahçe maçının başlama saati bugün 20.00.",
                "Fenerbahçe deplasmanda, stat Recep Tayyip Erdoğan Stadyumu.",
                "Statta şu sıralar hava parçalı bulutlu, sıcaklık 14 derece.",
                "Maçın kalanında yağış beklenmiyor.",
            ),
            say(f, started).sentences,
        )
        // Two and a half hours in: no hour of the match is left.
        assertEquals(2, say(f, utc("2026-12-23T19:30:00Z")).sentences.size)
        // After midnight it was yesterday.
        val afterMidnight = utc("2026-12-23T21:30:00Z")
        val night = facts(fixture(kickoff = utc("2026-12-23T19:00:00Z")), at = afterMidnight)
        assertEquals("Programa göre Kasımpaşa ile Fenerbahçe maçının başlama saati dün 22.00.", say(night, afterMidnight).sentences[0])
    }

    @Test
    fun `an old forecast that is not told is not excused`() {
        // Two hours in, without a connection: nothing about the weather is said, so nothing about its age either.
        val late = utc("2026-12-23T19:10:00Z")
        val base = facts(fixture(kickoff = tomorrowEvening), at = late)
        val f = base.copy(snapshot = snapshot(base, "2026-12-23", retrieved = late.minusSeconds(4 * 3600L), source = WeatherDataSource.DEMO))
        assertEquals(
            listOf(
                "Programa göre Kasımpaşa ile Fenerbahçe maçının başlama saati bugün 20.00.", "Fenerbahçe deplasmanda, stat Recep Tayyip Erdoğan Stadyumu.",
            ),
            say(f, late).sentences,
        )
    }

    @Test
    fun `a match under way whose hour is missing is told by its day`() {
        val started = utc("2026-12-23T17:20:00Z")
        val base = facts(fixture(kickoff = tomorrowEvening), at = started)
        val rainy = DailyForecast(midnight("2026-12-23"), 9.0, 12.0, WeatherCondition.RAIN, precipitationProbability = 80, precipitationSumMm = 4.0)
        val f = base.copy(snapshot = snapshot(base, "2026-12-23", hourCount = 0, days = listOf(rainy), retrieved = started))
        // No advice any more: whoever goes has gone.
        assertEquals(listOf("Bugün sıcaklık 9 ile 12 derece arasında.", "Yağmur bekleniyor, ihtimal yüzde 80."), say(f, started).sentences.drop(2))
        val nothing = f.copy(snapshot = f.snapshot!!.copy(daily = emptyList()))
        assertEquals(listOf("Bu maç için hava tahmini henüz yok."), say(nothing, started).sentences.drop(2))
    }

    // What is not certain

    @Test
    fun `an uncertain forecast from three days ahead`() {
        for ((kickoff, isUncertain) in listOf("2026-12-24T17:00:00Z" to false, "2026-12-25T17:00:00Z" to true)) {
            val base = facts(fixture(kickoff = utc(kickoff)))
            val f = base.copy(snapshot = snapshot(base, "2026-12-24"))
            assertEquals(isUncertain, "Maça daha birkaç gün var, tahmin değişebilir." in say(f).sentences, kickoff)
        }
    }

    @Test
    fun `a failed forecast, an old one and sample data are said`() {
        val failed = facts(fixture(kickoff = tomorrowEvening)).copy(forecastError = WeatherError.RATE_LIMITED)
        assertEquals(listOf("Stadın hava tahminine şu an ulaşamadım.", WeatherError.RATE_LIMITED.turkishExplanation), weather(failed))
        val old = failed.copy(snapshot = snapshot(failed, "2026-12-23", 18.0, retrieved = now.minusSeconds(4 * 3600L), source = WeatherDataSource.DEMO))
        assertEquals(listOf("Bu bilgiler güncel olmayabilir.", "Bu cevap örnek verilere dayanıyor."), weather(old).takeLast(2))
    }

    // The last days

    @Test
    fun `the last days need five days and every amount for a total`() {
        fun told(amounts: List<Double?>, highs: List<Double>): String? =
            say(facts(fixture(kickoff = tomorrowEvening)).copy(past = pastDays(amounts, highs))).sentences.takeIf { it.size == 6 }?.get(5)
        assertEquals(
            "Stadın çevresinde son 5 gün neredeyse yağışsız geçti, gündüz en yüksek sıcaklık eksi 3 ile 2 derece arasındaydı.",
            told(listOf(0.0, 0.0, 0.3, 0.2, 0.0), listOf(-3.0, 2.0, 1.0, 0.0, 1.0)),
        )
        assertEquals(
            "Stadın çevresinde son 5 günde gündüz en yüksek sıcaklık 8 ile 12 derece arasındaydı.",
            told(listOf(0.0, null, 9.0, 0.0, 0.0), listOf(8.0, 9.0, 10.0, 11.0, 12.0)),
        )
        assertNull(told(List(4) { 5.0 }, listOf(8.0, 9.0, 10.0, 11.0)))
    }

    @Test
    fun `the last days are told only when the match is near`() {
        fun tells(kickoff: String): Boolean {
            val f = facts(fixture(kickoff = utc(kickoff))).copy(past = pastDays(List(5) { 0.0 }, List(5) { 9.0 }))
            val told = say(f).sentences.any { "son 5 gün" in it }
            assertEquals(told, MatchDayCommentary().tellsPastDays(f, now, istanbul))
            return told
        }
        assertTrue(tells("2026-12-22T17:00:00Z"))
        assertTrue(tells("2026-12-24T17:00:00Z"))
        assertFalse(tells("2026-12-25T17:00:00Z"))
        assertFalse(MatchDayCommentary().tellsPastDays(facts(null), now, istanbul))
    }

    // The coming days

    private class Day(val condition: WeatherCondition, val chance: Int?, val high: Double = 10.0)

    /**
     * The two sentences about the coming days of a match weeks away; the forecast starts at the ground's [first] day. The
     * hours are like their day, or only the [wet] ones of today (UTC) when they are given.
     */
    private fun coming(
        days: List<Day>, first: String = "2026-12-22", at: Instant = now, zone: ZoneId = istanbul, home: String = "Kasimpasa",
        wet: IntRange? = null,
    ): List<String> {
        val f = facts(fixture(home = home, kickoff = utc("2027-01-10T16:00:00Z")), at = at)
        val start = midnight(first, f.ground!!.timeZone)
        val daily = days.mapIndexed { index, day ->
            DailyForecast(start.plusSeconds(index * 86_400L), day.high - 6, day.high, day.condition, precipitationProbability = day.chance)
        }
        val forecast = snapshot(f, "2026-12-22", days = daily, retrieved = at) { index, hour ->
            val day = days.getOrNull(Math.floorDiv(hour.time.epochSecond - start.epochSecond, 86_400L).toInt())
            if (day == null || (wet != null && index !in wet)) hour
            else hour.copy(condition = day.condition, precipitationProbability = day.chance, precipitationMm = null)
        }
        val sentences = say(f.copy(snapshot = forecast), at, zone).sentences
        return sentences.drop(sentences.indexOfFirst { "10 gün kala" in it } + 1)
    }

    @Test
    fun `a match beyond the forecast gets the coming days at the ground`() {
        val rain = WeatherCondition.RAIN
        assertEquals(
            listOf(
                "Stadın çevresinde önümüzdeki 5 günde gündüz en yüksek sıcaklık 9 ile 15 derece arasında.",
                "Bugün ve Cuma günü yağış bekleniyor, Cumartesi günü de yağış ihtimali var.",
            ),
            coming(
                listOf(
                    Day(rain, 80, 12.0), Day(WeatherCondition.CLOUDY, 10, 14.6), Day(WeatherCondition.CLEAR, 0, 9.0), Day(rain, 70, 11.0),
                    Day(rain, 40, 10.0), Day(WeatherCondition.SNOW, 90, -3.0), Day(rain, 90, 20.0),
                ),
            ),
        )
        val dry = Day(WeatherCondition.CLEAR, 5)
        fun rain(vararg days: Day) = coming(days.toList()).last()
        assertEquals("Yağış beklenmiyor.", rain(dry, dry, dry, dry, dry))
        assertEquals("Yağış ihtimali düşük.", rain(dry, Day(rain, 10), dry, dry, dry))
        assertEquals("Yarın yağış ihtimali var.", rain(dry, Day(rain, 40), dry, dry, dry))
        assertEquals("Cumartesi günü yağış ihtimali var.", rain(dry, dry, dry, dry, Day(WeatherCondition.SNOW, 40, 0.0)))
        assertEquals("Yarın, Perşembe ve Cuma günü yağış bekleniyor.", rain(dry, Day(rain, 80), Day(rain, 80), Day(rain, 80), dry))
        assertEquals("Bugün ve yarın yağış bekleniyor.", rain(Day(rain, 80), Day(rain, 80), dry, dry, dry))
        assertEquals("Her gün yağış bekleniyor.", coming(List(5) { Day(rain, 80) }).last())
        val possible = Day(rain, 40)
        val likely = Day(rain, 80)
        assertEquals("Bugün yağış bekleniyor, yarın da yağış ihtimali var.", rain(likely, possible, dry, dry, dry))
        assertEquals("Bugün yağış bekleniyor, diğer günlerde de yağış ihtimali var.", rain(likely, possible, possible, possible, possible))
        assertEquals("Bugün yağış ihtimali var, yarın ve Cuma günü yağış bekleniyor.", rain(possible, likely, dry, likely, dry))
        assertEquals("Her gün yağış ihtimali var.", rain(possible, possible, possible, possible, possible))
        assertEquals(emptyList(), coming(listOf(dry)), "one day is no outlook")
        assertEquals(emptyList(), coming(listOf(dry, dry), first = "2026-12-20"), "days that are over are not told")
    }

    @Test
    fun `what is over today is not told as coming`() {
        // Rain from 06.00 to 10.00 in Istanbul.
        val dry = Day(WeatherCondition.CLEAR, 0)
        val days = listOf(Day(WeatherCondition.RAIN, 90, 12.0), dry, Day(WeatherCondition.CLEAR, 0, 9.0), dry, Day(WeatherCondition.RAIN, 45, 9.0))
        assertEquals(
            listOf("Stadın çevresinde önümüzdeki 5 günde gündüz en yüksek sıcaklık 9 ile 10 derece arasında.", "Cumartesi günü yağış ihtimali var."),
            coming(days, at = utc("2026-12-22T18:00:00Z"), wet = 3..7),
        )
        assertEquals(
            listOf(
                "Stadın çevresinde önümüzdeki 5 günde gündüz en yüksek sıcaklık 9 ile 12 derece arasında.",
                "Bugün yağış bekleniyor, Cumartesi günü de yağış ihtimali var.",
            ),
            coming(days, at = utc("2026-12-22T06:00:00Z"), wet = 3..7),
        )
    }

    @Test
    fun `the likely rain of today is told before a possible storm`() {
        fun today(fixture: MatchFixture, at: Instant): List<String> {
            val f = facts(fixture, at = at)
            val start = midnight("2026-12-22")
            val days = (0L..1L).map { DailyForecast(start.plusSeconds(it * 86_400), 4.0, 12.0, WeatherCondition.CLEAR, precipitationProbability = 0) }
            val forecast = snapshot(f, "2026-12-22", condition = WeatherCondition.CLEAR, days = days, retrieved = at) { index, hour ->
                // Rain from 12.00 to 16.00 in Istanbul, perhaps a storm at 17.00.
                when (index) {
                    in 9..12 -> hour.wet(WeatherCondition.RAIN, 80, 1.0)
                    14 -> hour.wet(WeatherCondition.THUNDERSTORM, 35, 0.5)
                    else -> hour
                }
            }
            return say(f.copy(snapshot = forecast), at).sentences
        }
        val morning = utc("2026-12-22T07:00:00Z")
        val open = fixture(dateOnly = "2026-12-22")
        assertEquals("Bugün yağış bekleniyor.", today(fixture(kickoff = utc("2027-01-10T16:00:00Z")), morning).last())
        assertTrue("Yağmur bekleniyor, ihtimal yüzde 80." in today(open, morning))
        assertTrue("Bugün hava açık, sıcaklık 4 ile 12 derece arasında." in today(open, utc("2026-12-22T18:00:00Z")))
    }

    @Test
    fun `the coming days have no today while the ground has another date`() {
        // 00.30 on Wednesday in Istanbul, 21.30 on Tuesday in London.
        val days = listOf(Day(WeatherCondition.RAIN, 80), Day(WeatherCondition.CLEAR, 0), Day(WeatherCondition.RAIN, 80))
        val night = utc("2026-12-22T21:30:00Z")
        assertEquals("Salı ve Perşembe günü yağış bekleniyor.", coming(days, at = night, home = "Arsenal").last())
        assertEquals("Bugün ve Perşembe günü yağış bekleniyor.", coming(days, at = night, zone = ZoneId.of("Europe/London"), home = "Arsenal").last())
    }

    // Voice

    @Test
    fun `the voice reads clocks and foreign names right`() {
        fun said(text: String) = SpeechTextNormalizer.spoken(text).text
        val sentences = say(facts(fixture(home = "Arsenal", kickoff = utc("2026-12-23T20:00:00Z"), uefa = true))).sentences
        // The last full stop goes: "20." would be read as "yirminci".
        assertEquals("Maç yarın, başlama saati senin saatinle 23, stadın saatiyle 20", said(sentences[1]))
        val snow = weather(tomorrow(temperature = 0.0) { _, hour -> hour.wet(WeatherCondition.SNOW, 80, 1.0) })
        assertEquals("Maç sırasında kar yağışı bekleniyor, ihtimal yüzde 80", said(snow[1]))
        assertEquals("Sıradaki maç 1. FC Köln ile Fenerbahçe arasında.", said("Sıradaki maç 1. FC Köln ile Fenerbahçe arasında."))
    }
}
