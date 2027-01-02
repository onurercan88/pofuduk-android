package com.pofuduk.core.conversation

import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.engine.CharacterPersonalityEngine
import com.pofuduk.core.engine.WeatherThresholds
import com.pofuduk.core.longrange.LongRangeAnalysis
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.util.hour
import com.pofuduk.core.util.isSameDay
import com.pofuduk.core.util.localDate
import com.pofuduk.core.util.startOfHour
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.max

/**
 * What a "when will it ..." question asks about. [THUNDER]: thunderstorms; [HAIL]: hail, looked for first and, where the
 * forecast shows none, taken from the thunderstorms it comes with.
 */
enum class OutlookKind { SNOW, SUNNY, RAIN, THUNDER, HAIL }

/** One coming day of the long-range report, reduced to what such a question needs. */
data class OutlookDay(
    /** Start of the day in the place's time zone. */
    val date: Instant,
    val isPartial: Boolean = false,
    /** Share (%) of the scenarios with rain that day. */
    val rainChance: Int? = null,
    /** Share (%) of the scenarios with snow that day; null when the source had no snow information. */
    val snowChance: Int? = null,
)

/** The days of this report, for "Kar ne zaman yağacak?" and its kind. */
val LongRangeAnalysis.outlookDays: List<OutlookDay>
    get() = days.map { OutlookDay(it.date, it.isPartial, it.rainChance, it.snowChance) }

/** [offersLongRange]: the long-range report has days, so its screen can show the detail behind these sentences. */
data class WeatherOutlook(val sentences: List<String>, val offersLongRange: Boolean)

/**
 * "Kar ne zaman yağacak?", "Ne zaman güneşli günler olacak?", "Ne zaman yağmur yağacak?": looks at the coming days,
 * first in the regular forecast (days right after today, with the sky of each), then in the long-range report
 * (likelihoods only). Every claim is backed by a number or a condition of those; what the data does not hold is said
 * not to be known, never guessed. Port of iOS `WeatherOutlookEngine.swift`.
 */
class WeatherOutlookEngine(val thresholds: WeatherThresholds = WeatherThresholds.DEFAULT) {

