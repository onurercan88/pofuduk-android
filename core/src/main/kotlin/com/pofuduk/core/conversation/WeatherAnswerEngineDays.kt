package com.pofuduk.core.conversation

import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.engine.ClothingRecommendationEngine
import com.pofuduk.core.engine.WeatherSummaryEngine
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.util.roundedInt
import java.util.Locale

/**
 * Several days asked about at once ("Cumaya kadar yağmur var mı?", "Cuma gidip pazar döneceğim, hava nasıl?"): the days
 * are told together, by what is worth knowing on them.
 */
internal fun WeatherAnswerEngine.days(topic: WeatherTopic, days: List<WeatherAnswerEngine.DayContext>): List<String> {
    if (days.size < 2) return days.firstOrNull()?.let { answer(topic, it) } ?: emptyList()
    val label = "Bu günlerde"
    val noData = "Bu günler için bu bilgiye ait tahmin verisi yok."
    return when (topic) {
        WeatherTopic.RAIN, WeatherTopic.RAIN_TIMING -> listOf(rainOn(days))
        WeatherTopic.UMBRELLA -> {
            val chances = days.map(::chanceOn)
            val advice = when {
                Chance.LIKELY in chances -> "Evet, şemsiye almanı öneririm."
                Chance.POSSIBLE in chances -> "Belki lazım olur."
                else -> "Şemsiyeye gerek yok gibi görünüyor."
            }
            listOf(advice, rainOn(days))
        }
        WeatherTopic.SNOW -> told(days, "kar", "$label kar beklenmiyor.") { it == WeatherCondition.SNOW || it == WeatherCondition.SLEET }
        WeatherTopic.HAIL -> told(days, "dolu", "$label dolu görünmüyor.") { it == WeatherCondition.HAIL }
        WeatherTopic.THUNDER ->
            told(days, "gök gürültülü sağanak", "$label gök gürültülü sağanak görünmüyor.") { it == WeatherCondition.THUNDERSTORM }
        WeatherTopic.FOG -> {
            val foggy = days.filter { day -> day.daily?.condition == WeatherCondition.FOG || day.hours.any { it.condition == WeatherCondition.FOG } }
            listOf(if (foggy.isEmpty()) "$label sis beklenmiyor." else "${names(foggy)} sis bekleniyor.")
        }
        WeatherTopic.SUNNY -> {
            val clear = setOf(WeatherCondition.CLEAR, WeatherCondition.PARTLY_CLOUDY)
            val sunny = days.filter { chanceOn(it) == null && it.daily?.condition in clear }
            val look = when (sunny.count { it.daily?.condition == WeatherCondition.CLEAR }) {
                sunny.size -> "güneşli"
                0 -> "parçalı bulutlu"
                else -> "güneşli ya da parçalı bulutlu"
            }
            val sky = when (sunny.size) {
                0 -> "$label güneşli bir gün görünmüyor."
                days.size -> "$label hava $look görünüyor."
                else -> "${names(sunny)} hava $look görünüyor."
            }
            listOf(sky, rainOn(days))
        }
        WeatherTopic.WIND -> listOf(windOn(days) ?: "Bu günler için rüzgâr tahmini yok.")
        WeatherTopic.UV -> {
            val peak = days.filter { it.daily?.uvIndexMax != null }.maxByOrNull { it.daily!!.uvIndexMax!! } ?: return listOf(noData)
            val uv = peak.daily!!.uvIndexMax!!
            val advice = if (uv >= thresholds.highUVIndex) " Güneş kremi kullanmanı öneririm." else ""
            listOf("En yüksek UV indeksi ${names(listOf(peak)).lowercasedDay()} görünüyor: ${uv.roundedInt()}.$advice")
        }
        WeatherTopic.HUMIDITY -> listOf(noData)
        WeatherTopic.FEELS_LIKE -> listOf(feelsLikeOn(days) ?: noData)
        WeatherTopic.SUN -> listOfNotNull(answer(WeatherTopic.SUN, days.first()).firstOrNull(), answer(WeatherTopic.SUN, days.last()).firstOrNull())
        WeatherTopic.TEMPERATURE -> listOf(temperatureOn(days) ?: noData)
        WeatherTopic.CLOTHING -> {
            val low = days.mapNotNull { it.daily?.minTemperature }.minOrNull() ?: return listOf(noData)
            val advice = ClothingRecommendationEngine(thresholds = thresholds).coreAdvice(low)
            listOfNotNull(temperatureOn(days), "En soğuk saatler için $advice.", rainOn(days))
        }
        else -> {
            val isWindy = days.any { (it.daily?.maxWindKmh ?: 0.0) >= thresholds.strongWindKmh }
            listOfNotNull(temperatureOn(days), rainOn(days), if (isWindy) windOn(days) else null)
        }
    }
}

