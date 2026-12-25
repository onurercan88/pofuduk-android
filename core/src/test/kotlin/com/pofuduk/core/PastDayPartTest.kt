package com.pofuduk.core

import com.pofuduk.core.conversation.ConversationManager
import com.pofuduk.core.conversation.DateReference
import com.pofuduk.core.conversation.DayPart
import com.pofuduk.core.conversation.WeatherAnswerEngine
import com.pofuduk.core.conversation.WeatherQueryParser
import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.engine.ClothingRecommendationEngine
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.mock.MockWeatherData.Scenario
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A part of today that is over: "Öğlen yağmur var mı?" at three was answered with the whole day's chance, as noon's. */
class PastDayPartTest {
    private fun snapshot(hour: Int, scenario: Scenario): WeatherSnapshot =
        MockWeatherData.snapshot(scenario, TestClock.date(hour = hour)).copy(source = WeatherDataSource.OPEN_METEO)

    private fun ask(text: String, hour: Int, snapshot: WeatherSnapshot): List<String> {
        val now = TestClock.date(hour = hour)
        return WeatherAnswerEngine().answer(ConversationManager().interpret(text, now), snapshot, now).sentences
    }

    private fun check(hour: Int, scenario: Scenario, text: String, vararg expected: String) =
        assertEquals(expected.toList(), ask(text, hour, snapshot(hour, scenario)), "$hour $scenario $text")

    @Test fun thePartIsSaidToBeOverAndTheRestOfTheDayIsTold() {
        check(
            15, Scenario.CLOUDY, "Öğlen yağmur var mı?",
            "Öğle saatleri geride kaldı, günün kalanına bakıyorum.",
            "Bugün yağış beklenmiyor.",
        )
        check(
            15, Scenario.RAINY_AFTERNOON, "Öğlen yağmur var mı?",
            "Öğle saatleri geride kaldı, günün kalanına bakıyorum.",
            "Şu an yağmur var ve yaklaşık 3 saat daha sürebilir.",
            "Orta şiddette bir yağış görünüyor.",
            "Gün sonuna kadar toplam yaklaşık 10 milimetre yağış bekleniyor.",
        )
        check(
            18, Scenario.CLOUDY, "Bugün öğleden sonra kar var mı?",
            "Öğleden sonrası geride kaldı, günün kalanına bakıyorum.",
            "Bugün kar beklenmiyor.",
        )
        check(
            12, Scenario.CLOUDY, "Sabah şemsiye lazım mı?",
            "Sabah saatleri geride kaldı, günün kalanına bakıyorum.",
            "Şemsiyeye gerek yok gibi görünüyor.",
            "Bugün yağış beklenmiyor.",
        )
        check(
            23, Scenario.CLOUDY, "Akşam sis var mı?",
            "Akşam saatleri geride kaldı, günün kalanına bakıyorum.",
            "Bugün sis beklenmiyor.",
        )
        check(
            15, Scenario.CLOUDY, "Saat 09.00'da yağmur var mı?",
            "Saat 09.00 geride kaldı, günün kalanına bakıyorum.",
            "Bugün yağış beklenmiyor.",
        )
        check(
            15, Scenario.STORMY, "Öğlen dolu yağar mı?",
            "Öğle saatleri geride kaldı, günün kalanına bakıyorum.",
            "Tahminde dolu görünmüyor; dolu genelde gök gürültülü sağanakla geldiği için ona bakıyorum.",
            "Şu an gök gürültülü sağanak var.",
            "Dolunun ne zaman ve nerede düşeceğini önceden söyleyemem.",
        )
    }

    /** Answers that use the whole day's values, or what is measured now, do not claim to be about the hours left. */
    @Test fun theDaysValuesAreNotCalledTheRestOfTheDay() {
        check(
            15, Scenario.CLOUDY, "Öğlen hava nasıl?",
            "Öğle saatleri geride kaldı.",
            "İstanbul'da şu an 17 derece; gün içinde en düşük 11 derece, en yüksek 17 derece.",
            "Yağış beklenmiyor.",
        )
        check(
            15, Scenario.CLOUDY, "Öğlen rüzgar nasıl?",
            "Öğle saatleri geride kaldı.",
            "Bugün rüzgâr saatte 12 kilometreye kadar çıkabilir, ani esintiler 20 kilometreyi bulabilir.",
        )
        check(15, Scenario.CLOUDY, "Öğlen nem kaç?", "Öğle saatleri geride kaldı.", "İstanbul'da şu an nem yüzde 78.")
        check(
            15, Scenario.CLOUDY, "Sabah gün doğumu kaçta?",
            "Bugün İstanbul'da gün doğumu saat 07.00, gün batımı saat 17.30.",
        )
    }

    /** The last hour of the part is still part of it, and another day's part is not over. */
    @Test fun aPartThatIsNotOverIsAnsweredAsBefore() {
        check(14, Scenario.CLOUDY, "Öğlen yağmur var mı?", "Bugün öğle saatlerinde yağış beklenmiyor.")
        check(15, Scenario.CLOUDY, "Saat 15.00'te yağmur var mı?", "Bugün saat 15.00 civarında yağış beklenmiyor.")
        check(15, Scenario.CLOUDY, "Yarın öğlen yağmur var mı?", "Yarın öğle saatlerinde yağış beklenmiyor.")
        check(
            15, Scenario.CLOUDY, "Hafta sonu öğlen yağmur var mı?",
            "Bugün öğle saatleri geride kaldı.",
            "Yarın öğle saatlerinde yağış beklenmiyor.",
        )
    }