    /**
     * [longRange]: the long-range days of the place; null when there are none (outside its coverage, or it failed).
     * [includeToday]: also say how it is now and today (the rain answer already did).
     */
    fun outlook(
        kind: OutlookKind, snapshot: WeatherSnapshot, longRange: List<OutlookDay>?, now: Instant, includeToday: Boolean = true,
    ): WeatherOutlook {
        val zone = snapshot.place.timeZone
        val today = now.localDate(zone)
        fun offset(date: Instant): Int = ChronoUnit.DAYS.between(today, date.localDate(zone)).toInt()

        // The regular forecast first; the long-range report only for the days after its last day.
        val ahead = snapshot.daily.filter { offset(it.date) > 0 }
        val lastDailyOffset = ahead.lastOrNull()?.let { offset(it.date) } ?: 0
        val far = longRange.orEmpty().filter { !it.isPartial && offset(it.date) > lastDailyOffset }
        val window = max(lastDailyOffset, far.lastOrNull()?.let { offset(it.date) } ?: 0)
        val hasLongRange = !longRange.isNullOrEmpty()
        // Days of the report that the regular forecast covers too: looked at for snow the forecast does not show.
        val nearby = longRange.orEmpty().filter { !it.isPartial && offset(it.date) in 1..lastDailyOffset }

        val sentences = mutableListOf<String>()
        // A hail answer looks for hail first. Only where the forecast shows none does it look at the thunderstorms hail
        // comes with, and then says so and ends with what that does not tell.
        val isHail = kind == OutlookKind.HAIL
        if (includeToday) {
            val (lead, answered) = todaySentences(kind, snapshot, now)
            sentences += lead
            if (answered) {
                if (isHail) sentences += HAIL_LOCAL_CAVEAT
                return WeatherOutlook(sentences, hasLongRange)
            }
        }

        fun `when`(date: Instant): String {
            val days = offset(date)
            return when {
                days <= 1 && !DayPart.namesTomorrow(now, zone) -> "yarın"
                days <= 6 -> "${TurkishFormatting.weekdayName(date, zone)} günü"
                else -> "${TurkishFormatting.dayMonth(date, zone)} ${TurkishFormatting.weekdayName(date, zone)}"
            }
        }
        fun sentenceStart(text: String) = text.replaceFirstChar { it.titlecase(Locale.forLanguageTag("tr-TR")) }
        fun chance(percent: Int?) = percent?.let { "; yağış ihtimali yüzde $it" } ?: ""
        val beyond = "Daha uzak günler için şu an tahminim yok."
        val nothingAhead = "Sonraki günler için şu an tahminim yok."
        val uncertain = "O kadar uzak günler daha belirsiz."
        // A day counts by its own forecast or by one of its hours: a rainy day may have a thunderstorm or hail in it.
        fun hoursOf(day: DailyForecast) = snapshot.hourly.filter { it.time.isSameDay(day.date, zone) }
        fun stormHour(day: DailyForecast) = firstStormHour(hoursOf(day))
        fun hailHour(day: DailyForecast) = firstHailHour(hoursOf(day))

        when (kind) {
            OutlookKind.SNOW -> {
                val snowDay = ahead.firstOrNull(::isSnow)
                val sleetDay = ahead.firstOrNull(::isSleet)
                val reported = (nearby + far).firstOrNull { (it.snowChance ?: 0) >= SNOWY_CHANCE }
                if (snowDay != null) {
                    sentences += "İlk kar ihtimali ${`when`(snowDay.date)} görünüyor${chance(snowDay.precipitationProbability)}."
                } else if (sleetDay != null) {
                    sentences += "Karla karışık yağmur ihtimali ${`when`(sleetDay.date)} görünüyor" +
                        "${chance(sleetDay.precipitationProbability)}."
                } else if (reported != null) {
                    if (offset(reported.date) <= lastDailyOffset) {
                        sentences += "Uzun vadeli tahminde ${`when`(reported.date)} için yüzde ${reported.snowChance} kar " +
                            "ihtimali var; günlük tahmin henüz kar göstermiyor."
                    } else {
                        sentences += "Uzun vadeli tahminde ilk kar ihtimali ${`when`(reported.date)} civarında görünüyor, " +
                            "yüzde ${reported.snowChance} kadar."
                        sentences += uncertain
                    }
                } else {
                    // "No snow" is only said for days something is known about.
                    val known = far.filter { it.snowChance != null }
                    val seen = max(lastDailyOffset, known.lastOrNull()?.let { offset(it.date) } ?: 0)
                    sentences += if (seen > 0) "Önümüzdeki $seen günde kar görünmüyor." else nothingAhead
                    if (far.isEmpty()) {
                        if (seen > 0) sentences += beyond
                    } else if (known.isEmpty()) {
                        sentences += "Uzun vadeli tahminde kar bilgisi yok."
                    } else {
                        sentences += if (known.size < far.size) "Daha uzak günler için kar bilgisi yok." else uncertain
                    }
                }
            }

            OutlookKind.SUNNY -> {
                val sunny = ahead.filter(::isSunny)
                val dry = ahead.firstOrNull(::isDry)
                val farDry = far.firstOrNull { (it.rainChance ?: 100) <= DRY_CHANCE }
                if (sunny.isNotEmpty()) {
                    val day = sunny.first()
                    sentences += "${sentenceStart(`when`(day.date))} hava ${TurkishFormatting.conditionName(day.condition)} görünüyor."
                    if (sunny.size >= 2) {
                        sentences += "${ahead.size} günlük tahminde güneşli ya da parçalı bulutlu ${sunny.size} gün var."
                    }
                } else if (dry != null) {
                    sentences += "Önümüzdeki $lastDailyOffset günde güneşli gün görünmüyor; ${`when`(dry.date)} yağışsız ama " +
                        "${TurkishFormatting.conditionName(dry.condition)} görünüyor."
                } else if (farDry != null) {
                    sentences += "Yağış ihtimalinin düşük olduğu ilk gün ${`when`(farDry.date)} civarında."
                    sentences += "Güneş mi bulut mu olacağı o kadar uzak günler için kesin değil."
                } else if (window > 0) {
                    sentences += "Önümüzdeki $window günde belirgin bir güneşli gün görünmüyor."
                    sentences += if (far.isEmpty()) beyond else uncertain
                } else {
                    sentences += nothingAhead
                }
            }

            OutlookKind.THUNDER -> {
                // Only the regular forecast says thunderstorms: the long-range report has rain and snow likelihoods only.
                val stormDay = ahead.firstOrNull { isStorm(it) || stormHour(it) != null }
                if (stormDay != null) {
                    val percent = stormHour(stormDay)?.precipitationProbability ?: stormDay.precipitationProbability
                    sentences += "İlk gök gürültülü sağanak ihtimali ${`when`(stormDay.date)} görünüyor${chance(percent)}."
                } else if (lastDailyOffset > 0) {
                    sentences += "Önümüzdeki $lastDailyOffset günde gök gürültülü sağanak görünmüyor."
                    sentences += beyond
                } else {
                    sentences += nothingAhead
                }
            }

            OutlookKind.HAIL -> {
                // Hail has its own entry in the regular forecast only (Apple Weather); the long-range report has none.
                val hailDay = ahead.firstOrNull { isHailDay(it) || hailHour(it) != null }
                if (hailDay != null) {
                    val percent = hailHour(hailDay)?.precipitationProbability ?: hailDay.precipitationProbability
                    sentences += "İlk dolu ihtimali ${`when`(hailDay.date)} görünüyor${chance(percent)}."
                    sentences += HAIL_LOCAL_CAVEAT
                } else {
                    // None in the forecast: the thunderstorms hail comes with, today first. Not "no hail": other
                    // sources do not report it on its own.
                    val today = if (includeToday) todaySentences(OutlookKind.THUNDER, snapshot, now) else emptyList<String>() to false
                    val stormDay = ahead.firstOrNull { isStorm(it) || stormHour(it) != null }
                    if (today.second) {
                        sentences += HAIL_PREFACE
                        sentences += today.first
                        sentences += HAIL_CAVEAT
                    } else if (stormDay != null) {
                        val percent = stormHour(stormDay)?.precipitationProbability ?: stormDay.precipitationProbability
                        sentences += HAIL_PREFACE
                        sentences += "İlk gök gürültülü sağanak ihtimali ${`when`(stormDay.date)} görünüyor${chance(percent)}."
                        sentences += HAIL_CAVEAT
                    } else if (lastDailyOffset > 0) {
                        sentences += "Önümüzdeki $lastDailyOffset günde dolu ve gök gürültülü sağanak görünmüyor."
                        sentences += beyond
                    } else {
                        sentences += nothingAhead
                    }
                }
            }

            OutlookKind.RAIN -> {
                val wet = ahead.firstOrNull(::isWet)
                val farWet = far.firstOrNull { (it.rainChance ?: 0) >= RAINY_CHANCE }
                if (wet != null) {
                    val noun = CharacterPersonalityEngine.precipitationNoun(wet.condition) ?: "yağış"
                    sentences += "Bir sonraki $noun ihtimali ${`when`(wet.date)} görünüyor${chance(wet.precipitationProbability)}."
                } else if (farWet != null) {
                    sentences += "Uzun vadeli tahminde ilk yağış ihtimali ${`when`(farWet.date)} civarında, " +
                        "yüzde ${farWet.rainChance} kadar."
                    sentences += uncertain
                } else if (window > 0) {
                    sentences += "Önümüzdeki $window günde yağış görünmüyor."
                    sentences += if (far.isEmpty()) beyond else uncertain
                } else {
                    sentences += nothingAhead
                }
            }
        }
        return WeatherOutlook(sentences, hasLongRange)
    }

