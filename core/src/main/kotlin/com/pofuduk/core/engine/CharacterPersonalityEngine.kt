package com.pofuduk.core.engine

import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.datetime.TurkishGrammar
import com.pofuduk.core.model.Briefing
import com.pofuduk.core.model.BriefingLength
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.OfficialWarning
import com.pofuduk.core.model.PersonalityStyle
import com.pofuduk.core.model.WarningLevel
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.util.hour
import com.pofuduk.core.util.roundedInt
import com.pofuduk.core.util.secondsSince
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max

/**
 * Turns factual analysis into Pofuduk's voice. Every number and event comes from [WeatherAnalysis]
 * or verified [OfficialWarning]s; style only changes greeting/closing tone, never facts.
 */
class CharacterPersonalityEngine(
    val style: PersonalityStyle = PersonalityStyle.FRIENDLY,
    val length: BriefingLength = BriefingLength.DETAILED,
) {
    /** [introducing]: he says who he is, once ([com.pofuduk.core.model.IntroductionStore]). */
    fun briefing(
        analysis: WeatherAnalysis,
        warnings: List<OfficialWarning> = emptyList(),
        clothing: ClothingRecommendation? = null,
        introducing: Boolean = false,
    ): Briefing {
        val zone = analysis.place.timeZone
        val activeWarnings = warnings.filter { it.isActive(analysis.analyzedAt) }.sortedByDescending { it.level }
        // A likely thunderstorm later today makes the message serious even before it shows on the character.
        val serious = (activeWarnings.firstOrNull()?.level ?: WarningLevel.GREEN) >= WarningLevel.ORANGE ||
            analysis.outlookTheme == WeatherTheme.STORMY
        val s = mutableListOf<String>()

        s += greeting(analysis.analyzedAt, zone, serious, introducing)

        if (analysis.source == WeatherDataSource.DEMO) {
            s += "Şu an örnek verilerle konuşuyorum, bu gerçek bir tahmin değil."
        }
        if (analysis.isStale) {
            val t = TurkishFormatting.clockTime(analysis.retrievedAt, zone)
            s += "Bu bilgiler saat $t itibarıyla alındı, güncel olmayabilir."
        }

        // Official warnings always come first and are never softened.
        for (warning in activeWarnings.take(2).filter { it.level > WarningLevel.GREEN }) {
            s += "Dikkat! Bulunduğun bölge için MGM tarafından ${warning.level.turkishName} seviyede meteorolojik uyarı yayımlanmış."
            s += "${warning.hazard} bekleniyor. Lütfen resmi uyarının detaylarını incelemeyi unutma."
        }

        s += currentSentence(analysis)

        if (length == BriefingLength.DETAILED && analysis.feelsLikeIsNotable) {
            s += "Hissedilen sıcaklık ise ${TurkishFormatting.temperature(analysis.current.feelsLike)}."
        }
        rangeSentence(analysis)?.let { s += it }
        s += precipitationSentences(analysis)
        // Right after the rain it is about: when the umbrella is needed, and that the other hours are dry.
        s += analysis.umbrellaSentences
        if (analysis.briefingTime.looksAhead) tomorrowSentence(analysis)?.let { s += it }

        analysis.wind?.takeIf { it.isStrong }?.let { s += windSentence(it) }
        if (length == BriefingLength.DETAILED && analysis.isHighUV && analysis.uvMax != null) {
            s += "UV indeksi ${analysis.uvMax.roundedInt()} seviyesine kadar çıkıyor, güneşten korunmayı unutma."
        }

        val wear = clothing?.takeIf { length == BriefingLength.DETAILED && it.isNoteworthy }?.briefingSentence
        val outing = if (serious || analysis.briefingTime.looksAhead) null else outing(analysis, clothing?.feelsLikeRange)
        if (outing != null) {
            // "Wear gloves and a beanie." followed by "A great day to go out!" did not fit
            // together: say both at once, then what to wear.
            val (lead, tip) = outing
            if (wear != null) {
                s += "$lead."
                s += wear
            } else {
                s += "$lead; $tip."
            }
        } else {
            wear?.let { s += it }
            s += closing(analysis.outlookTheme, serious, analysis.precipitation, analysis.briefingTime)
        }

        val mood = if (serious) CharacterMood.WARNING else restingMood(analysis.theme)
        return Briefing(
            s, mood, analysis.theme, advice(analysis),
            greetingOnceKnown = if (introducing) greeting(analysis.analyzedAt, zone, serious) else null,
        )
    }

    /** Shown while no location is available. Contains no weather claims. */
    fun locationNeededBriefing(introducing: Boolean = false): Briefing = Briefing(
        listOf(if (introducing) "Merhaba! Ben Pofuduk." else "Merhaba!", "Havayı anlatabilmem için önce nerede olduğunu bilmem gerekiyor."),
        CharacterMood.IDLE, WeatherTheme.CLOUDY, greetingOnceKnown = if (introducing) "Merhaba!" else null,
    )

    /** Spoken when no data could be obtained. Never invents values. */
    fun unavailableBriefing(reason: String): Briefing = Briefing(
        listOf("Üzgünüm, şu an hava durumu bilgisine ulaşamadım.", reason, "Biraz sonra tekrar deneyelim mi?"),
        CharacterMood.ERROR, WeatherTheme.CLOUDY,
    )

    // Pieces

    internal fun greeting(at: Instant, zone: ZoneId, serious: Boolean, introducing: Boolean = false): String {
        val hour = at.hour(zone)
        val base = when (hour) {
            in 5..10 -> "Günaydın"
            in 11..16 -> "İyi günler"
            in 17..21 -> "İyi akşamlar"
            else -> "Merhaba"
        }
        if (serious) return if (introducing) "$base. Ben Pofuduk." else "$base."
        return when (style) {
            PersonalityStyle.FRIENDLY -> if (introducing) "$base! Ben Pofuduk, havayı senin için kontrol ettim."
            else "$base! Senin için hava durumunu inceledim."
            PersonalityStyle.PLAYFUL -> if (introducing) "$base! Ben Pofuduk, bulutlarla konuştum bile."
            else "$base! Bulutlarla konuştum bile."
            PersonalityStyle.CALM -> {
                val look = if (hour >= 17) "Bu akşamın ve yarının havasına birlikte bakalım." else "Bugünün havasına birlikte bakalım."
                if (introducing) "$base. Ben Pofuduk. $look" else "$base. $look"
            }
        }
    }

    internal fun currentSentence(a: WeatherAnalysis): String {
        val place = TurkishGrammar.locative(a.place.name)
        val temp = TurkishFormatting.temperature(a.current.temperature)
        val condition = TurkishFormatting.conditionName(a.current.condition, a.current.isDay)
        return "$place şu an $temp, hava $condition."
    }

    /**
     * Only the hours still ahead are worth telling: the whole day in the morning,
     * the rest of the day in the afternoon, tonight's low in the evening.
     */
    internal fun rangeSentence(a: WeatherAnalysis): String? {
        val now = a.current.temperature
        return when (a.briefingTime) {
            BriefingTime.MORNING -> fullDayRangeSentence(a)
            BriefingTime.AFTERNOON -> {
                val lo = a.restOfDayLow ?: return null
                val hi = a.restOfDayHigh ?: return null
                when {
                    hi >= now + 2 -> "Günün geri kalanında sıcaklık ${TurkishFormatting.temperature(hi)} kadar çıkabilir."
                    lo <= now - 2 -> "Akşama doğru sıcaklık ${TurkishFormatting.temperature(lo)} civarına düşecek."
                    else -> "Günün geri kalanında sıcaklık pek değişmeyecek."
                }
            }
            BriefingTime.EVENING, BriefingTime.NIGHT -> {
                val lo = a.tonightLow ?: return null
                val whenText = if (a.briefingTime == BriefingTime.EVENING) "Bu gece" else "Sabaha karşı"
                if (lo <= now - 2) "$whenText sıcaklık ${TurkishFormatting.temperature(lo)} civarına düşecek."
                else "$whenText sıcaklık ${TurkishFormatting.temperature(lo)} civarında olacak."
            }
        }
    }

    internal fun tomorrowSentence(a: WeatherAnalysis): String? {
        val t = a.tomorrow ?: return null
        val lo = TurkishFormatting.temperature(t.low).replace(" derece", "")
        var sentence = if (t.low.roundedInt() == t.high.roundedInt()) {
            "Yarın sıcaklık ${TurkishFormatting.temperature(t.high)} civarında"
        } else {
            "Yarın sıcaklık $lo ile ${TurkishFormatting.temperature(t.high)} arasında"
        }
        val noun = when (t.condition) {
            WeatherCondition.THUNDERSTORM -> "gök gürültülü sağanak"
            WeatherCondition.SNOW -> "kar"
            WeatherCondition.SLEET -> "karla karışık yağmur"
            WeatherCondition.HAIL -> "dolu"
            else -> "yağış"
        }
        val percent = t.precipitationProbability?.let { ", ihtimali yüzde $it" } ?: ""
        sentence += when {
            t.precipitationLikely -> "; $noun bekleniyor$percent."
            t.precipitationPossible -> "; $noun ihtimali var ama kesin değil$percent."
            else -> ", yağış beklenmiyor."
        }
        return sentence
    }

    internal fun fullDayRangeSentence(a: WeatherAnalysis): String? {
        val minT = a.minTemperature ?: return null
        val maxT = a.maxTemperature ?: return null
        if (minT.roundedInt() == maxT.roundedInt()) {
            return "Gün boyunca sıcaklık ${TurkishFormatting.temperature(maxT)} civarında."
        }
        var sentence = "Bugün sıcaklık ${TurkishFormatting.temperature(minT).replace(" derece", "")} ile " +
            "${TurkishFormatting.temperature(maxT)} arasında olacak."
        if (a.temperatureSwingIsNotable) sentence += " Sabahla akşam arasındaki farka dikkat."
        return sentence
    }

    internal fun precipitationSentences(a: WeatherAnalysis): List<String> {
        val zone = a.place.timeZone
        val p = a.precipitation
        if (p == null) {
            if (!a.hasHourlyCoverage) return emptyList()
            // It is precipitating now but the coming hours are dry: never say "no precipitation"
            // right after "hava yağmurlu / gök gürültülü sağanaklı".
            if (a.current.condition.isPrecipitation) {
                return listOf(
                    when (a.briefingTime) {
                        BriefingTime.MORNING -> "Şu anki yağışın ardından bugün başka yağış beklenmiyor."
                        BriefingTime.AFTERNOON -> "Şu anki yağışın ardından günün geri kalanında yağış beklenmiyor."
                        BriefingTime.EVENING -> "Şu anki yağışın ardından bu akşam başka yağış beklenmiyor."
                        BriefingTime.NIGHT -> "Şu anki yağışın ardından bu gece başka yağış beklenmiyor."
                    },
                )
            }
            return listOf(
                when (a.briefingTime) {
                    BriefingTime.MORNING -> "Bugün için yağış beklenmiyor."
                    BriefingTime.AFTERNOON -> "Günün geri kalanında yağış beklenmiyor."
                    BriefingTime.EVENING -> "Bu akşam için yağış beklenmiyor."
                    BriefingTime.NIGHT -> "Bu gece için yağış beklenmiyor."
                },
            )
        }
        val start = TurkishFormatting.clockTime(p.start, zone)
        val startsNow = !p.start.isAfter(a.analyzedAt)
        val noun = when (p.kind) {
            PrecipitationKind.RAIN -> "yağmur"
            PrecipitationKind.SNOW -> "kar"
            PrecipitationKind.SLEET -> "karla karışık yağmur"
            PrecipitationKind.THUNDERSTORM -> "gök gürültülü sağanak"
            PrecipitationKind.HAIL -> "dolu"
        }

        // Precipitating now while the forecast's period starts later (the forecast missed this shower).
        val nowNoun = precipitationNoun(a.current.condition)
        val change = PrecipitationWords.change(a.current.condition, p, underWay = startsNow)

        if (!p.isLikely) {
            val probabilityText = p.maxProbability?.let { " yüzde $it civarında" } ?: ""
            if (a.laterPrecipitation != null && nowNoun != null) {
                val also = if (change == PrecipitationWords.Change.SAME) " da" else ""
                return listOf("Şu sıralar $nowNoun var. Saat $start sonrasında$also $noun ihtimali$probabilityText.")
            }
            if (startsNow && nowNoun != null && change == PrecipitationWords.Change.OTHER) {
                return listOf("Şu sıralar $nowNoun var. Önümüzdeki saatlerde $noun ihtimali$probabilityText.")
            }
            if (startsNow && nowNoun != null) {
                val chance = if (probabilityText.isEmpty()) "" else ", yağış ihtimali$probabilityText"
                return listOf("Şu sıralar $nowNoun var; sürüp sürmeyeceği kesin değil$chance.")
            }
            val whenText = if (startsNow) "Önümüzdeki saatlerde" else "Saat $start sonrasında"
            return listOf("$whenText $noun ihtimali$probabilityText. Kesin değil ama hazırlıklı olmakta fayda var.")
        }

        val result = mutableListOf<String>()
        // The umbrella sentence tells how long the possible hours after the likely ones go on: one end, not two.
        val endIsToldLater = a.umbrella.tellsLaterEnd(p.end)
        fun lasting(hours: Int, words: String): String? = when {
            endIsToldLater -> null
            p.lastsUntilEndOfDay -> "gün sonuna kadar sürebilir"
            hours >= 2 -> "yaklaşık $hours $words"
            else -> null
        }
        val duration = lasting(p.durationHours, "saat sürebilir")
        val durationText = duration?.let { " ve $it" } ?: ""
        val relation = a.laterPrecipitation
        when {
            nowNoun != null && relation == LaterPrecipitationRelation.RESUMES -> {
                val next = if (change == PrecipitationWords.Change.SAME) "yeniden başlaması" else PrecipitationWords.noun(p.kind)
                result += "Şu anki $nowNoun ara verebilir; saat $start civarında $next bekleniyor$durationText."
            }
            nowNoun != null && relation == LaterPrecipitationRelation.CONTINUES && change != PrecipitationWords.Change.OTHER -> {
                // Same precipitation going on: no new "start" time, just how long it may last.
                val hoursLeft = max(1, (p.end.secondsSince(a.analyzedAt) / 3600).roundedInt())
                result += PrecipitationWords.goingOn(
                    "Şu sıralar $nowNoun var", change, p.kind, lasting = lasting(hoursLeft, "saat daha sürebilir"),
                )
            }
            nowNoun != null && relation != null -> {
                val becoming = if (change == PrecipitationWords.Change.OTHER) PrecipitationWords.turningInto(p.kind) else "kuvvetlenmesi"
                result += "Şu sıralar $nowNoun var; saat $start civarında $becoming bekleniyor$durationText."
            }
            nowNoun != null && startsNow ->
                result += PrecipitationWords.goingOn("Şu sıralar $nowNoun var", change, p.kind, lasting = duration)
            startsNow -> result += "Şu sıralar $noun var$durationText."
            else -> result += "Saat $start civarında $noun başlaması bekleniyor$durationText."
        }

        val isToldAsNow = startsNow || relation == LaterPrecipitationRelation.CONTINUES
        when {
            p.kind == PrecipitationKind.THUNDERSTORM -> result += "Gök gürültüsü sırasında açık alanlarda bulunmamaya özen göster."
            p.kind == PrecipitationKind.HAIL -> result += "Dolu sırasında açık alanlarda bulunmamaya özen göster."
            p.intensity == PrecipitationIntensity.HEAVY -> result += "Yağışın yer yer kuvvetli olması bekleniyor."
            isToldAsNow && PrecipitationWords.contradicts(p.intensity, a.current.condition) -> Unit
            p.intensity == PrecipitationIntensity.MODERATE -> result += "Orta şiddette bir yağış bekleniyor."
            p.intensity == PrecipitationIntensity.LIGHT -> result += "Hafif bir yağış bekleniyor."
            else -> Unit
        }
        if (p.kind != PrecipitationKind.SNOW) {
            WeatherSummaryEngine.totalSentence(a.restOfDayPrecipitationMm)?.let { result += it }
        }
        return result
    }

    companion object {
        /** What is falling right now, as a noun ("Şu sıralar yağmur var"); null when dry. */
        internal fun precipitationNoun(condition: WeatherCondition): String? = when (condition) {
            WeatherCondition.DRIZZLE -> "çisenti"
            WeatherCondition.RAIN -> "yağmur"
            WeatherCondition.HEAVY_RAIN -> "kuvvetli yağmur"
            WeatherCondition.THUNDERSTORM -> "gök gürültülü sağanak"
            WeatherCondition.SNOW -> "kar"
            WeatherCondition.SLEET -> "karla karışık yağmur"
            WeatherCondition.HAIL -> "dolu"
            else -> null
        }
    }

    fun windSentence(wind: WindOutlook): String {
        val speed = wind.maxSpeedKmh.roundedInt()
        var sentence = "Rüzgâr saatte $speed kilometreye kadar çıkabilir"
        val gust = wind.maxGustKmh
        if (gust != null && gust > wind.maxSpeedKmh + 5) {
            sentence += ", ani esintiler ${gust.roundedInt()} kilometreyi bulabilir"
        }
        return "$sentence. Açık alanlarda dikkatli ol."
    }

    /**
     * For a sky that invites you out while the air does not, as a lead to a tip; null when the usual
     * closing fits. [feelsLike] is the range the clothing advice was built on, so the two cannot disagree.
     */
    internal fun outing(a: WeatherAnalysis, feelsLike: ClosedFloatingPointRange<Double>?): Pair<String, String>? {
        val sunny = a.outlookTheme == WeatherTheme.SUNNY
        if (!sunny && !(a.outlookTheme == WeatherTheme.CLOUDY && a.precipitation == null)) return null
        val rules = ClothingRules.DEFAULT
        val lowest = feelsLike?.start ?: a.current.feelsLike
        val highest = feelsLike?.endInclusive ?: a.current.feelsLike

        val (air, tip) = when {
            highest < rules.cool -> "soğuk" to "sıkı giyin"
            lowest < rules.cool && highest < rules.mild -> "serin" to "üzerine bir şey al"
            highest >= 32 -> "çok sıcak" to "gölgede kalmaya ve su içmeye özen göster"
            else -> return null
        }

        val lead = if (sunny) {
            when (style) {
                PersonalityStyle.PLAYFUL -> "Güneş bizimle, yürüyüş de olur; ama hava $air"
                PersonalityStyle.CALM -> "Dışarı çıkmak için uygun bir gün, ancak hava $air"
                PersonalityStyle.FRIENDLY -> "Dışarı çıkmak için güzel bir gün, ama hava $air"
            }
        } else {
            val but = if (style == PersonalityStyle.CALM) "ancak" else "ama"
            "Dışarı çıkabilirsin, $but hava $air"
        }
        return lead to tip
    }

    internal fun closing(
        theme: WeatherTheme,
        serious: Boolean,
        precipitation: PrecipitationOutlook?,
        briefingTime: BriefingTime = BriefingTime.MORNING,
    ): String {
        if (serious) return "Şakayı bir kenara bırakalım; lütfen dikkatli ol ve gereksiz yere dışarı çıkma."
        // "Great day to go out" makes no sense once the day is over.
        if (briefingTime.looksAhead && (theme == WeatherTheme.SUNNY || theme == WeatherTheme.CLOUDY)) {
            return when (style) {
                PersonalityStyle.PLAYFUL -> "Akşamın tadını çıkar, yarın yine bulutlarla konuşurum!"
                PersonalityStyle.CALM -> "Keyifli bir akşam geçirmeni dilerim."
                PersonalityStyle.FRIENDLY -> "İyi akşamlar dilerim, yarın yine buradayım."
            }
        }
        return when (theme) {
            // The umbrella is not a matter of the character's look: it is said with its hours (see UmbrellaAdvisor).
            WeatherTheme.RAINY -> when (style) {
                PersonalityStyle.PLAYFUL -> "Ben uyardım, ıslanırsan beni suçlama!"
                PersonalityStyle.CALM -> "İyi bir gün geçirmeni dilerim."
                PersonalityStyle.FRIENDLY -> "Islanmadan, güzel bir gün geçirmeni dilerim!"
            }
            WeatherTheme.SNOWY -> if (style == PersonalityStyle.CALM) "Atkını ve montunu hazırlamanı öneririm."
            else "Ortalık beyaza bürünebilir. Atkını ve montunu hazırlamayı unutma!"
            WeatherTheme.WINDY -> when (style) {
                PersonalityStyle.PLAYFUL -> "Saçlarımız biraz dağılabilir, rüzgâr bugün oldukça hareketli!"
                PersonalityStyle.CALM -> "Dışarıdayken rüzgârı hesaba katmanı öneririm."
                PersonalityStyle.FRIENDLY -> "Bugün biraz rüzgârımız var, sıkı giyinmeyi unutma!"
            }
            WeatherTheme.SUNNY -> when (style) {
                PersonalityStyle.PLAYFUL -> "Güneş bizimle! Bence güzel bir yürüyüş için harika bir gün."
                PersonalityStyle.CALM -> "Dışarıda vakit geçirmek için uygun bir gün."
                PersonalityStyle.FRIENDLY -> "Harika bir gün! Dışarı çıkmak için güzel bir fırsat."
            }
            WeatherTheme.NIGHT -> "İyi dinlenmeler, yarın yine buradayım."
            WeatherTheme.CLOUDY -> when {
                style == PersonalityStyle.PLAYFUL -> "Bulutlar bugün bana benziyor, ama güzel bir gün geçirmek senin elinde!"
                precipitation == null -> "Sakin ve bulutlu bir gün. Güzel bir gün geçirmek yine de senin elinde!"
                else -> "Gün içinde gökyüzüne bir göz atmayı unutma."
            }
            WeatherTheme.STORMY -> "Lütfen dikkatli ol."
        }
    }

    internal fun restingMood(theme: WeatherTheme): CharacterMood = when (theme) {
        WeatherTheme.SUNNY -> CharacterMood.HAPPY
        WeatherTheme.SNOWY -> CharacterMood.CELEBRATING
        WeatherTheme.STORMY -> CharacterMood.WARNING
        WeatherTheme.NIGHT -> CharacterMood.SLEEPING
        WeatherTheme.RAINY, WeatherTheme.CLOUDY, WeatherTheme.WINDY -> CharacterMood.IDLE
    }

    internal fun advice(a: WeatherAnalysis): List<String> {
        val items = mutableListOf<String>()
        a.umbrella.note(a.place.timeZone)?.let { items += it }
        if (a.wind?.isStrong == true) items += "Rüzgâra karşı dikkatli ol"
        if (a.isHighUV) items += "Güneş kremi ve şapka iyi fikir"
        if (a.temperatureSwingIsNotable && a.briefingTime == BriefingTime.MORNING) {
            items += "Katmanlı giyin, gün içinde sıcaklık çok değişiyor"
        }
        if (a.feelsLikeIsNotable && a.current.feelsLike < a.current.temperature) items += "Olduğundan serin hissedilebilir"
        return items
    }
}