    /** "Akşam saat 8'de" was read as eight in the morning, "geçer" and "geçecek" as "gece". */
    @Test fun theHourAndThePartThatWereMeant() {
        val parts = mapOf(
            "Akşam saat 8'de yağmur var mı?" to DayPart.Hour(20),
            "Akşam 7.30 gibi yağmur var mı?" to DayPart.Hour(19),
            "Akşam saat 5'te hava nasıl?" to DayPart.Hour(17),
            "Gece saat 11'de yağmur var mı?" to DayPart.Hour(23),
            "Gece saat 12'de hava nasıl?" to DayPart.NightHour(0),
            "Gece saat 2'de hava nasıl?" to DayPart.NightHour(2),
            "Sabah saat 8'de hava nasıl?" to DayPart.Hour(8),
            "Saat 20.00'de hava nasıl?" to DayPart.Hour(20),
            "Saat 5'te yağmur geçer mi?" to DayPart.Hour(17),
            "Yağmur ne zaman geçecek?" to null,
            "Gök gürültüsü ne zaman geçer?" to null,
            "Sabahtan beri yağmur yağıyor, ne zaman duracak?" to null,
            "Öğleden beri yağıyor, akşam yağmur var mı?" to DayPart.Evening,
            "Bu gece yağmur var mı?" to DayPart.Night,
            "Geceleyin yağmur var mı?" to DayPart.Night,
            "26 Aralık gecesi hava nasıl?" to DayPart.Night,
        )
        for ((text, part) in parts) assertEquals(part, WeatherQueryParser().parse(text).dayPart, text)
    }

    /** A part word moves the hour it belongs to and no other one; greetings name no part, and from when, until when are hours of their own. */
    @Test fun thePartBelongsToTheHourItIsSaidWith() {
        val parts = mapOf(
            "İyi geceler, yarın saat 7'de hava nasıl?" to DayPart.Hour(7),
            "İyi geceler, yarın yağmur var mı?" to null,
            "Hayırlı akşamlar, hava nasıl?" to null,
            "Bu akşam yola çıkıyorum, yarın saat 9'da hava nasıl?" to DayPart.Hour(9),
            "Sabah yağmur yağdı, saat 5'te yine yağar mı?" to DayPart.Hour(17),
            "Sabah yağmur yağdı, akşam da yağar mı?" to DayPart.Evening,
            "Öğlen 12.00 ile akşam 18.00 arası yağmur var mı?" to DayPart.Span(12, 18),
            "Saat 12'den akşama kadar yağmur var mı?" to DayPart.Span(12, 18),
            "Akşama kadar yağmur yağacak mı?" to DayPart.Span(0, 18),
            "Akşam 8'e kadar yağmur var mı?" to DayPart.Span(0, 20),
            "Akşam 8'den 11'e kadar yağmur var mı?" to DayPart.Span(20, 23),
            "Akşam 8'den sonra yağmur var mı?" to DayPart.Span(20, 24),
            "Sabah 9'dan sonra yağmur var mı?" to DayPart.Span(9, 24),
            "Akşam saat 8'den sabaha kadar yağmur var mı?" to DayPart.Span(20, 30),
            "Bu gece sabaha kadar yağmur yağar mı?" to DayPart.Night,
            "Sabaha karşı don olur mu, hava nasıl?" to DayPart.Night,
            "Sabaha karşı saat 5'te hava nasıl?" to DayPart.NightHour(5),
            "Bu sabah saat 5'te hava nasıldı?" to DayPart.Hour(5),
            "Sabah 8'den beri yağmur yağıyor, ne zaman duracak?" to null,
            "Sabahtan bu yana yağmur yağıyor, ne zaman duracak?" to null,
            "Saat 8'i 10 geçe yağmur var mı?" to DayPart.Hour(8),
            "8'i çeyrek geçe yağmur var mı?" to DayPart.Hour(8),
            "Gece 2'de yağmur var mı?" to DayPart.NightHour(2),
            "Gece 02.00'de yağmur var mı?" to DayPart.NightHour(2),
            "Saat 02.00'de yağmur var mı?" to DayPart.NightHour(2),
            "Yarın saat 02.00'de yağmur var mı?" to DayPart.Hour(2),
            "Saat 24.00'te hava nasıl?" to DayPart.NightHour(0),
            "Akşam 8'de yağmur var mı?" to DayPart.Hour(20),
            "Akşam 7 buçukta hava nasıl?" to DayPart.Hour(19),
            "Öğleden sonra 3'te yağmur var mı?" to DayPart.Hour(15),
            "19:00'da hava nasıl?" to DayPart.Hour(19),
            "Akşam 10 derece olur mu?" to DayPart.Evening,
            "Gece yarısından sonra yağmur var mı?" to DayPart.Span(24, 30),
            "Geceyarısından sonra kar yağar mı?" to DayPart.Span(24, 30),
            "Bu gecemi yağmur yağacak?" to DayPart.Night,
            "Öğleden önce yağmur var mı?" to DayPart.Morning,
        )
        for ((text, part) in parts) assertEquals(part, WeatherQueryParser().parse(text).dayPart, text)
        assertEquals(DateReference.Today, WeatherQueryParser().parse("Yarın sabaha kadar yağmur var mı?").date)
    }

