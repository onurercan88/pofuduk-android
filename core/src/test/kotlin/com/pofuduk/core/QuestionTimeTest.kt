package com.pofuduk.core

import com.pofuduk.core.conversation.ConversationManager
import com.pofuduk.core.conversation.DateReference
import com.pofuduk.core.conversation.DayBound
import com.pofuduk.core.conversation.DayPart
import com.pofuduk.core.conversation.LaterTime
import com.pofuduk.core.conversation.QuestionWords
import com.pofuduk.core.conversation.WeatherAnswerEngine
import com.pofuduk.core.conversation.WeatherQueryParser
import com.pofuduk.core.conversation.WeatherTopic
import com.pofuduk.core.datetime.ForecastDateResolver
import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.datetime.TurkishGrammar
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.mock.MockWeatherData.Scenario
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.util.foundationWeekday
import com.pofuduk.core.util.hour
import com.pofuduk.core.util.localDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The hours and the days a question asks about, however they are said, and how they are answered. */
class QuestionTimeTest {
    private val zone = MockWeatherData.istanbul.timeZone

    private fun parsed(text: String) = WeatherQueryParser().parse(text)

    private fun snapshot(hour: Int, scenario: Scenario = Scenario.CLOUDY): WeatherSnapshot =
        MockWeatherData.snapshot(scenario, TestClock.date(hour = hour)).copy(source = WeatherDataSource.OPEN_METEO)

    /** Sets the condition of the hours counted from today's midnight; rain and snow are likely, 1 mm an hour. */
    private fun WeatherSnapshot.with(condition: WeatherCondition, vararg hours: IntRange): WeatherSnapshot {
        val start = TestClock.date(hour = 0)
        return copy(hourly = hourly.map { h ->
            val hour = ((h.time.epochSecond - start.epochSecond) / 3600).toInt()
            when {
                hours.none { hour in it } -> h
                !condition.isPrecipitation -> h.copy(condition = condition)
                else -> h.copy(condition = condition, precipitationProbability = 80, precipitationMm = 1.0)
            }
        })
    }

    private fun WeatherSnapshot.now(condition: WeatherCondition) = copy(current = current.copy(condition = condition))

    /** The answer to the last of the questions. */
    private fun ask(hour: Int, snapshot: WeatherSnapshot, vararg texts: String, minute: Int = 0): List<String> {
        val now = TestClock.date(hour = hour, minute = minute)
        val talk = ConversationManager()
        return texts.map { WeatherAnswerEngine().answer(talk.interpret(it, now), snapshot, now).sentences }.last()
    }

    // What is asked

    @Test fun theHoursHoweverTheyAreSaid() {
        val parts = mapOf(
            "saat 4 ten 8 e kadar dışarıdayız şemsiye lazım mı" to DayPart.Span(16, 20),
            "8'den 11'e kadar yağmur yağar mı?" to DayPart.Span(8, 11),
            "Yarın 9-18 arası yağmur var mı?" to DayPart.Span(9, 18),
            "22.00 ile 06.00 arası yolda olacağım, yağmur var mı?" to DayPart.Span(22, 30),
            "5'te işten çıkacağım, yağmur var mı?" to DayPart.Hour(17),
            "Yarın 7'de yağmur var mı?" to DayPart.Hour(7),
            "Akşam 7 veya 8 gibi yağmur var mı?" to DayPart.Span(19, 21),
            "Akşam 7-8 gibi yağmur var mı?" to DayPart.Span(19, 21),
            "Akşam 7 ya da 8'de yağmur var mı?" to DayPart.Span(19, 21),
            "Akşam üstü 4'te yağmur var mı?" to DayPart.Hour(16),
            "Yarın ikindi yağmur var mı?" to DayPart.Afternoon,
            "Sabah olmadan yağar mı?" to DayPart.Span(0, 6),
            "Öğleden sonraya kadar yağmur yağar mı?" to DayPart.Span(0, 12),
            "10-15 dakikaya çıkıyorum, şemsiye alayım mı?" to null,
            "Yarın 10 veya 15 derece olur mu?" to null,
            "Yarın sıcaklık 10-15 derece arasında mı olacak?" to null,
            "Yarın 9'dan 5'e çalışıyorum, yağmur var mı?" to DayPart.Span(9, 17),
            "Akşamüstü yağmur var mı?" to DayPart.Span(16, 19),
            "Akşam üzeri 5'te yağmur var mı?" to DayPart.Hour(17),
            "İkindiden sonra yağmur var mı?" to DayPart.Span(16, 24),
            "Akşamüstüne kadar yağmur var mı?" to DayPart.Span(0, 17),
            "Gece yarısı yağmur var mı?" to DayPart.Span(23, 26),
            "Yarın sabahın 3'ünde yola çıkacağım, yağmur var mı?" to DayPart.Hour(3),
            "Yarın hava 10'a kadar çıkar mı?" to null,
            "Yarın hava 5'ten 10'a çıkar mı?" to null,
            "Sabah 8.20'de evden çıkacağım, yağmur var mı?" to DayPart.Hour(8),
            "Yarın 14.20'de uçağım var, hava nasıl?" to DayPart.Hour(14),
            "Sıcaklık 12.50 derece mi?" to null,
        )
        for ((text, part) in parts) assertEquals(part, parsed(text).dayPart, text)
    }

    /** What people do or did at another time is not asked about; what begins and ends is asked about as a whole. */
    @Test fun theClauseThatAsks() {
        val parts = mapOf(
            "sabah 8de çıkıcam akşam 6da dönücem şemsiye lazım mı" to DayPart.Span(8, 19),
            "Akşam 6'da maç var, saat 8'de biter, yağmur yağar mı?" to DayPart.Span(18, 21),
            "Akşam 7'de maç başlıyor, saat 9'da yağmur yağar mı?" to DayPart.Hour(21),
            "Akşam ne giyeyim, sabah çok üşüdüm" to DayPart.Evening,
            "Sabah hava soğukmuş, akşam nasıl olacak?" to DayPart.Evening,
            "Sabah yağmur yağar mı, dün çok ıslandım" to DayPart.Morning,
            "Yağmur ne zaman biter?" to null,
            "Sabah ne giyeyim, bugün çok üşüdüm" to DayPart.Morning,
            // One sets out now, or for what comes at the first hour.
            "Şimdi çıkıyorum, 13'te dönerim, şemsiye alayım mı?" to DayPart.Span(0, 14),
            "Akşam 8'de maç var, 6'da çıkacağım, yağmur var mı?" to DayPart.Span(18, 21),
            "Akşam 7'de düğün var, 5'te hazır olmamız lazım, yağmur var mı?" to DayPart.Span(17, 20),
            "Yarın 8'de okula bırakıp 15'te alacağım, şemsiye lazım mı?" to DayPart.Span(8, 16),
            "Akşam dışarı çıkıp gece yarısı eve döneceğim, yağmur var mı?" to DayPart.Span(18, 24),
        )
        for ((text, part) in parts) assertEquals(part, parsed(text).dayPart, text)
    }

    @Test fun theDayOfTheClauseThatAsks() {
        val times = listOf(
            Triple("Akşam 7'de maçım var yarın, yağmur yağar mı?", DateReference.Tomorrow, DayPart.Hour(19)),
            Triple("Yarın uçağım var, bu akşam yağar mı?", DateReference.Today, DayPart.Evening),
            Triple("Cuma pikniğe gideceğiz, yarın hava nasıl?", DateReference.Tomorrow, null),
            Triple("Bugün hava güzeldi, Cuma nasıl olacak?", DateReference.Weekday(6), null),
            Triple("Bu akşam yola çıkıyorum, yarın sabah hava nasıl?", DateReference.Tomorrow, DayPart.Morning),
            // Through one night: counted from today.
            Triple("Bu akşam 8'de çıkıyorum, yarın sabah 6'da döneceğim, yağmur var mı?", DateReference.Today, DayPart.Span(20, 31)),
            Triple("Bu akşam ya da yarın sabah yağar mı?", DateReference.Today, DayPart.Span(18, 33)),
            Triple("Yarına kadar yağar mı?", DateReference.Today, DayPart.Span(0, 30)),
            Triple("Yarın akşam yola çıkıyorum, sabaha kadar yağmur yağar mı?", DateReference.Tomorrow, DayPart.Span(18, 30)),
            Triple("Yarın gece kar yağar mı, sabaha kadar sürer mi?", DateReference.Tomorrow, DayPart.Night),
            Triple("Yarın akşama kadar yağar mı?", DateReference.Today, DayPart.Span(0, 42)),
            Triple("Yarın akşama kadar tarladayım, yağar mı?", DateReference.Tomorrow, DayPart.Span(0, 18)),
            Triple("Bu akşam ve yarın öğlen yağar mı?", DateReference.Today, DayPart.Span(18, 39)),
            Triple("Yarın akşam ve cuma sabah yağar mı?", DateReference.Tomorrow, DayPart.Span(18, 33)),
            Triple("Cuma sabah 9'dan cumartesi akşam 6'ya kadar yağar mı?", DateReference.Weekday(6), DayPart.Span(9, 42)),
            // What it is compared with is not the day asked about.
            Triple("Bugün gibi mi olacak yarın hava?", DateReference.Tomorrow, null),
            Triple("Yarın bugünden sıcak mı olacak?", DateReference.Tomorrow, null),
        )
        for ((text, date, part) in times) {
            assertEquals(date, parsed(text).date, text)
            assertEquals(part, parsed(text).dayPart, text)
        }
    }

