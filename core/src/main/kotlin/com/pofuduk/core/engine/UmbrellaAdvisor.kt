package com.pofuduk.core.engine

import com.pofuduk.core.conversation.lowercasedDay
import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.util.secondsSince
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * What to say about an umbrella. The one source for it: the briefing, the clothing screen, "do I need an umbrella?"
 * and the morning greeting all read it, so they cannot contradict each other.
 *
 * Built from the hours still ahead and what is falling right now. Never from the daily probability (it also covers
 * hours already gone) and never from what the character looks like.
 */
data class UmbrellaAdvice(
    /** Rain or sleet is falling right now. Snow never asks for an umbrella here. */
    val fallingNow: Boolean,
    /** While it is falling: when the wet run under way ends; null when the forecast shows this hour dry. */
    val runningUntil: Instant?,
    /** The current hour, as the start of that run. */
    internal val runningFrom: Instant? = null,
    /** The run under way is still wet in the last hour asked about. */
    val runningToEnd: Boolean,
    /** Wet periods still to come, in time order (the run under way is not repeated here). */
    val later: List<Window>,
    val periodEnd: Instant,
    /** Hourly data reaches the end of the period, so "dry the rest of the time" can be said. */
    val isComplete: Boolean,
    /** What is falling right now, snow included. */
    internal val current: WeatherCondition? = null,
    /** The wet hours with a thunderstorm in the forecast. */
    internal val thunderHours: List<Instant> = emptyList(),
    /** The wet hours with hail in the forecast: an umbrella is not enough against it. */
    internal val hailHours: List<Instant> = emptyList(),
    /** Some hour is heavy by its amount, or by the provider's condition when there is none. */
    val hasHeavyRain: Boolean,
    /** Snow asks for no umbrella, but with it now or in one of the hours "dry the rest of the time" is not true. */
    internal val hasSnow: Boolean = false,
    /**
     * While it is falling: at least two dry hours come before the next wet one, which is a real break
     * ([LaterPrecipitationRelation] does not trust a single dry hour either).
     */
    internal val breaksFirst: Boolean = false,
    internal val hourCount: Int,
    /** The current hour counts as wet while it is falling, whatever the forecast says about it. */
    internal val wetHourCount: Int,
    internal val likelyHourCount: Int,
) {
    /** Consecutive wet hours of the same chance level. */
    data class Window(
        val start: Instant,
        /** Exclusive. */
        val end: Instant,
        val maxProbability: Int?,
        /** At or above the "likely" threshold. */
        val isLikely: Boolean,
    )

    enum class Phrasing {
        /** Nothing about the weather has been said yet. */
        STANDALONE,

        /** The forecast has just been told: only what it means for the umbrella. */
        AFTER_FORECAST,
    }

    /** The wet period the forecast has just told. */
    internal data class Told(
        val start: Instant,
        /** Exclusive. */
        val end: Instant,
        val kind: PrecipitationKind,
        /** How it was tied to the rain falling now; null when nothing was said about a break or about going on. */
        val relation: LaterPrecipitationRelation?,
    )

    /** Hours asked about may go on into the day after: from its [morning] on it is named with its times. */
    internal data class NextDay(val morning: Instant, val name: String)

    val isNeeded: Boolean get() = fallingNow || later.isNotEmpty()
    val isLikely: Boolean get() = fallingNow || later.any { it.isLikely }

    /** Most of the hours asked about are likely wet: no point in listing times. */
    internal val isMostlyWet: Boolean get() = likelyHourCount >= 4 && likelyHourCount * 3 >= hourCount * 2
    internal val hasDryHours: Boolean get() = wetHourCount < hourCount

    // Words

    /**
     * Empty when no umbrella is needed. [day] ("Yarın", "Cumartesi") goes before the times of another day; [period]
     * ("Bu gece") is what the hours are called when they are only a part of the day.
     */
    fun sentences(zone: ZoneId, day: String? = null, phrasing: Phrasing = Phrasing.STANDALONE, period: String? = null): List<String> =
        sentences(zone, day, phrasing, told = null, period = period)

    internal fun sentences(zone: ZoneId, day: String?, period: String?, nextDay: NextDay?): List<String> =
        sentences(zone, day, Phrasing.STANDALONE, told = null, period = period, nextDay = nextDay)

    /** [told]: the period the forecast has just told; only with [Phrasing.AFTER_FORECAST]. */
    internal fun sentences(
        zone: ZoneId, day: String? = null, phrasing: Phrasing, told: Told?, period: String? = null, nextDay: NextDay? = null,
    ): List<String> {
        if (!isNeeded) return emptyList()
        val result = mutableListOf<String>()
        // What is said about dry hours: always last, after the warnings about the wet ones.
        var dry: String? = null
        val canCallDry = isComplete && !hasSnow
        val standalone = phrasing == Phrasing.STANDALONE
        fun clock(instant: Instant) = TurkishFormatting.clockTime(instant, zone)
        fun isNextDay(instant: Instant) = nextDay != null && !instant.isBefore(nextDay.morning)
        fun lead(start: Instant) = if (isNextDay(start)) nextDay!!.name + " saat" else day?.let { "$it saat" } ?: "Saat"
        fun isOpen(window: Window) = !window.end.isBefore(periodEnd)
        // "Saat 08.00 ile 09.00 arasında", "Saat 14.00 sonrasında", and two of them.
        fun times(windows: List<Window>): String {
            val first = windows[0]
            val lead = lead(first.start)
            if (windows.size == 1) return span(first.start, first.end, lead, zone)
            val second = windows[1]
            val then = if (isNextDay(second.start) && !isNextDay(first.start)) nextDay!!.name.lowercasedDay() + " saat" else "saat"
            if (isOpen(second)) {
                return "$lead ${clock(first.start)} ile ${clock(first.end)} arasında ve $then ${clock(second.start)} sonrasında"
            }
            return "$lead ${clock(first.start)} ile ${clock(first.end)} ve $then ${clock(second.start)} ile ${clock(second.end)} arasında"
        }

        val warning = warning(phrasing, told, zone, nextDay)
        val strength = when {
            warning != null -> if (warning.isAboutNow) emptyList() else listOf(warning.text)
            standalone && hasHeavyRain -> listOf("Yer yer kuvvetli yağış olabilir.")
            else -> emptyList()
        }
        if (fallingNow) {
            result += if (standalone) "Şu an yağış var, şimdi çıkacaksan şemsiye al." else "Şimdi çıkacaksan şemsiye al."
            if (warning != null && warning.isAboutNow) result += warning.text
            val end = runningUntil
            if (runningToEnd) {
                if (standalone || (told != null && tellsLaterEnd(told.end))) {
                    result += if (isComplete) "Yağış gün sonuna kadar sürebilir." else "Yağış bir süre daha sürebilir."
                }
            } else if (end != null) {
                if (later.isEmpty() && canCallDry) {
                    dry = "Saat ${clock(end)} sonrasında yağış beklenmiyor."
                } else if (later.isEmpty() && !hasSnow && standalone) {
                    dry = "Yağışın saat ${clock(end)} civarında dinmesi bekleniyor."
                }
            } else if (later.isEmpty() && canCallDry && standalone) {
                dry = "Sonraki saatlerde yağış beklenmiyor."
            }
        }

        // Falling now and again later: "take one now" and "you may need one at seven" are one thought, so the later
        // hours are tied to now, with the break between them unless the forecast has just told it, has just told that
        // there is none (`goesOn`: a period still ahead was told as the rain falling now), or it may be snow.
        val relation = told?.relation
        val goesOn = fallingNow && !breaksFirst && told != null &&
            (relation == LaterPrecipitationRelation.CONTINUES || relation == LaterPrecipitationRelation.INTENSIFIES) &&
            (runningUntil == null || !told.start.isBefore(runningUntil))
        val pause = if (fallingNow && relation != LaterPrecipitationRelation.RESUMES && !goesOn && !hasSnow) runningUntil else null
        fun need(whenText: String, words: String): String = when {
            !fallingNow -> "$whenText şemsiye $words"
            pause == null -> "$whenText da $words"
            else -> "Yağış saat ${clock(pause)} sonrasında ara verebilir, ama ${lowercasedFirst(whenText)} şemsiye yine $words"
        }

        val likely = later.filter { it.isLikely }
        val possible = later.filter { !it.isLikely }
        // Not with a break first: "mostly wet in the coming hours" is not true then.
        if (isMostlyWet && likely.isNotEmpty() && !(fallingNow && breaksFirst)) {
            // "Take it with you" has been said already while it is falling.
            result += if (fallingNow) "Önümüzdeki saatlerde de hava çoğunlukla yağışlı görünüyor."
            else "${period ?: day ?: "Önümüzdeki saatlerde"} hava çoğunlukla yağışlı görünüyor; şemsiyeni al."
            return result + strength
        }

        if (likely.isNotEmpty()) {
            if (likely.size > 2 && fallingNow) {
                result += "Yağış aralıklı olarak sürecek gibi görünüyor, şemsiyen yanında kalsın."
                // The snow may come first.
                if (likely[0].start != told?.start && !hasSnow) {
                    result += "Sonraki yağış ${lowercasedFirst(times(listOf(likely[0])))} bekleniyor."
                }
            } else if (likely.size > 2) {
                result += "Şemsiyen yanında olsun: aralıklı yağış var, ilki ${lowercasedFirst(times(listOf(likely[0])))}."
            } else {
                result += need(times(likely), "lazım olacak gibi görünüyor") + "."
            }
            if (possible.size == 1) {
                result += "${times(possible)} da düşük bir ihtimal var."
            } else if (possible.size > 1) {
                result += "Başka saatlerde de düşük bir yağış ihtimali var."
            }
        } else if (possible.isNotEmpty()) {
            val probability = possible.mapNotNull { it.maxProbability }.maxOrNull()
            val oneHour = possible.size == 1 && possible[0].end.secondsSince(possible[0].start) <= 3600
            val chance = probability?.let { if (oneHour) "yüzde $it" else "en fazla yüzde $it" }
            val doubt = if (!standalone) "" else chance?.let { "; ihtimal $it, kesin değil" } ?: "; kesin değil"
            result += when {
                possible.size <= 2 -> need(times(possible), "lazım olabilir")
                fallingNow && pause == null -> "Sonra da zaman zaman gerekebilir"
                else -> need("Zaman zaman", "gerekebilir")
            } + "$doubt."
        }
        // Only when every wet window has been named: after "the first one is at …" the other hours are not all dry.
        if (later.isNotEmpty() && canCallDry && hasDryHours && (likely.isEmpty() || possible.isEmpty()) &&
            likely.size <= 2 && possible.size <= 2
        ) {
            val last = later.last()
            dry = when {
                // Told as going on until then: only what comes after is dry.
                goesOn -> if (isOpen(last)) null else "Sonrasında yağış beklenmiyor."
                // The break and the rest of the day have both been told: no other hours are left.
                isOpen(last) && later.size == 1 && (pause != null || relation == LaterPrecipitationRelation.RESUMES) -> null
                // "It may stop" without a time: the hours until then are not dry.
                relation == LaterPrecipitationRelation.RESUMES && runningFrom != null && runningUntil != null &&
                    runningUntil.secondsSince(runningFrom) > 3600 -> dry
                else -> "Diğer saatlerde yağış beklenmiyor."
            }
        }
        return result + strength + listOfNotNull(dry)
    }

    /** The run under way goes on past [end], and [sentences] tells until when: no other length of it fits then. */
    internal fun tellsLaterEnd(end: Instant): Boolean =
        runningUntil != null && !hasSnow && (isComplete || later.isNotEmpty()) && runningUntil.isAfter(end)

    private class Warning(val text: String, val isAboutNow: Boolean)

    /**
     * A thunderstorm or hail, with its hours unless it is there in all the wet ones: "o sırada" must not point to
     * another shower. After the forecast only what that has not told: it names one wet period of the day.
     */
    private fun warning(phrasing: Phrasing, told: Told?, zone: ZoneId, nextDay: NextDay?): Warning? {
        fun untold(hours: List<Instant>, kind: PrecipitationKind, now: WeatherCondition): List<Instant> {
            if (phrasing != Phrasing.AFTER_FORECAST) return hours
            if (told == null || told.kind == kind) return emptyList()
            return hours.filter { hour ->
                val isTold = !hour.isBefore(told.start) && hour.isBefore(told.end)
                val isTheOneNow = current == now && runningUntil != null && hour.isBefore(runningUntil)
                !isTold && !isTheOneNow
            }
        }
        fun words(hours: List<Instant>, name: String, now: WeatherCondition, umbrella: String, advice: String): Warning? {
            val first = hours.firstOrNull() ?: return null
            if (hours.size == 1 && first == runningFrom) {
                return Warning("Şu sıralar $name ${if (current == now) "var" else "da olabilir"}; $umbrella$advice.", isAboutNow = true)
            }
            val end = hours.last().plusSeconds(3600)
            val text = "$name olabilir; ${umbrella}o sırada $advice."
            val isSolid = end.secondsSince(first) == hours.size * 3600.0
            if (isSolid && first == (runningFrom ?: later.firstOrNull()?.start) && end == (later.lastOrNull()?.end ?: runningUntil)) {
                return Warning(text.take(1).uppercase(Locale.ROOT) + text.drop(1), isAboutNow = false)
            }
            val lead = if (nextDay != null && !first.isBefore(nextDay.morning)) nextDay.name + " saat" else "Saat"
            return Warning("${span(first, end, lead, zone)} ${if (isSolid) "" else "zaman zaman "}$text", isAboutNow = false)
        }
        return words(
            untold(thunderHours, PrecipitationKind.THUNDERSTORM, now = WeatherCondition.THUNDERSTORM), "gök gürültülü sağanak",
            now = WeatherCondition.THUNDERSTORM, umbrella = "", advice = "açık alanda kalma",
        ) ?: words(
            untold(hailHours, PrecipitationKind.HAIL, now = WeatherCondition.HAIL), "dolu",
            now = WeatherCondition.HAIL, umbrella = "şemsiye yetmez, ", advice = "kapalı bir yerde kal",
        )
    }

    /** "Saat 08.00 ile 09.00 arasında", "Saat 14.00 sonrasında" */
    private fun span(start: Instant, end: Instant, lead: String, zone: ZoneId): String {
        val from = "$lead ${TurkishFormatting.clockTime(start, zone)}"
        return if (!end.isBefore(periodEnd)) "$from sonrasında" else "$from ile ${TurkishFormatting.clockTime(end, zone)} arasında"
    }

    /** A short line for the advice list on the home screen; null when no umbrella is needed. */
    fun note(zone: ZoneId): String? {
        if (fallingNow) return "Şimdi çıkacaksan şemsiye al"
        if (later.isEmpty()) return null
        val shown = if (later.any { it.isLikely }) later.filter { it.isLikely } else later
        fun clock(instant: Instant) = TurkishFormatting.clockTime(instant, zone)
        val times = if (shown.size > 2) "aralıklı yağış" else shown.joinToString(", ") {
            if (!it.end.isBefore(periodEnd)) "${clock(it.start)} sonrası" else "${clock(it.start)}–${clock(it.end)}"
        }
        return if (shown[0].isLikely) "Şemsiye al: $times" else "Şemsiye yanında olsun: $times (ihtimal)"
    }

    /** "Saat 08.00 …" in the middle of a sentence. */
    /** "ilki Pazar saat 02.00 civarında": the name of a day keeps its capital. */
    private fun lowercasedFirst(text: String) =
        if (TurkishFormatting.weekdayNames.any { text.startsWith(it) }) text
        else text.take(1).lowercase(Locale.forLanguageTag("tr-TR")) + text.drop(1)
}