    /** What is said after the hour, and in another part of the sentence. */
    @Test fun theHourInALongerSentence() {
        val parts = mapOf(
            "Yarın saat 6'da sabah koşusuna çıkacağım, hava nasıl?" to DayPart.Hour(6),
            "Yarın saat 5'te sabah namazına kalkacağım, yağmur var mı?" to DayPart.Hour(5),
            "Saat 8'de akşam yemeği var, yağmur var mı?" to DayPart.Hour(20),
            "Saat 2'de gece yağmur var mı?" to DayPart.NightHour(2),
            "Yarın sabah feribotu saat 6'da, rüzgâr nasıl?" to DayPart.Hour(6),
            "Gece vakti saat 2'de yağmur var mı?" to DayPart.NightHour(2),
            "Gece nöbeti saat 2'de, yağmur var mı?" to DayPart.NightHour(2),
            "Akşam maçı saat 8'de, yağmur var mı?" to DayPart.Hour(20),
            "Akşam maç var saat 8'de, yağmur yağar mı?" to DayPart.Hour(20),
            "Akşam yağmur var mı saat 8'de?" to DayPart.Hour(20),
            "Bu akşam maç var, saat 3'te yola çıkacağız, yağmur var mı?" to DayPart.Hour(15),
            "Akşama misafir var, saat 10'da çarşıya çıkacağım, yağmur var mı?" to DayPart.Hour(10),
            "Bu akşam yola çıkıyorum, hafta sonu saat 9'da hava nasıl?" to DayPart.Hour(9),
            "Sabah işe gidiyorum, saat 5'te dönüyorum, yağmur var mı?" to DayPart.Hour(17),
            "Sabah 8'de yağmur yağdı, akşam da yağar mı?" to DayPart.Evening,
            "Saat 5'te yağmur yağdı, saat 8'de yine yağar mı?" to DayPart.Hour(8),
            "Sabah 9'da çıktım, akşam 8'de döneceğim, yağmur var mı?" to DayPart.Hour(20),
            "Ayın 3'ü gece yağmur var mı?" to DayPart.Night,
            "Aralığın 31'i gece kar yağar mı?" to DayPart.Night,
            "Gece yarısına kadar yağmur var mı?" to DayPart.Span(0, 24),
            "Gece yarısından önce yağmur var mı?" to DayPart.Span(0, 24),
            "Akşam saat 8'den gece yarısına kadar yağmur var mı?" to DayPart.Span(20, 24),
            "Gece 2'ye kadar yağmur yağar mı?" to DayPart.Span(0, 26),
            "Gece 12'ye kadar yağmur yağar mı?" to DayPart.Span(0, 24),
            "Akşam 8'den gece 2'ye kadar yağmur var mı?" to DayPart.Span(20, 26),
            "Akşam 10 ile gece 2 arası yağmur var mı?" to DayPart.Span(22, 26),
            "Gece 12 ile sabah 6 arası yağmur var mı?" to DayPart.Span(24, 30),
            "Sabah 9'dan akşam 6'ya kadar yağmur var mı?" to DayPart.Span(9, 18),
            "Saat 2 ile 4 saatleri arasında yağmur var mı?" to DayPart.Span(14, 16),
            "Ankara İstanbul arası yola çıkıyorum, saat 8'de yağmur var mı?" to DayPart.Hour(8),
            "Sıcaklık gece 5'e kadar düşer mi?" to DayPart.Night,
            "Hava bu akşam 10'a kadar düşer mi?" to DayPart.Evening,
        )
        for ((text, part) in parts) assertEquals(part, WeatherQueryParser().parse(text).dayPart, text)
        // The night of the named day, or the one before its morning.
        val nights = listOf(
            Triple("Yarın gece sabaha kadar yağmur yağar mı?", DateReference.Tomorrow, DayPart.Night),
            Triple("Yarın akşam 8'den sabaha kadar yağmur var mı?", DateReference.Tomorrow, DayPart.Span(20, 30)),
            Triple("Yarın gece sabaha karşı yağmur var mı?", DateReference.Tomorrow, DayPart.Night),
            Triple("Cumartesi gecesi sabaha kadar yağmur var mı?", DateReference.Weekday(7), DayPart.Night),
            Triple("Bu akşam yola çıkıyorum, yarın sabaha kadar yağmur var mı?", DateReference.Today, DayPart.Span(18, 30)),
            Triple("Yarın sabaha karşı yağmur var mı?", DateReference.Today, DayPart.Night),
        )
        for ((text, date, part) in nights) {
            val intent = WeatherQueryParser().parse(text)
            assertEquals(date, intent.date, text)
            assertEquals(part, intent.dayPart, text)
        }
    }

    /** "Akşama kadar" after a question about noon does not mean noon. */
    @Test fun aSpanDoesNotKeepThePartAskedBefore() {
        val now = TestClock.date(hour = 10)
        val spans = mapOf(
            "Akşama kadar yağmur yağar mı?" to DayPart.Span(0, 18),
            "Peki saat 5'ten sonra?" to DayPart.Span(17, 24),
            "Saat 14 ile 16 arası yağmur var mı?" to DayPart.Span(14, 16),
            "Sabah ve akşam yağmur var mı?" to DayPart.Span(6, 23),
        )
        for ((text, span) in spans) {
            val talk = ConversationManager()
            talk.interpret("Öğlen yağmur var mı?", now)
            assertEquals(span, talk.interpret(text, now).dayPart, text)
        }
        val talk = ConversationManager()
        talk.interpret("Yarın öğlen yağmur var mı?", now)
        val next = talk.interpret("Akşama kadar yağmur yağar mı?", now)
        assertEquals(DateReference.Tomorrow, next.date)
        assertEquals(DayPart.Span(0, 18), next.dayPart)
        // Since when is no such span, nor is a temperature.
        talk.interpret("Akşam yağmur var mı?", now)
        assertEquals(DayPart.Evening, talk.interpret("Sıcaklık 5'e kadar düşer mi?", now).dayPart)
    }