    @Test fun severalDays() {
        val friday = DayBound(DateReference.Weekday(6))
        val sunday = DayBound(DateReference.Weekday(1))
        val dates = mapOf(
            "Cumaya kadar yağmur var mı?" to DateReference.Days(null, friday),
            "Cuma akşamına kadar yağar mı?" to DateReference.Days(null, friday),
            "Cumadan önce yağar mı?" to DateReference.Days(null, DayBound(DateReference.Weekday(6), isIncluded = false)),
            "Hafta sonuna kadar yağmur var mı?" to DateReference.Days(null, DayBound(DateReference.Weekend, isIncluded = false)),
            "Perşembeden sonra kar var mı?" to DateReference.Days(DayBound(DateReference.Weekday(5), isIncluded = false), null),
            "Yarından itibaren yağmur var mı?" to DateReference.Days(DayBound(DateReference.Tomorrow), null),
            "Cumadan pazara kadar yağar mı?" to DateReference.Days(friday, sunday),
            "Cuma ile pazar arası hava nasıl?" to DateReference.Days(friday, sunday),
            "Cuma gidiyorum, pazar dönüyorum, hava nasıl?" to DateReference.Days(friday, sunday),
            "Cuma gidip pazar döneceğim, hava nasıl?" to DateReference.Days(friday, sunday),
            "Pazartesiden beri yağıyor, yarın da yağar mı?" to DateReference.Tomorrow,
            "Haftaya cuma hava nasıl?" to DateReference.WeekdayNextWeek(6),
            "Gelecek hafta cuma hava nasıl?" to DateReference.WeekdayNextWeek(6),
            "Haftaya bugün hava nasıl?" to DateReference.InDays(7),
            "Haftaya cumaya kadar yağmur var mı?" to DateReference.Days(null, DayBound(DateReference.WeekdayNextWeek(6))),
            "Cuma akşam 10'dan pazar sabah 10'a kadar yağar mı?" to DateReference.Days(friday, sunday),
            "Cumadan pazara hava nasıl?" to DateReference.Days(friday, sunday),
            "Bu öğleden sonra yağar mı?" to DateReference.Today,
            "İki gün sonra hava nasıl?" to DateReference.InDays(2),
            "Bir hafta sonra hava nasıl?" to DateReference.InDays(7),
            "On beş gün sonra hava nasıl?" to DateReference.InDays(15),
        )
        for ((text, date) in dates) assertEquals(date, parsed(text).date, text)
    }

    /** Two days are told one after the other, more of them together. */
    @Test fun daysToChooseFrom() {
        val friday = DateReference.Weekday(6)
        val saturday = DateReference.Weekday(7)
        val sunday = DateReference.Weekday(1)
        val days = listOf(
            Triple("Bugün ve yarın yağmur var mı?", DateReference.Both(DateReference.Today, DateReference.Tomorrow), null),
            Triple("Cumartesi pazar yağmur var mı?", DateReference.Both(saturday, sunday), null),
            Triple("Cuma mı pazar mı yağacak?", DateReference.Both(friday, sunday), null),
            Triple("Yarın mı hafta sonu mu yağacak?", DateReference.Both(DateReference.Tomorrow, DateReference.Weekend), null),
            Triple("Cuma mı cumartesi mi pazar mı yağacak?", DateReference.Days(DayBound(friday), DayBound(sunday)), null),
            Triple("Yarın, cuma ve cumartesi yağmur var mı?", DateReference.Days(DayBound(DateReference.Tomorrow), DayBound(saturday)), null),
            Triple(
                "Haftaya cuma ve cumartesi yağmur var mı?",
                DateReference.Both(DateReference.WeekdayNextWeek(6), DateReference.WeekdayNextWeek(7)), null,
            ),
            // The time is that of both days, or of neither.
            Triple("Cuma ve cumartesi akşamı yağmur var mı?", DateReference.Both(friday, saturday), DayPart.Evening),
            Triple("Bu akşam mı yarın akşam mı yağar?", DateReference.Both(DateReference.Today, DateReference.Tomorrow), DayPart.Evening),
            Triple("Akşam cuma mı cumartesi mi yağar?", DateReference.Both(friday, saturday), DayPart.Evening),
            Triple("Bu akşam ve yarın yağmur var mı?", DateReference.Both(DateReference.Today, DateReference.Tomorrow), null),
            Triple("Cuma sabah mı cumartesi akşam mı yağar?", DateReference.Both(friday, saturday), null),
        )
        for ((text, date, part) in days) {
            assertEquals(date, parsed(text).date, text)
            assertEquals(part, parsed(text).dayPart, text)
        }
    }

    /** Days by their numbers; "18.10'da" is ten past six in the evening. */
    @Test fun writtenDates() {
        fun day(day: Int, month: Int? = 11) = DateReference.CalendarDay(month, day)
        fun days(from: Int, to: Int, month: Int? = 11) = DateReference.Days(DayBound(day(from, month)), DayBound(day(to, month)))
        val dates = mapOf(
            "13-15 Kasım arasında yağmur var mı?" to days(13, 15),
            "13 Kasım - 15 Kasım hava nasıl?" to days(13, 15),
            "15 Kasım'dan 18 Kasım'a kadar yağmur var mı?" to days(15, 18),
            "Ayın 13'ünden 15'ine kadar yağmur var mı?" to days(13, 15, null),
            "13'ü ile 15'i arası yağmur var mı?" to days(13, 15, null),
            "Ayın 15'ine kadar yağmur var mı?" to DateReference.Days(null, DayBound(day(15, null))),
            "13 ve 15 Kasım yağmur var mı?" to DateReference.Both(day(13), day(15)),
            "13.11'de yağmur var mı?" to day(13),
            "14/11 yağmur var mı?" to day(14),
            "5.11.2026'da hava nasıldı?" to day(5),
            "18.10'da trenim var, yağmur var mı?" to null,
            "Saat 13.11'de yağmur var mı?" to null,
        )
        for ((text, date) in dates) assertEquals(date, parsed(text).date, text)
        assertEquals(DayPart.Hour(18), parsed("18.10'da trenim var, yağmur var mı?").dayPart)
        assertEquals(null, parsed("Bu ayın 14'ünde düğün var, yağmur var mı?").dayPart)
    }

    /** The weather of a week is the long-range report's; a question about its rain is about its days. */
    @Test fun theWeek() {
        fun until(day: DateReference) = DateReference.Days(null, DayBound(day))
        val nextWeek = DateReference.Days(DayBound(DateReference.WeekdayNextWeek(2)), DayBound(DateReference.WeekdayNextWeek(1)))
        val questions = listOf(
            Triple("Bu hafta yağmur var mı?", WeatherTopic.RAIN, until(DateReference.Weekday(1))),
            Triple("Hafta içi yağmur var mı?", WeatherTopic.RAIN, until(DateReference.Weekday(6))),
            Triple("Gelecek hafta yağmur var mı?", WeatherTopic.RAIN, nextWeek),
            Triple("Haftaya şemsiye lazım mı?", WeatherTopic.UMBRELLA, nextWeek),
            Triple("Haftaya kadar yağmur var mı?", WeatherTopic.RAIN, until(DateReference.InDays(7))),
            Triple("Önümüzdeki 3 gün yağmur var mı?", WeatherTopic.RAIN, until(DateReference.InDays(3))),
            Triple("Bu hafta hangi gün yağmur yağacak?", WeatherTopic.RAIN_TIMING, until(DateReference.Weekday(1))),
            Triple("Bu hafta kar var mı?", WeatherTopic.SNOW, null),
            Triple("Bu hafta hava nasıl?", WeatherTopic.LONG_RANGE, null),
            Triple("10 günlük hava durumu", WeatherTopic.LONG_RANGE, null),
        )
        for ((text, topic, date) in questions) {
            assertEquals(topic, parsed(text).topic, text)
            assertEquals(date, parsed(text).date, text)
        }
    }

