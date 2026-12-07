package com.pofuduk.core.longrange

import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.longrange.LongRangeFixtures as F
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue


/** Port of the iOS `LongRangeSummaryTests`. */
class LongRangeSummaryTest {
    /** Monday 30 November 2026, 05.00 in Istanbul. Step index / 4 = day offset; windows start 03, 09, 15, 21. */
    private val now = F.utc(2026, 11, 30, 2)

    private fun report(days: Int = 4, members: Int = 31, now: Instant? = null, value: Values): EnsembleReport =
        EnsembleAnalysisEngine().analyze(
            F.forecast(days = days, members = members, value = value), timeZone = F.istanbulZone, now = now ?: this.now,
        )

    private fun summary(report: EnsembleReport): LongRangeSummary =
        LongRangeWeatherSummaryEngine().summarize(report, placeName = "İstanbul")

    private fun text(summary: LongRangeSummary, kind: LongRangeSummary.Section.Kind? = null): String {
        if (kind == null) return summary.sections.flatMap { it.sentences }.joinToString(" ")
        return summary.section(kind)?.text ?: ""
    }

    /** `high` / `low` per day offset, `rain` mm per 6-hour window. */
    private fun weather(
        high: (Int) -> Double = { 12.0 }, low: (Int) -> Double = { 8.0 }, upper: Double = 0.0,
        rain: (Int, Int) -> Double? = { _, _ -> 0.0 },
    ): Values = { variable, step, member ->
        when (variable) {
            ForecastVariable.PRECIPITATION -> rain(step, member)
            ForecastVariable.TEMPERATURE_2M_MAX, ForecastVariable.TEMPERATURE_2M -> high(step / 4)
            ForecastVariable.TEMPERATURE_2M_MIN -> low(step / 4)
            ForecastVariable.TEMPERATURE_850HPA -> upper
            // Humidity, wind, pressure and snow aren't part of these reports yet.
            else -> null
        }
    }

    @Test fun testRainOnEveryMember() {
        val report = report(value = weather(rain = { _, _ -> 2.0 }))
        val result = summary(report)
        assertTrue(
            text(result, LongRangeSummary.Section.Kind.FIRST_DAYS).startsWith("Bugün en yüksek 12, en düşük 8 derece; yağış bekleniyor (yaklaşık 8 milimetre), gün boyunca sürebilir."),
            text(result, LongRangeSummary.Section.Kind.FIRST_DAYS),
        )
        assertTrue(text(result, LongRangeSummary.Section.Kind.OVERVIEW).contains("İlk bir haftada günlerin çoğunda yağış sinyali var."))
        assertTrue(text(result, LongRangeSummary.Section.Kind.OVERVIEW).contains("En yağışlı gün bugün olabilir: yaklaşık 8 milimetre."))
        assertTrue(text(result, LongRangeSummary.Section.Kind.ADVICE).contains("Yağış beklenen günlerde şemsiyen yanında olsun."))
        assertTrue(text(result, LongRangeSummary.Section.Kind.ADVICE).contains("Net bir kuru gün görünmüyor"))
    }

    @Test fun testNoRain() {
        val result = summary(report(value = weather()))
        assertTrue(text(result, LongRangeSummary.Section.Kind.OVERVIEW).contains("İlk bir haftada kayda değer bir yağış sinyali yok."))
        assertTrue(text(result, LongRangeSummary.Section.Kind.FIRST_DAYS).contains("Yarın en yüksek 12, en düşük 8 derece; yağış beklenmiyor."))
        assertTrue(text(result, LongRangeSummary.Section.Kind.FIRST_DAYS).contains("Çarşamba günü"))
        assertTrue(text(result, LongRangeSummary.Section.Kind.MID_RANGE).contains("Bu günlerde kayda değer yağış sinyali yok."))
        assertFalse(text(result, LongRangeSummary.Section.Kind.ADVICE).contains("şemsiye"))
        assertTrue(text(result, LongRangeSummary.Section.Kind.ADVICE).contains("İlk günlerde bir mont ve atkı almanı öneririm."))
        assertEquals(ForecastAgreement.HIGH, ForecastConfidenceEngine().assess(report(value = weather())).agreement(ForecastPeriod.DETAILED))
    }

    /** Most members only show a trace: not called rain, not called dry. */
    @Test fun testTraceAmountsAreOnlyDrizzle() {
        val result = summary(report(value = weather(rain = { _, _ -> 0.1 })))
        assertTrue(text(result, LongRangeSummary.Section.Kind.FIRST_DAYS).contains("kayda değer yağış beklenmiyor, en fazla hafif bir çisenti olabilir"))
        assertFalse(text(result).contains("şemsiye"))
    }