    /** Rain from [first] to [last] o'clock of one day of the forecast only; 24 and more is the day after. */
    private fun rainy(now: Int, day: Int, first: Int, last: Int): WeatherSnapshot {
        val s = snapshot(now, Scenario.CLOUDY)
        val start = TestClock.date(hour = 0).plusSeconds(day * 86_400L)
        return s.copy(hourly = s.hourly.map {
            val hour = (it.time.epochSecond - start.epochSecond) / 3600
            if (hour in first..last) it.copy(condition = WeatherCondition.RAIN, precipitationProbability = 80, precipitationMm = 1.0) else it
        })
    }

    /** Half an hour into a Saturday, "Cumartesi gecesi" is the night to come; "bu gece" the one going on. */
    @Test fun aNightNamedByItsDayHasNotBegunAfterMidnight() {
        val today = TurkishFormatting.weekdayName(TestClock.date(hour = 1), MockWeatherData.istanbul.timeZone)
        val s = rainy(1, 0, 22, 26)
        assertEquals("Bu gece yağış beklenmiyor.", ask("Bu gece yağmur var mı?", 1, s).first())
        assertEquals("$today gecesi yağmur bekleniyor, yaklaşık 5 saat sürebilir.", ask("$today gecesi yağmur var mı?", 1, s).first())
        assertEquals("$today gecesi saat 02.00 civarında yağmur bekleniyor.", ask("$today gece 2'de yağmur var mı?", 1, s).first())
    }

    /** "Mostly rainy" is said of the hours asked about, not of the ones before them. */
    @Test fun theUmbrellaIsForTheAskedHours() {
        assertEquals("Bu gece hava çoğunlukla yağışlı görünüyor; şemsiyeni al.", ask("Gece şemsiye lazım mı?", 14, rainy(14, 0, 21, 29))[1])
        assertEquals("Yarın akşam hava çoğunlukla yağışlı görünüyor; şemsiyeni al.", ask("Yarın akşam şemsiye lazım mı?", 14, rainy(14, 1, 18, 22))[1])
        assertEquals("Önümüzdeki saatlerde hava çoğunlukla yağışlı görünüyor; şemsiyeni al.", ask("Şemsiye lazım mı?", 14, rainy(14, 0, 15, 23))[1])
    }

    /** Rain that goes on after the last asked hour is not said to end there. */
    @Test fun theRainIsFollowedPastTheAskedHours() {
        val s = rainy(22, 0, 20, 29)
        val falling = s.copy(current = s.current.copy(condition = WeatherCondition.RAIN))
        assertEquals("Şu an yağmur var ve yaklaşık 8 saat daha sürebilir.", ask("Yağmur ne zaman duracak?", 22, falling).first())
        assertEquals("Bu akşam yağmur bekleniyor, yaklaşık 10 saat sürebilir.", ask("Akşam yağmur var mı?", 15, rainy(15, 0, 20, 29)).first())
    }

    /** "Güneşli mi?" about today or a part of a day is answered with the sky. */
    @Test fun theSkyIsToldWhenItIsAskedAbout() {
        check(10, Scenario.SUNNY, "Bugün hava güneşli mi?", "Bugün hava güneşli görünüyor.", "Yağış beklenmiyor.")
        check(10, Scenario.SUNNY, "Bu gece hava açık mı?", "Bu gece hava açık görünüyor.", "Yağış beklenmiyor.")
        check(10, Scenario.CLOUDY, "Yarın öğlen hava güneşli mi?", "Yarın öğle saatlerinde hava bulutlu görünüyor.", "Yağış beklenmiyor.")
    }

    /** The hour after midnight of the last forecast day has no forecast: the day's values are not that hour's. */
    @Test fun anHourPastTheForecastHasNoData() {
        val s = snapshot(15, Scenario.CLOUDY)
        val short = s.copy(daily = s.daily.take(2), hourly = s.hourly.filter { it.time.isBefore(TestClock.date(hour = 0).plusSeconds(2 * 86_400L)) })
        for (text in listOf("Yarın gece saat 2'de hava nasıl?", "Yarın gece saat 2'de yağmur var mı?", "Yarın gece saat 2'de rüzgâr nasıl?")) {
            assertEquals(listOf("Yarın gece saat 02.00 için bu bilgiye ait tahmin verisi yok."), ask(text, 15, short), text)
        }
    }

    /** A night runs into the next day: its small hours are that night's, whichever day was named. */
    @Test fun theNightGoesOnAfterMidnight() {
        assertEquals("Bu gece yağmur bekleniyor, yaklaşık 3 saat sürebilir.", ask("Bu gece yağmur var mı?", 20, rainy(20, 1, 2, 4)).first())
        assertEquals("Bu gece saat 02.00 civarında yağmur bekleniyor, yaklaşık 3 saat sürebilir.", ask("Yarın sabaha kadar yağmur var mı?", 20, rainy(20, 1, 2, 4)).first())
        assertEquals("Yarın gece saat 02.00 civarında yağmur bekleniyor.", ask("Yarın gece saat 2'de yağmur var mı?", 20, rainy(20, 2, 2, 2)).first())
        assertEquals("Yarın gece saat 02.00 civarında yağış beklenmiyor.", ask("Yarın gece saat 2'de yağmur var mı?", 20, rainy(20, 1, 2, 2)).first())
        assertEquals("Yarın saat 05.00 civarında yağmur bekleniyor.", ask("Yarın sabah saat 5'te yağmur var mı?", 20, rainy(20, 1, 5, 5)).first())
        // At three in the morning "bu gece" is the night still going on; two o'clock is the next one's.
        assertEquals("Bu gece yağış beklenmiyor.", ask("Bu gece yağmur var mı?", 3, rainy(3, 0, 21, 23)).first())
        assertEquals("Yarın saat 02.00 civarında yağmur bekleniyor.", ask("Gece saat 2'de yağmur var mı?", 3, rainy(3, 1, 2, 2)).first())
        // The rain before the evening is told.
        assertEquals("Bugün saat 14.00 civarında yağmur bekleniyor, yaklaşık 3 saat sürebilir.", ask("Akşama kadar yağmur yağacak mı?", 10, rainy(10, 0, 14, 16)).first())
        // The morning named is this one, not the coming night.
        check(9, Scenario.CLOUDY, "Bu sabah saat 5'te yağmur var mı?", "Saat 05.00 geride kaldı, günün kalanına bakıyorum.",
            "Bugün yağış beklenmiyor.")
    }