    @Test fun theDaysOnTheCalendar() {
        fun days(date: DateReference, on: Int): List<Int> {
            val now = LocalDateTime.of(2026, 11, on, 15, 0).atZone(zone).toInstant()
            return ForecastDateResolver().days(date, now, zone).map { it.localDate(zone).dayOfMonth }
        }
        val friday = DayBound(DateReference.Weekday(6))
        // The 11th is a Wednesday, the 13th a Friday, the 15th a Sunday.
        assertEquals(listOf(20), days(DateReference.WeekdayNextWeek(6), on = 11))
        assertEquals(listOf(20), days(DateReference.WeekdayNextWeek(6), on = 15))
        assertEquals(listOf(22), days(DateReference.WeekdayNextWeek(1), on = 11))
        assertEquals(listOf(11, 12, 13), days(DateReference.Days(null, friday), on = 11))
        assertEquals((13..20).toList(), days(DateReference.Days(null, friday), on = 13))
        assertEquals(listOf(11, 12), days(DateReference.Days(null, DayBound(DateReference.Weekday(6), isIncluded = false)), on = 11))
        assertEquals((13..17).toList(), days(DateReference.Days(friday, DayBound(DateReference.Weekday(3))), on = 11))
        assertEquals(13, days(DateReference.Days(DayBound(DateReference.Weekday(5), isIncluded = false), null), on = 11).first())
        // "Perşembeden önce" said on a Wednesday leaves only that day.
        assertEquals(listOf(11), days(DateReference.Days(null, DayBound(DateReference.Weekday(5), isIncluded = false)), on = 11))
        assertEquals(listOf(13, 15), days(DateReference.Both(DateReference.Weekday(6), DateReference.Weekday(1)), on = 11))
        assertEquals(listOf(21, 22), days(DateReference.Both(DateReference.Weekday(7), DateReference.Weekday(1)), on = 15))
        assertEquals(listOf(14, 15), days(DateReference.Both(DateReference.Tomorrow, DateReference.Weekend), on = 13))
        fun dates(from: Int, to: Int) =
            DateReference.Days(DayBound(DateReference.CalendarDay(11, from)), DayBound(DateReference.CalendarDay(11, to)))
        assertEquals(listOf(14, 15), days(dates(13, 15), on = 14))
        assertEquals(emptyList(), days(dates(1, 5), on = 11))
    }

    @Test fun placesAndThingsThatLookLikeThePast() {
        for (word in listOf("altin", "kalamis", "artemis", "almus", "oltu", "nobeti")) assertFalse(QuestionWords(word).isPast(0), word)
        for (word in listOf("yagdi", "yagmis", "islandik", "usudum", "soguktu", "yagiyordu")) assertTrue(QuestionWords(word).isPast(0), word)
    }

    // How it is answered

    /** The clock shows the hour twice a day, and a part of the day that is over comes again tomorrow. */
    @Test fun theNextTimeIsMeant() {
        val answers = listOf(
            Triple(20, "Saat 5'te çıkacağım, yağmur yağar mı?", "Yarın saat 17.00 civarında yağış beklenmiyor."),
            Triple(22, "Saat 2'de yola çıkacağım, yağmur var mı?", "Bu gece saat 02.00 civarında yağış beklenmiyor."),
            Triple(22, "Saat 6'da yağmur var mı?", "Yarın saat 06.00 civarında yağış beklenmiyor."),
            Triple(11, "Saat 8'e kadar yağmur var mı?", "Bugün saat 20.00'ye kadar yağış beklenmiyor."),
            Triple(21, "Saat 2'ye kadar yağmur var mı?", "Bu gece saat 02.00'ye kadar yağış beklenmiyor."),
            Triple(15, "Sabah uçağım var, yağmur yağacak mı?", "Yarın sabah yağış beklenmiyor."),
            Triple(20, "Öğlen yağmur var mı?", "Yarın öğle saatlerinde yağış beklenmiyor."),
            Triple(20, "Sabaha kadar yağmur yağar mı?", "Sabaha kadar yağış beklenmiyor."),
            Triple(12, "Sabah 8'de çıkacağım, akşam 6'da döneceğim, yağmur var mı?", "Yarın saat 08.00 ile 19.00 arasında yağış beklenmiyor."),
            Triple(20, "Gece yarısından sonra yağmur var mı?", "Bu gece yarısından sonra yağış beklenmiyor."),
            Triple(20, "Gece yarısı çıkacağım, sabah 8'de döneceğim, yağmur var mı?", "Bu gece saat 00.00 ile yarın saat 09.00 arasında yağış beklenmiyor."),
            Triple(22, "Saat 2'de yola çıkacağız, akşama kadar yağmur yağar mı?", "Yarın saat 14.00 ile 18.00 arasında yağış beklenmiyor."),
            Triple(20, "Saat 10'da çıkıyorum, sabaha kadar yağmur yağar mı?", "Bu gece saat 22.00 ile 06.00 arasında yağış beklenmiyor."),
        )
        for ((hour, text, answer) in answers) assertEquals(answer, ask(hour, snapshot(hour), text).first(), "$hour $text")
    }

    /** The clock at ten past: what was meant is still to come, goes on, or is over. */
    @Test fun whatIsStillToCome() {
        val answers = listOf(
            Triple(8, "8 buçukta okula gidiyoruz, yağmur var mı?", "Bugün saat 08.00 civarında yağış beklenmiyor."),
            Triple(18, "Akşama kadar yağmur yağar mı?", "Bu akşam yağış beklenmiyor."),
            Triple(21, "Akşama kadar yağmur yağar mı?", "Yarın akşama kadar yağış beklenmiyor."),
            Triple(20, "9'dan 5'e kadar çalışıyorum, yağmur var mı?", "Yarın saat 09.00 ile 17.00 arasında yağış beklenmiyor."),
            Triple(14, "3 saat sonra yağmur var mı?", "Bugün saat 17.00 civarında yağış beklenmiyor."),
            Triple(14, "Bir buçuk saat sonra yağmur var mı?", "Bugün saat 15.00 civarında yağış beklenmiyor."),
            Triple(23, "3 saat sonra yağmur var mı?", "Bu gece saat 02.00 civarında yağış beklenmiyor."),
            Triple(22, "10 saat sonra yağmur var mı?", "Yarın saat 08.00 civarında yağış beklenmiyor."),
            // Past midnight "yarın" may be either day.
            Triple(0, "Yarın 7'de okul var, yağmur var mı?", "Pazar saat 07.00 civarında yağış beklenmiyor."),
        )
        for ((hour, text, answer) in answers) assertEquals(answer, ask(hour, snapshot(hour), text, minute = 10).first(), "$hour $text")
    }

    /** The clothes and the "ne zaman" answers call the next day what the others do. */
    @Test fun pastMidnightEveryAnswerNamesTheNextDay() {
        for (hour in listOf(0, 5, 6, 15)) {
            val day = if (hour < 6) "Pazar" else "Yarın"
            val s = snapshot(hour).with(WeatherCondition.THUNDERSTORM, 38..40)
            val clothes = ask(hour, s, "Yarın ne giysem?", minute = 10).joinToString(" ")
            assertTrue(clothes.startsWith("$day "), "$hour $clothes")
            assertEquals(hour >= 6, clothes.contains("yarın", ignoreCase = true), "$hour $clothes")
            val showers = snapshot(hour).with(WeatherCondition.RAIN, 33..33, 36..36, 39..39, 42..42)
            val umbrella = ask(hour, showers, "Yarın ne giysem?", minute = 10).joinToString(" ")
            assertTrue("ilki ${if (hour < 6) day else "yarın"} saat 09.00" in umbrella, "$hour $umbrella")
            val inside = if (hour < 6) "Pazar günü" else "yarın"
            assertEquals(
                "İlk gök gürültülü sağanak ihtimali $inside görünüyor; yağış ihtimali yüzde 80.",
                ask(hour, s, "Ne zaman gök gürler?", minute = 10).first(), "$hour",
            )
        }
    }

    /** An hour the night going on has passed is the next day's, and so is the same hour a day later. */
    @Test fun pastMidnightTheHoursOfTheNextNight() {
        val answers = listOf(
            Triple(1, "Gece 12'de yağmur var mı?", "Pazar saat 00.00 civarında yağış beklenmiyor."),
            Triple(3, "Bu gece saat 2'de yağmur var mı?", "Pazar saat 02.00 civarında yağış beklenmiyor."),
            Triple(1, "Gece 2'de yağmur var mı?", "Bu gece saat 02.00 civarında yağış beklenmiyor."),
            Triple(3, "24 saat sonra yağmur var mı?", "Pazar saat 03.00 civarında yağmur bekleniyor."),
            Triple(5, "20 saat sonra yağmur var mı?", "Pazar saat 01.00 civarında yağış beklenmiyor."),
            Triple(3, "20 saat sonra yağmur var mı?", "Bugün saat 23.00 civarında yağış beklenmiyor."),
            Triple(22, "4 saat sonra yağmur var mı?", "Bu gece saat 02.00 civarında yağış beklenmiyor."),
            Triple(15, "24 saat sonra yağmur var mı?", "Yarın saat 15.00 civarında yağış beklenmiyor."),
        )
        for ((hour, text, answer) in answers) {
            assertEquals(answer, ask(hour, snapshot(hour).with(WeatherCondition.RAIN, 27..27), text, minute = 10).first(), "$hour $text")
        }
    }

