package com.pofuduk.core.engine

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
    /** The run under way is still wet in the last hour asked about. */
    val runningToEnd: Boolean,
    /** Wet periods still to come, in time order (the run under way is not repeated here). */
    val later: List<Window>,
    val periodEnd: Instant,
    /** Hourly data reaches the end of the period, so "dry the rest of the time" can be said. */
    val isComplete: Boolean,
    val hasThunder: Boolean,
    /** Some wet hour has hail in the forecast: an umbrella is not enough against it. */
    val hasHail: Boolean = false,
    /** Some hour is heavy by its amount, or by the provider's condition when there is none. */
    val hasHeavyRain: Boolean,
    internal val hourCount: Int,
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

    val isNeeded: Boolean get() = fallingNow || later.isNotEmpty()
    val isLikely: Boolean get() = fallingNow || later.any { it.isLikely }

    /** Most of the hours asked about are likely wet: no point in listing times. */
    internal val isMostlyWet: Boolean get() = likelyHourCount >= 4 && likelyHourCount * 3 >= hourCount * 2
    internal val hasDryHours: Boolean get() = wetHourCount < hourCount

    // Words

    /** Empty when no umbrella is needed. [day] ("Yarın", "Cumartesi") goes before the times of another day. */
    fun sentences(zone: ZoneId, day: String? = null, phrasing: Phrasing = Phrasing.STANDALONE): List<String> {
        if (!isNeeded) return emptyList()
        val result = mutableListOf<String>()
        val standalone = phrasing == Phrasing.STANDALONE
        fun clock(instant: Instant) = TurkishFormatting.clockTime(instant, zone)
        val lead = day?.let { "$it saat" } ?: "Saat"
        fun isOpen(window: Window) = !window.end.isBefore(periodEnd)
        // "Saat 08.00 ile 09.00 arasında", "Saat 14.00 sonrasında", and two of them.
        fun times(windows: List<Window>): String {
            val first = windows[0]
            if (windows.size == 1) {
                return if (isOpen(first)) "$lead ${clock(first.start)} sonrasında"
                else "$lead ${clock(first.start)} ile ${clock(first.end)} arasında"
            }
            val second = windows[1]
            if (isOpen(second)) {
                return "$lead ${clock(first.start)} ile ${clock(first.end)} arasında ve saat ${clock(second.start)} sonrasında"
            }
            return "$lead ${clock(first.start)} ile ${clock(first.end)} ve saat ${clock(second.start)} ile ${clock(second.end)} arasında"
        }

        if (fallingNow) {
            result += if (standalone) "Şu an yağış var, şimdi çıkacaksan şemsiye al." else "Şimdi çıkacaksan şemsiye al."
            val end = runningUntil
            if (runningToEnd) {
                if (standalone) {
                    result += if (isComplete) "Yağış gün sonuna kadar sürebilir." else "Yağış bir süre daha sürebilir."
                }
            } else if (end != null) {
                if (later.isEmpty() && isComplete) {
                    result += "Saat ${clock(end)} sonrasında yağış beklenmiyor."
                } else if (standalone) {
                    result += "Yağışın saat ${clock(end)} civarında dinmesi bekleniyor."
                }
            } else if (later.isEmpty() && isComplete && standalone) {
                result += "Sonraki saatlerde yağış beklenmiyor."
            }
        }

        val likely = later.filter { it.isLikely }
        val possible = later.filter { !it.isLikely }
        if (isMostlyWet && likely.isNotEmpty()) {
            val whenText = day ?: "Önümüzdeki saatlerde"
            // "Take it with you" has been said already while it is falling.
            val take = if (fallingNow) "." else "; şemsiyeni al."
            result += "$whenText hava çoğunlukla yağışlı görünüyor$take"
            return result + strength(phrasing)
        }

        if (likely.isNotEmpty()) {
            result += if (likely.size > 2) {
                "Şemsiyen yanında olsun: aralıklı yağış var, ilki ${lowercasedFirst(times(listOf(likely[0])))}."
            } else {
                "${times(likely)} şemsiye lazım olacak gibi görünüyor."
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
            result += if (possible.size > 2) {
                "Zaman zaman şemsiye gerekebilir$doubt."
            } else {
                "${times(possible)} şemsiye lazım olabilir$doubt."
            }
        }
        // Only when every wet window has been named: after "the first one is at …" the other hours are not all dry.
        if (later.isNotEmpty() && isComplete && hasDryHours && (likely.isEmpty() || possible.isEmpty()) &&
            likely.size <= 2 && possible.size <= 2
        ) {
            result += "Diğer saatlerde yağış beklenmiyor."
        }
        return result + strength(phrasing)
    }

    /** The forecast has already warned about these when it was told first. */
    private fun strength(phrasing: Phrasing): List<String> = when {
        phrasing != Phrasing.STANDALONE -> emptyList()
        hasThunder -> listOf("Gök gürültülü sağanak olabilir; o sırada açık alanda kalma.")
        hasHail -> listOf("Dolu olabilir; şemsiye yetmez, o sırada kapalı bir yerde kal.")
        hasHeavyRain -> listOf("Yer yer kuvvetli yağış olabilir.")
        else -> emptyList()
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
    private fun lowercasedFirst(text: String) = text.take(1).lowercase(Locale.forLanguageTag("tr-TR")) + text.drop(1)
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

        return UmbrellaAdvice(
            fallingNow = fallingNow,
            runningUntil = running.lastOrNull()?.time?.plusSeconds(3600),
            runningToEnd = running.isNotEmpty() && running.size == hours.size,
            later = windows,
            periodEnd = periodEnd,
            isComplete = hours.lastOrNull()?.let { !it.time.isBefore(periodEnd.minusSeconds(3600)) } ?: false,
            hasThunder = hours.any { isWet(it) && it.condition == WeatherCondition.THUNDERSTORM },
            hasHail = hours.any { isWet(it) && it.condition == WeatherCondition.HAIL },
            hasHeavyRain = hours.any { hour ->
                isWet(hour) && (hour.precipitationMm?.let { it >= thresholds.heavyRainMmPerHour }
                    ?: (hour.condition == WeatherCondition.HEAVY_RAIN))
            },
            hourCount = hours.size,
            wetHourCount = hours.count(::isWet),
            likelyHourCount = hours.count(::isLikely),
        )
    }
}