    /** Sun, sunscreen and wind do not take over the hour asked before. */
    @Test fun answersThatAreNotAboutTheHour() {
        fun follow(hour: Int, s: WeatherSnapshot, vararg texts: String): List<String> {
            val talk = ConversationManager()
            val now = TestClock.date(hour = hour)
            return texts.map { WeatherAnswerEngine().answer(talk.interpret(it, now), s, now).sentences }.last()
        }
        val sunny = snapshot(12, Scenario.SUNNY)
        assertEquals("Bugün UV indeksi 7 seviyesine çıkıyor; güneş kremi kullanmanı öneririm.",
            follow(12, sunny, "Akşam yağmur var mı?", "Güneş kremi gerekir mi?").first())
        assertEquals("Bugün İstanbul'da gün doğumu saat 07.00, gün batımı saat 17.30.",
            follow(12, sunny, "Gece saat 2'de yağmur var mı?", "Gün batımı saat kaçta?").first())
        // Gusts alone make it windy.
        val calm = snapshot(15, Scenario.CLOUDY)
        val gusty = calm.copy(hourly = calm.hourly.map { it.copy(windSpeedKmh = 35.0, windGustKmh = 65.0) })
        assertEquals("Bu akşam rüzgâr saatte 35 kilometreye kadar çıkabilir, ani esintiler 65 kilometreyi bulabilir. Açık alanlarda dikkatli ol.",
            ask("Akşam dışarı çıkabilir miyim?", 15, gusty).last())
        val foggy = calm.copy(hourly = calm.hourly.map { it.copy(condition = WeatherCondition.FOG) })
        assertEquals(listOf("Bugün saat 20.00 civarında sis bekleniyor."), ask("Akşam saat 8'de sis var mı?", 15, foggy))
        check(15, Scenario.CLOUDY, "Akşam saat 8'de nem kaç?", "Bugün saat 20.00 için bu bilgiye ait tahmin verisi yok.")
        check(15, Scenario.CLOUDY, "Yarın öğlen nem kaç?", "Yarın öğle saatleri için bu bilgiye ait tahmin verisi yok.")
    }

    @Test fun anHourStillAheadIsNotOver() {
        check(15, Scenario.CLOUDY, "Akşam saat 8'de yağmur var mı?", "Bugün saat 20.00 civarında yağış beklenmiyor.")
        check(20, Scenario.CLOUDY, "Gece saat 11'de yağmur var mı?", "Bugün saat 23.00 civarında yağış beklenmiyor.")
        check(20, Scenario.CLOUDY, "Gece saat 2'de yağmur var mı?", "Bu gece saat 02.00 civarında yağış beklenmiyor.")
        check(20, Scenario.CLOUDY, "Gece saat 12'de hava kaç derece?",
            "Bu gece saat 00.00 civarında İstanbul'da sıcaklık 12 derece, hava bulutlu olacak.")
        check(1, Scenario.CLOUDY, "Gece saat 2'de yağmur var mı?", "Bu gece saat 02.00 civarında yağış beklenmiyor.")
        check(15, Scenario.RAINY_AFTERNOON, "Yağmur ne zaman geçecek?", "Şu an yağmur var ve yaklaşık 3 saat daha sürebilir.",
            "Orta şiddette bir yağış görünüyor.", "Gün sonuna kadar toplam yaklaşık 10 milimetre yağış bekleniyor.")
    }

    /** A part only carried over from the question before is dropped once it is over; one still ahead is kept. */
    @Test fun aFollowUpDoesNotRepeatThatThePartIsOver() {
        val now = TestClock.date(hour = 20)
        val s = snapshot(20, Scenario.RAINY_AFTERNOON)
        val talk = ConversationManager()
        val answers = WeatherAnswerEngine()
        fun say(text: String) = answers.answer(talk.interpret(text, now), s, now).sentences
        assertEquals("Sabah saatleri geride kaldı, günün kalanına bakıyorum.", say("Sabah yağmur yağdı mı?").first())
        val next = talk.interpret("Yağmur ne zaman yağacak?", now)
        assertTrue(next.dayPartInherited)
        assertTrue(answers.needsLongRange(next, s, now))
        assertEquals(
            listOf("Bugün yağış beklenmiyor.", "Bir sonraki yağmur ihtimali yarın görünüyor; yağış ihtimali yüzde 80."),
            answers.answer(next, s, now).sentences,
        )
        assertEquals("Şemsiyeye gerek yok gibi görünüyor.", say("Şemsiye gerekir mi?").first())
        say("Gece saat 11'de yağmur var mı?")
        assertEquals("Bugün saat 23.00 civarında İstanbul'da sıcaklık 18 derece, hava parçalı bulutlu olacak.", say("Peki sıcaklık?").first())
        say("Gece saat 2'de yağmur var mı?")
        assertEquals("Bu gece saat 02.00 civarında İstanbul'da sıcaklık 16 derece, hava açık olacak.", say("Peki sıcaklık?").first())
    }