    /** Snow falls on Monday from midnight to six, 48 to 53 hours after Saturday began. */
    @Test fun moreThanADayFromNow() {
        val answers = listOf(
            Triple(3, "48 saat sonra kar var mı?", "Pazartesi saat 03.00 civarında kar bekleniyor."),
            Triple(15, "36 saat sonra kar var mı?", "Pazartesi saat 03.00 civarında kar bekleniyor."),
            Triple(15, "30 saat sonra yağmur var mı?", "Yarın saat 21.00 civarında yağış beklenmiyor."),
        )
        for ((hour, text, answer) in answers) {
            assertEquals(answer, ask(hour, snapshot(hour).with(WeatherCondition.SNOW, 48..53), text, minute = 10).first(), "$hour $text")
        }
        assertEquals("Pazar saat 08.00 civarında yağış beklenmiyor.",
            ask(2, snapshot(2).with(WeatherCondition.RAIN, 26..26), "24 saat sonra yağmur var mı?", "Peki 30 saat sonra?", minute = 10).first())
    }

    /** "Önümüzdeki 12 saat" goes on past midnight, and no answer is given for hours after it. */
    @Test fun theHoursToCome() {
        val answers = listOf(
            Triple(22, "Önümüzdeki 12 saatte yağmur var mı?", "Bu gece saat 03.00 civarında yağmur bekleniyor."),
            Triple(22, "12 saat içinde yağmur yağar mı?", "Bu gece saat 03.00 civarında yağmur bekleniyor."),
            Triple(22, "3 saat içinde yağmur yağar mı?", "Önümüzdeki 3 saatte yağış beklenmiyor."),
            Triple(1, "Önümüzdeki 24 saatte yağmur var mı?", "Önümüzdeki 24 saatte yağış beklenmiyor."),
            Triple(4, "24 saat içinde yağmur yağar mı?", "Pazar saat 03.00 civarında yağmur bekleniyor."),
            Triple(15, "Yarım saat içinde yağmur başlar mı?", "Bugün saat 16.00'ya kadar yağış beklenmiyor."),
        )
        for ((hour, text, answer) in answers) {
            assertEquals(answer, ask(hour, snapshot(hour).with(WeatherCondition.RAIN, 27..27), text, minute = 10).first(), "$hour $text")
        }
        for (text in listOf("Peki yarım saat sonra?", "Peki bir buçuk saat sonra?", "Peki 20 dakika sonra?", "Peki 3 saat içinde?", "Peki önümüzdeki 3 saatte?")) {
            assertTrue(ask(10, snapshot(10), "Yağmur var mı?", text)[0].endsWith("yağış beklenmiyor."), text)
        }
        val clothes = ask(10, snapshot(10), "Önümüzdeki 12 saat ne giysem?", minute = 10)[0]
        assertTrue(clothes.startsWith("Önümüzdeki 12 saat için "), clothes)
        val parser = WeatherQueryParser()
        assertEquals(DateReference.Days(null, DayBound(DateReference.InDays(2))), parser.parse("Önümüzdeki 48 saat yağmur var mı?").date)
        assertEquals(DayPart.Span(0, 24), parser.parse("Önümüzdeki 24 saatte yağmur var mı?").dayPart)
        // What is over, and what one does within the hour, is not asked about.
        for (text in listOf("Son 24 saat içinde yağmur yağdı mı?", "1 saat içinde çıkacağım, yağmur var mı?")) {
            assertEquals(null, parser.parse(text).dayPart, text)
        }
    }

    /** Whose hours they are, and how many, in the many ways people say it. */
    @Test fun theHoursFromNowHoweverTheyAreSaid() {
        fun parsed(text: String) = WeatherQueryParser().parse(text)
        val leaving = listOf(
            "2 saat içinde çıkmam lazım, şemsiye alayım mı?",
            "2 saat içinde çıkmalıyım, şemsiye alayım mı?",
            "1 saat içinde çıkmak zorundayım, şemsiye lazım mı?",
            "Kızım 1 saat içinde okula gidecek, şemsiye alsın mı?",
            "Önümüzdeki 1 saat içinde çıkacağım, yağmur var mı?",
            "9999 saat 15 dakika içinde yağmur yağar mı?",
        )
        for (text in leaving) assertEquals(null, parsed(text).dayPart, text)
        val ahead = listOf(
            "3 saat içinde yağmur gelecek mi?",
            "Gelecek 3 saat içinde yağmur var mı?",
            "3 saat boyunca yürüyeceğim, yağmur yağar mı?",
            "Önümüzdeki 24 saatte yağmur saat kaçta başlar?",
            "Peki 12 saat?",
        )
        for (text in ahead) assertEquals(DayPart.Span(0, 24), parsed(text).dayPart, text)
        val minutes = listOf(
            "Misafir gelecek 2 saat sonra, yağmur yağar mı?" to 120,
            "3 saat sonra maç var, 2 saat boyunca yağmur yağar mı?" to 180,
            "Bir saat on beş dakika sonra yağmur yağar mı?" to 75,
            "Önümüzdeki 1 saat 15 dakika içinde yağmur yağar mı?" to 75,
            "Yetmiş iki saat sonra hava nasıl?" to 4320,
            "Yüz yirmi saat sonra hava nasıl?" to 7200,
            "İki yüz saat sonra hava nasıl?" to 12000,
            "Elli beş dakika içinde yağmur yağar mı?" to 55,
            "300 saat sonra hava nasıl?" to 18000,
        )
        for ((text, count) in minutes) assertEquals(LaterTime.FromNow(count), parsed(text).later, text)
        // The days are asked about, not the three hours.
        assertEquals(DateReference.Days(DayBound(DateReference.WeekdayNextWeek(2)), DayBound(DateReference.WeekdayNextWeek(1))),
            parsed("Önümüzdeki hafta 3 saatlik bir yürüyüş var, hava nasıl olur?").date)
        assertEquals(DateReference.Days(null, DayBound(DateReference.InDays(3))), parsed("Yetmiş iki saat içinde yağmur yağar mı?").date)
        assertEquals(null, parsed("30 saat boyunca yağmur yağdı, ne zaman diner?").date)
        // No forecast has the humidity of the hours to come.
        assertTrue("şu an nem" in ask(10, snapshot(10), "Önümüzdeki 12 saatte nem kaç?")[0])
    }

    /** The day of the question before is kept, but "3 saat sonra" always counts from now. */
    @Test fun aFollowUpAfterTheHoursFromNow() {
        val answers = listOf(
            Triple(22, listOf("36 saat sonra yağmur var mı?", "Peki öğlen?"), "Pazartesi öğle saatlerinde yağış beklenmiyor."),
            Triple(15, listOf("36 saat sonra yağmur var mı?", "Peki sabah?"), "Pazartesi sabah yağış beklenmiyor."),
            Triple(10, listOf("48 saat sonra yağmur var mı?", "Peki 3 saat sonra?"), "Bugün saat 13.00 civarında yağış beklenmiyor."),
            Triple(10, listOf("48 saat sonra yağmur var mı?", "Peki 3 saat içinde?"), "Önümüzdeki 3 saatte yağış beklenmiyor."),
            Triple(3, listOf("Önümüzdeki 24 saatte yağmur var mı?", "Peki gece?"), "Cumartesi gecesi yağmur bekleniyor."),
            Triple(3, listOf("23 saat sonra yağmur var mı?", "Peki gece?"), "Cumartesi gecesi yağmur bekleniyor."),
            Triple(15, listOf("Önümüzdeki 24 saatte yağmur var mı?", "Peki sabah?"), "Yarın sabah yağış beklenmiyor."),
            Triple(15, listOf("Önümüzdeki 24 saatte yağmur var mı?", "Peki akşam?"), "Bu akşam yağış beklenmiyor."),
            Triple(22, listOf("Önümüzdeki 24 saatte yağmur var mı?", "Peki akşam?"), "Yarın akşam yağış beklenmiyor."),
            Triple(10, listOf("Önümüzdeki 3 saatte yağmur var mı?", "Peki 24 saat?"), "Bu gece saat 03.00 civarında yağmur bekleniyor."),
            Triple(10, listOf("Önümüzdeki 3 saatte yağmur var mı?", "Ya on iki saatte?"), "Önümüzdeki 12 saatte yağış beklenmiyor."),
        )
        for ((hour, texts, answer) in answers) {
            val s = snapshot(hour).with(WeatherCondition.RAIN, 27..27)
            assertEquals(answer, ask(hour, s, *texts.toTypedArray(), minute = 10).first(), "$hour $texts")
        }
    }

