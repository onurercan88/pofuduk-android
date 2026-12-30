package com.pofuduk.core.clip

import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.datetime.TurkishGrammar
import com.pofuduk.core.engine.CharacterPersonalityEngine
import com.pofuduk.core.engine.DayOutlook
import com.pofuduk.core.engine.DayOutlookEngine
import com.pofuduk.core.engine.DayQuarter
import com.pofuduk.core.engine.RainExpectation
import com.pofuduk.core.engine.WeatherSummaryEngine
import com.pofuduk.core.engine.WindLevel
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.provider.WeatherProvider
import com.pofuduk.core.util.TurkishLocale
import com.pofuduk.core.util.capitalizedFirstTurkish
import com.pofuduk.core.util.plusSeconds
import com.pofuduk.core.util.roundedInt
import com.pofuduk.core.util.startOfDay
import java.time.Instant

// Port of the iOS `WeatherClip.swift`.

/**
 * Whom Pofuduk greets in a clip. Fixed choices on purpose: with free text anybody could make him say anything. All that can be typed is
 * a name ([ClipName]).
 */
enum class ClipRecipient(val title: String) {
    EVERYONE("Herkese"), MOTHER("Anneme"), FATHER("Babama"), LOVED_ONE("Sevdiğime"), FRIEND("Arkadaşıma");

    /** Nobody calls his mother by her name. */
    val takesName: Boolean get() = this != MOTHER && this != FATHER

    /** The names stand in it without an ending: it would have to follow their vowels. */
    internal fun greeting(receiver: ClipName?): String {
        val name = receiver?.let { " ${it.text}" }.orEmpty()
        return when (this) {
            EVERYONE -> "Merhaba$name, ben Pofuduk!"
            MOTHER -> "Anneciğim, merhaba!"
            FATHER -> "Babacığım, merhaba!"
            LOVED_ONE -> "Canım$name, merhaba!"
            FRIEND -> "Canım arkadaşım$name, merhaba!"
        }
    }

    internal fun regards(sender: ClipName): String =
        if (this == EVERYONE) "${sender.text} selam gönderdi!" else "${sender.text} sana selam gönderdi!"

    /** Who sends his regards by name also loves by name: "Seni çok seviyorum!" would be Pofuduk himself then. */
    internal fun farewell(sender: ClipName?): String? = when (this) {
        EVERYONE -> null
        MOTHER, FATHER, LOVED_ONE -> sender?.let { "${it.text} seni çok seviyor!" } ?: "Seni çok seviyorum!"
        FRIEND -> "Kendine iyi bak!"
    }

    /**
     * The last sentence, for whoever receives the video, on whatever phone. It names no platform (Apple's Guideline 2.3.10 forbids it on
     * iOS). His name is in it where the greeting has not told it.
     */
    val invitation: String get() =
        if (this == EVERYONE) "Beni telefonuna ücretsiz yükleyebilirsin!" else "Beni telefonuna ücretsiz yükleyebilirsin, adım Pofuduk!"
}

/** What a clip to share says and shows: tomorrow's weather, told by Pofuduk. */
data class WeatherClip(
    val theme: WeatherTheme,
    /** The city only: a clip may end up anywhere, and the district would say where its sender lives. */
    val place: String,
    /** "25 Aralık Cuma": a clip is still around when "yarın" is over. */
    val date: String,
    /** "Yağmurlu", "Sabah yağmurlu", "Kar ihtimali" */
    val condition: String,
    /** "10° / 15°" */
    val temperatures: String,
    /** Spoken, and shown as they are. The last one is the recipient's [ClipRecipient.invitation]. */
    val sentences: List<String>,
)

/** Fixed words of the clips and their screen. */
object WeatherClipTexts {
    const val CARD_TITLE = "Pofuduk'tan Video Gönder"
    const val CARD_SUBTITLE = "Yarının havasını sevdiklerine Pofuduk anlatsın"
    const val BRAND = "Pofuduk · Konuşan Hava Durumu"
    const val OUTRO_TITLE = "Pofuduk"
    /** In every picture. Clips always tell Open-Meteo's forecast: its licence lets everybody pass it on when it is named. */
    const val CREDIT = "Hava verisi: Open-Meteo.com (CC BY 4.0) · Ses: yapay zekâ"
    /** Goes along as a message, where the app that receives the clip takes one. */
    const val MESSAGE = "Pofuduk'tan sana hava durumu ☁️ (Hava verisi: https://open-meteo.com)"

