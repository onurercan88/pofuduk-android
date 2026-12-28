package com.pofuduk.core.notification

import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.datetime.TurkishGrammar
import com.pofuduk.core.engine.CharacterPersonalityEngine
import com.pofuduk.core.engine.ClothingRecommendation
import com.pofuduk.core.engine.LaterPrecipitationRelation
import com.pofuduk.core.engine.PrecipitationIntensity
import com.pofuduk.core.engine.PrecipitationKind
import com.pofuduk.core.engine.PrecipitationOutlook
import com.pofuduk.core.engine.PrecipitationWords
import com.pofuduk.core.engine.WeatherAnalysis
import com.pofuduk.core.engine.WeatherThresholds
import com.pofuduk.core.model.Briefing
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.OfficialWarning
import com.pofuduk.core.model.WarningLevel
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.store.JsonStore
import com.pofuduk.core.store.KeyValueStore
import com.pofuduk.core.util.capitalizedFirstTurkish
import com.pofuduk.core.util.hour
import com.pofuduk.core.util.isSameDay
import com.pofuduk.core.util.localDate
import com.pofuduk.core.util.roundedInt
import com.pofuduk.core.util.secondsSince
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

/** "Pofuduk Günaydın" settings, stored on device. */
@Serializable
data class MorningBriefingSettings(
    val isEnabled: Boolean = true,
    /** Local minute of day (default 07:30). */
    val minuteOfDay: Int = 7 * 60 + 30,
    /** Speak automatically when the app is opened in the morning (otherwise text only). */
    val speaksAutomatically: Boolean = true,
    /** Also send a text notification at the chosen time (needs notification permission). */
    val sendsNotification: Boolean = false,
    /** "yyyy-MM-dd" of the last morning greeting shown, so it happens once per day. */
    val lastGreetedDay: String? = null,
) {
    companion object {
        val presets = listOf(7 * 60, 7 * 60 + 30, 8 * 60, 8 * 60 + 30)
    }
}

class MorningBriefingStore(store: KeyValueStore) {
    private val json = JsonStore(store, "pofuduk.morningBriefing", MorningBriefingSettings.serializer())
    fun load(): MorningBriefingSettings = json.load() ?: MorningBriefingSettings()
    fun save(s: MorningBriefingSettings) = json.save(s)
}