    /** "48 saat sonra Ankara'ya gidiyorum" is a trip on that day. */
    @Test fun theDayOfATripSomeHoursFromNow() {
        val now = TestClock.date(hour = 15, minute = 10)
        val trips = listOf(
            "48 saat sonra Ankara'ya gidiyorum, hava nasıl olur?" to DateReference.InDays(2),
            "3 saat sonra Ankara'ya gidiyorum, hava nasıl olur?" to DateReference.Today,
            "Yarın Ankara'ya gidiyorum, hava nasıl olur?" to DateReference.Tomorrow,
        )
        for ((text, day) in trips) {
            val talk = ConversationManager()
            val query = talk.interpret(text, now)
            assertEquals(WeatherTopic.TRAVEL, query.topic, text)
            assertEquals(day, query.tripDate(now, TestClock.istanbul), text)
            // "Peki akşam?" is still about that day.
            assertEquals(day, talk.interpret("Peki akşam?", now).tripDate(now, TestClock.istanbul), text)
        }
    }

    /** Hours counted from now name no day: the place and the question of the conversation stay. */
    @Test fun theHoursToComeAreAskedAboutTheSamePlace() {
        val now = TestClock.date(hour = 14, minute = 10)
        for (text in listOf(
            "Önümüzdeki 3 saatte yağar mı?",
            "3 saat içinde yağmur yağar mı?",
            "12 saat boyunca yağar mı?",
            "24 saat içinde kar yağar mı?",
            "Önümüzdeki 48 saatte yağar mı?",
            "48 saat sonra yağar mı?",
            "24 saat?",
            "5 saat boyunca yolda olacağım, yağmur yağar mı?",
        )) {
            val talk = ConversationManager()
            talk.interpret("Ankara'da yağmur var mı?", now)
            val query = talk.interpret(text, now)
            assertEquals("Ankara", query.province?.name, text)
            assertEquals(if (" kar " in text) WeatherTopic.SNOW else WeatherTopic.RAIN, query.topic, text)
        }
        val talk = ConversationManager()
        talk.interpret("Yağmur ne zaman duracak?", now)
        assertEquals(WeatherTopic.RAIN_TIMING, talk.interpret("2 saat içinde mi?", now).topic)
        // A day that is named begins anew.
        talk.interpret("Ankara'da yağmur var mı?", now)
        assertNull(talk.interpret("Yarın yağmur var mı?", now).province)
    }

    /** How long something takes does not say when it is. */
    @Test fun howLongItTakesIsNotWhen() {
        for (text in listOf(
            "Saat beşte iki saat boyunca maçımız var, yağmur yağar mı?",
            "Saat yedide 90 dakika boyunca maç var, yağmur yağar mı?",
            "Altıda çıkıp 2 saat boyunca yürüyeceğiz, yağmur yağar mı?",
            "Haftaya 2 saat boyunca maçımız var, yağmur yağar mı?",
            "Önümüzdeki hafta 2 saat boyunca yürüyeceğiz, yağmur yağar mı?",
            "Bu hafta her gün 2 saat boyunca yürüyeceğim, yağmur yağar mı?",
            "Önümüzdeki günlerde 1 saat boyunca koşmayı düşünüyorum, yağmur var mı?",
            "Her gün 1 saat boyunca yürüyorum, bugün yağmur var mı?",
            "Önümüzdeki 1 saatte çıkacağım, şemsiye alayım mı?",
            "2 saat içinde yola çıksam yolda yağmur olur mu?",
            "2 saat içinde maçım var, yağmur yağar mı?",
            "1 saat içinde maç başlıyor, yağmur yağar mı?",
            "İşten çıkınca 2 saat boyunca halı sahadayız, yağmur yağar mı?",
            "Okuldan sonra 2 saat boyunca parkta olacağız, yağmur yağar mı?",
            "2 saat boyunca dersim var, çıkışta yağmur yağar mı?",
            "Misafir gelecek, 2 saat balkonda oturacağız, üşür müyüz?",
        )) assertNull(parsed(text).later, text)
        for ((text, hour) in listOf("Saat 5'te 2 saat boyunca maçımız var, yağmur yağar mı?" to 17, "18'de 1 saat boyunca koşacağım, yağmur var mı?" to 18)) {
            assertEquals(DayPart.Hour(hour), parsed(text).dayPart, text)
        }
        for (text in listOf(
            "Önümüzdeki 2 saatte koşacağım, yağmur yağar mı?",
            "Önümüzdeki 3 saat dışarıdayım, yağmur yağar mı?",
            "2 saat içinde yağmur başlar, değil mi?",
            "3 saat boyunca yürüyeceğim, yağmur yağar mı?",
            "Misafir geldiğinde gelecek 3 saatte yağmur var mı?",
        )) assertEquals(DayPart.Span(0, 24), parsed(text).dayPart, text)
        fun after(hour: Int, vararg texts: String): Pair<DateReference, DayPart?> {
            val talk = ConversationManager()
            return texts.map { talk.interpret(it, TestClock.date(hour = hour, minute = 10), TestClock.istanbul) }.last().let { it.date to it.dayPart }
        }
        assertEquals(DateReference.Tomorrow to null, after(22, "Yarın pikniğe gideceğiz, hava nasıl?", "3 saat boyunca dışarıda olacağız, yağmur yağar mı?"))
        assertEquals(DateReference.Today to DayPart.Hour(19), after(14, "Akşam 7'de maç var, yağmur yağar mı?", "Peki 2 saat boyunca yağar mı?"))
        assertEquals(DateReference.Tomorrow to null, after(14, "Yarın yürüyüşe çıkacağım, yağmur var mı?", "Peki 2 saat yürüsem ıslanır mıyım?"))
        assertEquals(DateReference.Tomorrow to DayPart.Hour(8), after(14, "Yarın sabah 8'de çıkacağım, yağmur var mı?", "Peki 1 saat erken çıksam ıslanır mıyım?"))
        assertEquals(DateReference.Today to DayPart.Hour(0), after(14, "48 saat sonra yola çıkacağım, yağmur var mı?", "Peki 3 saat boyunca yağar mı?"))
    }

    /** The hours, the night and the sun after "36 saat sonra" are those of the day it named. */
    @Test fun afterAnHourOfAnotherDay() {
        val answers = listOf(
            Triple(23, listOf("36 saat sonra yağmur var mı?", "Peki 2'de?"), "Pazartesi saat 14.00 civarında yağış beklenmiyor."),
            Triple(15, listOf("40 saat sonra yağmur var mı?", "Peki 8'de?"), "Pazartesi saat 08.00 civarında yağış beklenmiyor."),
            Triple(15, listOf("28 saat sonra yağmur var mı?", "Peki 9'da?"), "Yarın saat 21.00 civarında yağış beklenmiyor."),
            Triple(15, listOf("48 saat sonra yağmur var mı?", "Peki sabah?", "Peki 8'de?"), "Pazartesi saat 08.00 civarında yağış beklenmiyor."),
            Triple(15, listOf("40 saat sonra yağmur var mı?", "Peki öğlene kadar?"), "Pazartesi öğlene kadar yağış beklenmiyor."),
            Triple(10, listOf("36 saat sonra yağmur var mı?", "Peki gece?"), "Yarın gece yağış beklenmiyor."),
            Triple(10, listOf("40 saat sonra yağmur var mı?", "Peki gece?"), "Yarın gece yağış beklenmiyor."),
            Triple(10, listOf("3 saat sonra yağmur var mı?", "Peki gece?"), "Bu gece yağmur bekleniyor."),
            Triple(22, listOf("Sabah yağmur var mı?", "Peki gece?"), "Bu gece yağmur bekleniyor."),
        )
        for ((hour, texts, answer) in answers) {
            val s = snapshot(hour).with(WeatherCondition.RAIN, 27..27)
            assertEquals(answer, ask(hour, s, *texts.toTypedArray(), minute = 10).first(), "$hour $texts")
        }
        // "Ne zaman yağacak?" goes on with the next rain, whatever hours were asked about.
        val rainy = snapshot(18).with(WeatherCondition.RAIN, 34..36)
        for (text in listOf("Önümüzdeki 3 saatte yağmur var mı?", "48 saat sonra yağmur var mı?")) {
            assertEquals(ask(18, rainy, "Yağmur ne zaman yağacak?", minute = 10), ask(18, rainy, text, "Peki ne zaman yağacak?", minute = 10), text)
        }
        assertTrue(ask(15, snapshot(15), "48 saat sonra hava nasıl?", "Güneş kremi lazım mı?", minute = 10)[0].startsWith("Pazartesi "))
    }