    @Test fun testRainTimeOfDay() {
        val evening = summary(report(value = weather(rain = { step, _ -> if (step % 4 == 2) 3.0 else 0.0 })))
        assertTrue(
            text(evening, LongRangeSummary.Section.Kind.FIRST_DAYS).contains("yağış bekleniyor (yaklaşık 3 milimetre), özellikle akşam saatlerinde."),
            text(evening, LongRangeSummary.Section.Kind.FIRST_DAYS),
        )
        // Every member rains, but each in a different window.
        val scattered = summary(report(value = weather(rain = { step, member -> if (step % 4 == member % 4) 3.0 else 0.0 })))
        assertTrue(text(scattered, LongRangeSummary.Section.Kind.FIRST_DAYS).contains("saati henüz net değil"), text(scattered, LongRangeSummary.Section.Kind.FIRST_DAYS))
    }

    @Test fun testSplitScenariosLowerAgreement() {
        val values: Values = { variable, _, member ->
            if (variable == ForecastVariable.PRECIPITATION) (if (member < 15) 1.0 else 0.0)
            else if (member % 2 == 0) 4.0 else 14.0
        }
        val report = report(value = values)
        assertEquals(ForecastAgreement.LOW, ForecastConfidenceEngine().assess(report).agreement(ForecastPeriod.DETAILED))
        val result = summary(report)
        assertTrue(text(result, LongRangeSummary.Section.Kind.FIRST_DAYS).contains("yağış ihtimali var ama kesin değil"))
        assertTrue(text(result, LongRangeSummary.Section.Kind.FIRST_DAYS).contains("O günün sıcaklığı konusunda senaryolar ayrışıyor."))
        assertTrue(text(result, LongRangeSummary.Section.Kind.RELIABILITY).contains("İlk üç gün: senaryolar arasında önemli farklılık var."))
    }

    @Test fun testSteadyCoolingAndSharpDrop() {
        val report = report(days = 7, value = weather(high = { if (it < 3) 20.0 - it else 12.0 - (it - 3) }))
        val meaning = MeteorologicalInterpretationEngine().interpret(report)
        assertEquals(ForecastTrend.FALLING, meaning.temperatureTrend)
        assertEquals(listOf(-6.0), meaning.sharpChanges.map { it.degrees })
        val result = summary(report)
        assertTrue(
            text(result, LongRangeSummary.Section.Kind.OVERVIEW).contains("Sıcaklıklar düşme eğiliminde: gündüz en yüksek değer 20 dereceden 10 dereceye doğru iniyor."),
            text(result, LongRangeSummary.Section.Kind.OVERVIEW),
        )
        assertTrue(
            text(result, LongRangeSummary.Section.Kind.OVERVIEW).contains("3 Aralık Perşembe günü sıcaklık bir önceki güne göre yaklaşık 6 derece düşüyor."),
            text(result, LongRangeSummary.Section.Kind.OVERVIEW),
        )
        assertTrue(text(result, LongRangeSummary.Section.Kind.MID_RANGE).contains("giderek düşüyor"))
    }

    @Test fun testRainArrivingLater() {
        val result = summary(report(days = 7, value = weather(rain = { step, _ -> if (step in 12 until 20) 2.0 else 0.0 })))
        // The report is read on Monday 30 November: a bare "pazar" would sound like yesterday.
        assertTrue(
            text(result, LongRangeSummary.Section.Kind.OVERVIEW).contains("Yağış sinyalinin güçlü olduğu günler: 3 Aralık Perşembe ve 4 Aralık Cuma."),
            text(result, LongRangeSummary.Section.Kind.OVERVIEW),
        )
        assertTrue(text(result, LongRangeSummary.Section.Kind.OVERVIEW).contains("dördüncü günden itibaren artıyor"))
        assertTrue(text(result, LongRangeSummary.Section.Kind.MID_RANGE).contains("3 Aralık Perşembe ve 4 Aralık Cuma günleri yağış bekleniyor."), text(result, LongRangeSummary.Section.Kind.MID_RANGE))
        assertTrue(
            text(result, LongRangeSummary.Section.Kind.ADVICE).contains("Açık hava planı için bugün, yarın, 2 Aralık Çarşamba, 5 Aralık Cumartesi ve 6 Aralık Pazar günleri daha uygun görünüyor."),
            text(result, LongRangeSummary.Section.Kind.ADVICE),
        )
    }

    /** Rain stays likely on days 4–7 although fewer members show it: no "decreasing" next to "rain expected". */
    @Test fun testWeakerButStillLikelyRainIsNotCalledDecreasing() {
        val values = weather(rain = { step, member -> if (step < 12 || member < 22) 0.5 else 0.0 })
        assertEquals(ForecastTrend.STEADY, MeteorologicalInterpretationEngine().interpret(report(days = 7, value = values)).rainTrend)
        val result = summary(report(days = 7, value = values))
        assertFalse(text(result, LongRangeSummary.Section.Kind.OVERVIEW).contains("azalıyor"), text(result, LongRangeSummary.Section.Kind.OVERVIEW))
        assertTrue(text(result, LongRangeSummary.Section.Kind.MID_RANGE).contains("yağış bekleniyor. Beklenen miktarlar az."), text(result, LongRangeSummary.Section.Kind.MID_RANGE))
    }