    /** The rain the day's summary names has fallen already, or falls at another hour. */
    @Test fun rainAtAnotherHourIsNotPutOnTheAskedOnes() {
        check(19, Scenario.RAINY_AFTERNOON, "Bugün yağmur var mı?", "Bugün yağış beklenmiyor.")
        check(19, Scenario.RAINY_AFTERNOON, "Bugün öğlen yağmur var mı?", "Öğle saatleri geride kaldı, günün kalanına bakıyorum.",
            "Bugün yağış beklenmiyor.")
        check(9, Scenario.RAINY_AFTERNOON, "Akşam yağmur var mı?", "Bu akşam yağış beklenmiyor.")
        check(9, Scenario.RAINY_AFTERNOON, "Yarın sabah yağmur var mı?", "Yarın sabah yağış beklenmiyor.")
    }

    /** The day's strongest sun and wind are not the evening's, nor those of what is left of the day. */
    @Test fun theDaysMaximumIsNotThatOfItsParts() {
        check(15, Scenario.SUNNY, "Akşam UV kaç?", "Bu akşam UV indeksi 1, düşük seviyede.")
        check(20, Scenario.SUNNY, "Bugün öğlen UV kaç?", "Öğle saatleri geride kaldı.", "Bugünün kalanında UV indeksi 1, düşük seviyede.")
        check(9, Scenario.SUNNY, "Bugün UV kaç?", "Bugün UV indeksi 7 seviyesine çıkıyor; güneş kremi kullanmanı öneririm.")
        check(9, Scenario.SUNNY, "Yarın UV kaç?", "Yarın UV indeksi 7 seviyesine çıkıyor; güneş kremi kullanmanı öneririm.")
        check(15, Scenario.STORMY, "Gece rüzgâr nasıl?",
            "Bu gece rüzgâr saatte 25 kilometreye kadar çıkabilir, ani esintiler 35 kilometreyi bulabilir.")
        val sunny = snapshot(15, Scenario.SUNNY)
        val withoutUv = sunny.copy(hourly = sunny.hourly.map { it.copy(uvIndex = null) })
        assertEquals(
            listOf("Bugün UV indeksi 7 seviyesine çıkıyor; güneş kremi kullanmanı öneririm."), ask("Bugün UV kaç?", 15, withoutUv),
        )
    }

    /** In the afternoon the difference ahead is the evening's, not the one between morning and midday. */
    @Test fun clothesForACoolingEvening() {
        fun advice(now: Int, felt: (Int) -> Double): String {
            val s = snapshot(now, Scenario.SUNNY)
            val hourly = s.hourly.mapIndexed { i, h -> felt(i % 24).let { h.copy(temperature = it, feelsLike = it) } }
            return ClothingRecommendationEngine().recommend(s.copy(hourly = hourly), now = TestClock.date(hour = now))!!.sentences.first()
        }
        val day = { h: Int -> if (h <= 14) 8.0 + h else 22.0 - (h - 14) * 1.2 }
        assertEquals("Bugün akşama doğru hava belirgin şekilde serinleyecek.", advice(15, day))
        assertEquals("Bugün sabahla gün ortası arasında belirgin bir sıcaklık farkı var.", advice(5) { if (it <= 14) it * 1.5 else 21.0 })
        // A cold front in the morning, and a summer evening that has begun.
        assertEquals("Bugün gün içinde hava belirgin şekilde serinleyecek.", advice(6) { if (it <= 8) 22.0 else 12.0 })
        assertEquals("Bugün ilerleyen saatlerde hava belirgin şekilde serinleyecek.", advice(19) { if (it <= 19) 30.0 else 21.0 })
    }

    /** With no hours at all the day's chance is told as the day's, never as noon's. */
    @Test fun withoutHoursTheChanceIsTheDays() {
        val forecast = snapshot(15, Scenario.RAINY_AFTERNOON)
        val bare = forecast.copy(
            hourly = emptyList(), daily = forecast.daily.map { it.copy(precipitationProbability = 60) },
        )
        assertEquals(
            listOf("Öğle saatleri geride kaldı.", "Bugün yağış ihtimali yüzde 60. Saatlik ayrıntı henüz yok."),
            ask("Öğlen yağmur var mı?", 15, bare),
        )
    }

    /** The hours are the place's own: at 14.00 in Istanbul it is 20.00 in Tokyo. */
    @Test fun theClockOfThePlaceCounts() {
        val now = TestClock.date(hour = 14)
        val tokyo = MockWeatherData.istanbul.copy(name = "Tokyo", timeZoneIdentifier = "Asia/Tokyo")
        val there = MockWeatherData.snapshot(Scenario.CLOUDY, now, tokyo)
        assertEquals("Öğle saatleri geride kaldı, günün kalanına bakıyorum.", ask("Bugün öğlen yağmur var mı?", 14, there).first())
    }