    /** 36 hours from ten in the morning end on the next day, from three in the afternoon on the one after it. */
    @Test fun theDayTheHoursToComeEndOn() {
        for ((hour, count, days) in listOf(Triple(10, 36, 1), Triple(15, 36, 2), Triple(1, 30, 1), Triple(0, 48, 2), Triple(23, 25, 2))) {
            assertEquals(
                DateReference.Days(null, DayBound(DateReference.InDays(days))),
                WeatherQueryParser(weekday = 7, hour = hour).parse("Önümüzdeki $count saatte kar yağar mı?").date, "$hour $count",
            )
        }
    }

    /** Past midnight an hour that was asked about first does not take the next question to another day or night. */
    @Test fun pastMidnightAFollowUpAfterAnHourFromNow() {
        val answers = listOf(
            Triple(5, listOf("20 saat sonra yağmur var mı?", "Sabah yağmur var mı?"), "Bu sabah yağış beklenmiyor."),
            Triple(3, listOf("24 saat sonra yağmur var mı?", "Peki akşam?"), "Bu akşam yağış beklenmiyor."),
            Triple(0, listOf("Yarım saat sonra yağmur var mı?", "Peki gece?"), "Bu gece yağış beklenmiyor."),
            Triple(0, listOf("2 saat sonra yağmur var mı?", "Gece 3'te yağmur var mı?"), "Bu gece saat 03.00 civarında yağış beklenmiyor."),
            Triple(1, listOf("Saat 2'de yağmur var mı?", "Peki gece?"), "Bu gece yağış beklenmiyor."),
            Triple(4, listOf("16 saat sonra yağmur var mı?", "Peki gece?"), "Cumartesi gecesi yağmur bekleniyor."),
            Triple(5, listOf("30 saat sonra yağmur var mı?", "Peki akşam?"), "Pazar akşam yağış beklenmiyor."),
            Triple(15, listOf("48 saat sonra yağmur var mı?", "Peki akşam?"), "Pazartesi akşam yağış beklenmiyor."),
        )
        for ((hour, texts, answer) in answers) {
            val s = snapshot(hour).with(WeatherCondition.RAIN, 27..27)
            assertEquals(answer, ask(hour, s, *texts.toTypedArray(), minute = 10).first(), "$hour $texts")
        }
    }

    /** Past midnight the night to come is not "bu gece", and the rain in it is the next day's. */
    @Test fun pastMidnightTheNightToComeIsNamed() {
        val s = snapshot(1).with(WeatherCondition.RAIN, 26..27)
        fun answer(text: String, hour: Int = 1): String = ask(hour, s, text, minute = 10).joinToString(" ")
        assertTrue("Pazar saat 02.00 ile 04.00 arasında şemsiye" in answer("22 ile 06 arası şemsiye lazım mı?"))
        assertTrue(" Saat 02.00 ile 04.00 arasında şemsiye" in answer("22 ile 06 arası şemsiye lazım mı?", 15))
        val weather = answer("22 ile 06 arası hava nasıl?")
        assertTrue(weather.startsWith("Cumartesi gecesi saat 22.00 ile 06.00 arasında "), weather)
        assertTrue("Pazar saat 02.00 civarında yağmur bekleniyor" in weather, weather)
        assertTrue(answer("22 ile 06 arası hava nasıl?", 15).startsWith("Bu gece saat 22.00 ile 06.00 arasında "))
        val late = ask(1, s, "Akşam hava nasıl?", "Peki gece yarısından sonra hava nasıl?", minute = 10)[0]
        assertTrue(late.startsWith("Cumartesi gece yarısından sonra "), late)
    }

    /** Rain of the next day says so, also after rain in the small hours that was called "gece" only. */
    @Test fun rainOfTheNextDayIsNotTakenForTodays() {
        for ((hour, days) in listOf(1 to "Pazar saat 02.00 ile 04.00 arasında ve saat", 8 to "Gece saat 02.00 ile 04.00 arasında ve yarın saat")) {
            val s = snapshot(hour).with(WeatherCondition.RAIN, 19..20, 26..27, 37..40)
            val text = ask(hour, s, "Bu akşam 6'dan yarın akşam 6'ya kadar yağmur var mı?", minute = 10).joinToString(" ")
            assertTrue("$days 13.00 ile 17.00 arasında yine yağmur bekleniyor." in text, text)
        }
    }

    /** Clothes for two days: each is called by its name, not "o gün". */
    @Test fun theClothesOfTwoDaysNameBoth() {
        for ((hour, first) in listOf(1 to "Pazar ", 15 to "Yarın ")) {
            val text = ask(hour, snapshot(hour), "Yarın ve pazartesi ne giysem?", minute = 10).joinToString(" ")
            assertTrue(text.startsWith(first) && ". Pazartesi " in text, "$hour $text")
            assertFalse("O gün" in text, "$hour $text")
        }
    }

    /** "Peki öğlen?" after a question about tomorrow morning is about the same day. */
    @Test fun aFollowUpStaysOnTheDay() {
        val s = snapshot(20)
        assertEquals(listOf("Yarın öğle saatlerinde yağış beklenmiyor."), ask(20, s, "Sabah yağmur var mı?", "Peki öğlen?"))
        assertEquals(listOf("Yarın akşam yağış beklenmiyor."), ask(20, s, "Sabah yağmur var mı?", "Peki akşam?"))
        assertEquals(listOf("Bu gece yağış beklenmiyor."), ask(20, s, "Akşam yağmur var mı?", "Peki gece?"))
        assertEquals(
            "Yarın saat 09.00 ile 18.00 arasında kar beklenmiyor.",
            ask(20, s, "Sabah 9'dan akşam 6'ya kadar yağmur var mı?", "Peki kar?").first(),
        )
        // An hour after an evening is the evening's, after a night the night's.
        assertEquals(listOf("Yarın saat 21.00 civarında yağış beklenmiyor."), ask(12, s, "Yarın akşam yağmur var mı?", "Peki 9'da?"))
        assertEquals(listOf("Yarın saat 21.00'e kadar yağış beklenmiyor."), ask(12, s, "Yarın akşam yağmur var mı?", "9'a kadar?"))
        assertEquals(listOf("Bu gece saat 02.00 civarında yağış beklenmiyor."), ask(20, s, "Bu gece yağmur var mı?", "Peki 2'de?"))
        assertEquals(listOf("Bu akşam yağış beklenmiyor."), ask(10, s, "Cumaya kadar yağmur var mı?", "Peki akşam?"))
        assertEquals(listOf("Yarın akşam yağış beklenmiyor."), ask(21, snapshot(21), "Akşama kadar yağmur var mı?", "Peki akşam?"))
    }

    /** "Kaçta?" asks about the rain just told, "Ankara'da?" what was asked about the other place. */
    @Test fun aFollowUpKeepsItsQuestion() {
        val now = TestClock.date(hour = 12)
        fun topic(vararg texts: String): WeatherTopic {
            val talk = ConversationManager()
            return texts.map { talk.interpret(it, now).topic }.last()
        }
        assertEquals(WeatherTopic.RAIN_TIMING, topic("Yağmur var mı?", "Kaçta?"))
        assertEquals(WeatherTopic.RAIN_TIMING, topic("Şemsiye lazım mı?", "Ne zaman başlar?"))
        assertEquals(WeatherTopic.SNOW, topic("Yarın kar var mı?", "Ne zaman?"))
        assertEquals(WeatherTopic.UNKNOWN, topic("Kaçta?"))
        val talk = ConversationManager()
        talk.interpret("Yarın yağmur var mı?", now)
        val other = talk.interpret("Ankara'da?", now)
        assertEquals(WeatherTopic.RAIN, other.topic)
        assertEquals(DateReference.Tomorrow, other.date)
        assertEquals("Ankara", other.province?.name)
    }

    /** The rain after the first one is told too, with its day once that is another one. */
    @Test fun theRainThatComesLater() {
        val rain = WeatherCondition.RAIN
        assertEquals(
            listOf(
                "Bugün saat 08.00 civarında yağmur bekleniyor, yaklaşık 2 saat sürebilir.", "Hafif bir yağış görünüyor.",
                "Saat 19.00 ile 22.00 arasında yine yağmur bekleniyor.",
            ),
            ask(6, snapshot(6).with(rain, 8..9, 19..21), "Bugün yağmur var mı?").take(3),
        )
        assertEquals(
            "Sonrasında da aralıklı yağış bekleniyor.",
            ask(6, snapshot(6).with(rain, 8..9, 12..12, 15..15, 19..21), "Bugün yağmur var mı?")[2],
        )
        assertEquals(
            listOf(
                "Bu gece saat 02.00 civarında yağmur bekleniyor, yaklaşık 2 saat sürebilir.", "Hafif bir yağış görünüyor.",
                "Yarın saat 13.00 ile 15.00 arasında yine yağmur bekleniyor.",
            ),
            ask(20, snapshot(20).with(rain, 26..27, 37..38), "Yarın akşama kadar yağmur var mı?"),
        )
        assertEquals(
            "Yarın saat 13.00 ile 15.00 arasında yine yağmur bekleniyor.",
            ask(15, snapshot(15).with(rain, 21..22, 37..38), "Bu akşam 8'de çıkıyorum, yarın akşam 8'de döneceğim, yağmur var mı?").last(),
        )
        assertEquals(
            "Gece saat 02.00 ile 04.00 arasında yine yağmur bekleniyor.",
            ask(15, snapshot(15).with(rain, 17..19, 26..27), "Sabaha kadar yağmur var mı?").last(),
        )
    }