    @Test fun testDaysAfterAWeekAreOnlyATendency() {
        val result = summary(report(days = 16, value = weather(rain = { _, _ -> 2.0 })))
        val section = result.section(LongRangeSummary.Section.Kind.LONG_RANGE)
        assertEquals("Uzun Vadeli Hava Eğilimi", section?.title)
        assertEquals("Bu bölüm kesin günlük tahmin değil, yalnızca genel eğilim.", section?.sentences?.firstOrNull())
        assertTrue(section!!.text.contains("7 Aralık ile 15 Aralık arasında gündüz sıcaklığı çoğunlukla 12 derece civarında görünüyor."), section.text)
        assertTrue(section.text.contains("Dönemin büyük bölümünde yağış sinyali var."))
        assertTrue(section.text.contains("kısmi farklılık"), "never rated as a firm forecast this far ahead")
        for (weekday in TurkishFormatting.weekdayNames) {
            assertFalse(section.text.lowercase().contains(weekday.lowercase() + " günü"), weekday)
        }
    }

    @Test fun testMissingRainIsNeverCalledDry() {
        val result = summary(report(days = 7, value = weather(rain = { _, _ -> null })))
        assertFalse(result.sections.isEmpty())
        val all = text(result)
        assertFalse(all.contains("yağış beklenmiyor"), all)
        assertFalse(all.contains("yağış sinyali yok"), all)
        assertFalse(all.contains("kuru"), all)
    }

    @Test fun testUpperAirTemperatureIsNotPresentedAsSurface() {
        val all = text(summary(report(value = weather(upper = -17.0))))
        assertFalse(all.contains("17"), all)
    }

    @Test fun testUnavailableTopicsAreStatedAndModelsAreNotClaimed() {
        val report = report(value = weather())
        assertEquals(ForecastAgreement.INSUFFICIENT, ForecastConfidenceEngine().assess(report).modelAgreement)
        val all = text(summary(report))
        assertTrue(all.contains("Bu raporda henüz rüzgâr, nem, basınç ve kar bilgisi yok."))
        assertTrue(all.contains("mevsim normalleriyle de karşılaştıramıyorum"))
        assertTrue(all.contains("tek modele"))
        assertFalse(all.contains("modeller uyumlu"))
        assertTrue(all.contains("resmî uyarı değildir"))
        assertTrue(all.contains("NOAA"))
        assertFalse(all.contains("%"))
        assertFalse(all.contains("°"))
    }

    @Test fun testColdAndWetDoesNotGuessTheType() {
        val all = text(summary(report(value = weather(high = { 1.0 }, low = { -3.0 }, rain = { _, _ -> 2.0 }))))
        assertTrue(all.contains("en düşük eksi 3 derece"), all)
        assertTrue(all.contains("yağmur mu kar mı olacağını bu veriyle söyleyemiyorum"))
        assertTrue(all.contains("kalın bir mont"))
        assertTrue(all.contains("su geçirmeyen bot"))
        assertFalse(all.contains("şemsiye"))
        assertFalse(all.contains("kar yağışı"))
    }

    /** The report is made late on the run's day: the morning is gone, and the data is old. */
    @Test fun testStaleDataAndPassedHours() {
        val late = F.utc(2026, 11, 30, 19)   // 22.00 in Istanbul
        val report = report(now = late, value = weather(rain = { step, _ -> if (step == 0) 20.0 else 0.0 }))
        assertTrue(report.days[0].isPartial)
        assertEquals(1, report.days[0].windowCount)
        assertTrue(report.days[0].missingMembers.isEmpty())
        val result = summary(report)
        assertTrue(
            text(result, LongRangeSummary.Section.Kind.FIRST_DAYS).startsWith("Bugünün kalanında en yüksek 12, en düşük 8 derece; yağış beklenmiyor."),
            text(result, LongRangeSummary.Section.Kind.FIRST_DAYS),
        )
        assertTrue(text(result, LongRangeSummary.Section.Kind.OVERVIEW).contains("güncel olmayan veriye dayanıyor"))
        assertTrue(text(result, LongRangeSummary.Section.Kind.RELIABILITY).contains("Elimdeki veri eski"))
        assertEquals(ForecastAgreement.PARTIAL, ForecastConfidenceEngine().assess(report).agreement(ForecastPeriod.DETAILED), "one step lower")
    }

    @Test fun testTooFewMembers() {
        val report = report(members = 5, value = weather())
        assertEquals(ForecastAgreement.INSUFFICIENT, ForecastConfidenceEngine().assess(report).agreement(ForecastPeriod.DETAILED))
        val result = summary(report)
        assertEquals(listOf("İstanbul için güvenilir bir değerlendirme yapacak kadar veri yok."), result.section(LongRangeSummary.Section.Kind.OVERVIEW)?.sentences)
        assertNull(result.section(LongRangeSummary.Section.Kind.FIRST_DAYS))
        assertNull(result.section(LongRangeSummary.Section.Kind.ADVICE))
        assertTrue(text(result, LongRangeSummary.Section.Kind.RELIABILITY).contains("veri yetersiz"))
    }
}