    // Today

    /**
     * The first of these hours with snow in the forecast (else with sleet), whatever falls before it: the first wet
     * period of a day may start as rain.
     */
    internal fun firstSnowHour(hours: List<HourlyForecast>): HourlyForecast? {
        fun expected(hour: HourlyForecast) =
            (hour.precipitationProbability ?: 100) >= thresholds.possiblePrecipitationProbability
        return hours.firstOrNull { it.condition == WeatherCondition.SNOW && expected(it) }
            ?: hours.firstOrNull { it.condition == WeatherCondition.SLEET && expected(it) }
    }

    /**
     * "Bugün saat 17.00 civarında kar bekleniyor."; "ihtimali var" below the likely threshold. [timed]: false when
     * [day] already says the hour.
     */
    internal fun snowSentence(hour: HourlyForecast, day: String, snapshot: WeatherSnapshot, timed: Boolean = true): String {
        val noun = if (hour.condition == WeatherCondition.SNOW) "kar" else "karla karışık yağmur"
        val likely = (hour.precipitationProbability ?: 100) >= thresholds.likelyPrecipitationProbability
        val time = if (timed) " saat ${TurkishFormatting.clockTime(hour.time, snapshot.place.timeZone)} civarında" else ""
        return "$day$time $noun ${if (likely) "bekleniyor" else "ihtimali var"}."
    }