/** Builds the morning greeting/briefing and its optional notification. All facts come from the snapshot. */
class MorningBriefingEngine(
    val thresholds: WeatherThresholds = WeatherThresholds.DEFAULT,
    /** Morning greeting window ends at this local hour. */
    val morningEndsHour: Int = 12,
) {
    /** True between the chosen time and noon, once per day. */
    fun shouldGreet(now: Instant, settings: MorningBriefingSettings, zone: ZoneId): Boolean {
        if (!settings.isEnabled || settings.lastGreetedDay == dayKey(now, zone)) return false
        val z = now.atZone(zone)
        val minute = z.hour * 60 + z.minute
        return minute >= settings.minuteOfDay && minute < morningEndsHour * 60
    }

    /** "Tekrar dinle" tells the greeting of [greetedAt] again while it is still that morning; later "Günaydın!" would be wrong. */
    fun canRepeat(greetedAt: Instant, now: Instant, zone: ZoneId): Boolean =
        now.isSameDay(greetedAt, zone) && now.hour(zone) < morningEndsHour

    /** Opened between five and eleven, he is still asleep and wakes up before he speaks (iOS `isMorning`). */
    fun isWakeUpTime(now: Instant, zone: ZoneId): Boolean = now.hour(zone) in 5 until 11

    // Spoken briefing

    /** [introducing]: he says who he is, once ([com.pofuduk.core.model.IntroductionStore]). */
    fun briefing(
        snapshot: WeatherSnapshot,
        analysis: WeatherAnalysis,
        warnings: List<OfficialWarning> = emptyList(),
        clothing: ClothingRecommendation?,
        now: Instant,
        introducing: Boolean = false,
    ): Briefing {
        val zone = snapshot.place.timeZone
        val active = warnings.filter { it.isActive(now) && it.level > WarningLevel.GREEN }.sortedByDescending { it.level }
        val serious = (active.firstOrNull()?.level ?: WarningLevel.GREEN) >= WarningLevel.ORANGE ||
            analysis.outlookTheme == WeatherTheme.STORMY
        val p = analysis.precipitation
        val s = mutableListOf<String>()

        val greeting = if (serious) "Günaydın." else "Günaydın!"
        s += if (introducing) "$greeting Ben Pofuduk." else greeting
        if (!serious && p == null && (analysis.outlookTheme == WeatherTheme.SUNNY || analysis.outlookTheme == WeatherTheme.CLOUDY) &&
            analysis.wind?.isStrong != true
        ) {
            s += "Bugün senin için güzel bir gün olabilir."
        }
        if (snapshot.source == WeatherDataSource.DEMO) s += "Şu an örnek verilerle konuşuyorum, bu gerçek bir tahmin değil."
        if (analysis.isStale) {
            s += "Bu bilgiler saat ${TurkishFormatting.clockTime(analysis.retrievedAt, zone)} itibarıyla alındı, güncel olmayabilir."
        }
        for (w in active.take(2)) {
            s += "Dikkat! Bulunduğun bölge için MGM tarafından ${w.level.turkishName} seviyede meteorolojik uyarı yayımlanmış."
            s += "${w.hazard} bekleniyor. Lütfen resmi uyarının detaylarını incelemeyi unutma."
        }

        // Temperature arc: morning start → afternoon peak.
        val today = snapshot.hourly.filter { it.time.isSameDay(now, zone) }
        val nowHour = now.hour(zone)
        val morning = today.filter { it.time.hour(zone) >= maxOf(nowHour, 7) && it.time.hour(zone) <= 9 }.map { it.temperature }
        val afternoon = today.filter { it.time.hour(zone) in 12..17 }.map { it.temperature }
        val place = TurkishGrammar.locative(snapshot.place.name)
        if (nowHour < 10 && morning.isNotEmpty()) {
            s += "$place sabah ${TurkishFormatting.temperature(morning.first())}yle başlıyoruz."
        } else {
            s += "$place şu an ${TurkishFormatting.temperature(analysis.current.temperature)}."
        }
        val peak = afternoon.maxOrNull()
        if (peak != null) {
            val start = morning.firstOrNull() ?: analysis.current.temperature
            s += if (peak - start >= 2) "Öğleden sonra sıcaklık ${TurkishFormatting.temperature(peak)}ye çıkıyor."
            else "Gün boyunca sıcaklık ${TurkishFormatting.temperature(peak)} civarında."
        }

        // Rain. Precipitating now: never "başlıyor"/"beklenmiyor" as if it were dry (see LaterPrecipitationRelation).
        val nowNoun = CharacterPersonalityEngine.precipitationNoun(analysis.current.condition)
        if (p != null && nowNoun != null) {
            s += rainNow(nowNoun, analysis, p, zone, now)
            if (p.isLikely && p.intensity == PrecipitationIntensity.HEAVY) s += "Yağışın yer yer kuvvetli olması bekleniyor."
        } else if (p == null && analysis.hasHourlyCoverage && nowNoun != null) {
            s += "Şu sıralar $nowNoun var; ardından gün boyu başka yağış beklenmiyor."
        } else if (p != null) {
            val part = dayPartPhrase(p.start.hour(zone))
            val noun = when (p.kind) {
                PrecipitationKind.SNOW -> "kar"
                PrecipitationKind.THUNDERSTORM -> "gök gürültülü sağanak"
                PrecipitationKind.HAIL -> "dolu"
                else -> "yağmur"
            }
            if (p.isLikely) {
                s += "Ancak $part $noun bekleniyor."
                if (p.intensity == PrecipitationIntensity.HEAVY) s += "Yağışın yer yer kuvvetli olması bekleniyor."
            } else {
                s += "${part.capitalizedFirstTurkish()} $noun ihtimali var, ama kesin değil."
            }
        } else if (analysis.hasHourlyCoverage) {
            s += "Gün boyu yağış beklenmiyor."
        }
        s += analysis.umbrellaSentences

        analysis.wind?.takeIf { it.isStrong }?.let { s += CharacterPersonalityEngine().windSentence(it) }
        if (analysis.isHighUV && analysis.uvMax != null) {
            s += "Öğle saatlerinde UV indeksi ${analysis.uvMax.roundedInt()} seviyesine çıkıyor, güneş kremini unutma."
        }
        if (clothing != null && clothing.isNoteworthy) s += clothing.briefingSentence

        s += when {
            serious -> "Lütfen dikkatli ol ve gereksiz yere dışarı çıkma."
            p?.isLikely == true && p.kind == PrecipitationKind.SNOW -> "Dışarı çıkacaksan sıkı giyin!"
            else -> "Güzel bir gün geçirmeni dilerim!"
        }

        return Briefing(
            s, if (serious) CharacterMood.WARNING else CharacterMood.HAPPY, analysis.theme,
            greetingOnceKnown = if (introducing) greeting else null,
        )
    }

    // Notification

    /**
     * The coming mornings at the chosen time of the phone's clock ([zone]). A morning whose forecast is from that day or
     * the day before tells it, with the time it was made; the others only say good morning and claim nothing.
     */
    fun notifications(snapshot: WeatherSnapshot?, settings: MorningBriefingSettings, now: Instant, zone: ZoneId): List<PlannedNotification> {
        if (!settings.isEnabled || !settings.sendsNotification) return emptyList()
        val time = LocalTime.of(settings.minuteOfDay / 60, settings.minuteOfDay % 60)
        return (0..MORNINGS_AHEAD).mapNotNull { offset ->
            // By the clock, also on the day the clocks change.
            val fire = now.localDate(zone).plusDays(offset.toLong()).atTime(time).atZone(zone).toInstant()
            if (!fire.isAfter(now)) return@mapNotNull null
            PlannedNotification(
                // The minute is part of the id: a time changed after today's notification is a new one.
                "morningBriefing-${dayKey(fire, zone)}-${settings.minuteOfDay}", NotificationCategory.MORNING_BRIEFING,
                fire, "Günaydın! ☀️", forecastText(snapshot, fire, zone) ?: REMINDER, false,
            )
        }.take(MORNINGS_AHEAD)
    }

    /** Null when the forecast is older than the day before, or does not reach that day. */
    private fun forecastText(snapshot: WeatherSnapshot?, fire: Instant, zone: ZoneId): String? {
        if (snapshot == null || snapshot.source == WeatherDataSource.DEMO) return null
        // The day of the phone's calendar, looked up in the place's.
        val date = fire.localDate(zone)
        val days = ChronoUnit.DAYS.between(snapshot.retrievedAt.localDate(zone), date)
        if (days !in 0..1) return null
        val day = snapshot.daily.firstOrNull { it.date.localDate(snapshot.place.timeZone) == date } ?: return null
        var body = "Bugün ${TurkishFormatting.temperature(day.minTemperature).replace(" derece", "")} ile " +
            "${TurkishFormatting.temperature(day.maxTemperature)} arası, ${TurkishFormatting.conditionName(day.condition)}."
        val prob = day.precipitationProbability
        if (prob != null && prob >= thresholds.possiblePrecipitationProbability) body += " Yağış ihtimali %$prob."
        val time = (if (days == 1L) "dün " else "") + TurkishFormatting.clockTime(snapshot.retrievedAt, zone)
        return "$body Ayrıntılar için Pofuduk'u aç. Kaynak: ${snapshot.source.attribution} tahmini, $time itibarıyla."
    }

    companion object {
        /**
         * How many mornings are scheduled ahead. Nothing guarantees that the app gets to run in between, so the next
         * morning may not wait for a fresh forecast; after a week without the app the notifications end.
         */
        const val MORNINGS_AHEAD = 7
        /** Whether a morning that is already on its way still belongs to [settings] (the time may have been changed since). */
        fun isWanted(id: String, settings: MorningBriefingSettings): Boolean =
            settings.isEnabled && settings.sendsNotification && id.endsWith("-${settings.minuteOfDay}")

        internal const val REMINDER = "Bugün hava nasıl olacak? Pofuduk'u aç, sana anlatsın."

        fun dayKey(instant: Instant, zone: ZoneId): String {
            val d = instant.localDate(zone)
            return String.format(Locale.ROOT, "%04d-%02d-%02d", d.year, d.monthValue, d.dayOfMonth)
        }

        /** It is falling now and the rest of the day has a wet period [p], under way or still ahead. */
        private fun rainNow(nowNoun: String, a: WeatherAnalysis, p: PrecipitationOutlook, zone: ZoneId, now: Instant): String {
            val part = dayPartPhrase(p.start.hour(zone))
            val relation = a.laterPrecipitation
            val change = PrecipitationWords.change(a.current.condition, p, underWay = relation == null)
            val isMilder = change == PrecipitationWords.Change.MILDER
            val isOther = change == PrecipitationWords.Change.OTHER
            val coming = PrecipitationWords.noun(p.kind)
            val start = "Şu sıralar $nowNoun var"
            val goingOn = if (isMilder) "; yağışın bir süre daha sürmesi bekleniyor" else " ve bir süre daha sürmesi bekleniyor"
            if (p.isLikely && relation != null) {
                return when {
                    relation == LaterPrecipitationRelation.RESUMES -> {
                        val next = if (change == PrecipitationWords.Change.SAME) "yeniden başlaması" else coming
                        "Şu anki $nowNoun ara verebilir; $part $next bekleniyor."
                    }
                    isOther -> "$start; $part ${PrecipitationWords.turningInto(p.kind)} bekleniyor."
                    relation == LaterPrecipitationRelation.INTENSIFIES -> "$start; $part kuvvetlenmesi bekleniyor."
                    else -> "$start$goingOn."
                }
            }
            // Still ahead and only possible. In the morning itself "sabah saatlerinde de" would say nothing.
            if (relation != null && part != dayPartPhrase(now.hour(zone))) {
                return if (isOther) "$start; $part $coming da olabilir, ama kesin değil."
                else "$start; $part ${if (part.endsWith("e")) "de" else "da"} $coming olabilir, ama kesin değil."
            }
            return when {
                isOther -> "$start; $coming da ${if (p.isLikely) "bekleniyor" else "olabilir, ama kesin değil"}."
                !p.isLikely -> "$start; sürüp sürmeyeceği kesin değil."
                p.lastsUntilEndOfDay -> "$start${if (isMilder) "; yağış" else " ve"} gün sonuna kadar sürebilir."
                p.end.secondsSince(now) > 3600 -> "$start$goingOn."
                else -> "$start."
            }
        }

        fun dayPartPhrase(hour: Int): String = when (hour) {
            in 5..10 -> "sabah saatlerinde"
            in 11..13 -> "öğle saatlerinde"
            in 14..17 -> "öğleden sonra"
            in 18..21 -> "akşam"
            else -> "gece"
        }
    }
}
