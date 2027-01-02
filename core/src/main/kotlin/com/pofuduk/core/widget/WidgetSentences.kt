package com.pofuduk.core.widget

import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.engine.ClothingRules
import com.pofuduk.core.engine.PrecipitationKind
import com.pofuduk.core.engine.TomorrowOutlook
import com.pofuduk.core.engine.WeatherAnalysis
import com.pofuduk.core.engine.WeatherThresholds
import com.pofuduk.core.model.CurrentWeather
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.util.hour
import com.pofuduk.core.util.isSameDay
import com.pofuduk.core.util.localDate
import com.pofuduk.core.util.startOfHour

/** [short]: at most 42 characters, small widget. [long]: at most 60, medium widget and the spoken label. */
internal data class WidgetSentence(val short: String, val long: String = short) {
    fun adding(more: String) = copy(long = long + more)
}

/**
 * Pofuduk's one sentence on the home screen widget. Only a fresh reading may say that something is falling ("var",
 * "yağıyor"); an hour of the forecast is always told as expected or possible.
 */
internal object WidgetSentences {
    fun make(a: WeatherAnalysis, hourly: List<HourlyForecast>, isReading: Boolean): WidgetSentence {
        val zone = a.place.timeZone
        val hour = a.analyzedAt.hour(zone)
        val condition = a.current.condition

        if (isReading) fallingNow(condition, a.theme)?.let { return it }
        val named = kind(condition)
        // A period that only comes later does not hide the rain this hour is named after (below).
        a.precipitation?.takeIf { it.start <= a.analyzedAt || named == null }?.let { p ->
            val clock = TurkishFormatting.clockTime(p.start, zone)
            val isNow = p.start <= a.analyzedAt
            // `p.kind` names the whole period: a thunderstorm in the evening is not one in this hour.
            val kind = if (isNow) named ?: hourly.firstOrNull { it.time == p.start }?.let { kind(it.condition) } ?: p.kind else p.kind
            if (p.isLikely) {
                return WidgetSentence(
                    if (isNow) "Bu saatte ${shortNoun(kind)} bekliyorum." else "$clock gibi ${shortNoun(kind)} bekliyorum.",
                    (if (isNow) "Bu saatte" else "Saat $clock gibi") + " ${longNoun(kind)} bekliyorum." + likelyAdvice(kind),
                )
            }
            val chance = p.maxProbability?.let { "ihtimali %$it." } ?: "olabilir."
            val unsure = if (p.maxProbability != null && kind in unsureKinds) " Kesin değil." else ""
            return WidgetSentence(
                (if (isNow) "Bu saatlerde" else "$clock sonrası") + " ${shortNoun(kind)} $chance",
                (if (isNow) "Bu saatlerde" else "Saat $clock sonrası") + " ${longNoun(kind)} $chance$unsure",
            )
        }
        // The forecast names rain with a low probability: in step with his umbrella. A dry reading says the same about its
        // hour, otherwise a tap alone, with nothing new in the forecast, would turn "olabilir" into "beklemiyorum".
        val runningHour = hourly.lastOrNull { it.time <= a.analyzedAt && it.time.plusSeconds(3600) > a.analyzedAt }
        (named ?: runningHour?.let { kind(it.condition) })?.let { return WidgetSentence("Bu saatte ${shortNoun(it)} olabilir.", "Bu saatte ${longNoun(it)} olabilir.") }
        // Not by the clock alone: in summer the sun is up before six.
        val isNight = (hour >= 22 || hour <= 5) && !a.current.isDay
        // The theme knows the strongest wind of the day: a calm night before it gets its good night.
        if (a.theme == WeatherTheme.WINDY && (!isNight || isWindy(a.current))) return WidgetSentence("Bugün rüzgârlı, uçurtmam havada!").adding(" Sıkı giyin.")
        if (a.current.isDay && a.current.feelsLike >= 32) return WidgetSentence("Çok sıcak! Su iç, gölgede kal.")
        // Not `isHighUV`: that holds the day's maximum and stays true after sunset.
        if (a.current.isDay && (a.current.uvIndex ?: 0.0) >= WeatherThresholds.DEFAULT.highUVIndex) {
            return WidgetSentence("Güneş güçlü, şapkanı unutma!").adding(" Güneş kremi de iyi olur.")
        }
        if (hour in 17..21) a.tomorrow?.let { return tomorrowSentence(it) }
        if (isNight) {
            nightLow(a, hourly)?.let {
                return WidgetSentence("Bu gece en düşük ${TurkishFormatting.shortTemperature(it)}. İyi geceler!")
            }
        }
        // `precipitation` is null from here on. An hour to come that is named rain with a low probability is not denied either:
        // the widget shows it with its symbol, and he says "olabilir" once it runs.
        val isDry = a.hasHourlyCoverage && hourly.none {
            it.time > a.analyzedAt && it.time.isSameDay(a.analyzedAt, zone) && kind(it.condition) != null
        }
        if (a.current.feelsLike < ClothingRules.DEFAULT.cool) {
            val cold = "Hava soğuk, sıkı giyin."
            return WidgetSentence(cold, if (isDry) "Yağış beklemiyorum ama hava soğuk, sıkı giyin." else cold)
        }
        if (isDry) {
            // Only what is still to come is known to be dry: it may have rained until just now.
            val dry = WidgetSentence(if (hour < 13) "Bugün yağış beklemiyorum." else "Günün kalanında yağış beklemiyorum.")
            return if (a.theme == WeatherTheme.SUNNY) dry.adding(" Hadi dışarı çıkalım!") else dry
        }
        return WidgetSentence("Hava ${TurkishFormatting.conditionName(condition, a.current.isDay)}.")
    }