private enum class Chance { LIKELY, POSSIBLE }

/** Of today only the hours that are left count, of a part of a day its own. */
private fun WeatherAnswerEngine.chanceOn(day: WeatherAnswerEngine.DayContext): Chance? {
    val summary = WeatherSummaryEngine(thresholds)
    val hours = day.hours
    if ((day.isToday || day.dayPart != null || day.daily?.precipitationProbability == null) && hours.isNotEmpty()) {
        return summary.precipitationOutlook(hours)?.let { if (it.isLikely) Chance.LIKELY else Chance.POSSIBLE }
    }
    val outlook = summary.tomorrowOutlook(day.daily) ?: return null
    return if (outlook.precipitationLikely) Chance.LIKELY else if (outlook.precipitationPossible) Chance.POSSIBLE else null
}

private fun WeatherAnswerEngine.rainOn(days: List<WeatherAnswerEngine.DayContext>): String {
    val likely = days.filter { chanceOn(it) == Chance.LIKELY }
    val possible = days.filter { chanceOn(it) == Chance.POSSIBLE }
    return when {
        likely.isEmpty() && possible.isEmpty() -> "Bu günlerde yağış beklenmiyor."
        days.size > 2 && (likely.size == days.size || possible.size == days.size) ->
            "Her gün yağış ${if (likely.isEmpty()) "ihtimali var" else "bekleniyor"}."
        possible.isEmpty() -> "${names(likely)} yağış bekleniyor."
        likely.isEmpty() -> "${names(possible)} yağış ihtimali var."
        else -> "${names(likely)} yağış bekleniyor; ${names(possible).lowercasedDay()} ihtimal var."
    }
}

private fun WeatherAnswerEngine.told(
    days: List<WeatherAnswerEngine.DayContext>, noun: String, none: String, isIt: (WeatherCondition) -> Boolean,
): List<String> {
    val found = days.filter { day ->
        chanceOn(day) != null && (day.daily?.let { isIt(it.condition) } == true || day.hours.any { isIt(it.condition) })
    }
    return listOf(if (found.isEmpty()) none else "${names(found)} $noun ihtimali var.")
}

private fun temperatureOn(days: List<WeatherAnswerEngine.DayContext>): String? {
    val forecasts = days.mapNotNull { it.daily }
    if (forecasts.isEmpty()) return null
    val from = TurkishFormatting.temperature(forecasts.minOf { it.minTemperature }).replace(" derece", "")
    return "Bu günlerde ${days[0].place} sıcaklık $from ile ${TurkishFormatting.temperature(forecasts.maxOf { it.maxTemperature })} arasında olacak."
}

/** Known by the hour only, so not for the last days. */
private fun feelsLikeOn(days: List<WeatherAnswerEngine.DayContext>): String? {
    val known = days.filter { day -> day.hours.any { it.feelsLike != null } }
    val felt = known.flatMap { day -> day.hours.mapNotNull { it.feelsLike } }
    if (felt.isEmpty()) return null
    val from = TurkishFormatting.temperature(felt.min()).replace(" derece", "")
    val names = if (known.size == days.size) "Bu günlerde" else names(known)
    return "$names ${days[0].place} hissedilen sıcaklık $from ile ${TurkishFormatting.temperature(felt.max())} arasında olacak."
}

private fun windOn(days: List<WeatherAnswerEngine.DayContext>): String? {
    val peak = days.filter { it.daily?.maxWindKmh != null }.maxByOrNull { it.daily!!.maxWindKmh!! } ?: return null
    val speed = peak.daily!!.maxWindKmh!!.roundedInt()
    return "En kuvvetli rüzgâr ${names(listOf(peak)).lowercasedDay()} görünüyor, saatte $speed kilometreye kadar çıkabilir."
}

/** "Bugün, yarın ve Cuma günü" */
private fun names(days: List<WeatherAnswerEngine.DayContext>): String {
    val names = days.mapIndexed { i, day -> if (i == 0) day.label else day.label.lowercasedDay() }
    val last = names.last()
    val isNear = days.last().dayPart != null || last.lowercasedDay() in setOf("bugün", "yarın")
    return (if (names.size == 1) "" else names.dropLast(1).joinToString(", ") + " ve ") + last + if (isNear) "" else " günü"
}

/** "Bugün", "Bu akşam" and "Yarın" in the middle of a sentence; the name of a weekday keeps its capital. */
internal fun String.lowercasedDay(): String =
    if (listOf("Bugün", "Bu ", "Yarın", "Haftaya", "Önümüzdeki").any { startsWith(it) }) take(1).lowercase(Locale.ROOT) + drop(1) else this
