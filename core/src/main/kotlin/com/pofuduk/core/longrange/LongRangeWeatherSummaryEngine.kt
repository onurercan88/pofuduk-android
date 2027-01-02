package com.pofuduk.core.longrange

import com.pofuduk.core.alert.OfficialWarningSource
import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.engine.ClothingRecommendationEngine
import com.pofuduk.core.util.capitalizedFirstTurkish
import com.pofuduk.core.util.roundedInt
import com.pofuduk.core.longrange.LongRangeSummary.Section.Kind as SectionKind
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/** The plain Turkish report, in sections that can be shown or spoken one by one (iOS `LongRangeSummary`). */
data class LongRangeSummary(val sections: List<Section>) {
    data class Section(val kind: Kind, val title: String, val sentences: List<String>) {
        enum class Kind { OVERVIEW, FIRST_DAYS, MID_RANGE, LONG_RANGE, WIND, ATMOSPHERE, ADVICE, RELIABILITY, SOURCES }

        val text: String get() = sentences.joinToString(" ")
    }

    fun section(kind: Section.Kind): Section? = sections.firstOrNull { it.kind == kind }
}

/**
 * Turns the structured interpretation and confidence results into everyday Turkish (iOS
 * `LongRangeWeatherSummaryEngine`). Deterministic: it adds no value, no warning and no comparison that the data
 * doesn't contain.
 */