    /** The first of these hours with a thunderstorm in the forecast that is more than a stray chance. */
    internal fun firstStormHour(hours: List<HourlyForecast>): HourlyForecast? =
        hours.firstOrNull {
            it.condition == WeatherCondition.THUNDERSTORM &&
                (it.precipitationProbability ?: 100) >= thresholds.possiblePrecipitationProbability
        }

    /**
     * "Bugün saat 17.00 civarında gök gürültülü sağanak bekleniyor."; "ihtimali var" below the likely threshold.
     * [timed]: false when [day] already says the hour.
     */
    internal fun stormSentence(hour: HourlyForecast, day: String, snapshot: WeatherSnapshot, timed: Boolean = true): String {
        val likely = (hour.precipitationProbability ?: 100) >= thresholds.likelyPrecipitationProbability
        val time = if (timed) " saat ${TurkishFormatting.clockTime(hour.time, snapshot.place.timeZone)} civarında" else ""
        return "$day$time gök gürültülü sağanak ${if (likely) "bekleniyor" else "ihtimali var"}."
    }

    /** The first of these hours with hail in the forecast that is more than a stray chance. */
    internal fun firstHailHour(hours: List<HourlyForecast>): HourlyForecast? =
        hours.firstOrNull {
            it.condition == WeatherCondition.HAIL &&
                (it.precipitationProbability ?: 100) >= thresholds.possiblePrecipitationProbability
        }

    /**
     * "Bugün saat 17.00 civarında dolu bekleniyor."; "ihtimali var" below the likely threshold.
     * [timed]: false when [day] already says the hour.
     */
    internal fun hailSentence(hour: HourlyForecast, day: String, snapshot: WeatherSnapshot, timed: Boolean = true): String {
        val likely = (hour.precipitationProbability ?: 100) >= thresholds.likelyPrecipitationProbability
        val time = if (timed) " saat ${TurkishFormatting.clockTime(hour.time, snapshot.place.timeZone)} civarında" else ""
        return "$day$time dolu ${if (likely) "bekleniyor" else "ihtimali var"}."
    }

    /**
     * How it is now and today for the asked kind. The second value: that settles the question (snow is falling or
     * coming today), the coming days need not be searched.
     */
    private fun todaySentences(kind: OutlookKind, snapshot: WeatherSnapshot, now: Instant): Pair<List<String>, Boolean> {
        val zone = snapshot.place.timeZone
        val current = snapshot.current
        val hourStart = now.startOfHour(zone)
        val hoursLeft = snapshot.hourly.filter { it.time.isSameDay(now, zone) && !it.time.isBefore(hourStart) }
        return when (kind) {
            OutlookKind.RAIN -> emptyList<String>() to false
            OutlookKind.HAIL -> {
                // Hail only: the thunderstorms it comes with are looked at by the caller, once no hail is found.
                if (current.condition == WeatherCondition.HAIL) return listOf("Şu an dolu yağıyor.") to true
                val hour = firstHailHour(hoursLeft)
                if (hour != null) return listOf(hailSentence(hour, "Bugün", snapshot)) to true
                emptyList<String>() to false
            }
            OutlookKind.THUNDER -> {
                if (current.condition == WeatherCondition.THUNDERSTORM) return listOf("Şu an gök gürültülü sağanak var.") to true
                val hour = firstStormHour(hoursLeft)
                if (hour != null) return listOf(stormSentence(hour, "Bugün", snapshot)) to true
                val noun = CharacterPersonalityEngine.precipitationNoun(current.condition)
                (if (noun != null) listOf("Şu an $noun var, gök gürültülü sağanak değil.") else emptyList()) to false
            }
            OutlookKind.SNOW -> {
                if (current.condition == WeatherCondition.SNOW) return listOf("Şu an kar yağıyor.") to true
                val sleet = current.condition == WeatherCondition.SLEET
                val lead = mutableListOf<String>()
                if (sleet) lead += "Şu an karla karışık yağmur var."
                val hour = firstSnowHour(hoursLeft)
                if (hour != null && !(sleet && hour.condition == WeatherCondition.SLEET)) {
                    lead += snowSentence(hour, "Bugün", snapshot)
                    return lead to true
                }
                val noun = CharacterPersonalityEngine.precipitationNoun(current.condition)
                if (!sleet && noun != null) lead += "Şu an $noun var, kar değil."
                lead to false
            }
            OutlookKind.SUNNY -> {
                val noun = CharacterPersonalityEngine.precipitationNoun(current.condition)
                val lead = mutableListOf(
                    if (noun != null) "Şu an $noun var."
                    else "Şu an hava ${TurkishFormatting.conditionName(current.condition, current.isDay)}.",
                )
                // Not sunny now, but it may clear while there is still daylight.
                if (!(current.isDay && isSunnySky(current.condition))) {
                    val hour = clearing(hoursLeft, now, snapshot)
                    if (hour != null) {
                        lead += "Bugün saat ${TurkishFormatting.clockTime(hour.time, zone)} civarında hava açılacak gibi görünüyor."
                    }
                }
                lead to false
            }
        }
    }