    /** Of several clauses the one that asks counts: what somebody does at another time is not asked about. */
    @Test fun theTimeOfTheClauseThatAsks() {
        val parts = mapOf(
            "Yarın akşam 7'den gece 12'ye kadar yağmur var mı?" to DayPart.Span(19, 24),
            "Akşam 7 ile gece 12 arası yağmur var mı?" to DayPart.Span(19, 24),
            "Akşam 8 ile gece 11 arasında yağmur var mı?" to DayPart.Span(20, 23),
            "Akşam 10'dan sabah 7'ye kadar yağmur var mı?" to DayPart.Span(22, 31),
            "Sabah 9'da çıkıyorum, akşama kadar yağmur yağar mı?" to DayPart.Span(9, 18),
            "Saat 2'de pikniğe gideceğiz, akşama kadar yağmur yağar mı?" to DayPart.Span(14, 18),
            "Bu gece 11'de yola çıkacağız, sabaha kadar kar yağar mı?" to DayPart.Span(23, 30),
            "Akşam 10'da yola çıkıyoruz, sabaha kadar yağmur var mı?" to DayPart.Span(22, 30),
            "Yarın saat 6'da yola çıkıyoruz, sabah yağmur var mı?" to DayPart.Morning,
            "Yarın saat 8'de maç var, akşam yağmur yağar mı?" to DayPart.Evening,
            "Saat 3'te toplantım var, akşam yağmur yağacak mı?" to DayPart.Evening,
            "Akşam maç var, gece yağmur yağar mı?" to DayPart.Night,
            "Sabah şemsiye almadım, akşam yağmur var mı?" to DayPart.Evening,
            "Sabah hava çok soğuktu, akşam nasıl olacak?" to DayPart.Evening,
            "Dün gece yağmur yağdı, bugün de yağar mı?" to null,
            "Bu akşam yola çıkacağız, yarın Ankara'da hava nasıl?" to null,
            "Akşam yağmur var mı yarın?" to DayPart.Evening,
            "Sabah çıkıp akşam döneceğim, yağmur var mı?" to DayPart.Span(6, 23),
            "Sabah ve akşam yağmur var mı?" to DayPart.Span(6, 23),
            "Yarın öğlen mi akşam mı yağmur yağacak?" to DayPart.Span(11, 23),
            "Bu akşam ve gece yağmur var mı?" to DayPart.Span(18, 30),
            "Gece yağmur yağmış, bugün hava nasıl?" to null,
            "Dün gece kar yağmış, bugün de yağar mı?" to null,
            "Yağmur sabah mı yağacak akşam mı?" to DayPart.Span(6, 23),
            "Akşam hava nasıl olacak yarın?" to DayPart.Evening,
            "Sabah 8'de çıkacağım, akşam 6'da döneceğim, şemsiye lazım mı?" to DayPart.Span(8, 19),
            "Saat 10'da çıkıp akşam döneceğim, yağmur var mı?" to DayPart.Span(10, 23),
            "Sabah 8'de çıkıyorum, akşam yağmur var mı?" to DayPart.Evening,
            "Saat 8'de hava nasıl olacak akşam?" to DayPart.Hour(20),
            "Yarın akşam düğüne gidiyoruz, saat 7'de çıkacağız, yağmur var mı?" to DayPart.Hour(19),
            "Bu akşam maç var, saat 8'de evden çıkacağız, hava nasıl?" to DayPart.Hour(20),
            "Oğlum sabah okula gidiyor, saat 3'te çıkıyor, yağmur var mı?" to DayPart.Hour(15),
            "Sabah işe gidiyorum, saat 5'te yağmur var mı?" to DayPart.Hour(17),
            "Saat 8'de yağmur var mı akşam?" to DayPart.Hour(20),
        )
        for ((text, part) in parts) assertEquals(part, WeatherQueryParser().parse(text).dayPart, text)
        assertEquals(DateReference.Today, WeatherQueryParser().parse("Dün gece yağmur yağdı, bugün de yağar mı?").date)
        assertEquals(DateReference.Tomorrow, WeatherQueryParser().parse("Bu akşam yola çıkacağız, yarın Ankara'da hava nasıl?").date)
    }

    /** "Saat 8'de" in the afternoon is the evening's eight, and in the evening "sabah" is tomorrow's. */
    @Test fun theNextHourOrMorningThatIsMeant() {
        check(15, Scenario.CLOUDY, "Saat 8'de yağmur var mı?", "Bugün saat 20.00 civarında yağış beklenmiyor.")
        check(20, Scenario.CLOUDY, "Saat 8'de yağmur var mı?", "Bugün saat 20.00 civarında yağış beklenmiyor.")
        check(21, Scenario.CLOUDY, "Saat 8'de yağmur var mı?", "Yarın saat 08.00 civarında yağış beklenmiyor.")
        check(7, Scenario.CLOUDY, "Saat 8'de yağmur var mı?", "Bugün saat 08.00 civarında yağış beklenmiyor.")
        check(20, Scenario.CLOUDY, "Sabah yağmur var mı?", "Yarın sabah yağış beklenmiyor.")
        check(20, Scenario.CLOUDY, "Sabah 8'de yağmur var mı?", "Yarın saat 08.00 civarında yağış beklenmiyor.")
        for (text in listOf("Bu sabah yağmur var mı?", "Sabah yağmur yağdı mı?")) {
            assertEquals("Sabah saatleri geride kaldı, günün kalanına bakıyorum.", ask(text, 20, snapshot(20, Scenario.CLOUDY)).first(), text)
        }
        check(
            17, Scenario.CLOUDY, "Sabah yağmur var mı?",
            "Sabah saatleri geride kaldı, günün kalanına bakıyorum.", "Bugün yağış beklenmiyor.",
        )
        // What has been is asked about: not the next morning.
        for (text in listOf("Sabah kaç dereceydi?", "Sabah yağmur yağmış mı?", "Yağmur yağdı mı sabah?")) {
            assertTrue(ask(text, 20, snapshot(20, Scenario.CLOUDY)).first().startsWith("Sabah saatleri geride kaldı"), text)
        }
        assertTrue(ask("Saat 9'da kaç dereceydi?", 15, snapshot(15, Scenario.CLOUDY)).first().startsWith("Saat 09.00 geride kaldı"))
        check(20, Scenario.CLOUDY, "Dün yağmur yağdı, sabah da yağar mı?", "Yarın sabah yağış beklenmiyor.")
    }