class LongRangeWeatherSummaryEngine(
    val interpreter: MeteorologicalInterpretationEngine = MeteorologicalInterpretationEngine(),
    val confidenceEngine: ForecastConfidenceEngine = ForecastConfidenceEngine(),
) {
    private val clothing = ClothingRecommendationEngine()

    /** [warningSource]: whose official warnings the sources point to. */
    fun summarize(
        report: EnsembleReport, placeName: String, warningSource: OfficialWarningSource = OfficialWarningSource.MGM,
    ): LongRangeSummary {
        val meaning = interpreter.interpret(report)
        val confidence = confidenceEngine.assess(report)
        val zone = report.timeZone
        val sections = mutableListOf<LongRangeSummary.Section>()
        fun add(kind: LongRangeSummary.Section.Kind, title: String, sentences: List<String>) {
            if (sentences.isNotEmpty()) sections += LongRangeSummary.Section(kind, title, sentences)
        }
        if (meaning.hasData) {
            add(SectionKind.OVERVIEW, "Genel hava görünümü", overview(report, meaning, placeName, zone))
            add(SectionKind.FIRST_DAYS, "İlk üç gün", (meaning.period(ForecastPeriod.DETAILED)?.days ?: emptyList()).flatMap { detail(it, zone) })
            add(SectionKind.MID_RANGE, "4–7. gün", meaning.period(ForecastPeriod.MID_RANGE)?.let { midRange(it, confidence, zone) } ?: emptyList())
            add(SectionKind.LONG_RANGE, "Uzun Vadeli Hava Eğilimi",
                meaning.period(ForecastPeriod.LONG_RANGE)?.let { longRange(it, confidence, zone) } ?: emptyList())
            add(SectionKind.WIND, "Rüzgâr", wind(meaning, zone))
            add(SectionKind.ATMOSPHERE, "Önemli atmosferik değişimler", atmosphere(meaning, zone))
            add(SectionKind.ADVICE, "Öneriler", advice(meaning, zone))
        } else {
            add(SectionKind.OVERVIEW, "Genel hava görünümü", listOf("$placeName için güvenilir bir değerlendirme yapacak kadar veri yok."))
        }
        add(SectionKind.RELIABILITY, "Tahmin güvenilirliği", reliability(report, meaning, confidence))
        add(SectionKind.SOURCES, "Veri kaynağı", sources(report, warningSource))
        return LongRangeSummary(sections)
    }

    // Sections

    private fun overview(report: EnsembleReport, meaning: MeteorologicalInterpretation, placeName: String, zone: ZoneId): List<String> {
        val lines = mutableListOf("$placeName için önümüzdeki ${meaning.days.size} günü inceledim.")
        if (report.isStale || report.isCachedFallback) lines += "Dikkat: bu rapor güncel olmayan veriye dayanıyor."

        val highs = meaning.days.filter { !it.isPartial }.mapNotNull { it.high }
        val low = highs.minOrNull()
        val high = highs.maxOrNull()
        if (low != null && high != null) {
            val start = meaning.startHigh?.let { number(it) } ?: ""
            val end = meaning.endHigh?.let { number(it) } ?: ""
            lines += when (meaning.temperatureTrend) {
                ForecastTrend.RISING -> "Sıcaklıklar yükselme eğiliminde: gündüz en yüksek değer $start dereceden $end dereceye doğru çıkıyor."
                ForecastTrend.FALLING -> "Sıcaklıklar düşme eğiliminde: gündüz en yüksek değer $start dereceden $end dereceye doğru iniyor."
                ForecastTrend.VARIABLE -> "Sıcaklıklar dalgalı: gündüz en yüksek değer ${degrees(low, high)} değişiyor."
                ForecastTrend.STEADY -> "Gündüz sıcaklığı genel olarak ${degrees(low, high)}; belirgin bir değişim görünmüyor."
                ForecastTrend.UNKNOWN -> "Gündüz sıcaklığı ${degrees(low, high)}."
            }
        } else {
            lines += "Sıcaklık verisi yetersiz."
        }
        for (change in meaning.sharpChanges.take(2)) {
            val time = dayList(listOf(change.toDayNumber to change.to), zone).capitalizedFirstTurkish()
            lines += "$time sıcaklık bir önceki güne göre yaklaşık ${abs(change.degrees).roundedInt()} derece ${if (change.degrees < 0) "düşüyor" else "yükseliyor"}."
        }

        val week = meaning.days.filter { it.dayNumber <= ForecastPeriod.MID_RANGE.dayNumbers.last }
        val known = week.filter { it.rain != RainSignal.UNKNOWN }
        val likely = known.filter { it.rain == RainSignal.LIKELY }
        when {
            known.isEmpty() -> lines += "Yağış verisi yetersiz."
            likely.isNotEmpty() -> lines += if (likely.size >= 4 && likely.size * 10 >= known.size * 7) {
                "İlk bir haftada günlerin çoğunda yağış sinyali var."
            } else {
                "Yağış sinyalinin güçlü olduğu günler: ${join(likely.map { name(it.dayNumber, it.date, zone) })}."
            }
            known.any { it.rain == RainSignal.POSSIBLE } -> lines += "İlk bir haftada yağış ihtimali var ama net bir yağışlı gün görünmüyor."
            else -> lines += "İlk bir haftada kayda değer bir yağış sinyali yok."
        }
        val wettest = likely.maxByOrNull { it.medianMm ?: 0.0 }
        val amount = wettest?.medianMm
        if (wettest != null && amount != null && amount >= interpreter.settings.moderateAmountMm) {
            lines += "En yağışlı gün ${name(wettest.dayNumber, wettest.date, zone)} olabilir: ${millimetres(amount)}."
        }
        if (meaning.rainTrend == ForecastTrend.RISING) lines += "Yağış ihtimali dördüncü günden itibaren artıyor."
        if (meaning.rainTrend == ForecastTrend.FALLING) lines += "Yağış ihtimali dördüncü günden itibaren azalıyor."

        meaning.airMassChanges.firstOrNull()?.let { change ->
            val time = dayList(listOf(change.toDayNumber to change.to), zone)
            lines += "Yaklaşık 1,5 kilometre yukarıdaki hava $time belirgin biçimde ${if (change.degrees < 0) "soğuyor; daha soğuk" else "ısınıyor; daha ılık"} bir hava kütlesine işaret ediyor."
        }
        // Snow: only said when the model gave it. Without it, cold rain can't be told from snow.
        if (UnavailableTopic.SNOW in meaning.unavailable) {
            if (week.any { (it.rain == RainSignal.LIKELY || it.rain == RainSignal.POSSIBLE) && isFreezing(it) }) {
                lines += "Hava çok soğuk; yağışın yağmur mu kar mı olacağını bu veriyle söyleyemiyorum."
            }
        } else {
            val snowy = week.filter { it.snow == RainSignal.LIKELY }
            if (snowy.isNotEmpty()) {
                lines += "Kar yağışı beklenen günler: ${join(snowy.map { name(it.dayNumber, it.date, zone) })}."
            } else if (week.any { it.snow == RainSignal.POSSIBLE }) {
                lines += "Kar ihtimali var ama net bir karlı gün görünmüyor."
            }
        }
        return lines
    }

    private fun detail(day: DayInterpretation, zone: ZoneId): List<String> {
        val label = if (day.dayNumber == 1) {
            if (day.isPartial) "Bugünün kalanında" else "Bugün"
        } else {
            dayList(listOf(day.dayNumber to day.date), zone).capitalizedFirstTurkish()
        }
        val temperature = if (day.high != null && day.low != null) {
            "en yüksek ${number(day.high)}, en düşük ${number(day.low)} derece"
        } else {
            "sıcaklık verisi yetersiz"
        }
        val rain = when (day.rain) {
            RainSignal.LIKELY -> if (day.snow == RainSignal.LIKELY && day.snowMostly) {
                // An amount of water would read as an amount of snow, so none is given.
                "kar yağışı bekleniyor" + timing(day.wetParts)
            } else {
                val amount = day.medianMm?.let { " (${millimetres(it)})" } ?: ""
                (if (day.amount == RainAmount.HEAVY) "bol yağış bekleniyor" else "yağış bekleniyor") + amount + timing(day.wetParts)
            }
            RainSignal.POSSIBLE -> "yağış ihtimali var ama kesin değil"
            RainSignal.UNLIKELY -> when (day.snow) {
                RainSignal.LIKELY -> "hafif kar yağışı bekleniyor"
                RainSignal.POSSIBLE -> "yağış beklenmiyor, ama hafif kar olabilir"
                else -> if (day.traceOnly) "kayda değer yağış beklenmiyor, en fazla hafif bir çisenti olabilir" else "yağış beklenmiyor"
            }
            RainSignal.UNKNOWN -> "yağış verisi yetersiz"
        }
        val lines = mutableListOf("$label $temperature; $rain.")
        // Snow on top of the rain sentence. Days without rain were told in that sentence already.
        when {
            day.rain == RainSignal.LIKELY && day.snow == RainSignal.LIKELY -> if (!day.snowMostly) lines += "Yağışın bir kısmı kar olarak görünüyor."
            day.rain == RainSignal.POSSIBLE && day.snow == RainSignal.LIKELY -> lines += "Yağış olursa kar olarak gelmesi bekleniyor."
            (day.rain == RainSignal.LIKELY || day.rain == RainSignal.POSSIBLE) && day.snow == RainSignal.POSSIBLE ->
                lines += "Yağışın bir kısmı kar olabilir."
        }
        day.snowDepthCm?.let { depth ->
            if (depth >= interpreter.settings.notableSnowDepthCm) {
                lines += "O günün sonunda model yerde yaklaşık ${depth.roundedInt()} santimetre kar gösteriyor."
            }
        }
        day.heavyScenarioMm?.let { lines += "Bazı senaryolar o gün ${it.roundedInt()} milimetreyi bulan yağış gösteriyor." }
        if (day.temperatureDiverges) lines += "O günün sıcaklığı konusunda senaryolar ayrışıyor."
        return lines
    }

    private fun midRange(period: PeriodInterpretation, confidence: ForecastConfidence, zone: ZoneId): List<String> {
        val lines = mutableListOf<String>()
        val highs = period.highs
        if (highs != null) {
            val tail = when (period.trend) {
                ForecastTrend.RISING -> ", giderek yükseliyor"
                ForecastTrend.FALLING -> ", giderek düşüyor"
                ForecastTrend.VARIABLE -> ", inişli çıkışlı"
                ForecastTrend.STEADY -> ", belirgin bir değişim yok"
                ForecastTrend.UNKNOWN -> ""
            }
            lines += "Gündüz en yüksek sıcaklık ${degrees(highs.start, highs.endInclusive)}$tail."
        } else {
            lines += "Bu günlerin sıcaklık verisi yetersiz."
        }
        fun list(rain: RainSignal): String? {
            val days = period.days(rain)
            return if (days.isEmpty()) null else dayList(days.map { it.dayNumber to it.date }, zone).capitalizedFirstTurkish()
        }
        list(RainSignal.LIKELY)?.let { lines += "$it yağış bekleniyor." }
        val wet = period.days(RainSignal.LIKELY)
        if (wet.isNotEmpty() && wet.all { it.amount == RainAmount.LIGHT || it.amount == RainAmount.NONE }) {
            lines += "Beklenen miktarlar az."
        }
        list(RainSignal.POSSIBLE)?.let { lines += "$it yağış ihtimali var ama kesin değil." }
        fun snowList(signal: RainSignal): String? {
            val days = period.days.filter { it.snow == signal }
            return if (days.isEmpty()) null else dayList(days.map { it.dayNumber to it.date }, zone).capitalizedFirstTurkish()
        }
        snowList(RainSignal.LIKELY)?.let { lines += "$it kar yağışı bekleniyor." }
        snowList(RainSignal.POSSIBLE)?.let { lines += "$it kar ihtimali var ama kesin değil." }
        val unknown = period.days(RainSignal.UNKNOWN)
        if (unknown.size == period.days.size) {
            lines += "Yağış verisi yetersiz."
        } else {
            if (period.days(RainSignal.LIKELY).isEmpty() && period.days(RainSignal.POSSIBLE).isEmpty()) {
                lines += if (unknown.isEmpty()) "Bu günlerde kayda değer yağış sinyali yok." else "Verisi olan günlerde kayda değer yağış sinyali yok."
            }
            list(RainSignal.UNKNOWN)?.let { lines += "$it için yağış verisi yetersiz." }
        }
        confidence.agreement(period.period)?.takeIf { it != ForecastAgreement.INSUFFICIENT }?.let {
            lines += "Bu dönemde ${phrase(it)}."
        }
        return lines
    }

    /** Days 8–16 are told as a tendency, never day by day. */
    private fun longRange(period: PeriodInterpretation, confidence: ForecastConfidence, zone: ZoneId): List<String> {
        val first = period.days.firstOrNull()
        val last = period.days.lastOrNull()
        if (first == null || last == null || period.days.none { it.high != null || it.rain != RainSignal.UNKNOWN }) {
            return listOf("Bu dönem için yeterli veri yok.")
        }
        val lines = mutableListOf("Bu bölüm kesin günlük tahmin değil, yalnızca genel eğilim.")
        val span = "${dayAndMonth(first.date, zone)} ile ${dayAndMonth(last.date, zone)} arasında"
        val highs = period.highs
        lines += if (highs != null) {
            "$span gündüz sıcaklığı çoğunlukla ${degrees(highs.start, highs.endInclusive)} görünüyor."
        } else {
            "$span sıcaklık verisi yetersiz."
        }
        if (period.trend == ForecastTrend.RISING) lines += "Dönem içinde yükselme eğilimi var."
        if (period.trend == ForecastTrend.FALLING) lines += "Dönem içinde düşme eğilimi var."
        period.scenarioHighs?.let {
            lines += "Alternatif senaryolarda gündüz sıcaklığı ${number(it.start)} ile ${number(it.endInclusive)} derece arasında değişiyor."
        }

        val known = period.days.filter { it.rain != RainSignal.UNKNOWN }
        val likely = period.days(RainSignal.LIKELY).size
        if (known.isEmpty()) {
            lines += "Bu dönem için yağış verisi yetersiz."
        } else {
            lines += when {
                likely * 2 >= known.size -> "Dönemin büyük bölümünde yağış sinyali var."
                likely > 0 -> "Dönem içinde zaman zaman yağış sinyali var."
                period.days(RainSignal.POSSIBLE).size * 2 >= known.size -> "Dönemin çoğunda yağış ihtimali var ama net bir sinyal yok."
                period.days(RainSignal.POSSIBLE).isNotEmpty() -> "Zayıf bir yağış sinyali var; netleşmesi için erken."
                else -> "Belirgin bir yağış sinyali görünmüyor."
            }
            if (known.size < period.days.size) lines += "Bazı günlerin yağış verisi eksik."
        }
        if (period.days.any { it.snow == RainSignal.LIKELY || it.snow == RainSignal.POSSIBLE }) {
            lines += "Bazı günlerde kar ihtimali görünüyor; netleşmesi için erken."
        }
        confidence.agreement(period.period)?.takeIf { it != ForecastAgreement.INSUFFICIENT }?.let {
            lines += "Bu dönemde ${phrase(it)}; tarih uzaklaştıkça belirsizlik artar."
        }
        return lines
    }

    /** Days 1–7 with a wind value, strongest first told as a sentence of its own. Six-hourly values: no gusts. */
    private fun wind(meaning: MeteorologicalInterpretation, zone: ZoneId): List<String> {
        val week = meaning.days.filter { it.dayNumber <= ForecastPeriod.MID_RANGE.dayNumbers.last && it.windKmh != null }
        val strongest = week.maxByOrNull { it.windKmh ?: 0.0 } ?: return emptyList()
        val peak = strongest.windKmh ?: return emptyList()
        val speed = "saatte yaklaşık ${max(5, (peak / 5).roundedInt() * 5)} kilometre"
        val time = dayList(listOf(strongest.dayNumber to strongest.date), zone)
        val lines = mutableListOf(
            when (strongest.wind ?: WindStrength.LIGHT) {
                WindStrength.VERY_STRONG -> "Rüzgâr $time çok kuvvetli: $speed hıza çıkabilir."
                WindStrength.STRONG -> "Rüzgâr $time kuvvetli: $speed hıza çıkabilir."
                WindStrength.MODERATE -> "Rüzgâr çoğunlukla orta şiddette; en kuvvetli $time, $speed hızla."
                WindStrength.LIGHT -> "Rüzgâr hafif görünüyor; en kuvvetli $time, $speed hızla."
            },
        )
        val strong = week.filter { it.wind == WindStrength.STRONG || it.wind == WindStrength.VERY_STRONG }
        if (strong.size >= 2) lines += "Rüzgârın kuvvetli olduğu günler: ${join(strong.map { name(it.dayNumber, it.date, zone) })}."
        // The direction most days agree on, when most days have one.
        val directions = week.mapNotNull { it.windFrom }
        if (directions.size >= 3) {
            val usual = CompassPoint.entries.maxByOrNull { point -> directions.count { it == point } }
            if (usual != null && directions.count { it == usual } * 2 >= directions.size) {
                lines += "Rüzgâr ağırlıklı olarak ${from(usual)} esiyor."
            }
        }
        lines += "Rüzgâr hamlesi bilgisi yok; ani sert esintiler bu değerlerde görünmeyebilir."
        return lines
    }

    /** Pressure and humidity. Pressure alone says nothing about rain or storms, and the text says so. */
    private fun atmosphere(meaning: MeteorologicalInterpretation, zone: ZoneId): List<String> {
        val lines = mutableListOf<String>()
        meaning.pressureChanges.firstOrNull()?.let { change ->
            val time = dayList(listOf(change.toDayNumber to change.to), zone)
            lines += "Basınç $time kadar yaklaşık ${abs(change.degrees).roundedInt()} hektopaskal ${if (change.degrees < 0) "düşüyor" else "yükseliyor"}."
            lines += "Bu değişim tek başına yağış ya da rüzgâr anlamına gelmez."
        }
        val humidities = (meaning.period(ForecastPeriod.DETAILED)?.days ?: emptyList()).mapNotNull { it.humidity }
        if (humidities.isNotEmpty()) {
            val mean = humidities.sum() / humidities.size
            val percent = mean.roundedInt()
            if (mean >= interpreter.settings.humidHumidity) {
                lines += "İlk günlerde hava nemli, bağıl nem yüzde $percent civarında."
            } else if (mean <= interpreter.settings.dryHumidity) {
                lines += "İlk günlerde hava kuru, bağıl nem yüzde $percent civarında."
            }
        }
        return lines
    }

    private fun advice(meaning: MeteorologicalInterpretation, zone: ZoneId): List<String> {
        val lines = mutableListOf<String>()
        val first = meaning.period(ForecastPeriod.DETAILED)?.days ?: emptyList()
        first.mapNotNull { it.low }.minOrNull()?.let { coldest ->
            lines += "İlk günlerde ${clothing.coreAdvice(coldest)}."
            if (coldest < clothing.rules.cool) {
                if (UnavailableTopic.WIND in meaning.unavailable) {
                    lines += "Rüzgâr verisi olmadığı için hissedilen sıcaklık daha düşük olabilir."
                } else if (first.any { it.wind == WindStrength.STRONG || it.wind == WindStrength.VERY_STRONG }) {
                    lines += "Rüzgârlı günlerde hissedilen sıcaklık daha düşük olabilir."
                }
            }
        }
        val largeSwing = first.any { day ->
            day.high != null && day.low != null && day.high - day.low >= interpreter.settings.largeDayNightDifference
        }
        if (largeSwing) lines += "Gündüzle gece arasındaki fark büyük; katmanlı giyinmek iyi olur."
        val wet = first.filter { it.rain == RainSignal.LIKELY }
        // Days the model calls snowy get their own advice; the umbrella is for the other wet days.
        if (first.any { it.snow == RainSignal.LIKELY }) {
            lines += "Kar beklenen günlerde su geçirmeyen bot, eldiven ve bere iyi olur; yollar kayganlaşabilir."
        }
        val rainOnly = wet.filter { it.snow != RainSignal.LIKELY }
        if (rainOnly.isNotEmpty()) {
            lines += if (rainOnly.all { isFreezing(it) }) {
                "Yağış beklenen günlerde su geçirmeyen bot ve dış giysi iyi olur."
            } else {
                "Yağış beklenen günlerde şemsiyen yanında olsun."
            }
        } else if (wet.isEmpty() && first.any { it.rain == RainSignal.POSSIBLE }) {
            lines += "Yağış ihtimaline karşı yanına küçük bir şemsiye alabilirsin."
        }

        val week = meaning.days.filter { it.dayNumber <= ForecastPeriod.MID_RANGE.dayNumbers.last && !it.isPartial }
        if (week.any { it.rain == RainSignal.LIKELY }) {
            val dry = week.filter { it.rain == RainSignal.UNLIKELY }
            lines += if (dry.isEmpty()) {
                "Net bir kuru gün görünmüyor; açık hava planların için kapalı bir alternatif düşünmek iyi olur."
            } else {
                "Açık hava planı için ${dayList(dry.map { it.dayNumber to it.date }, zone)} daha uygun görünüyor."
            }
        }
        lines += "Birkaç gün sonrası için plan yapıyorsan tarih yaklaşınca tahmine tekrar bak."
        return lines
    }

    private fun reliability(report: EnsembleReport, meaning: MeteorologicalInterpretation, confidence: ForecastConfidence): List<String> {
        val lines = confidence.periods.map { "${periodTitle(it.period)}: ${phrase(it.agreement)}." }.toMutableList()
        if (meaning.hasData) {
            lines += "Senaryoların uyuşması tahminin kesin doğru olacağı anlamına gelmez."
            val second = report.secondModel
            if (report.otherModels.isNotEmpty()) {
                lines += severalModels(report)
                lines += comparison(report)
            } else if (second != null) {
                val compared = if (report.comparison != null) "ikisini sıcaklık ve yağışta karşılaştırdım" else "ikisini birbiriyle karşılaştıramadım"
                lines += if (second.providesSnow) {
                    "Bu değerlendirme iki modele dayanıyor: sıcaklık, yağış, rüzgâr ve basınç NOAA'nın ${report.availableMembers} senaryoluk, kar ise ECMWF'nin ${second.members} senaryoluk topluluk tahminine; $compared."
                } else {
                    "Bu değerlendirme NOAA'nın ${report.availableMembers} senaryoluk topluluk tahminine dayanıyor; ECMWF'nin ${second.members} senaryoluk tahminiyle ${if (report.comparison != null) "sıcaklık ve yağışta karşılaştırdım" else "karşılaştıramadım"}."
                }
                lines += comparison(report)
            } else {
                lines += "Bu değerlendirme tek modele, NOAA'nın ${report.availableMembers} senaryoluk topluluk tahminine dayanıyor; başka modellerle henüz karşılaştırmadım."
            }
        }
        for (caveat in confidence.caveats) {
            lines += when (caveat) {
                ConfidenceCaveat.StaleData -> "Elimdeki veri eski; güncel olmayabilir."
                ConfidenceCaveat.CachedData -> "Yeni veri alınamadığı için son başarılı veriyi kullandım."
                is ConfidenceCaveat.IncompleteMembers -> "${caveat.count} senaryonun verisi eksik."
                ConfidenceCaveat.NewerRunIncomplete -> "Daha yeni model çalıştırması henüz tamamlanmadığı için bir öncekini kullandım."
            }
        }
        val topics = meaning.unavailable.mapNotNull {
            when (it) {
                UnavailableTopic.WIND -> "rüzgâr"
                UnavailableTopic.HUMIDITY -> "nem"
                UnavailableTopic.PRESSURE -> "basınç"
                UnavailableTopic.SNOW -> "kar"
                UnavailableTopic.CLIMATE_NORMALS -> null
            }
        }
        if (topics.isNotEmpty()) lines += "Bu raporda henüz ${join(topics)} bilgisi yok."
        // The other model's snow reaches as far as its run does: the later days of the report may have none.
        if (report.secondModel?.providesSnow == true) {
            val last = report.days.filter { it.snow != null }.maxOfOrNull { it.dayNumber }
            val end = report.days.maxOfOrNull { it.dayNumber }
            if (last != null && end != null && last < end) lines += "Kar bilgisi yalnızca $last. güne kadar var."
        }
        val snow = report.secondModel
        if (snow != null && snow.providesSnow && UnavailableTopic.SNOW !in meaning.unavailable) {
            val grids = mutableListOf("Kar değerleri yaklaşık ${(snow.gridSpacingDegrees * 111).roundedInt()} kilometrelik")
            if (UnavailableTopic.WIND !in meaning.unavailable) {
                grids += "rüzgâr değerleri yaklaşık ${(report.gridSpacingDegrees * 111).roundedInt()} kilometrelik"
            }
            lines += "${grids.joinToString(", ")} bir ızgaraya dayanıyor; dağlık yerlerde ve şehir ölçeğinde farklı olabilir."
        } else if (UnavailableTopic.SNOW !in meaning.unavailable || UnavailableTopic.WIND !in meaning.unavailable) {
            val kilometres = (report.gridSpacingDegrees * 111).roundedInt()
            lines += "Kar ve rüzgâr değerleri yaklaşık $kilometres kilometrelik bir ızgaraya dayanıyor; dağlık yerlerde ve şehir ölçeğinde farklı olabilir."
        }
        if (UnavailableTopic.CLIMATE_NORMALS in meaning.unavailable) lines += "Sıcaklıkları mevsim normalleriyle de karşılaştıramıyorum."
        return lines
    }

    /**
     * What the two models say about each other, in everyday Turkish: the highest temperature by period, and the days
     * on which one sees rain and the other doesn't. It says nothing about which one is right. Empty without a comparison.
     */
    fun comparison(report: EnsembleReport): List<String> {
        val comparisons = report.allComparisons
        val comparison = comparisons.firstOrNull() ?: return emptyList()
        if (comparisons.size > 1) return severalComparisons(comparisons, report)
        val engine = ModelComparisonEngine()
        val lines = mutableListOf<String>()
        for (period in ForecastPeriod.entries) {
            val days = comparison.days.filter { it.dayNumber in period.dayNumbers && it.highDifference != null }
            val first = days.minOfOrNull { it.dayNumber } ?: continue
            val last = days.maxOfOrNull { it.dayNumber } ?: continue
            val differences = days.mapNotNull { it.highDifference }.map { abs(it) }
            val mean = differences.sum() / differences.size
            lines += "${comparedDays(period, first, last)}: iki model en yüksek sıcaklıkta ${agreementPhrase(engine.agreement(mean))} (ortalama fark ${decimal(mean)} derece)."
        }
        val clashes = comparison.days.filter { engine.rainClash(it) }
        if (clashes.isNotEmpty()) {
            val days = dayList(clashes.map { it.dayNumber to it.date }, report.timeZone)
            lines += "${days.capitalizedFirstTurkish()} için iki model yağış konusunda ayrışıyor: biri yağış bekliyor, diğeri beklemiyor."
        } else if (comparison.days.count { it.mainRainChance != null && it.secondRainChance != null } >= engine.settings.minimumDays) {
            lines += "Yağışlı ve kuru günlerde iki model genel olarak aynı yönde."
        }
        return lines
    }

    /**
     * The title of a period in a comparison: the days that were really compared (today is only partly ahead of the
     * model, and a model may end before the last day), the usual name only when every day of the period was.
     */
    private fun comparedDays(period: ForecastPeriod, first: Int, last: Int): String = when {
        first == period.dayNumbers.first && last == period.dayNumbers.last -> periodTitle(period)
        first == last -> "$first. gün"
        else -> "$first–$last. gün"
    }

    private fun agreementPhrase(agreement: ModelAgreement): String = when (agreement) {
        ModelAgreement.AGREE -> "uyumlu"
        ModelAgreement.DIFFER -> "biraz ayrışıyor"
        ModelAgreement.DISAGREE -> "belirgin biçimde ayrışıyor"
    }

    private fun decimal(value: Double): String = String.format(Locale.ROOT, "%.1f", value).replace(".", ",")

    /** The models of a report that has further ones besides the main model: how many it rests on and which were compared. */
    private fun severalModels(report: EnsembleReport): List<String> {
        val lines = mutableListOf<String>()
        val second = report.secondModel
        val comparesSecond = second != null && report.comparison != null
        val count = 1 + (if (comparesSecond || second?.providesSnow == true) 1 else 0) + report.otherModels.size
        val counts = listOf("", "bir", "iki", "üç", "dört", "beş", "altı", "yedi")
        lines += if (second != null && second.providesSnow) {
            "Bu değerlendirme ${counts.getOrNull(count) ?: count.toString()} modele dayanıyor: sıcaklık, yağış, rüzgâr ve basınç NOAA'nın ${report.availableMembers} senaryoluk, kar ise ECMWF'nin ${second.members} senaryoluk topluluk tahminine."
        } else {
            "Bu değerlendirme NOAA'nın ${report.availableMembers} senaryoluk topluluk tahminine dayanıyor."
        }
        val compared = mutableListOf<String>()
        if (comparesSecond) compared += ForecastModelID.ECMWF_ENSEMBLE.turkishName
        compared += report.otherModels.map { it.model.turkishName }
        lines += "Sıcaklık ve yağışı ayrıca ${join(compared)} ile karşılaştırdım."
        if (second != null && !comparesSecond) lines += "ECMWF ile ortak gün yetersiz olduğu için karşılaştıramadım."
        return lines
    }

    /** One model's highs in a period against the main model's. */
    private data class PeriodHighs(val name: String, val agreement: ModelAgreement, val mean: Double)

    /**
     * Several models, kept short because it is also read aloud (iOS 0e0f738): per period one sentence on the highs
     * against the main model's (everyone agrees: one figure; otherwise only the models that differ are named), one on
     * the days on which a model sees rain where the main one doesn't, and whether the models agree on the whole.
     */
    private fun severalComparisons(comparisons: List<ModelComparison>, report: EnsembleReport): List<String> {
        val engine = ModelComparisonEngine()
        val lines = mutableListOf<String>()
        var allAgree = true
        for (period in ForecastPeriod.entries) {
            val entries = mutableListOf<PeriodHighs>()
            val firsts = mutableListOf<Int>()
            val lasts = mutableListOf<Int>()
            for (comparison in comparisons) {
                val days = comparison.days.filter { it.dayNumber in period.dayNumbers && it.highDifference != null }
                val first = days.minOfOrNull { it.dayNumber } ?: continue
                val last = days.maxOfOrNull { it.dayNumber } ?: continue
                val differences = days.mapNotNull { it.highDifference }.map { abs(it) }
                val mean = differences.sum() / differences.size
                firsts += first
                lasts += last
                entries += PeriodHighs(comparison.second.turkishName, engine.agreement(mean), mean)
            }
            val first = firsts.minOrNull() ?: continue
            val last = lasts.maxOrNull() ?: continue
            val title = comparedDays(period, first, last)
            val apart = entries.filter { it.agreement != ModelAgreement.AGREE }
            if (apart.isNotEmpty()) allAgree = false
            lines += if (apart.isEmpty() && entries.size > 1) {
                val widest = entries.maxOf { it.mean }
                "$title: en yüksek sıcaklıkta tüm modeller NOAA ile uyumlu (ortalama fark en çok ${decimal(widest)} derece)."
            } else {
                val parts = apart.ifEmpty { entries }.map {
                    "${it.name} ${agreementPhrase(it.agreement)} (ortalama fark ${decimal(it.mean)} derece)"
                }
                val rest = if (apart.isNotEmpty() && entries.size > apart.size) ", diğerleri uyumlu" else ""
                "$title: en yüksek sıcaklıkta NOAA'ya göre ${join(parts)}$rest."
            }
        }
        val clashes = mutableListOf<String>()
        for (comparison in comparisons) {
            val days = comparison.days.filter { engine.rainClash(it) }
            if (days.isEmpty()) continue
            clashes += "${comparison.second.turkishName} (${dayList(days.map { it.dayNumber to it.date }, report.timeZone)})"
        }
        if (clashes.isNotEmpty()) {
            lines += "Yağışta NOAA'dan ayrışanlar: ${join(clashes)}; biri yağış beklerken öteki beklemiyor."
            allAgree = false
        } else if (comparisons.any { c -> c.days.count { it.mainRainChance != null && it.secondRainChance != null } >= engine.settings.minimumDays }) {
            lines += "Yağışlı ve kuru günlerde modeller genel olarak aynı yönde."
        }
        if (lines.isNotEmpty()) {
            val counts = listOf("", "Bir", "İki", "Üç", "Dört", "Beş", "Altı", "Yedi")
            val count = comparisons.size + 1
            lines += if (allAgree) {
                "${counts.getOrNull(count) ?: count.toString()} model birbirine yakın tahminler veriyor."
            } else {
                "Modellerin ayrıştığı günlerde tahmine daha temkinli yaklaşmak iyi olur."
            }
        }
        return lines
    }

    private fun sources(report: EnsembleReport, warningSource: OfficialWarningSource): List<String> {
        val zone = report.timeZone
        val kilometres = (report.gridSpacingDegrees * 111).roundedInt()
        val lines = mutableListOf(report.attribution)
        lines += "Model çalıştırması: ${TurkishFormatting.longDate(report.run.referenceTime, zone)}, yerel saatle ${TurkishFormatting.clockTime(report.run.referenceTime, zone)}."
        // The second model has its own credit and run.
        report.secondModel?.let { source ->
            lines += source.attribution
            lines += "İkinci modelin çalıştırması: ${TurkishFormatting.longDate(source.run.referenceTime, zone)}, yerel saatle ${TurkishFormatting.clockTime(source.run.referenceTime, zone)}."
        }
        // The further models each have a credit and a run, too.
        for (source in report.otherModels) {
            if (source.attribution.isEmpty()) continue
            lines += source.attribution
            lines += "${source.model.turkishName} çalıştırması: ${TurkishFormatting.longDate(source.run.referenceTime, zone)}, yerel saatle ${TurkishFormatting.clockTime(source.run.referenceTime, zone)}."
        }
        lines += "Tahmin yaklaşık $kilometres kilometrelik bir ızgara için; mahalle hassasiyetinde değil."
        if (report.provenance == ForecastProvenance.OPEN_METEO) {
            lines += "Sıcaklıklar, Open-Meteo'nun yükseklik düzeltmesiyle geldi; dağlık yerlerde ve kıyılarda yine de birkaç derece sapabilir."
        } else {
            lines += height(report.elevationCorrection)
        }
        val office = when (warningSource) {
            OfficialWarningSource.MGM -> "MGM'yi"
            OfficialWarningSource.ABROAD -> "bu ülkenin meteoroloji kurumunu"
        }
        lines += "Bu bir model tahminidir, resmî uyarı değildir. Resmî uyarılar için $office takip et."
        return lines.filter { it.isNotEmpty() }
    }

    /** What was done about the difference between the model's terrain and the real one. */
    private fun height(correction: ElevationCorrection?): List<String> {
        if (correction == null) {
            return listOf("Yükseklik düzeltmesi yapılamadı. Dağlık yerlerde ve arkası dağ olan kıyılarda sıcaklık birkaç derece farklı olabilir.")
        }
        val lines = mutableListOf<String>()
        val offset = correction.temperatureOffset
        if (abs(offset) >= 0.5) {
            val metres = (abs(correction.modelElevation - correction.place.metres) / 10).roundedInt() * 10
            lines += "Modelin kullandığı yükseklik burada gerçeğinden yaklaşık $metres metre ${if (offset > 0) "fazla" else "az"}; " +
                "sıcaklıkları yaklaşık ${max(1, abs(offset).roundedInt())} derece ${if (offset > 0) "yukarı" else "aşağı"} düzelttim."
        }
        lines += "Sıcaklık yine de dağlık yerlerde ve kıyılarda birkaç derece sapabilir."
        lines += correction.place.attribution
        return lines
    }

    // Words

    private fun periodTitle(period: ForecastPeriod) = when (period) {
        ForecastPeriod.DETAILED -> "İlk üç gün"
        ForecastPeriod.MID_RANGE -> "4–7. gün"
        ForecastPeriod.LONG_RANGE -> "8–16. gün"
    }

    private fun isFreezing(day: DayInterpretation): Boolean = day.isFreezing

    /** "kuzeydoğudan": the direction the wind comes from. */
    private fun from(point: CompassPoint): String = when (point) {
        CompassPoint.NORTH -> "kuzeyden"
        CompassPoint.NORTH_EAST -> "kuzeydoğudan"
        CompassPoint.EAST -> "doğudan"
        CompassPoint.SOUTH_EAST -> "güneydoğudan"
        CompassPoint.SOUTH -> "güneyden"
        CompassPoint.SOUTH_WEST -> "güneybatıdan"
        CompassPoint.WEST -> "batıdan"
        CompassPoint.NORTH_WEST -> "kuzeybatıdan"
    }

    private fun phrase(agreement: ForecastAgreement): String = when (agreement) {
        ForecastAgreement.HIGH -> "senaryolar büyük ölçüde uyumlu"
        ForecastAgreement.PARTIAL -> "senaryolar arasında kısmi farklılık var"
        ForecastAgreement.LOW -> "senaryolar arasında önemli farklılık var"
        ForecastAgreement.INSUFFICIENT -> "veri yetersiz, güvenilir bir değerlendirme yapamıyorum"
    }

    private fun timing(parts: List<ForecastDayPart>): String {
        val names = mutableListOf<String>()
        for (part in parts) {
            val name = when (part) {
                ForecastDayPart.MORNING -> "sabah"
                ForecastDayPart.MIDDAY -> "öğle"
                ForecastDayPart.EVENING -> "akşam"
                ForecastDayPart.NIGHT -> "gece"
            }
            if (name !in names) names += name
        }
        if (names.isEmpty()) return ", saati henüz net değil"
        if (names.size == 4) return ", gün boyunca sürebilir"
        return ", özellikle ${join(names)} saatlerinde"
    }

    /**
     * "bugün", "yarın", the date with its weekday within the week ("13 Aralık Pazar": a bare "pazar" read on a
     * Monday sounds like yesterday), the date alone after it.
     */
    private fun name(dayNumber: Int, date: Instant, zone: ZoneId): String = when (dayNumber) {
        1 -> "bugün"
        2 -> "yarın"
        in 3..7 -> TurkishFormatting.longDate(date, zone)
        else -> dayAndMonth(date, zone)
    }

    /** "yarın", "10 Aralık Perşembe günü", "bugün, yarın ve 10 Aralık Perşembe günü". */
    private fun dayList(days: List<Pair<Int, Instant>>, zone: ZoneId): String {
        val text = join(days.map { name(it.first, it.second, zone) })
        return when (days.count { it.first > 2 }) {
            0 -> text
            1 -> "$text günü"
            else -> "$text günleri"
        }
    }

    private fun dayAndMonth(date: Instant, zone: ZoneId): String {
        val local = date.atZone(zone)
        return "${local.dayOfMonth} ${TurkishFormatting.monthNames[local.monthValue - 1]}"
    }

    private fun join(words: List<String>): String {
        if (words.size <= 1) return words.firstOrNull() ?: ""
        return words.dropLast(1).joinToString(", ") + " ve " + words.last()
    }

    private fun number(value: Double): String {
        val rounded = value.roundedInt()
        return if (rounded < 0) "eksi ${-rounded}" else "$rounded"
    }

    private fun degrees(low: Double, high: Double): String =
        if (number(low) == number(high)) "${number(low)} derece civarında" else "${number(low)} ile ${number(high)} derece arasında"

    private fun millimetres(value: Double): String = if (value < 1) "1 milimetreden az" else "yaklaşık ${value.roundedInt()} milimetre"
}