    internal fun isSunnySky(condition: WeatherCondition) =
        condition == WeatherCondition.CLEAR || condition == WeatherCondition.PARTLY_CLOUDY

    /** The first hour by daylight, after this moment, with a sunny sky and hardly a chance of rain. */
    internal fun clearing(hours: List<HourlyForecast>, now: Instant, snapshot: WeatherSnapshot): HourlyForecast? = hours.firstOrNull {
        it.time.isAfter(now) && isSunnySky(it.condition) &&
            (it.precipitationProbability ?: 0) < thresholds.possiblePrecipitationProbability && isDaylight(it.time, snapshot)
    }

    /** Between that day's sunrise and sunset; 07:00–18:00 when the forecast has none. */
    internal fun isDaylight(time: Instant, snapshot: WeatherSnapshot): Boolean {
        val zone = snapshot.place.timeZone
        val day = snapshot.daily.firstOrNull { it.date.isSameDay(time, zone) }
        val sunrise = day?.sunrise
        val sunset = day?.sunset
        if (sunrise != null && sunset != null) return !time.isBefore(sunrise) && time.isBefore(sunset)
        return time.hour(zone) in 7..17
    }

    // Days of the regular forecast

    /** A day's own probability must not contradict its sky: a "rain" day at 10 % is a doubtful one. */
    private fun isConfirmed(day: DailyForecast) =
        (day.precipitationProbability ?: 100) >= thresholds.possiblePrecipitationProbability

    private fun isSnow(day: DailyForecast) = day.condition == WeatherCondition.SNOW && isConfirmed(day)
    private fun isSleet(day: DailyForecast) = day.condition == WeatherCondition.SLEET && isConfirmed(day)
    private fun isStorm(day: DailyForecast) = day.condition == WeatherCondition.THUNDERSTORM && isConfirmed(day)
    private fun isHailDay(day: DailyForecast) = day.condition == WeatherCondition.HAIL && isConfirmed(day)
    private fun isWet(day: DailyForecast) = day.condition.isPrecipitation && isConfirmed(day)
    private fun isSunny(day: DailyForecast) = isSunnySky(day.condition) && isDry(day)
    private fun isDry(day: DailyForecast) = !day.condition.isPrecipitation &&
        (day.precipitationProbability ?: 0) < thresholds.possiblePrecipitationProbability

    companion object {
        /** Said when the long-range screen can show the detail: the answer's button opens it. */
        const val DETAIL_SENTENCE = "Ayrıntıyı \"Önümüzdeki Günlerde Hava Nasıl?\" ekranında görebilirsin."
        /** Said first when the forecast shows no hail but a thunderstorm was found: what follows is the thunderstorms. */
        const val HAIL_PREFACE = "Tahminde dolu görünmüyor; dolu genelde gök gürültülü sağanakla geldiği için ona bakıyorum."
        /** Said last in such an answer: that a thunderstorm comes does not say where or when the hail falls. */
        const val HAIL_CAVEAT = "Dolunun ne zaman ve nerede düşeceğini önceden söyleyemem."
        /** Said last when the forecast itself shows hail. */
        const val HAIL_LOCAL_CAVEAT = "Dolu çok yerel olur; tam yerini önceden söyleyemem."
        /** From this share (%) of the long-range scenarios a day counts as snowy. */
        const val SNOWY_CHANCE = 30
        /** Up to this share (%) of scenarios with rain a long-range day counts as dry. */
        const val DRY_CHANCE = 20
        /** From this share (%) of scenarios with rain a long-range day counts as rainy. */
        const val RAINY_CHANCE = 40
    }
}