    const val WHO = "Kime?"
    /** The two names, and what stands under their fields. */
    const val RECEIVER_NAME = "Kimin adını söylesin?"
    const val SENDER_NAME = "Kimden?"
    const val OPTIONAL = "İsteğe bağlı"
    const val MAKE = "Videoyu hazırla"
    const val SHARE = "Paylaş"
    const val AGAIN = "Yenisini yap"
    const val CANCEL = "Vazgeç"
    const val FETCHING = "Yarının havasına bakıyorum…"
    const val NO_FORECAST = "Yarının tahminine şu an ulaşamadım. İnternetini kontrol edip tekrar dener misin?"
    const val FAILED = "Videoyu bu sefer hazırlayamadım. Tekrar dener misin?"
    const val INTERRUPTED = "Video hazırlanırken uygulamadan çıkıldı. Tekrar dener misin?"
    const val NOTE = "Video telefonunda hazırlanır ve sen paylaşmadan hiçbir yere gitmez. İçinde yalnızca şehrin adı ve " +
        "yazdığın isimler geçer; isimler kaydedilmez. Tahmini Open-Meteo.com verir; ana ekrandakinden biraz farklı olabilir."

    /** [done]: 0...1 */
    fun progress(done: Double): String = "Pofuduk videonu hazırlıyor… %${(done * 100).toInt().coerceIn(0, 99)}"
}

/** The forecast a clip tells: always Open-Meteo's, which every picture names ([WeatherClipTexts.CREDIT]). */
class ClipForecast(private val openMeteo: WeatherProvider) {
    /** [home]: what the home screen shows, taken as it is when nobody else had a part in it. */
    suspend fun snapshot(home: WeatherSnapshot, now: Instant): WeatherSnapshot =
        if (home.source == WeatherDataSource.OPEN_METEO && home.crossCheckSource == null && !home.isStale(now)) home
        else openMeteo.fetchSnapshot(home.place)
}

/** Writes the clip about tomorrow. Facts only: what is merely possible is called possible, as on the "Yarın" card. */
class WeatherClipEngine(private val outlook: DayOutlookEngine = DayOutlookEngine()) {
    /** [time]: "sabah ve akşam"; null when no hour says when. */
    private class Falling(val condition: WeatherCondition, val noun: String, val isLikely: Boolean, val time: String? = null) {
        /** "sabah yağmur", "akşam kar yağışı ihtimali" */
        val said: String get() = listOfNotNull(time, noun, if (isLikely) null else "ihtimali").joinToString(" ")
    }

    /**
     * null when the forecast does not reach tomorrow.
     *
     * @param receiver whom he greets by name, where the recipient [ClipRecipient.takesName].
     * @param sender who sends his regards.
     */
    fun clip(snapshot: WeatherSnapshot, recipient: ClipRecipient, now: Instant, receiver: ClipName? = null, sender: ClipName? = null): WeatherClip? {
        val day = outlook.tomorrow(snapshot, now) ?: return null
        // The card's night begins at the midnight that ends the day, so it has another date than the clip.
        val parts = day.parts.filter { it.slot != DayQuarter.Slot.NIGHT }
        val falling = falling(day, parts, snapshot.hourly)
        // One foggy hour before dawn does not make a foggy day: dry days are named after most of their parts.
        val sky = if (parts.isEmpty()) day.condition else DayOutlookEngine.condition(parts.map { it.condition })
        // Snow that is only possible must not hide the rain that is likely.
        val notable = falling.filter { it.isLikely }.ifEmpty { falling }
        val condition = if (notable.isEmpty()) sky else DayOutlookEngine.condition(notable.map { it.condition })
        val theme = theme(condition, day.wind)
        val word = when {
            falling.isEmpty() -> TurkishFormatting.conditionName(sky).capitalizedFirstTurkish()
            falling.any { it.isLikely } -> DayQuarter.shortName(condition, isDay = true)
            condition == WeatherCondition.SNOW -> "Kar ihtimali"
            else -> "Yağış ihtimali"
        }
        // One word cannot tell two things apart, and what falls in every part needs no time.
        val time = if (parts.all { it.condition.isPrecipitation }) null else falling.singleOrNull()?.time
        return WeatherClip(
            theme = theme,
            place = snapshot.place.name,
            date = TurkishFormatting.longDate(day.date, day.zone),
            condition = if (time == null) word else "$time ${word.lowercase(TurkishLocale)}".capitalizedFirstTurkish(),
            temperatures = "${minus(day.low)} / ${minus(day.high)}",
            sentences = listOfNotNull(
                recipient.greeting(receiver), sender?.let(recipient::regards), weather(snapshot.place.name, day, falling, sky),
                advice(theme, condition, day.high), recipient.farewell(sender), recipient.invitation,
            ),
        )
    }

    private fun minus(value: Double) = TurkishFormatting.shortTemperature(value).replace('-', '−')