    /** Rain that began before the asked hours, and rain in its last hour. */
    @Test fun whenTheRainBeginsAndEnds() {
        val rain = WeatherCondition.RAIN
        assertEquals(
            "Bugün saat 17.00 civarında yağmur bekleniyor, yaklaşık 3 saat sürebilir.",
            ask(12, snapshot(12).with(rain, 17..19), "Akşam yağmur kaçta başlar?").first(),
        )
        assertEquals(
            listOf("Şu an yağmur var ve saat 17.00 civarına kadar sürebilir."),
            ask(14, snapshot(14).with(rain, 14..16).now(rain), "Saat 4'ten sonra yağmur var mı?"),
        )
        assertEquals(
            "Şu an yağmur var. Yağışın saat 15.00 civarında dinmesi bekleniyor.",
            ask(14, snapshot(14).with(rain, 14..14).now(rain), "Yağmur ne zaman duracak?").first(),
        )
    }

    /** The hours of the day after are named with it. */
    @Test fun theUmbrellaOfTomorrow() {
        val rain = WeatherCondition.RAIN
        assertEquals(
            listOf(
                "Evet, şemsiye almanı öneririm.",
                "Saat 02.00 ile 04.00 ve yarın saat 13.00 ile 17.00 arasında şemsiye lazım olacak gibi görünüyor.",
            ),
            ask(21, snapshot(21).with(rain, 26..27, 37..40), "Akşama kadar şemsiye lazım mı?"),
        )
        val base = snapshot(12).with(rain, 17..19, 37..40)
        val wet = base.copy(daily = base.daily.mapIndexed { i, day ->
            if (i == 1) day.copy(condition = rain, precipitationProbability = 80) else day
        })
        assertEquals(
            listOf("Evet, şemsiye almanı öneririm.", "Bugün ve yarın yağış bekleniyor."),
            ask(12, wet, "Bugün ve yarın şemsiye lazım mı?"),
        )
        assertEquals(
            listOf("Evet, şemsiye almanı öneririm.", "Bu akşam ve yarın akşam yağış bekleniyor."),
            ask(12, snapshot(12).with(rain, 19..20, 43..44), "Bu akşam ve yarın akşam şemsiye lazım mı?"),
        )
    }

    /** The hours of the forecast end with the last day it has them for. */
    @Test fun hoursThatAreNotKnownYet() {
        val all = snapshot(12)
        val s = all.copy(hourly = all.hourly.filter { it.time.isBefore(TestClock.date(hour = 0).plusSeconds(48 * 3600)) })
        assertEquals(
            listOf("Yarın gece yağış beklenmiyor.", "Gece yarısından sonrası için saatlik tahmin henüz yok."),
            ask(12, s, "Yarın gece yağmur var mı?"),
        )
        assertEquals(listOf("Bu gece yağış beklenmiyor."), ask(12, s, "Bu gece yağmur var mı?"))
    }

    @Test fun daysThatAreOver() {
        assertEquals(
            listOf("Bu günler geride kaldı.", "Bugünü ve sonrasını sorabilirsin."),
            ask(12, snapshot(12), "1 Kasım'dan 5 Kasım'a kadar yağmur yağdı mı?"),
        )
    }

    @Test fun theSkyBetweenTheRain() {
        assertEquals(
            listOf(
                "Bugün yağışlı saatler dışında hava güneşli görünüyor.",
                "Saat 17.00 civarında yağmur bekleniyor, yaklaşık 2 saat sürebilir.",
            ),
            ask(9, snapshot(9, Scenario.SUNNY).with(WeatherCondition.RAIN, 17..18), "Bugün hava güneşli mi?").take(2),
        )
    }

    /** Clothes are for the hours asked about, not for the whole day. */
    @Test fun clothesForTheAskedHours() {
        val sunny = snapshot(14, Scenario.SUNNY)
        val s = sunny.copy(hourly = sunny.hourly.map {
            val felt = if (it.time.hour(zone) >= 18) 6.0 else 24.0
            it.copy(temperature = felt, feelsLike = felt)
        })
        val evening = ask(14, s, "Akşam ne giyeyim?").first()
        assertTrue(evening.startsWith("Bu akşam bir mont"), evening)
        val hour = ask(14, s, "Saat 8'de ne giyeyim?").first()
        assertTrue(hour.startsWith("Bugün saat 20.00 için bir mont"), hour)
        val noon = ask(14, s, "Yarın öğlen ne giyeyim?").first()
        assertFalse(noon.contains("mont"), noon)
    }

    @Test fun fogBelongsToTheWeather() {
        val foggy = snapshot(20).with(WeatherCondition.FOG, 30..32)
        assertEquals("Saat 06.00 ile 09.00 arasında sis bekleniyor.", ask(20, foggy, "Yarın sabah hava nasıl?").last())
        assertEquals(listOf("Yarın saat 06.00 ile 09.00 arasında sis bekleniyor."), ask(20, foggy, "Yarın sis olur mu?"))
        assertEquals(
            listOf("Yarın saat 07.00 ile 09.00 arasında sis bekleniyor."),
            ask(20, foggy, "Yarın sabah 9'da toplantım var, 7'de çıkacağım, sis var mı?"),
        )
    }

    /** Several days are told together: which of them are wet, and the range of the temperature. */
    @Test fun severalDaysAreAnsweredTogether() {
        val today = TestClock.date(hour = 10).foundationWeekday(zone) - 1
        fun name(offset: Int) = TurkishFormatting.weekdayNames[(today + offset) % 7]
        val until = listOf("Pazara", "Pazartesiye", "Salıya", "Çarşambaya", "Perşembeye", "Cumaya", "Cumartesiye")[(today + 3) % 7]
        val base = snapshot(10)
        val s = base.copy(daily = base.daily.mapIndexed { i, day ->
            val isWet = i == 1 || i == 2
            day.copy(
                condition = if (isWet) WeatherCondition.RAIN else WeatherCondition.CLOUDY, precipitationProbability = if (isWet) 80 else 5,
                minTemperature = 3.0 + i, maxTemperature = 12.0 + i,
            )
        })
        val wet = "Yarın ve ${name(2)} günü yağış bekleniyor."
        assertEquals(listOf(wet), ask(10, s, "$until kadar yağmur var mı?"))
        assertEquals(listOf("Evet, şemsiye almanı öneririm.", wet), ask(10, s, "$until kadar şemsiye lazım mı?"))
        assertEquals("Bu günlerde İstanbul'da sıcaklık 3 ile 15 derece arasında olacak.", ask(10, s, "$until kadar hava nasıl?").first())
        assertEquals(listOf("Bu günlerde kar beklenmiyor."), ask(10, s, "$until kadar kar yağar mı?"))
    }