    /** Asked in the evening, a span or a plan that begins in the morning is tomorrow's too. */
    @Test fun aPlanThatBeginsInTheMorning() {
        val evening = rainy(21, 1, 10, 16)
        for (text in listOf(
            "Sabah çıkıp akşam döneceğim, yağmur var mı?", "Sabah 9'dan sonra yağmur var mı?", "Sabah 9'dan akşam 6'ya kadar yağmur var mı?",
            "Sabah 8'de çıkacağım, akşam 6'da döneceğim, yağmur var mı?",
        )) assertEquals("Yarın saat 10.00 civarında yağmur bekleniyor, yaklaşık 7 saat sürebilir.", ask(text, 21, evening).first(), text)
        assertEquals("Bu gece saat 02.00 civarında yağmur bekleniyor, yaklaşık 2 saat sürebilir.", ask("Sabah 6'ya kadar yağmur yağar mı?", 21, rainy(21, 1, 2, 3)).first())
        assertEquals("Yarın saat 10.00 civarında yağmur bekleniyor, yaklaşık 7 saat sürebilir.", ask("Bu sabahtan beri yağıyor, akşama kadar yağmur var mı?", 21, evening).first())
        val umbrella = "Evet, şemsiye almanı öneririm."
        assertEquals(umbrella, ask("Sabah 8'de çıkacağım, akşam 6'da döneceğim, şemsiye lazım mı?", 7, rainy(7, 0, 17, 19)).first())
        val talk = ConversationManager()
        val now = TestClock.date(hour = 21)
        talk.interpret("Sabah 9'dan sonra yağmur var mı?", now)
        assertEquals(umbrella, WeatherAnswerEngine().answer(talk.interpret("Peki şemsiye lazım mı?", now), evening, now).sentences.first())
    }

    /** A day that is mostly wet is not called sunny, a cloudy one that clears up is told, and a night has no sun. */
    @Test fun theSkyOfAChangingDay() {
        val sunny = snapshot(9, Scenario.SUNNY)
        val wet = sunny.copy(hourly = sunny.hourly.mapIndexed { i, h ->
            if (i % 24 in 10..17) h.copy(condition = WeatherCondition.RAIN, precipitationProbability = 80, precipitationMm = 1.0) else h
        })
        assertEquals("Bugün hava çoğunlukla yağışlı görünüyor.", ask("Bugün hava güneşli mi?", 9, wet).first())
        val cloudy = snapshot(9, Scenario.CLOUDY)
        val clearing = cloudy.copy(hourly = cloudy.hourly.mapIndexed { i, h ->
            if (i % 24 in 15..17) h.copy(condition = WeatherCondition.CLEAR) else h
        })
        assertEquals(
            listOf("Bugün hava bulutlu görünüyor.", "Saat 15.00 civarında hava açılacak gibi görünüyor.", "Yağış beklenmiyor."),
            ask("Bugün hava açılacak mı?", 9, clearing),
        )
        val ten = snapshot(10, Scenario.CLOUDY)
        val sunnyNow = ten.copy(
            current = ten.current.copy(condition = WeatherCondition.CLEAR),
            hourly = ten.hourly.mapIndexed { i, h -> if (i % 24 in 15..17) h.copy(condition = WeatherCondition.CLEAR) else h },
        )
        assertEquals(listOf("Bugün hava bulutlu görünüyor.", "Yağış beklenmiyor."), ask("Bugün hava güneşli mi?", 10, sunnyNow))
        val evening = snapshot(20, Scenario.SUNNY)
        val summer = evening.copy(daily = evening.daily.map { it.copy(sunrise = it.date.plusSeconds(4 * 3600L + 45 * 60)) })
        assertEquals("Bu gece hava açık görünüyor.", ask("Bu gece hava açık mı?", 20, summer).first())
    }

    /** "Ne zaman duracak?" and "Ne zaman başlayacak?" look past the part asked before when it has no answer to them. */
    @Test fun theTimeOfTheRainIsNotLimitedToThePartAskedBefore() {
        fun follow(hour: Int, s: WeatherSnapshot, vararg texts: String): String {
            val talk = ConversationManager()
            val now = TestClock.date(hour = hour)
            return texts.map { WeatherAnswerEngine().answer(talk.interpret(it, now), s, now).sentences }.last().first()
        }
        val falling = rainy(14, 0, 13, 16).let { it.copy(current = it.current.copy(condition = WeatherCondition.RAIN)) }
        assertEquals(
            "Şu an yağmur var ve yaklaşık 3 saat daha sürebilir.",
            follow(14, falling, "Akşam yağmur var mı?", "Yağmur ne zaman duracak?"),
        )
        assertEquals(
            "Bugün saat 14.00 civarında yağmur bekleniyor, yaklaşık 3 saat sürebilir.",
            follow(10, rainy(10, 0, 14, 16), "Akşam yağmur var mı?", "Yağmur ne zaman başlayacak?"),
        )
        assertEquals(
            "Bu akşam saat 19.00 civarında yağmur bekleniyor, yaklaşık 2 saat sürebilir.",
            follow(10, rainy(10, 0, 19, 20), "Akşam yağmur var mı?", "Yağmur ne zaman başlayacak?"),
        )
    }
}