class UmbrellaAdvisor(val thresholds: WeatherThresholds = WeatherThresholds.DEFAULT) {

    /**
     * [hours]: the hours asked about, in order; for today from the current one on. [current]: the condition now,
     * only when [hours] starts with the current hour. [periodEnd]: the end of the asked day; [Instant.MAX] for a
     * part of a day, so nothing is claimed about what comes after it.
     */
    fun advice(hours: List<HourlyForecast>, current: WeatherCondition? = null, periodEnd: Instant): UmbrellaAdvice {
        val summary = WeatherSummaryEngine(thresholds)
        fun isWet(hour: HourlyForecast) = hour.condition != WeatherCondition.SNOW && summary.isWetCandidate(hour)
        fun isLikely(hour: HourlyForecast) = hour.condition != WeatherCondition.SNOW && summary.isLikelyWet(hour)

        val fallingNow = current != null && current.isPrecipitation && current != WeatherCondition.SNOW
        val running = if (fallingNow) hours.takeWhile(::isWet) else emptyList()
        val windows = mutableListOf<UmbrellaAdvice.Window>()
        for (hour in hours.drop(running.size).filter(::isWet)) {
            val end = hour.time.plusSeconds(3600)
            val last = windows.lastOrNull()
            if (last != null && last.end == hour.time && last.isLikely == isLikely(hour)) {
                windows[windows.lastIndex] = last.copy(
                    end = end,
                    maxProbability = listOfNotNull(last.maxProbability, hour.precipitationProbability).maxOrNull(),
                )
            } else {
                windows += UmbrellaAdvice.Window(hour.time, end, hour.precipitationProbability, isLikely(hour))
            }
        }

        // The current hour is wet while it is falling, whatever the forecast says about it.
        val dryAhead = if (fallingNow) hours.drop(maxOf(running.size, 1)).takeWhile { !summary.isWetCandidate(it) }.size else 0
        return UmbrellaAdvice(
            fallingNow = fallingNow,
            runningUntil = running.lastOrNull()?.time?.plusSeconds(3600),
            runningFrom = running.firstOrNull()?.time,
            runningToEnd = running.isNotEmpty() && running.size == hours.size,
            later = windows,
            periodEnd = periodEnd,
            isComplete = hours.lastOrNull()?.let { !it.time.isBefore(periodEnd.minusSeconds(3600)) } ?: false,
            current = current,
            thunderHours = hours.filter { isWet(it) && it.condition == WeatherCondition.THUNDERSTORM }.map { it.time },
            hailHours = hours.filter { isWet(it) && it.condition == WeatherCondition.HAIL }.map { it.time },
            hasHeavyRain = hours.any { hour ->
                isWet(hour) && (hour.precipitationMm?.let { it >= thresholds.heavyRainMmPerHour }
                    ?: (hour.condition == WeatherCondition.HEAVY_RAIN))
            },
            hasSnow = current == WeatherCondition.SNOW ||
                hours.any { it.condition == WeatherCondition.SNOW && summary.isWetCandidate(it) },
            breaksFirst = windows.isNotEmpty() && dryAhead >= 2,
            hourCount = hours.size,
            wetHourCount = hours.count(::isWet) + (if (fallingNow && running.isEmpty() && hours.isNotEmpty()) 1 else 0),
            likelyHourCount = hours.count(::isLikely),
        )
    }
}