    /** Asked on a Wednesday. */
    @Test fun whatPeopleSayBesidesTheQuestion() {
        val parser = WeatherQueryParser(weekday = 4)
        val parts = mapOf(
            "Saat 2'den 4'e arasında yağmur yağacak mı?" to DayPart.Span(14, 16),
            "9'dan 5'e arası yağmur var mı?" to DayPart.Span(9, 17),
            "Saat 9'dan 5'e olana kadar yağmur var mı?" to DayPart.Span(9, 17),
            "Bu akşam geceyarısı yağmur yağar mı?" to DayPart.Span(23, 26),
            "Bu gece geceyarısından sonra yağmur var mı?" to DayPart.Span(24, 30),
            "Cumartesi gecesi geceyarısı kar yağar mı?" to DayPart.Span(23, 26),
            "Akşam 8'de maç var, 5'te çıkacağım, yağmur var mı?" to DayPart.Span(17, 21),
            "Sabah 6'da uçağım var, gece 3'te evden çıkacağım, yağmur var mı?" to DayPart.Span(3, 7),
            "Akşam 7'de düğün var, 3'te kuafördeyim, yağmur var mı?" to DayPart.Span(15, 20),
            "Sabah 9'da işe başlıyorum, 5'te çıkıyorum, yağmur var mı?" to DayPart.Span(9, 18),
            "Yarın sabah 8'de çıkıyorum, akşam 6'da evdeyim, şemsiye alayım mı?" to DayPart.Span(8, 19),
            "yarın dersim 9da başlıyo 3te bitiyo şemsiye alıyım mı" to DayPart.Span(9, 16),
            "Yarın 09.00-18.00 çalışıyorum, şemsiye alayım mı?" to DayPart.Span(9, 19),
            "Bu gece 00.00-08.00 arası yağmur var mı?" to DayPart.Span(24, 32),
            "2 buçuk saat sonra yağmur yağar mı?" to DayPart.Hour(0),
            "2,5 saat sonra yağmur yağar mı?" to DayPart.Hour(0),
            "Bir saat sonra çıkıp üç saat sonra döneceğim, şemsiye alayım mı?" to null,
            "3 buçuk yaşındaki kızıma yarın ne giydireyim?" to null,
            "Yarın 7 buçuk kilometre koşacağım, hava nasıl?" to null,
            "Yarın hava 5 ile 10 arasında mı?" to null,
            "Yarın hava 15 civarında mı?" to null,
            "Yarın hava 10 15 arası mı?" to null,
            "Yarın sabah yağmur yağar mı, 3'te döneceğim" to DayPart.Hour(15),
            "Yarın 15.08'de trenim var, yağmur var mı?" to DayPart.Hour(15),
            "Yarın saat 00.00'a kadar yağmur var mı?" to DayPart.Span(0, 24),
            "Yarın akşam değil, sabah yağmur var mı?" to DayPart.Morning,
            "Cuma akşam yağmur var mı, cumartesi sabah uçağım var" to DayPart.Evening,
            "Bu akşam yağmur var mı, yarın sabah nasıl olacak?" to DayPart.Span(18, 33),
            "Bu gece çok soğuk, yarın sabah ne giyeyim?" to DayPart.Morning,
            "Bu akşam evdeyiz, yarın sabah yağmur var mı?" to DayPart.Morning,
            "Yarın akşam ve öbür gün sabah yağmur var mı?" to DayPart.Span(18, 33),
            "Yarın akşam 8'den öbür gün sabah 8'e kadar yağmur var mı?" to DayPart.Span(20, 32),
            "Cuma gecesi cumartesi sabahı yağmur var mı?" to DayPart.Span(21, 33),
            "Yarın akşam yola çıkacağız, cuma yağmur var mı?" to null,
            "Akşam 10'da vardiyam var, 6'da çıkıyorum, yağmur var mı?" to DayPart.Span(22, 31),
            "1,5 saate çıkıyorum, şemsiye alayım mı?" to null,
            "Cuma geceyarısından sonra yağmur var mı?" to DayPart.Span(24, 30),
        )
        for ((text, part) in parts) assertEquals(part, parser.parse(text).dayPart, text)
        for (text in listOf("2 buçuk saat sonra yağmur yağar mı?", "2,5 saat sonra yağmur yağar mı?")) {
            assertEquals(LaterTime.FromNow(150), parser.parse(text).later, text)
        }
        val dates = mapOf(
            "Cuma, cumartesi ve pazar hava nasıl?" to DateReference.Days(DayBound(DateReference.Weekday(6)), DayBound(DateReference.Weekday(1))),
            "Haftaya cuma cumartesi hava nasıl?" to DateReference.Both(DateReference.WeekdayNextWeek(6), DateReference.WeekdayNextWeek(7)),
            "13, 14 ve 15 Kasım'da hava nasıl?" to DateReference.Days(DayBound(DateReference.CalendarDay(11, 13)), DayBound(DateReference.CalendarDay(11, 15))),
            "Yarın mı öbür gün mü yağmur yağacak?" to DateReference.Both(DateReference.Tomorrow, DateReference.InDays(2)),
            "Yarın 3'te mi cuma 3'te mi buluşalım, yağmur var mı?" to DateReference.Both(DateReference.Tomorrow, DateReference.Weekday(6)),
            "Annemler cuma gelip pazar gidecek, yağmur var mı?" to DateReference.Days(DayBound(DateReference.Weekday(6)), DayBound(DateReference.Weekday(1))),
            "Cuma çıkıyoruz, pazar evdeyiz, yağmur var mı?" to DateReference.Days(DayBound(DateReference.Weekday(6)), DayBound(DateReference.Weekday(1))),
            "Cuma akşam arkadaşlar geliyor, cumartesi pikniğe gideceğiz, yağmur var mı?" to DateReference.Weekday(7),
            "Yarın akşam yola çıkacağız, cuma yağmur var mı?" to DateReference.Weekday(6),
            "Önümüzdeki çarşamba yağmur var mı?" to DateReference.WeekdayNextWeek(4),
            "Önümüzdeki cuma yağmur var mı?" to DateReference.Weekday(6),
            "Öbürgün yağmur yağar mı?" to DateReference.InDays(2),
            "Öbürsü gün hava nasıl?" to DateReference.InDays(2),
            "Yarın akşam ve pazar sabah hava nasıl?" to DateReference.Both(DateReference.Tomorrow, DateReference.Weekday(1)),
            "Yarın akşam ve cuma sabah yağmur var mı?" to DateReference.Tomorrow,
            "Yarın sabah 9'dan pazar akşam 6'ya kadar yağmur var mı?" to DateReference.Days(DayBound(DateReference.Tomorrow), DayBound(DateReference.Weekday(1))),
            "Cumartesiyi pazara bağlayan gece kar var mı?" to DateReference.Weekday(7),
            "13 Kasım'ı 14 Kasım'a bağlayan gece kar var mı?" to DateReference.CalendarDay(11, 13),
            "Yarın 15.08'de trenim var, yağmur var mı?" to DateReference.Tomorrow,
            "Cuma 14.12'de otobüsüm var, yağmur var mı?" to DateReference.Weekday(6),
            "Cuma gecesi cumartesi sabahı yağmur var mı?" to DateReference.Weekday(6),
        )
        for ((text, date) in dates) assertEquals(date, parser.parse(text).date, text)
        val topics = mapOf(
            "Güneş var ama kaç derece?" to WeatherTopic.TEMPERATURE,
            "Güneş var ama rüzgâr var mı?" to WeatherTopic.WIND,
            "Güneş var ama soğuk mu?" to WeatherTopic.TEMPERATURE,
            "Yarın güneş var mı?" to WeatherTopic.SUNNY,
            "Kar ne kadar sürecek?" to WeatherTopic.SNOW,
            "Kar ne zaman duracak?" to WeatherTopic.RAIN_TIMING,
            "Güneşli hava ne kadar sürecek?" to WeatherTopic.SUNNY,
            "Yağmur ne kadar sürecek?" to WeatherTopic.RAIN_TIMING,
        )
        for ((text, topic) in topics) assertEquals(topic, parser.parse(text).topic, text)
    }

    @Test fun theHoursStillToComeAreMeant() {
        // "6'ya kadar" in the evening is the morning's six, "akşam 10'dan sonra" past midnight the coming evening.
        val rain = WeatherCondition.RAIN
        assertTrue(ask(20, snapshot(20).with(rain, 26..27), "6'ya kadar yağmur yağar mı?")[0].startsWith("Bu gece saat 02.00 civarında"))
        val evening = "Akşam 10'dan sonra yağmur var mı?"
        assertTrue("beklenmiyor" in ask(0, snapshot(0).with(rain, 2..3), evening, minute = 10)[0])
        assertTrue("saat 01.00 civarında" in ask(0, snapshot(0).with(rain, 25..27), evening, minute = 10)[0])
        val night = ask(0, snapshot(0).with(rain, 7..8), "Gece ve sabah yağmur var mı?", minute = 10)[0]
        assertTrue("saat 07.00 civarında" in night, night)
        // The snow that falls is told with its end.
        val falling = snapshot(10).with(WeatherCondition.SNOW, 10..13).now(WeatherCondition.SNOW)
        for (text in listOf("Kar ne kadar sürecek?", "Kar ne zaman diner?")) {
            assertTrue("4 saat daha sürebilir" in ask(10, falling, text)[0], ask(10, falling, text)[0])
        }
        assertEquals(listOf("Bugün akşama kadar bu bilgiye ait tahmin verisi yok."), ask(10, snapshot(10), "Akşama kadar nem kaç?"))
        assertEquals(listOf("Bu günler için bu bilgiye ait tahmin verisi yok."), ask(10, snapshot(10), "Önümüzdeki 5 gün nem nasıl?"))
        val felt = ask(10, snapshot(10), "Bugün ve yarın ve öbür gün hissedilen sıcaklık kaç?")[0]
        assertTrue("İstanbul'da hissedilen sıcaklık" in felt, felt)
    }

    @Test fun theEndingOfAnHour() {
        val endings = listOf("00.00'a", "01.00'e", "02.00'ye", "06.00'ya", "08.00'e", "09.00'a", "12.00'ye", "16.00'ya", "19.00'a", "20.00'ye", "23.00'e")
        for (ending in endings) assertEquals(ending, TurkishGrammar.dative(ending.take(2).toInt()))
    }
}
