package com.pofuduk.core

import com.pofuduk.core.conversation.ConversationManager
import com.pofuduk.core.conversation.DateReference
import com.pofuduk.core.conversation.DayPart
import com.pofuduk.core.conversation.WeatherAnswerEngine
import com.pofuduk.core.conversation.WeatherQueryParser
import com.pofuduk.core.conversation.WeatherTopic
import com.pofuduk.core.datetime.ForecastDateResolver
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.util.localDate
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Owner's report: "26 aralık akşamı hava nasıl" was answered with this evening's weather. */
class CalendarDateQuestionTest {
    private val parser = WeatherQueryParser()
    private val now = TestClock.date(hour = 9) // Saturday 14 November 2026
    private val hint = "Uzak günlerin olasılıklarına \"Önümüzdeki Günlerde Hava Nasıl?\" ekranından bakabilirsin."
    private val snapshot = MockWeatherData.snapshot(MockWeatherData.Scenario.RAINY_AFTERNOON, now)
        .copy(source = WeatherDataSource.OPEN_METEO)

    private fun ask(text: String): List<String> =
        WeatherAnswerEngine().answer(ConversationManager().interpret(text, now), snapshot, now).sentences

    private fun date(text: String) = parser.parse(text).date

    @Test fun aDateIsRead() {
        for (text in listOf(
            "26 aralık akşamı hava nasıl", "26 Aralık'ta hava", "26 Aralıkta yağmur var mı",
            "Aralığın 26'sında hava nasıl", "26 Aralık Salı akşamı ne olur", "26 Aralık akşamı ne olur",
        )) {
            assertEquals(DateReference.CalendarDay(12, 26), date(text), text)
            assertNotEquals(WeatherTopic.UNKNOWN, parser.parse(text).topic, text)
        }
        assertEquals(DayPart.Evening, parser.parse("26 aralık akşamı hava nasıl").dayPart)
        assertEquals(DateReference.CalendarDay(1, 1), date("1 Ocakta kar var mı"))
        assertEquals(DateReference.CalendarDay(1, 3), date("Ocağın 3'ünde hava"))
        assertEquals(DateReference.CalendarDay(null, 9), date("ayın 9'unda yağmur var mı"))
        assertFalse(parser.parse("Peki 20 Kasım?").hasTopic)
    }

    @Test fun wordsThatOnlyLookLikeDatesAreNot() {
        assertNull(date("Aralıklı yağış var mı"))
        assertNull(date("saat 12 aralığında yağmur var mı"))
        assertNull(date("31 Şubat hava"))
        assertEquals(DateReference.InDays(3), date("3 gün sonra hava"))
        assertEquals(DateReference.Weekday(3), date("Salı hava nasıl"))
    }

    @Test fun theNextSuchDay() {
        fun day(month: Int?, day: Int): LocalDate = ForecastDateResolver()
            .days(DateReference.CalendarDay(month, day), now, TestClock.istanbul)[0].localDate(TestClock.istanbul)
        assertEquals(LocalDate.of(2026, 11, 14), day(11, 14))
        assertEquals(LocalDate.of(2026, 12, 26), day(12, 26))
        assertEquals(LocalDate.of(2027, 1, 5), day(1, 5))
        assertEquals(LocalDate.of(2026, 11, 10), day(11, 10), "just gone")
        assertEquals(LocalDate.of(2027, 10, 1), day(10, 1), "long gone: next year's")
        assertEquals(LocalDate.of(2026, 12, 3), day(null, 3))
        assertEquals(LocalDate.of(2026, 12, 31), day(null, 31), "November has no 31st")
        assertEquals(LocalDate.of(2028, 2, 29), day(2, 29))
    }

    @Test fun aFarDateIsNotAnsweredWithToday() {
        val days = snapshot.daily.size
        assertEquals(
            listOf("26 Aralık Cumartesi için henüz bir tahminim yok.", "Şu an en fazla $days günlük tahmin verebiliyorum."),
            ask("26 aralık akşamı hava nasıl"),
        )
        // Within the long-range report's reach: it is offered, except for another province.
        assertEquals(hint, ask("28 Kasım hava nasıl").last())
        assertFalse(hint in ask("28 Kasım Ankara'da hava nasıl"))
    }

    @Test fun aDateInTheForecastIsAnsweredByItsName() {
        val text = ask("16 Kasım hava nasıl").joinToString(" ")
        assertTrue(text.startsWith("16 Kasım Pazartesi İstanbul'da"), text)
        assertContains(ask("14 Kasım akşamı hava nasıl")[0], "Bu akşam")
        assertTrue(ask("15 Kasım hava nasıl")[0].startsWith("Yarın"))
    }

    @Test fun aPastDateSaysSo() {
        assertEquals(listOf("10 Kasım geride kaldı.", "Bugünü ve sonrasını sorabilirsin."), ask("10 Kasım hava nasıldı"))
    }
}