    /** What the day brings and when, each thing once and in the order of the day; empty = nothing worth a warning. */
    private fun falling(day: DayOutlook, parts: List<DayQuarter>, hourly: List<HourlyForecast>): List<Falling> {
        val wet = parts.filter { it.condition.isPrecipitation }
        if (wet.isNotEmpty()) {
            val kinds = wet.map { (it.likelyCondition ?: it.condition) to it.isLikely }
            // Drizzle before or after rain is the same rain to whoever listens.
            val told = kinds.map { (condition, isLikely) ->
                (if (condition == WeatherCondition.DRIZZLE && (WeatherCondition.RAIN to isLikely) in kinds) WeatherCondition.RAIN else condition) to isLikely
            }
            return told.zip(wet).groupBy({ it.first }, { it.second.slot.adverb }).map { (kind, times) ->
                val (condition, isLikely) = kind
                val time = when {
                    times.size < parts.size -> times.joinToString(" ve ")
                    isWetAllDay(day, hourly, isLikely) -> "gün boyu"
                    else -> "sabah, öğlen ve akşam"
                }
                Falling(condition, noun(condition), isLikely, time)
            }
        }
        // No hour says when it falls: only a chance. Without hours the day as a whole decides.
        if (day.condition.isPrecipitation && day.parts.none { it.condition.isPrecipitation }) {
            return listOf(Falling(day.condition, noun(day.condition), day.parts.isEmpty() && day.rain == RainExpectation.LIKELY))
        }
        return if (day.parts.isEmpty() && day.rain != RainExpectation.NONE) listOf(Falling(WeatherCondition.RAIN, "yağış", isLikely = false)) else emptyList()
    }

    /** At least half of its hours are wet: one shower in each part does not last all day. What is told as certain needs hours that are. */
    private fun isWetAllDay(day: DayOutlook, hourly: List<HourlyForecast>, isLikely: Boolean): Boolean {
        val rain = WeatherSummaryEngine(outlook.thresholds)
        fun start(slot: DayQuarter.Slot) = day.date.startOfDay(day.zone).plusSeconds(slot.startHour * 3600.0)
        val hours = hourly.filter { !it.time.isBefore(start(DayQuarter.Slot.MORNING)) && it.time.isBefore(start(DayQuarter.Slot.NIGHT)) }
        val wet = hours.count {
            it.condition.isPrecipitation && (!isLikely || rain.effectiveProbability(it) >= outlook.thresholds.likelyPrecipitationProbability)
        }
        return wet * 2 >= hours.size
    }

    /** "Kar" alone is easily misheard, so it comes with its "yağışı" (the voice says it so anyway). */
    private fun noun(condition: WeatherCondition): String = when (condition) {
        WeatherCondition.SNOW -> "kar yağışı"
        WeatherCondition.HAIL -> "dolu yağışı"
        else -> CharacterPersonalityEngine.precipitationNoun(condition) ?: "yağış"
    }

    private fun weather(place: String, day: DayOutlook, falling: List<Falling>, sky: WeatherCondition): String {
        val where = "Yarın ${TurkishGrammar.locative(place)}"
        val high = "en fazla ${TurkishFormatting.temperature(day.high)}"
        return if (falling.isEmpty()) "$where hava ${TurkishFormatting.conditionName(sky)}, $high."
        else "$where ${falling.joinToString(", ") { it.said }} var, hava $high."
    }

    private fun theme(condition: WeatherCondition, wind: WindLevel?): WeatherTheme = when (condition) {
        WeatherCondition.THUNDERSTORM, WeatherCondition.HAIL -> WeatherTheme.STORMY
        WeatherCondition.SNOW, WeatherCondition.SLEET -> WeatherTheme.SNOWY
        WeatherCondition.DRIZZLE, WeatherCondition.RAIN, WeatherCondition.HEAVY_RAIN -> WeatherTheme.RAINY
        WeatherCondition.WINDY -> WeatherTheme.WINDY
        else -> when {
            wind != null && wind >= WindLevel.STRONG -> WeatherTheme.WINDY
            condition == WeatherCondition.CLEAR || condition == WeatherCondition.PARTLY_CLOUDY -> WeatherTheme.SUNNY
            else -> WeatherTheme.CLOUDY
        }
    }

    private fun advice(theme: WeatherTheme, condition: WeatherCondition, high: Double): String = when {
        condition == WeatherCondition.HAIL -> "Dolu yağarken dışarıda kalma!"
        theme == WeatherTheme.STORMY -> "Gök gürlerken dışarıda dikkatli ol!"
        condition == WeatherCondition.SLEET -> "Şemsiyeni al, sıkı da giyin!"
        theme == WeatherTheme.SNOWY -> "Atkını ve bereni takmayı unutma!"
        theme == WeatherTheme.RAINY -> "Şemsiyeni yanına almayı unutma!"
        theme == WeatherTheme.WINDY -> "Rüzgâra dikkat et, şapkan uçmasın!"
        condition == WeatherCondition.FOG -> "Yolda dikkatli ol!"
        high.roundedInt() >= 30 -> "Bol bol su içmeyi unutma!"
        high.roundedInt() <= 10 -> "Sıkı giyinmeyi unutma!"
        condition == WeatherCondition.CLEAR && high.roundedInt() >= 18 -> "Güneş gözlüğünü takmayı unutma!"
        else -> "Güzel bir gün seni bekliyor!"
    }
}