    // Pieces

    private val unsureKinds = setOf(PrecipitationKind.RAIN, PrecipitationKind.SNOW, PrecipitationKind.HAIL)

    /** He only speaks of his umbrella or scarf when the picture shows it. */
    private fun fallingNow(condition: WeatherCondition, theme: WeatherTheme): WidgetSentence? = when (condition) {
        WeatherCondition.HAIL -> WidgetSentence("Dolu yağıyor, kapalı bir yerde kal.")
        WeatherCondition.THUNDERSTORM -> WidgetSentence("Gök gürültülü sağanak var, dikkatli ol.").adding(" Açık alanda kalma.")
        WeatherCondition.HEAVY_RAIN -> WidgetSentence("Kuvvetli yağmur var, ıslanma sakın!")
        WeatherCondition.RAIN, WeatherCondition.DRIZZLE -> when {
            theme != WeatherTheme.RAINY -> WidgetSentence("Yağmur var, şemsiyesiz çıkma.")
            condition == WeatherCondition.RAIN -> WidgetSentence("Yağmur var, şemsiyemi açtım!").adding(" Sen de şemsiyesiz çıkma.")
            else -> WidgetSentence("Çiseliyor, şemsiyemi açtım!").adding(" Sen de şemsiyeni al.")
        }
        WeatherCondition.SNOW ->
            if (theme == WeatherTheme.SNOWY) WidgetSentence("Kar yağıyor, atkımı taktım!").adding(" Sen de sıkı giyin.")
            else WidgetSentence("Kar yağıyor, sıkı giyin.")
        WeatherCondition.SLEET -> WidgetSentence("Karla karışık yağmur var, sıkı giyin.")
        WeatherCondition.CLEAR, WeatherCondition.PARTLY_CLOUDY, WeatherCondition.CLOUDY, WeatherCondition.FOG, WeatherCondition.WINDY -> null
    }

    private fun isWindy(current: CurrentWeather): Boolean = with(WeatherThresholds.DEFAULT) {
        current.condition == WeatherCondition.WINDY || current.windSpeedKmh >= strongWindKmh || (current.windGustKmh ?: 0.0) >= strongGustKmh
    }

    private fun tomorrowSentence(t: TomorrowOutlook): WidgetSentence {
        val low = TurkishFormatting.shortTemperature(t.low)
        val high = TurkishFormatting.shortTemperature(t.high)
        val rain = when {
            t.precipitationLikely -> "Yarın yağış bekliyorum"
            t.precipitationPossible -> "Yarın yağış olabilir"
            t.precipitationProbability != null -> "Yarın yağış beklemiyorum"
            else -> return WidgetSentence("Yarın $low / $high bekliyorum.", "Yarın en düşük $low, en yüksek $high bekliyorum.")
        }
        return WidgetSentence("$rain: $low / $high.", "$rain. En düşük $low, en yüksek $high.")
    }

    /**
     * Lowest temperature from now until 07.00; null when the hours do not reach that far. Not `tonightLow`: after midnight
     * that one goes on to 07.00 of the next day.
     */
    private fun nightLow(a: WeatherAnalysis, hourly: List<HourlyForecast>): Double? {
        val zone = a.place.timeZone
        val now = a.analyzedAt
        val start = now.startOfHour(zone)
        val day = now.localDate(zone).plusDays(if (now.hour(zone) < 6) 0 else 1)
        val end = day.atTime(7, 0).atZone(zone).toInstant()
        val night = hourly.filter { it.time >= start && it.time < end }
        val last = night.lastOrNull() ?: return null
        if (last.time < end.minusSeconds(3600)) return null
        return minOf(a.current.temperature, night.minOf { it.temperature })
    }

    private fun kind(condition: WeatherCondition): PrecipitationKind? = when (condition) {
        WeatherCondition.DRIZZLE, WeatherCondition.RAIN, WeatherCondition.HEAVY_RAIN -> PrecipitationKind.RAIN
        WeatherCondition.SNOW -> PrecipitationKind.SNOW
        WeatherCondition.SLEET -> PrecipitationKind.SLEET
        WeatherCondition.THUNDERSTORM -> PrecipitationKind.THUNDERSTORM
        WeatherCondition.HAIL -> PrecipitationKind.HAIL
        WeatherCondition.CLEAR, WeatherCondition.PARTLY_CLOUDY, WeatherCondition.CLOUDY, WeatherCondition.FOG, WeatherCondition.WINDY -> null
    }

    private fun shortNoun(kind: PrecipitationKind): String = when (kind) {
        PrecipitationKind.RAIN -> "yağmur"
        PrecipitationKind.SNOW -> "kar"
        PrecipitationKind.SLEET -> "sulu kar"
        PrecipitationKind.THUNDERSTORM -> "gök gürültüsü"
        PrecipitationKind.HAIL -> "dolu"
    }

    private fun longNoun(kind: PrecipitationKind): String = when (kind) {
        PrecipitationKind.RAIN, PrecipitationKind.SNOW, PrecipitationKind.HAIL -> shortNoun(kind)
        PrecipitationKind.SLEET -> "karla karışık yağmur"
        PrecipitationKind.THUNDERSTORM -> "gök gürültülü sağanak"
    }

    private fun likelyAdvice(kind: PrecipitationKind): String = when (kind) {
        PrecipitationKind.RAIN -> " Şemsiyeni yanına al."
        PrecipitationKind.SNOW -> " Sıkı giyin."
        PrecipitationKind.SLEET, PrecipitationKind.THUNDERSTORM, PrecipitationKind.HAIL -> ""
    }
}
